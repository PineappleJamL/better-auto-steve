package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 原生选槽只改本次草稿。物品保留各自访问面，液格必须等关闭回执才能确定实际端口。 */
public final class SerialNativeCollectionPickerTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        NativeContainerConfigurationClient window=window();
        NativeContainerConfigurationClient.Slot first=slot(0,false),second=slot(1,false),player=slot(2,true),ghost=slot(-1,false);
        set(window,"slots",Arrays.asList(first,second,player,ghost));
        ConfigurationRead.Request request=ConfigurationRead.Request.nativeSlotWindow("token","world","episode",PLAYER,
                "plan",0,1,64,2,0,ConfigurationRead.Kind.INVENTORY,2,true);
        List<Integer> visible=Arrays.asList(0,1,2);
        Map<Integer,List<Integer>> sides=Collections.singletonMap(2,visible);
        ConfigurationRead.Result read=ConfigurationRead.Result.structure(request,Arrays.asList(item(0),item(1),item(2)),visible,sides);
        NativeConfigurationWindow.Ticket ticket=ticket(request,NativeConfigurationWindow.State.OPEN,sides,null);
        Endpoint other=Endpoint.inventory("world",0,9,64,2,3,0,2);
        SerialRoute.Node original=SerialRoute.Node.collection("node",new SerialRoute.CollectionOutput(
                Arrays.asList(new SerialRoute.Resource(false,"ore",1),new SerialRoute.Resource(true,"5:water:null",1000)),
                Collections.singletonList(other),Collections.emptyList()));
        SerialNativeSlotPicker picker=new SerialNativeSlotPicker(null,window,read,null,false);
        picker.editCollection(original);
        check(picker.verifiedCollection(ticket),"原机未选即可退出");
        check(picker.bindSlot(first.nativeSlot,ticket)==SerialNativeSlotPicker.NONE
                &&picker.bindSlot(second.nativeSlot,ticket)==SerialNativeSlotPicker.NONE,"同机点两槽保持原窗口");
        check(picker.collection().collection.itemSlots.size()==3&&picker.verifiedCollection(ticket),"原有异机槽和新增两槽均保留");
        List<Endpoint> added=picker.addedCollectionSlots();
        check(added.size()==2&&!added.contains(other),"只提交本机新增位置用于结构容量核验");
        NativeConfigurationWindow.Ticket closedItems=new NativeConfigurationWindow.Ticket(request,1,1,3,
                NativeConfigurationWindow.State.CLOSED,"",Arrays.asList(new NativeConfigurationWindow.SlotMapping(0,0,false),
                new NativeConfigurationWindow.SlotMapping(1,1,false)),sides);
        SerialRecipeCapacity.CollectionReceipts receipts=new SerialRecipeCapacity.CollectionReceipts();
        receipts.rememberSlots(closedItems,added,slot->32);
        check(receipts.slotLimit("plan",added.get(1))==32&&receipts.slotLimit("plan",other)==0
                &&receipts.slotLimit("plan",item(1))==0&&receipts.slotLimit("different",added.get(1))==0,
                "跨机保留本次槽上限，不给其它机器、重建位置或其它配方树授权");
        try{
            receipts.rememberSlots(closedItems,Arrays.asList(added.get(0),other),slot->{throw new AssertionError("不能远读另一台机器");});
            throw new AssertionError("不能接受另一台机器的槽");
        }catch(IllegalArgumentException expected){check(receipts.slotLimit("plan",added.get(0))==32,"无效批次不覆盖已确认槽容量");}
        picker.bindSlot(player.nativeSlot,ticket);picker.bindSlot(ghost.nativeSlot,ticket);picker.bindSlot(new Object(),ticket);
        check(picker.collection().collection.itemSlots.size()==3,"玩家槽、虚槽、旧引用不能扩大范围");
        check(!picker.verifiedCollection(ticket(request,NativeConfigurationWindow.State.OPEN,
                Collections.singletonMap(2,Collections.singletonList(1)),null)),"关闭前重核新增槽位的访问面");
        set(window,"slots",Collections.singletonList(first));
        check(!picker.verifiedCollection(ticket),"关闭前确认所有新增槽仍在窗口中");
        set(window,"slots",Arrays.asList(first,second));
        picker.bindSlot(first.nativeSlot,ticket);
        check(picker.collection().collection.itemSlots.size()==2&&picker.collection().collection.itemSlots.get(1).slot==1
                &&picker.verifiedCollection(ticket),"再点同槽取消，仅保留另一个槽");
        check(picker.confirmedCollection(ticket(request,NativeConfigurationWindow.State.CLOSED,sides,null))==picker.collection()
                &&original.collection.itemSlots.size()==1,"双端关窗只回传草稿，未改原节点");
        picker=new SerialNativeSlotPicker(null,window,read,null,false);
        check(picker.collection()==null&&picker.bindSlot(first.nativeSlot,ticket)==SerialNativeSlotPicker.DONE,
                "普通收货仍然单选即确认");
        fluid(window,original);
        System.out.println("SerialNativeCollectionPickerTest: "+checks+" checks");
    }
    private static void fluid(NativeContainerConfigurationClient window,SerialRoute.Node original)throws Exception {
        Object tank=new Object();set(window,"physicalTank",tank);
        ConfigurationRead.Request request=ConfigurationRead.Request.collectionFluid("token","world","episode",PLAYER,"plan",
                0,1,64,2,0,2,Collections.singleton("5:water:null"),true);
        NativeConfigurationWindow.Ticket ticket=ticket(request,NativeConfigurationWindow.State.OPEN,Collections.emptyMap(),null);
        Address port=new Address("world",0,1,64,2,3);
        NativeConfigurationWindow.Ticket closed=ticket(request,NativeConfigurationWindow.State.CLOSED,Collections.emptyMap(),port);
        SerialNativeSlotPicker picker=new SerialNativeSlotPicker(null,window,null,null,false);
        picker.editCollection(original);
        picker.bindTank(new Object());
        check(picker.verifiedCollection(ticket)&&picker.confirmedCollection(closed)==original,"未点中真实液格不能增加流体端口");
        check(picker.bindTank(tank)==SerialNativeSlotPicker.NONE&&picker.verifiedCollection(ticket)
                &&picker.collection().collection.fluidPorts.isEmpty(),"点击保持窗口，确认前不猜测流体侧面");
        set(window,"physicalTank",new Object());
        check(!picker.verifiedCollection(ticket),"关闭前液格实物变化拒绝确认");
        set(window,"physicalTank",tank);
        reject(picker,ticket);
        reject(picker,ticket(request,NativeConfigurationWindow.State.CLOSED,Collections.emptyMap(),null));
        reject(picker,ticket(request,NativeConfigurationWindow.State.CLOSED,Collections.emptyMap(),new Address("world",0,7,64,2,3)));
        SerialRoute.Node changed=picker.confirmedCollection(closed);
        check(changed.collection.fluidPorts.size()==1&&changed.collection.fluidPorts.get(0)==port,"仅采用关闭回执中的实际端口");
        picker.bindTank(tank);
        check(picker.confirmedCollection(closed)==original,"同液格再次点击撤销本次选择");
        picker.editCollection(changed);picker.bindTank(tank);
        check(picker.confirmedCollection(closed).collection.fluidPorts.isEmpty(),"重进同机允许取消已选液格");
        Address changedSide=new Address("world",0,1,64,2,(port.side+1)%6);
        check(picker.confirmedCollection(ticket(request,NativeConfigurationWindow.State.CLOSED,Collections.emptyMap(),changedSide))
                .collection.fluidPorts.isEmpty(),"同一实体液格的自动面变化不能扩大成两个端口");

    }
    private static void reject(SerialNativeSlotPicker picker,NativeConfigurationWindow.Ticket ticket){
        try{picker.confirmedCollection(ticket);throw new AssertionError("非法液格回执被接受");}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static Endpoint item(int slot){return Endpoint.inventory("world",0,1,64,2,3,slot,2);}
    private static NativeConfigurationWindow.Ticket ticket(ConfigurationRead.Request request,NativeConfigurationWindow.State state,
            Map<Integer,List<Integer>> sides,Address port){
        return new NativeConfigurationWindow.Ticket(request,1,1,3,state,"",Collections.emptyList(),sides,port);
    }
    private static NativeContainerConfigurationClient.Slot slot(int index,boolean player){
        return new NativeContainerConfigurationClient.Slot(new Object(),new Object(),index,8,8,player);
    }
    private static NativeContainerConfigurationClient window()throws Exception {
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field field=unsafe.getDeclaredField("theUnsafe");field.setAccessible(true);
        return (NativeContainerConfigurationClient)unsafe.getMethod("allocateInstance",Class.class).invoke(field.get(null),NativeContainerConfigurationClient.class);
    }
    private static void set(Object object,String name,Object value)throws Exception {
        Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);field.set(object,value);
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
