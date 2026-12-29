package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 来源只关联当前树所需且本次真正读到的可取内容，不借物品数推断mB。 */
public final class FluidSourceConfigurationReadTest {
    private static final String WATER="5:water:null",OIL="3:oil:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        Set<String> required=new LinkedHashSet<String>(Arrays.asList(WATER,OIL));ConfigurationRead.Request r=request(required);required.clear();
        check(r.kind==ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY&&r.side==-1&&!r.automaticFluid&&!r.automaticInventory&&r.requiredFluids.size()==2,"专用自动识别请求复制当前树完整需要集合");
        final int[] calls={0};Map<String,GenericFluidPort.Observation> actual=new LinkedHashMap<String,GenericFluidPort.Observation>();actual.put(WATER,observe(WATER,false,true,1000,0));
        ConfigurationRead.Access access=(ConfigurationRead.Access)Proxy.newProxyInstance(ConfigurationRead.Access.class.getClassLoader(),new Class<?>[]{ConfigurationRead.Access.class},(proxy,method,values)->{
            check("fluidSources".equals(method.getName()),"来源识别不调用物品扫描或逐身份旧接口");
            GenericFluidPort.Address at=(GenericFluidPort.Address)values[0];check(at.x==1&&at.y==4&&at.z==3&&at.side==0&&values[1].equals(r.requiredFluids),"只传完整位置和当前树需求，不授权点选面");calls[0]++;return actual;
        });
        ConfigurationRead.Result result=ConfigurationRead.capture(r,access);actual.clear();
        check(calls[0]==1&&result.fluidSources.size()==1&&result.fluidSources.containsKey(WATER)&&!result.fluidSources.containsKey(OIL),"一次真实读取仅保存实际有的匹配身份");
        check(result.fluid==null&&result.inventorySlots.isEmpty()&&result.slots.isEmpty()&&!result.workbenchValidated&&result.configurationEndpoints.isEmpty(),"来源观察不夹带物品或工作台资格");
        try{result.fluidSources.clear();throw new AssertionError("来源结果应不可变");}catch(UnsupportedOperationException expected){checks++;}
        check(ConfigurationRead.Result.fluidSources(r,Collections.emptyMap()).fluidSources.isEmpty(),"无匹配是成功空观察，不保存不存在内容");
        check(ConfigurationRead.Result.failed(r,"denied").fluidSources.isEmpty(),"失败只返回空来源集合");
        reject(()->request(Collections.emptySet()));reject(()->request(Collections.singleton("water")));
        reject(()->new ConfigurationRead.Request("token","world","episode",PLAYER,"tree",0,1,4,3,0,ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY));
        Set<String> oversized=new LinkedHashSet<String>();for(int i=0;i<513;i++){String registry="fluid"+i;oversized.add(registry.length()+":"+registry+":null");}reject(()->request(oversized));
        reject(()->new ConfigurationRead.Result(r,"",Collections.emptyList(),false));
        invalid(r,WATER,observe(WATER,true,true,1000,0));invalid(r,WATER,observe(WATER,false,false,1000,0));invalid(r,WATER,observe(WATER,false,true,0,0));
        invalid(r,WATER,observe(OIL,false,true,1000,0));invalid(r,WATER,observe(WATER,false,true,1000,1));invalid(r,"5:steam:null",observe("5:steam:null",false,true,1000,0));
        String tagged="5:water:compound{1:k=i1;}";ConfigurationRead.Request tag=request(Collections.singleton(tagged));
        check(ConfigurationRead.Result.fluidSources(tag,Collections.singletonMap(tagged,observe(tagged,false,true,500,0))).fluidSources.containsKey(tagged),"含NBT身份不退化为同注册名来源");
        invalid(tag,tagged,observe(WATER,false,true,1000,0));
        absentInventory();
        System.out.println("FluidSourceConfigurationReadTest: "+checks+" checks");
    }
    private static void absentInventory(){
        ConfigurationRead.Request automatic=new ConfigurationRead.Request("token","world","episode",PLAYER,"tree",0,1,4,3,0,ConfigurationRead.Kind.INVENTORY,-1,null,false,true);
        ConfigurationRead.Result absent=ConfigurationRead.Result.inventoryAbsent(automatic);
        check(absent.inventoryAbsent&&absent.error.isEmpty()&&absent.inventorySize()==0&&absent.fluidSources.isEmpty()
                &&absent.fluid==null&&absent.slots.isEmpty()&&!absent.workbenchValidated,"明确缺少物品接口是独立空事实，不带错误或其它接口观察");
        check(!ConfigurationRead.Result.failed(automatic,"read denied").inventoryAbsent,"任意库存读取失败不能冒充不具接口");
        ConfigurationRead.Request manual=new ConfigurationRead.Request("token","world","episode",PLAYER,"tree",0,1,4,3,0,ConfigurationRead.Kind.INVENTORY,2);
        reject(()->ConfigurationRead.Result.inventoryAbsent(manual));
        for(ConfigurationRead.Kind kind:ConfigurationRead.Kind.values()){
            if(kind==ConfigurationRead.Kind.INVENTORY||kind==ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY){continue;}
            ConfigurationRead.Request other=new ConfigurationRead.Request("token","world","episode",PLAYER,"tree",0,1,4,3,0,kind,kind==ConfigurationRead.Kind.FLUID?2:-1);
            reject(()->ConfigurationRead.Result.inventoryAbsent(other));
        }
        reject(()->ConfigurationRead.Result.inventoryAbsent(request(Collections.singleton(WATER))));
        reject(()->ConfigurationRead.Result.inventoryAbsent(null));
        org.betterautosteve.task.TaskConfiguration.Endpoint endpoint=org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,1,4,3,1,0,2);
        Map<Integer,List<Integer>> sides=Collections.singletonMap(2,Collections.singletonList(0));
        check(!ConfigurationRead.Result.structure(automatic,Collections.singletonList(endpoint),Collections.singletonList(0),sides).inventoryAbsent,"有效库存结构不能隐式标记接口缺失");
        check(!ConfigurationRead.Result.fluidSources(request(Collections.singleton(WATER)),Collections.emptyMap()).inventoryAbsent,"空流体来源不等于无物品接口");
    }
    private static ConfigurationRead.Request request(Set<String> required){return new ConfigurationRead.Request("token","world","episode",PLAYER,"tree",0,1,4,3,0,required);}
    private static void invalid(ConfigurationRead.Request request,String key,GenericFluidPort.Observation observed){reject(()->ConfigurationRead.Result.fluidSources(request,Collections.singletonMap(key,observed)));}
    private static GenericFluidPort.Observation observe(String identity,boolean fill,boolean allowed,int amount,int dx)throws Exception {
        int colon=identity.indexOf(':'),end=colon+1+Integer.parseInt(identity.substring(0,colon));String registry=identity.substring(colon+1,end),nbt=identity.substring(end+1);
        Constructor<GenericFluidPort.Tank> t=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);t.setAccessible(true);
        Constructor<GenericFluidPort.Observation> c=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);c.setAccessible(true);
        return c.newInstance(new GenericFluidPort.Address("world",0,1+dx,4,3,2),Collections.singletonList(t.newInstance(registry,nbt,amount,2000)),identity,fill,allowed);
    }
    private static void reject(Runnable action){try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝不符的来源识别请求或观察");}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
}
