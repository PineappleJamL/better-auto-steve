package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 自动主面可不同于命中面；完整候选拓扑必须自洽且不能改变历史读取。 */
public final class AutomaticConfigurationReadTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        structureOnly();
        ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "snapshot",0,1,4,3,0,ConfigurationRead.Kind.INVENTORY,2,null,false,true);
        ConfigurationRead.Access access=new ConfigurationRead.Access(){
            public java.util.List<org.betterautosteve.inventory.NearbyInventoryAdapter.Observation> chest(Endpoint e){throw new AssertionError();}
            public void workbench(Endpoint e){throw new AssertionError();}
            public org.betterautosteve.inventory.FurnaceReader.Observation furnace(Endpoint e){throw new AssertionError();}
            public ConfigurationRead.InventoryLayout inventory(Endpoint e){throw new AssertionError("不能沿用命中面");}
            public ConfigurationRead.InventoryLayout inventoryAutomatic(Endpoint e){
                return new ConfigurationRead.InventoryLayout(Collections.singletonList(new TaskRuntime.Slot(Endpoint.inventory("world",0,1,4,3,1,0,5),null,0,64,64)),Collections.singletonList(0),Collections.singletonMap(5,Collections.singletonList(0)));
            }
        };
        ConfigurationRead.Result result=ConfigurationRead.capture(request,access);
        check(result.request.side==2&&result.inventorySlots.get(0).endpoint.side==5,"请求仍绑定原点选，结果保存自动允许面");
        try{new ConfigurationRead.Request("t","w","e","00000000-0000-0000-0000-000000000001","s",0,0,4,0,0,ConfigurationRead.Kind.WORKBENCH,-1,null,false,true);throw new AssertionError();}
        catch(IllegalArgumentException expected){checks++;/* 自动物品侧面不能扩大其他读取协议。 */}
        reject(()->read(request,layout(5,1,Collections.singletonList(0),Collections.singletonMap(2,Collections.singletonList(0)))));
        reject(()->read(request,layout(5,1,Collections.singletonList(0),Collections.<Integer,List<Integer>>emptyMap())));
        Map<Integer,List<Integer>> mixed=new LinkedHashMap<Integer,List<Integer>>();mixed.put(-1,Collections.singletonList(0));mixed.put(5,Collections.singletonList(0));
        reject(()->read(request,layout(5,1,Collections.singletonList(0),mixed)));
        Map<Integer,List<Integer>> split=new LinkedHashMap<Integer,List<Integer>>();split.put(5,Collections.singletonList(0));split.put(2,Collections.singletonList(1));
        reject(()->read(request,layout(5,2,Collections.singletonList(0),split)));
        reject(()->read(request,layout(5,3,Arrays.asList(0,1,2),split)));
        ConfigurationRead.Result union=read(request,layout(5,2,Arrays.asList(0,1),split));
        check(union.inventoryAccessible.equals(Arrays.asList(0,1))&&union.inventorySides.get(5).equals(Collections.singletonList(0)),
                "编辑范围是所有候选面的物理槽并集，不误限为主面单一槽表");
        split.clear();check(union.inventorySides.size()==2,"读回候选表冻结，不跟随调用方修改");
        rejectMutation(()->union.inventorySides.get(5).clear());
        rejectMutation(()->union.inventoryAccessible.clear());
        ConfigurationRead.Request manual=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "snapshot",0,1,4,3,0,ConfigurationRead.Kind.INVENTORY,5);
        reject(()->read(manual,layout(5,1,Collections.singletonList(0),Collections.singletonMap(5,Collections.singletonList(0)))));
        reject(()->read(manual,layout(2,1,Collections.singletonList(0),Collections.<Integer,List<Integer>>emptyMap())));
        ConfigurationRead.Result legacy=read(manual,layout(5,1,Collections.singletonList(0),Collections.<Integer,List<Integer>>emptyMap()));
        check(legacy.inventorySides.isEmpty()&&legacy.inventorySlots.get(0).endpoint.side==5,"手动历史读取仍只接受原请求面，无候选扩展");
        ConfigurationRead.Request plain=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "snapshot",0,1,4,3,0,ConfigurationRead.Kind.INVENTORY,-1,null,false,true);
        check(read(plain,layout(-1,1,Collections.singletonList(0),Collections.singletonMap(-1,Collections.singletonList(0)))).inventorySides.size()==1,
                "无方向库存仅有-1接口，不强加方向面");
        System.out.println("AutomaticConfigurationReadTest: "+checks+" checks");
    }
    private static ConfigurationRead.InventoryLayout layout(int side,int count,List<Integer> accessible,Map<Integer,List<Integer>> sides){
        List<TaskRuntime.Slot> slots=new ArrayList<TaskRuntime.Slot>();
        for(int i=0;i<count;i++){slots.add(new TaskRuntime.Slot(Endpoint.inventory("world",0,1,4,3,count,i,side),null,0,64,64));}
        return new ConfigurationRead.InventoryLayout(slots,accessible,sides);
    }
    private static void structureOnly()throws Exception {
        final ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                "snapshot",0,1,4,3,0,ConfigurationRead.Kind.INVENTORY,5,null,false,true);
        List<Endpoint> endpoints=new ArrayList<Endpoint>();
        for(int i=0;i<27;i++){endpoints.add(Endpoint.inventory("world",0,1,4,3,27,i,-1));}
        List<Integer> accessible=new ArrayList<Integer>();for(int i=0;i<27;i++){accessible.add(i);}
        final ConfigurationRead.Result structure=ConfigurationRead.Result.structure(request,endpoints,accessible,Collections.singletonMap(-1,accessible));
        check(structure.inventorySize()==27&&structure.inventorySlots.isEmpty()&&structure.slots.isEmpty(),"只读布局不伪造空库存或容量");
        check(structure.inventoryEndpoint(26).slot==26&&structure.inventoryAccessible.size()==27,"真实结构保留完整物理槽与候选面");
        endpoints.clear();accessible.clear();check(structure.inventorySize()==27&&structure.inventoryAccessible.size()==27,"配置结构冻结不跟随外部修改");
        ConfigurationRead.Result actual=ConfigurationRead.capture(request,new ConfigurationRead.Access(){
            public List<org.betterautosteve.inventory.NearbyInventoryAdapter.Observation> chest(Endpoint e){throw new AssertionError();}
            public void workbench(Endpoint e){throw new AssertionError();}
            public org.betterautosteve.inventory.FurnaceReader.Observation furnace(Endpoint e){throw new AssertionError();}
            public ConfigurationRead.Result inventoryStructure(ConfigurationRead.Request r,Endpoint e){return structure;}
            public ConfigurationRead.InventoryLayout inventoryAutomatic(Endpoint e){throw new AssertionError("结构配置不读库存");}
        });
        check(actual==structure,"图自动配置走结构专用入口，不落完整库存读取");
        ConfigurationRead.Request serial=ConfigurationRead.Request.serialInventoryLayout("token","world","episode",
                "00000000-0000-0000-0000-000000000001","snapshot",0,1,4,3,0,5);
        try{
            ConfigurationRead.capture(serial,new ConfigurationRead.Access(){
                public List<org.betterautosteve.inventory.NearbyInventoryAdapter.Observation> chest(Endpoint e){throw new AssertionError();}
                public void workbench(Endpoint e){throw new AssertionError();}
                public org.betterautosteve.inventory.FurnaceReader.Observation furnace(Endpoint e){throw new AssertionError();}
                public ConfigurationRead.InventoryLayout inventoryAutomatic(Endpoint e){throw new AssertionError("串行不回落到库存读取");}
            });
            throw new AssertionError("缺少真实槽位结构应拒绝");
        }catch(IllegalStateException expected){check(expected.getMessage().contains("槽位结构"),"远处串行必须取得结构，不能回落到读库存");}
        reject(()->ConfigurationRead.Result.structure(request,structure.configurationEndpoints,Arrays.asList(0,0),Collections.singletonMap(-1,Arrays.asList(0,0))));
        reject(()->ConfigurationRead.Result.structure(request,structure.configurationEndpoints,Collections.singletonList(0),Collections.singletonMap(5,Collections.singletonList(0))));
    }
    private static ConfigurationRead.Result read(ConfigurationRead.Request request,final ConfigurationRead.InventoryLayout layout)throws Exception {
        return ConfigurationRead.capture(request,new ConfigurationRead.Access(){
            public List<org.betterautosteve.inventory.NearbyInventoryAdapter.Observation> chest(Endpoint e){throw new AssertionError();}
            public void workbench(Endpoint e){throw new AssertionError();}
            public org.betterautosteve.inventory.FurnaceReader.Observation furnace(Endpoint e){throw new AssertionError();}
            public ConfigurationRead.InventoryLayout inventory(Endpoint e){return layout;}
            public ConfigurationRead.InventoryLayout inventoryAutomatic(Endpoint e){return layout;}
        });
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();throw new AssertionError("矛盾读取必须拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void rejectMutation(Action action)throws Exception {try{action.run();throw new AssertionError("冻结结果不能修改");}catch(UnsupportedOperationException expected){checks++;}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
