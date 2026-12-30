package org.betterautosteve.client;

import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class NativeCatalystSlotTest {
    private NativeCatalystSlotTest() { }

    public static void main(String[] args) throws Exception {
        // 反射调用不会留下 Java 方法引用，核对编译类实际携带的字段和方法名。
        try(java.io.InputStream in=NativeCatalystSlot.class.getResourceAsStream("NativeCatalystSlot.class");
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];
            for(int n;(n=in.read(buffer))!=-1;){bytes.write(buffer,0,n);}
            String constants=bytes.toString("ISO-8859-1");
            check(!constants.contains("mMaxProgresstime")&&!constants.contains("isActive"),"原生槽搬运不读取机器进度或活动状态");
            check(constants.contains("canTakeStack")&&constants.contains("isItemValid"),"保留原生窗口的取出和放入许可");
        }
        Stack mold=new Stack("mold",1,1,64);
        Stack otherMold=new Stack("other-mold",1,1,64);
        Stack empty=new Stack(null,0,64,64);
        check(NativeCatalystSlot.canMove(mold,empty,"mold",1),"一件模具移入明确空槽");
        check(!NativeCatalystSlot.canMove(mold,otherMold,"mold",1),"拒绝把异身份模具当作合并");
        check(!NativeCatalystSlot.canMove(mold,mold,"mold",1),"拒绝向已满的不可堆叠槽放置");
        check(!NativeCatalystSlot.canMove(mold,empty,"other-mold",1),"核对实际物品身份");
        check(!NativeCatalystSlot.canMove(mold,empty,"mold",2),"不得多取原生实物");
        Stack lens=new Stack("lens",4,16,64);
        Stack heldLens=new Stack("lens",2,16,3);
        check(NativeCatalystSlot.canMove(lens,heldLens,"lens",1),"可补入一件可堆叠催化剂");
        check(!NativeCatalystSlot.canMove(lens,heldLens,"lens",2),"保留真实原生槽容量");
        check(!NativeCatalystSlot.canMove(lens,heldLens,"lens",0),"零件不形成实物动作");
        check(NativeCatalystSlot.matchesBoundInput(6,6,5,7),"只使用已绑定的真实输入槽");
        check(!NativeCatalystSlot.matchesBoundInput(6,5,5,7),"不能借窗口权限改相邻槽");
        check(!NativeCatalystSlot.matchesBoundInput(7,7,5,7),"只绑定位置仍不能操作到产品槽");
        for(boolean install:new boolean[]{true,false}){
            List<Stack> before=new ArrayList<>(Collections.nCopies(39,empty));
            before.set(install?2:37,mold);
            NativeCatalystSlot.Move original=move(install,1,before);
            List<Stack> current=new ArrayList<>(before);
            current.set(35,new Stack("private#tick1",1,1,64));
            move(install,2,current).requireSameUnsentMove(original);
            current.set(35,new Stack("private#tick2",1,1,64));
            move(install,3,current).requireSameUnsentMove(original);
            for(int slot:new int[]{2,36,37,38}){
                List<Stack> changed=new ArrayList<>(current);
                changed.set(slot,otherMold);
                try{
                    move(install,4,changed).requireSameUnsentMove(original);
                    throw new AssertionError("指定背包槽或机器实物改变必须拒绝 "+slot);
                }catch(ReflectiveOperationException expected){
                    check(expected.getMessage().contains("实物已改变"),"须有明确的原生槽拒绝原因");
                    check((slot==2)==(expected instanceof NativeCatalystSlot.BackpackChanged),
                            "只有确定未点击且指定背包槽变化可重选，不得忽略机器变化");
                }
            }
        }
        System.out.println("NativeCatalystSlotTest: 33 checks passed");
    }

    private static NativeCatalystSlot.Move move(boolean install,int window,List<Stack> before)throws Exception{
        java.lang.reflect.Constructor<NativeCatalystSlot.Move> constructor=NativeCatalystSlot.Move.class.getDeclaredConstructor(
                Map.class,List.class,GenericNativeConfigurationSlots.Entry.class,GenericNativeConfigurationSlots.Entry.class,
                Stack.class,Stack.class,int.class);
        constructor.setAccessible(true);
        Map<String,Object> action=new LinkedHashMap<>();
        action.put("windowId",window);action.put("backpackSlot",2);action.put("machineSlot",1);action.put("install",install);
        GenericNativeConfigurationSlots.Entry bag=entry(2,true),machine=entry(1,false);
        return constructor.newInstance(action,new ArrayList<>(before),install?bag:machine,install?machine:bag,
                before.get(install?2:37),before.get(install?37:2),1);
    }
    private static GenericNativeConfigurationSlots.Entry entry(int index,boolean player){
        Object inventory=new Object();
        GenericNativeConfigurationSlots.Raw raw=new GenericNativeConfigurationSlots.Raw(inventory,null,index,index,0,0,true,false,true);
        return new GenericNativeConfigurationSlots.Entry(new Object(),inventory,raw,player,null);
    }

    private static void check(boolean value,String message) {
        if(!value){throw new AssertionError(message);}
    }
}
