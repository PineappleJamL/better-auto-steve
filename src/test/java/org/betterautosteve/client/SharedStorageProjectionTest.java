package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 共享仓储只复用当前明确的来源权限，机器和去向仍由各自的书签维护。 */
public final class SharedStorageProjectionTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;

    public static void main(String[] args)throws Exception {
        StationBindings base=empty("one","world",PLAYER,0);
        StationBindings next=empty("two","world",PLAYER,0);
        Endpoint box=Endpoint.inventory("world",0,2,64,3,8,0,2);
        Address tank=new Address("world",0,4,64,3,0);
        StationBindings warehouse=base.putStorageContainer(box,8,Arrays.asList(2,4))
                .withAutomaticAccess(-1,Role.SOURCE,box,Collections.singletonMap(2,Arrays.asList(2,4)))
                .putFluidStore(tank);
        StationBindings mixed=warehouse.putReceivingConfiguration(0,box.inventorySlot(8,0,3),8,Arrays.asList(3,7),
                SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(7))
                .putFluidPort(0,Role.INPUT,"5:water:null",new Address("world",0,7,64,3,2))
                .putFluidPort(0,Role.SOURCE,"5:water:null",new Address("world",0,8,64,3,3));
        StationBindings shared=mixed.storageOnly();
        check(shared.storageCount()==2&&shared.bindings.isEmpty()&&shared.fluidBindings.isEmpty(),"机器端口、逐身份旧来源和收货不进入共享配置");
        check(StationBindings.storageData(mixed).equals(StationBindings.storageData(warehouse)),"不包含原树和机器元数据");
        StationBindings independent=mixed.withoutStorage();
        check(independent.storageContainers.isEmpty()&&independent.fluidStores().isEmpty()
                &&independent.bindings.size()==1&&independent.bindings.get(0).endpoint.slot==7
                &&independent.fluidBindings.size()==2,"移出仓储保留同箱接收、旧来源和机器端口");
        Map<String,Object> encoded=StationBindings.storageData(shared);
        check(!encoded.containsKey("plan")&&!encoded.containsKey("episode"),"共享记录不绑定原计划和运行代次");
        StationBindings read=StationBindings.storageFromData(encoded,next);
        check(read.plan==next.plan&&read.episode.equals("two")&&StationBindings.storageData(read).equals(encoded),
                "跨树重绑保留精确布局、自动面与储罐");
        StationBindings merged=next.putFluidStore(tank).withStorageFrom(shared).withStorageFrom(read);
        check(merged.storageCount()==2&&merged.storageContainers.size()==1&&merged.fluidStores().size()==1,"多套配置和独立仓储去重");
        check(merged.storageAccessibleSlots(box).equals(Arrays.asList(2,4))&&merged.toData().containsKey("automaticAccess"),"不扩大授权槽位");
        check(independent.withStorageFrom(shared).bindings.get(0).endpoint.side==3,"合并保留独立去向面");
        reject(()->shared.withStorageFrom(base.putStorageContainer(box,8,Collections.singletonList(1))));
        reject(()->shared.withStorageFrom(base.putStorageContainer(box,8,Arrays.asList(2,4))));
        reject(()->shared.withStorageFrom(empty("next","other",PLAYER,0)));
        reject(()->StationBindings.storageFromData(encoded,empty("next","world",PLAYER,1)));
        reject(()->StationBindings.storageFromData(encoded,empty("next","world","00000000-0000-0000-0000-000000000002",0)));
        Map<String,Object> copy=new LinkedHashMap<>(encoded);
        copy.put("unexpected",true);
        reject(()->StationBindings.storageFromData(copy,next));
        copy.remove("unexpected");copy.put("tanks",Arrays.asList(tank.toData(),tank.toData()));
        reject(()->StationBindings.storageFromData(copy,next));
        copy.put("tanks",Collections.singletonList(new Address("other",0,4,64,3,0).toData()));
        reject(()->StationBindings.storageFromData(copy,next));
        StationBindings legacy=base.replaceSlots(0,Role.SOURCE,box,8,Collections.singletonList(2));
        check(legacy.storageOnly().storageCount()==0&&legacy.withoutStorage()==legacy,"旧逐槽来源不升级为整仓");
        reject(()->legacy.withStorageFrom(warehouse));
        StationBindings pair=base.putStorageContainer(Endpoint.doubleChest("world",0,1,64,3,1,0),54);
        reject(()->pair.withStorageFrom(warehouse));
        reject(()->warehouse.withStorageFrom(pair));
        check(StationBindings.storageFromData(StationBindings.storageData(pair),next).storageContainers.get(0).doubleChestAxis==1,
                "双箱按原方向和完整布局恢复");
        StationBindings crossing=base.putStorageContainer(Endpoint.doubleChest("world",0,2,64,2,2,0),54);
        reject(()->pair.withStorageFrom(crossing));
        Endpoint chest=Endpoint.block("world",0,22,64,9,"minecraft-chest",1,0,-1);
        StationBindings oldChest=base.putStorageContainer(chest,27);
        check(StationBindings.storageFromData(StationBindings.storageData(oldChest),next).storageAccessibleSlots(chest).size()==27,
                "普通箱仓储保持原有协议");
        Map<String,Object> altered=new LinkedHashMap<>(encoded);
        Map<String,Object> item=new LinkedHashMap<>();
        item.put("endpoint",box.toData());item.put("slots",Arrays.asList(2,4));item.put("sides",Collections.emptyList());
        altered.put("items",Arrays.asList(item,item));
        reject(()->StationBindings.storageFromData(altered,next));
        altered.put("items",Collections.singletonList(item));
        item.put("slots",Arrays.asList(2,2));
        reject(()->StationBindings.storageFromData(altered,next));
        item.put("slots",Arrays.asList(2,8));
        reject(()->StationBindings.storageFromData(altered,next));
        item.put("slots",Arrays.asList(2,4));
        Map<String,Object> side=new LinkedHashMap<>();
        side.put("side",2);side.put("slots",Collections.singletonList(4));
        item.put("sides",Arrays.asList(side,side));
        reject(()->StationBindings.storageFromData(altered,next));
        item.put("sides",Collections.singletonList(side));
        reject(()->shared.withStorageFrom(StationBindings.storageFromData(altered,next)));
        side.put("side",2.0);
        reject(()->StationBindings.storageFromData(altered,next));
        item.put("sides",Collections.emptyList());item.put("endpoint",chest.toData());
        reject(()->StationBindings.storageFromData(altered,next));
        byte[] bytes=new GsonBuilder().serializeNulls().create().toJson(encoded).getBytes(StandardCharsets.UTF_8);
        Map<String,Object> parsed=StationBindings.stationData(bytes);
        check(StationBindings.storageData(StationBindings.storageFromData(parsed,next)).equals(encoded),"严格整数 JSON 回读");
        reject(()->StationBindings.rebindStorageWorld(parsed,"another","copy",0,PLAYER));
        reject(()->StationBindings.rebindStorageWorld(parsed,"world","copy",1,PLAYER));
        reject(()->StationBindings.rebindStorageWorld(parsed,"world","copy",0,"00000000-0000-0000-0000-000000000002"));
        StationBindings.rebindStorageWorld(parsed,"world","copy",0,PLAYER);
        StationBindings migrated=StationBindings.storageFromData(parsed,empty("copied","copy",PLAYER,0));
        check(migrated.storageCount()==2&&migrated.storageAccessibleSlots(migrated.storageContainers.get(0)).equals(Arrays.asList(2,4))
                &&migrated.toData().containsKey("automaticAccess"),"存档副本重绑物品、流体并保留槽与自动面");
        reject(()->StationBindings.storageFromData(parsed,next));
        System.out.println("SharedStorageProjectionTest: "+checks+" checks passed");
    }
    private static StationBindings empty(String snapshot,String world,String player,int dimension){
        ExecutionPlan plan=ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,"mix-"+snapshot,
                "out",1,1,Collections.singletonMap("iron",1L),Collections.emptyMap(),
                Collections.singletonMap("5:water:null",100L),Collections.emptyList(),true)),Collections.singletonList(0));
        return StationBindings.empty(plan,world,snapshot,player,dimension);
    }
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}checks++;}
    private static void reject(Runnable action){
        try{action.run();throw new AssertionError("未拒绝冲突或越权");}
        catch(IllegalArgumentException expected){checks++;}
    }
}
