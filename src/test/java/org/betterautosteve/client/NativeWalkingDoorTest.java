package org.betterautosteve.client;

import static org.betterautosteve.client.NativeWalkingDoor.State.CLOSED;
import static org.betterautosteve.client.NativeWalkingDoor.State.CLOSING;
import static org.betterautosteve.client.NativeWalkingDoor.State.OPENED;
import static org.betterautosteve.client.NativeWalkingDoor.State.OPENING;

public final class NativeWalkingDoorTest {
    private NativeWalkingDoorTest(){ }

    public static void main(String[] args){
        Object tile=new Object(),descriptor=new Object(),timer=new Object();
        NativeWalkingDoor.Door shut=door(0,true,CLOSED),opening=door(0,true,OPENING);
        NativeWalkingDoor.Snapshot before=new NativeWalkingDoor.Snapshot(shut,tile,descriptor,timer,17);
        check(shut.canOpen()&&!opening.canOpen()&&!door(0,false,CLOSED).canOpen(),"仅允许经过认证的已关闭门");
        check(shut.blocks(1,0)&&!shut.blocks(0,1)&&door(1,true,CLOSED).blocks(0,-1),"门扇法线沿原生朝向确定");
        check(shut.sameLayout(opening)&&!shut.sameLayout(door(1,true,CLOSED)),"门状态变化仍保留布局，转向则改变布局");
        check(before.confirmedTransitionTo(new NativeWalkingDoor.Snapshot(opening,tile,descriptor,timer,18),OPENING,OPENED),
                "同一门关联的新原生开启计时可确认所有权");
        check(!before.confirmedTransitionTo(new NativeWalkingDoor.Snapshot(opening,tile,descriptor,timer,17),OPENING,OPENED),
                "返回值或旧动画不构成新的门操作结果");
        check(!before.confirmedTransitionTo(new NativeWalkingDoor.Snapshot(opening,new Object(),descriptor,timer,18),OPENING,OPENED),
                "同坐标、同素材、同朝向的新门不可冒充原门");
        check(!before.confirmedTransitionTo(new NativeWalkingDoor.Snapshot(opening,tile,descriptor,new Object(),18),OPENING,OPENED),
                "替换动画计时器不可冒充原连续状态");
        check(!before.confirmedTransitionTo(new NativeWalkingDoor.Snapshot(opening,tile,descriptor,timer,18),CLOSING,CLOSED),
                "开门中的状态不能误报为关门确认");
        WalkingDoorRequests requests=new WalkingDoorRequests();
        check(!requests.open("old-world",shut)&&requests.pending("old-world"),"客户端仅提交门请求，不产生原生动作");
        requests.reset();
        check(!requests.pending("old-world")&&!requests.open("new-world",shut)&&requests.pending("new-world"),
                "换世界清除旧门状态，新请求可以正常提交");
        requests.cancel("old-world");
        check(requests.pending("new-world"),"迟到的旧取消不能清除新门请求");
        System.out.println("NativeWalkingDoorTest: 11 checks passed");
    }

    private static NativeWalkingDoor.Door door(int heading,boolean automatic,NativeWalkingDoor.State state){
        return new NativeWalkingDoor.Door(-1,64,18,heading,"minecraft:wooden_door",false,false,automatic,state);
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}}
}
