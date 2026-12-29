package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;

public final class NativeConfigurationClientContainerTest {
    private static int checks;
    public static void main(String[] args){
        Object base=new Object(),tree=new Empty(),sameClassOther=new Empty();
        check(NativeContainerConfigurationClient.openingContainer(base,base,tree,Empty.class),"真实默认容器可作开窗起点");
        check(NativeContainerConfigurationClient.openingContainer(tree,base,tree,Empty.class),"已冻结原树持有的同一占位可作起点");
        check(!NativeContainerConfigurationClient.openingContainer(sameClassOther,base,tree,Empty.class),"同类外来占位不能冒充原树");
        check(!NativeContainerConfigurationClient.openingContainer(tree,base,sameClassOther,Empty.class),"原树引用更换即拒绝");
        check(!NativeContainerConfigurationClient.openingContainer(tree,base,tree,Other.class),"原树引用不能扩大到未知容器类");
        check(!NativeContainerConfigurationClient.openingContainer(tree,base,null,Empty.class),"缺原树证明拒绝占位");
        check(!NativeContainerConfigurationClient.openingContainer(null,base,null,Empty.class),"空容器不能被null等值误认默认");
        NativeContainerConfigurationClient.Slot initial=new NativeContainerConfigurationClient.Slot(base,tree,2,8,8,false);
        NativeContainerConfigurationClient.Slot relocated=new NativeContainerConfigurationClient.Slot(base,tree,2,16,12,false);
        check(!sameSlot(initial,relocated,false),"常规输入不能使用旧点击坐标");
        check(sameSlot(initial,relocated,true),"同步重建可更新同一物理槽的坐标");
        check(!sameSlot(initial,new NativeContainerConfigurationClient.Slot(base,tree,3,16,12,false),true),"重建不改变已确认物理槽");
        check(!sameSlot(initial,new NativeContainerConfigurationClient.Slot(base,tree,2,16,12,true),true),"重建不改变已确认槽所属一方");
        check(SerialNativeSlotPicker.hit(Collections.singletonList(initial),8,8)==initial,"点击可见机器槽进行配置");
        check(SerialNativeSlotPicker.hit(Collections.singletonList(initial),24,8)==null,"原生槽之外不会选中");
        check(SerialNativeSlotPicker.hit(Collections.singletonList(new NativeContainerConfigurationClient.Slot(base,tree,2,8,8,true)),8,8)==null,
                "背包槽不能作为机器绑定");
        check(SerialNativeSlotPicker.hit(Collections.singletonList(new NativeContainerConfigurationClient.Slot(base,tree,-1,8,8,false)),8,8)==null,
                "仅显示用的虚拟槽不能成为运行绑定");
        serialEndpoints();
        ticketFreshness();
        catalystWindowTicket();
        slotClickGesture();
        System.out.println("NativeConfigurationClientContainerTest: "+checks+" checks");
    }
    private static void slotClickGesture(){
        NativeContainerConfigurationClient.SlotClick gesture=new NativeContainerConfigurationClient.SlotClick();
        Object slot=new Object(),other=new Object();
        check(!gesture.claims(0,true,null)&&!gesture.claims(0,false,slot),"背包、面板之外按下及外部手势的松开不接管");
        check(!gesture.relevant(1,0)&&!gesture.relevant(-1,120),"右键和滚轮保留原生行为");
        check(gesture.claims(0,true,slot)&&gesture.accept(0,true,slot)==null,"机器槽按下先拦截，不触发换页");
        check(gesture.claims(0,false,slot)&&gesture.accept(0,false,slot)==slot,"同一原生槽松开确认一次");
        check(!gesture.claims(0,false,slot),"松开后的重复输入不再绑定");
        gesture.accept(0,true,slot);
        check(gesture.relevant(-1,0)&&gesture.claims(-1,false,other)&&gesture.accept(-1,false,other)==null,
                "从绑定槽开始的移动先拦截，拖出后取消绑定");
        check(gesture.claims(0,false,slot)&&gesture.accept(0,false,slot)==null,"拖回原位置松开仍不绑定");
        gesture.accept(0,true,slot);
        check(gesture.claims(0,false,null)&&gesture.accept(0,false,null)==null,
                "在槽外结束也拦截原生松开，且不绑定");
        gesture.accept(0,true,slot);
        gesture.reset();
        check(!gesture.claims(0,false,slot),"关窗时清除手势，下一个窗口不沿用");
    }
    private static void catalystWindowTicket(){
        ConfigurationRead.Request request=ConfigurationRead.Request.nativeSlotWindow("token","world","episode",
                "00000000-0000-0000-0000-000000000001","plan",0,2,3,4,1,ConfigurationRead.Kind.INVENTORY,1,true);
        Endpoint station=Endpoint.inventory("world",0,2,3,4,12,6,1);
        Endpoint other=Endpoint.inventory("world",0,2,3,4,12,7,1);
        NativeContainerConfigurationClient.Slot machine=new NativeContainerConfigurationClient.Slot(new Object(),new Object(),6,8,8,false);
        NativeContainerConfigurationClient.Slot personal=new NativeContainerConfigurationClient.Slot(new Object(),new Object(),6,8,8,true);
        NativeContainerConfigurationClient.Slot ghost=new NativeContainerConfigurationClient.Slot(new Object(),new Object(),-1,8,8,false);
        java.util.List<NativeContainerConfigurationClient.Slot> clickable=java.util.Arrays.asList(machine,personal,ghost);
        check(NativeContainerConfigurationClient.machineSlot(clickable,machine.nativeSlot)==machine.nativeSlot
                &&NativeContainerConfigurationClient.machineSlot(clickable,personal.nativeSlot)==null
                &&NativeContainerConfigurationClient.machineSlot(clickable,ghost.nativeSlot)==null
                &&NativeContainerConfigurationClient.machineSlot(clickable,new Object())==null,
                "鼠标只接管已确认的机器实体槽引用");
        check(NativeContainerConfigurationClient.containsCatalystSlot(Collections.singletonList(machine),12,station),
                "催化剂客户端映射含所绑定机器槽");
        check(!NativeContainerConfigurationClient.containsCatalystSlot(Collections.singletonList(personal),12,station)
                &&!NativeContainerConfigurationClient.containsCatalystSlot(Collections.singletonList(machine),13,station),
                "同编号玩家槽或不同机器布局不能确认");
        NativeConfigurationWindow.Ticket ack=new NativeConfigurationWindow.Ticket(request,3,7,12,
                NativeConfigurationWindow.State.OPEN,"",Collections.emptyList(),Collections.emptyMap(),null,6);
        NativeContainerConfigurationClient.requireTicketSlot(ack,station);
        rejectTicket(()->NativeContainerConfigurationClient.requireTicketSlot(ack,other));
        rejectTicket(()->NativeContainerConfigurationClient.requireTicketSlot(ack,null));
        NativeConfigurationWindow.Ticket configuration=new NativeConfigurationWindow.Ticket(request,3,7,12,
                NativeConfigurationWindow.State.OPEN,"",Collections.emptyList());
        rejectTicket(()->NativeContainerConfigurationClient.requireTicketSlot(configuration,station));
    }
    private static boolean sameSlot(NativeContainerConfigurationClient.Slot initial,NativeContainerConfigurationClient.Slot current,boolean resized){
        return NativeContainerConfigurationClient.sameSlots(Collections.singletonList(initial),Collections.singletonList(current),resized);
    }
    private static void serialEndpoints(){
        ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","plan",
                0,2,3,4,1,ConfigurationRead.Kind.INVENTORY,1,null,false,true,false);
        java.util.List<org.betterautosteve.task.TaskConfiguration.Endpoint> endpoints=new java.util.ArrayList<>();
        for(int slot=0;slot<3;slot++){endpoints.add(org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,2,3,4,3,slot,1));}
        java.util.Map<Integer,java.util.List<Integer>> sides=new java.util.LinkedHashMap<>();
        sides.put(0,java.util.Arrays.asList(0,2));sides.put(1,java.util.Arrays.asList(0,1,2));
        ConfigurationRead.Result read=ConfigurationRead.Result.structure(request,endpoints,java.util.Arrays.asList(0,1,2),sides);
        NativeConfigurationWindow.Ticket valid=new NativeConfigurationWindow.Ticket(request,1,1,3,NativeConfigurationWindow.State.OPEN,
                "",Collections.emptyList(),sides);
        check(SerialNativeSlotPicker.endpoint(read,valid,0,true).side==1,"先尝试玩家点击的访问面");
        sides.put(1,Collections.singletonList(1));
        valid=new NativeConfigurationWindow.Ticket(request,1,1,3,NativeConfigurationWindow.State.OPEN,"",Collections.emptyList(),sides);
        check(SerialNativeSlotPicker.endpoint(read,valid,0,true).side==0,"选择通过两次结构核对的真实访问面");
        sides.remove(1);
        valid=new NativeConfigurationWindow.Ticket(request,1,1,3,NativeConfigurationWindow.State.OPEN,"",Collections.emptyList(),sides);
        check(SerialNativeSlotPicker.endpoint(read,valid,1,false)==null,"预读有但开窗未确认的物理槽不能绑定");
        check(SerialNativeSlotPicker.endpoint(read,null,0,true)==null,"尚未收到服务端开窗确认时不能绑定");
    }
    private static void ticketFreshness(){
        ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","plan",
                0,2,3,4,1,ConfigurationRead.Kind.INVENTORY,1);
        NativeContainerConfigurationClient.Slot slot=new NativeContainerConfigurationClient.Slot(new Object(),new Object(),2,8,8,false);
        java.util.List<NativeContainerConfigurationClient.Slot> slots=Collections.singletonList(slot);
        java.util.List<NativeConfigurationWindow.SlotMapping> mapping=Collections.singletonList(new NativeConfigurationWindow.SlotMapping(0,2,false));
        NativeConfigurationWindow.Ticket ack=new NativeConfigurationWindow.Ticket(request,3,7,1,NativeConfigurationWindow.State.OPEN,"",mapping);
        check(NativeContainerConfigurationClient.ticketReady(ack,request,3,slots,1,ack.validatedNanos+2000000000L),"新鲜同上下文票据允许编辑");
        check(!NativeContainerConfigurationClient.ticketReady(ack,request,3,slots,1,ack.validatedNanos+2000000001L),"服务端观察迟到仅暂停编辑，不关闭同一原生配置");
        check(!NativeContainerConfigurationClient.ticketReady(ack,request,3,slots,1,ack.validatedNanos+60000000000L),"长等待仍不复用过期编辑许可");
        NativeConfigurationWindow.Ticket refreshed=new NativeConfigurationWindow.Ticket(request,3,7,1,NativeConfigurationWindow.State.OPEN,"",mapping);
        check(NativeContainerConfigurationClient.ticketReady(refreshed,request,3,slots,1,refreshed.validatedNanos),"同请求刷新后恢复编辑，不重新开窗");
        rejectTicket(()->NativeContainerConfigurationClient.ticketReady(ack,request,4,slots,1,ack.validatedNanos+60000000000L));
        rejectTicket(()->NativeContainerConfigurationClient.ticketReady(ack,request,3,slots,2,ack.validatedNanos+60000000000L));
        java.util.List<NativeContainerConfigurationClient.Slot> moved=Collections.singletonList(
                new NativeContainerConfigurationClient.Slot(slot.nativeSlot,slot.inventory,3,8,8,false));
        rejectTicket(()->NativeContainerConfigurationClient.ticketReady(ack,request,3,moved,1,ack.validatedNanos+60000000000L));
        NativeConfigurationWindow.Ticket failed=new NativeConfigurationWindow.Ticket(request,3,7,1,NativeConfigurationWindow.State.FAILED,"changed",mapping);
        rejectTicket(()->NativeContainerConfigurationClient.ticketReady(failed,request,3,slots,1,failed.validatedNanos));
        ConfigurationRead.Request other=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","plan",
                0,2,3,4,1,ConfigurationRead.Kind.INVENTORY,1);
        rejectTicket(()->NativeContainerConfigurationClient.ticketReady(ack,other,3,slots,1,ack.validatedNanos));
    }
    private static void rejectTicket(Runnable action){
        checks++;try{action.run();}catch(IllegalStateException expected){return;}throw new AssertionError("上下文或槽映射变化仍须拒绝并退出");
    }
    private static final class Empty { }
    private static final class Other { }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
