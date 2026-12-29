package org.betterautosteve.client;

import org.betterautosteve.task.WorkbenchTransaction.Stack;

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
        System.out.println("NativeCatalystSlotTest: 13 checks passed");
    }

    private static void check(boolean value,String message) {
        if(!value){throw new AssertionError(message);}
    }
}
