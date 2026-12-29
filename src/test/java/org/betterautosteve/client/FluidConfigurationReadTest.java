package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;

/** 配置只读正规侧面；不制造可操作tank序号或执行资格。 */
public final class FluidConfigurationReadTest {
    private static int checks;
    private FluidConfigurationReadTest(){ }
    public static void main(String[] args)throws Exception {
        ConfigurationRead.Kind kind;
        try{kind=ConfigurationRead.Kind.valueOf("FLUID");}
        catch(IllegalArgumentException absent){throw new AssertionError("世界对象配置缺少正规流体侧面读取",absent);}
        ConfigurationRead.Request request=request(kind,3);
        automaticRead(kind);
        java.util.Set<String> fluids=new java.util.LinkedHashSet<>(java.util.Arrays.asList("5:water:null","3:oil:null"));
        for(boolean nativeWindow:new boolean[]{true,false}){
            ConfigurationRead.Request group=ConfigurationRead.Request.collectionFluid("token","world","episode",request.playerUuid,
                    "snapshot",0,1,4,3,0,3,fluids,nativeWindow);
            check(group.automaticFluid&&group.kind==kind&&group.nativeSlotWindow==nativeWindow&&!group.fillDirection
                    &&"5:water:null".equals(group.checkedFluidIdentity)&&group.requiredFluids.equals(fluids),"共用收货冻结全部流体，限定同一输出格");
            try{group.requiredFluids.clear();throw new AssertionError("不能改写共用资源集合");}
            catch(UnsupportedOperationException expected){checks++;}
        }
        reject(()->ConfigurationRead.Request.collectionFluid("token","world","episode",request.playerUuid,
                "snapshot",0,1,4,3,0,3,Collections.emptySet(),true));
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,3,3);
        GenericFluidPort.Observation observation=observation(address);
        final int[] calls={0};
        ConfigurationRead.Access reader=(ConfigurationRead.Access)Proxy.newProxyInstance(ConfigurationRead.Access.class.getClassLoader(),
                new Class<?>[]{ConfigurationRead.Access.class},(proxy,method,values)->{
                    if(!"fluid".equals(method.getName())){throw new AssertionError("流体配置不得读取物品或加工："+method.getName());}
                    check(address.toData().equals(((GenericFluidPort.Address)values[0]).toData()),"读取完整同一世界位置及访问面");calls[0]++;
                    return observation;
                });
        ConfigurationRead.Result result=ConfigurationRead.capture(request,reader);
        Object fluid=result.getClass().getField("fluid").get(result);
        check(fluid==observation&&calls[0]==1,"只发布该次完整纯数据观察");
        check(result.inventorySlots.isEmpty()&&result.slots.isEmpty()&&!result.workbenchValidated,"侧面观察不混物品槽或工作台资格");
        check(Boolean.FALSE.equals(observation.toData().get("executable"))&&Boolean.FALSE.equals(observation.toData().get("tankInfoAddressable")),"配置观察不能变成tank操作地址或执行许可");
        ConfigurationRead.Request checked=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,3,0,kind,3,"5:water:null",true);
        String tagged="5:water:compound{1:k=string5000:"+String.join("",Collections.nCopies(5000,"x"))+";}";
        ConfigurationRead.Request taggedRequest=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,3,0,kind,3,tagged,true);
        check(tagged.equals(taggedRequest.checkedFluidIdentity),"配置请求保留超过4096字符的合法原NBT流体身份");
        GenericFluidPort.Observation directional=directional(address,"5:water:null",true,true);
        ConfigurationRead.Access directionReader=new Reader(){
            @Override public GenericFluidPort.Observation fluid(GenericFluidPort.Address at,String identity,boolean fill){
                check("5:water:null".equals(identity)&&fill,"按当前配方身份与投入用途核方向");return directional;
            }
        };
        check(ConfigurationRead.capture(checked,directionReader).fluid==directional,"只接收匹配计划身份与用途的方向证据");
        check(ConfigurationClient.fluidDirectionReady(directional,"5:water:null",true),"当前计划且canFill=true可确认投入");
        check(!ConfigurationClient.fluidDirectionReady(directional,"5:water:null",false),"投入证据不能冒充来源canDrain");
        GenericFluidPort.Observation deniedDirection=directional(address,"5:water:null",true,false);
        check(!ConfigurationClient.fluidDirectionReady(deniedDirection,"5:water:null",true),"canFill=false禁止确认且保留可显示观察");
        check(!ConfigurationClient.fluidDirectionReady(observation,"5:water:null",true),"旧方向未知观察禁止确认");
        try{ConfigurationRead.capture(checked,new Reader(){
            @Override public GenericFluidPort.Observation fluid(GenericFluidPort.Address at,String identity,boolean fill){return observationUnchecked(at);}
        });throw new AssertionError("旧tank观察不能冒充方向核验");}catch(IllegalArgumentException expected){checks++;}
        try{ConfigurationRead.capture(checked,new Reader(){
            @Override public GenericFluidPort.Observation fluid(GenericFluidPort.Address at,String identity,boolean fill){return directionMismatch;}
            private final GenericFluidPort.Observation directionMismatch=makeMismatch();
            private GenericFluidPort.Observation makeMismatch(){try{return directional(address,"5:water:null",false,true);}catch(Exception error){throw new IllegalStateException(error);}}
        });throw new AssertionError("错用途方向不能冒充当前请求");}catch(IllegalArgumentException expected){checks++;}
        check(ConfigurationRead.Result.failed(request,"读取失败").getClass().getField("fluid").get(ConfigurationRead.Result.failed(request,"读取失败"))==null,"失败不携带旧观察");
        reject(()->request(kind,-1));reject(()->request(kind,6));
        reject(()->new ConfigurationRead.Result(request,"",Collections.<NearbyInventoryAdapter.Observation>emptyList(),false));
        ConfigurationRead.Access wrong=new Reader(){public GenericFluidPort.Observation fluid(GenericFluidPort.Address ignored)throws Exception{return observation(new GenericFluidPort.Address("world",0,1,4,3,2));}};
        try{ConfigurationRead.capture(request,wrong);throw new AssertionError("错访问面观察须拒绝");}catch(IllegalArgumentException expected){checks++;}
        ConfigurationRead.Access failed=new Reader(){public GenericFluidPort.Observation fluid(GenericFluidPort.Address ignored){throw new IllegalStateException("正规权限拒绝");}};
        try{ConfigurationRead.capture(request,failed);throw new AssertionError("权限失败须传回配置队列");}catch(IllegalStateException expected){checks++;}
        System.out.println("FluidConfigurationReadTest: "+checks+" checks passed");
    }
    private abstract static class Reader implements ConfigurationRead.Access {
        public List<NearbyInventoryAdapter.Observation> chest(Endpoint endpoint){throw new AssertionError();}
        public void workbench(Endpoint endpoint){throw new AssertionError();}
        public FurnaceReader.Observation furnace(Endpoint endpoint){throw new AssertionError();}
    }
    private static void automaticRead(ConfigurationRead.Kind kind)throws Exception {
        ConfigurationRead.Request automatic=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "snapshot",0,1,4,3,0,kind,-1,"5:water:null",false,false,true);
        GenericFluidPort.Observation selected=directional(new GenericFluidPort.Address("world",0,1,4,3,1),"5:water:null",false,true);
        Reader reader=new Reader(){
            public GenericFluidPort.Observation fluidAutomatic(GenericFluidPort.Address anchor,String identity,boolean fill){
                check(anchor.side==0&&"5:water:null".equals(identity)&&!fill,"自动请求无需点选侧面，内部起点不构成授权");
                return selected;
            }
            public GenericFluidPort.Observation fluid(GenericFluidPort.Address address,String identity,boolean fill){throw new AssertionError("不能降级显式面");}
        };
        check(ConfigurationRead.capture(automatic,reader).fluid==selected,"自动请求接收同物理容器的已核真实面");
        try{ConfigurationRead.capture(automatic,new Reader(){});throw new AssertionError("未知自动能力不可降级为旧观察");}
        catch(IllegalStateException expected){checks++;}
        Reader wrong=new Reader(){public GenericFluidPort.Observation fluidAutomatic(GenericFluidPort.Address anchor,String identity,boolean fill)throws Exception{
            return directional(new GenericFluidPort.Address("world",0,2,4,3,1),identity,fill,true);
        }};
        try{ConfigurationRead.capture(automatic,wrong);throw new AssertionError("自动面仍须同容器");}catch(IllegalArgumentException expected){checks++;}
        reject(()->new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "snapshot",0,1,4,3,0,kind,3,null,false,false,true));
    }
    private static ConfigurationRead.Request request(ConfigurationRead.Kind kind,int side){
        return new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,3,0,kind,side);
    }
    private static GenericFluidPort.Observation observation(GenericFluidPort.Address address)throws Exception {
        Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);
        constructor.setAccessible(true);return constructor.newInstance(address,Collections.emptyList());
    }
    static GenericFluidPort.Observation directional(GenericFluidPort.Address address,String identity,boolean fill,boolean allowed)throws Exception {
        Constructor<GenericFluidPort.Observation> constructor=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);
        Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);
        constructor.setAccessible(true);return constructor.newInstance(address,Collections.singletonList(tank.newInstance("water","null",1000,2000)),identity,fill,allowed);
    }
    private static GenericFluidPort.Observation observationUnchecked(GenericFluidPort.Address address){try{return observation(address);}catch(Exception error){throw new IllegalStateException(error);}}
    private static void reject(Runnable action){try{action.run();throw new AssertionError("无效流体读取请求或结果须拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
