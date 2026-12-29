package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import com.google.gson.Gson;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 两页候选只有所有正规方向证据齐全后可发布，失败不泄漏部分配置。 */
public final class NativeFluidConfigurationSaveTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] args)throws Exception {
        Fixture f=new Fixture();NativeFluidConfigurationSave save=f.save();
        check(save.original()==f.original&&!save.complete(),"保留原绑定引用而不提前发布草稿");reject(()->save.result());
        for(int i=0;i<3;i++){
            ConfigurationRead.Request request=save.nextRequest("token");
            check(request.automaticFluid&&request.side==-1&&request.revision==f.original.revision&&request.fillDirection==(i<2),"所有请求按原修订自动核真实方向");
            check(request.x==1&&request.y==4&&request.z==3&&request.snapshotId.equals("tree"),"请求保持原计划和同一机器位置");
            check(save.nextRequest("overlap")==request,"accept前重复查询只返回同一请求，不并发新读取");
            save.accept(result(request,observation(request,i%6,true,request.fillDirection,0)));
            check(f.original.fluidBindings.isEmpty()&&f.original.bindings.isEmpty(),"每次核验都不改变正式物品或流体配置");
        }
        check(save.complete()&&save.nextRequest("done")==null,"全部方向核验完成后不再发请求");
        StationBindings result=save.result();check(result.fluidBindings.size()==3&&result.bindings.size()==1,"完成一次发布物品页和全部流体接口");
        String encoded=new Gson().toJson(result.toData());check(encoded.contains("fluidBindings")&&encoded.contains("5:steam:null")&&encoded.contains("SOURCE"),"候选仍是可序列化配置DTO");
        NativeFluidConfigurationSave failure=f.save();ConfigurationRead.Request first=failure.nextRequest("one");failure.accept(result(first,observation(first,1,true,true,0)));
        ConfigurationRead.Request second=failure.nextRequest("two");reject(()->failure.accept(ConfigurationRead.Result.failed(second,"second fluid denied")));reject(()->failure.result());reject(()->failure.nextRequest("retry"));
        check(failure.original()==f.original&&f.original.fluidBindings.isEmpty()&&f.original.bindings.isEmpty(),"第二流体失败不泄漏物品页或第一流体");
        NativeFluidConfigurationSave wrong=f.save();ConfigurationRead.Request pending=wrong.nextRequest("pending");
        ConfigurationRead.Request other=f.save().nextRequest("other");reject(()->wrong.accept(resultUnchecked(other,observationUnchecked(other,1,true,true,0))));
        check(!wrong.complete(),"错request不能完成保存");
        NativeFluidConfigurationSave direction=f.save();ConfigurationRead.Request d=direction.nextRequest("dir");ConfigurationRead.Result dr=result(d,observation(d,1,true,true,0));
        replace(dr,"fluid",observation(d,1,true,false,0));reject(()->direction.accept(dr));
        NativeFluidConfigurationSave location=f.save();ConfigurationRead.Request l=location.nextRequest("at");ConfigurationRead.Result lr=result(l,observation(l,1,true,true,0));
        replace(lr,"fluid",observation(l,1,true,true,1));reject(()->location.accept(lr));
        NativeFluidConfigurationSave denied=f.save();ConfigurationRead.Request deniedRequest=denied.nextRequest("denied");ConfigurationRead.Result deniedResult=result(deniedRequest,observation(deniedRequest,1,true,true,0));
        replace(deniedResult,"fluid",observation(deniedRequest,1,false,true,0));reject(()->denied.accept(deniedResult));
        check(pending.fillDirection&&d.fillDirection,"输入始终核canFill，不冒充提取权限");
        f.editor.toggleMode(false);
        f.editor.selectSide("5:water:null",false,4);
        NativeFluidConfigurationSave explicit=f.save();
        f.editor.selectSide("5:water:null",false,2);
        ConfigurationRead.Request specific=explicit.nextRequest("specific");
        check(!specific.automaticFluid&&specific.side==4,"指定访问面保存时冻结实际侧面");
        ConfigurationRead.Result mismatch=resultUnchecked(specific,observationUnchecked(specific,4,true,true,0));
        replace(mismatch,"fluid",observation(specific,2,true,true,0));reject(()->explicit.accept(mismatch));
        f.editor.toggleMode(false);
        ConfigurationRead.Request all=f.save().nextRequest("all");
        check(all.automaticFluid&&all.side==-1,"全部模式按流体访问许可自动选面");
        System.out.println("NativeFluidConfigurationSaveTest: "+checks+" checks");
    }
    private static final class Fixture {
        final StationBindings original,candidate;final NativeFluidMachineEditor editor;final ConfigurationDraft.Marker at;
        Fixture(){Map<String,Long> fluids=new LinkedHashMap<String,Long>();fluids.put("5:water:null",1000L);fluids.put("3:oil:null",250L);
            ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","5:steam:null",1000,1000,Collections.emptyMap(),Collections.emptyMap(),fluids,Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
            ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(node),Collections.singletonList(0));
            original=StationBindings.empty(plan,"world","episode",PLAYER,0);
            at=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,0,0,1,4,3,5);
            candidate=original.replaceSlots(0,TaskConfiguration.Role.SOURCE,new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE,0,0,8,4,3,1),Collections.singletonList(0));
            editor=new NativeFluidMachineEditor(node,fluids.keySet(),true);
        }
        NativeFluidConfigurationSave save(){return new NativeFluidConfigurationSave(original,candidate,0,at,editor);}
    }
    private static ConfigurationRead.Result result(ConfigurationRead.Request request,GenericFluidPort.Observation observed)throws Exception {
        Constructor<ConfigurationRead.Result> c=ConfigurationRead.Result.class.getDeclaredConstructor(ConfigurationRead.Request.class,GenericFluidPort.Observation.class);c.setAccessible(true);return c.newInstance(request,observed);
    }
    private static GenericFluidPort.Observation observation(ConfigurationRead.Request request,int side,boolean allowed,boolean fill,int dx)throws Exception {
        Constructor<GenericFluidPort.Tank> t=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);t.setAccessible(true);
        Constructor<GenericFluidPort.Observation> c=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);c.setAccessible(true);
        return c.newInstance(new GenericFluidPort.Address(request.worldKey,request.dimension,request.x+dx,request.y,request.z,side),Collections.singletonList(t.newInstance(null,null,0,4000)),request.checkedFluidIdentity,fill,allowed);
    }
    private static ConfigurationRead.Result resultUnchecked(ConfigurationRead.Request r,GenericFluidPort.Observation o){try{return result(r,o);}catch(Exception failure){throw new IllegalStateException(failure);}}
    private static GenericFluidPort.Observation observationUnchecked(ConfigurationRead.Request r,int side,boolean allowed,boolean fill,int dx){try{return observation(r,side,allowed,fill,dx);}catch(Exception failure){throw new IllegalStateException(failure);}}
    private static void replace(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static void reject(Runnable action){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝未完成或错误的两页保存");}
}
