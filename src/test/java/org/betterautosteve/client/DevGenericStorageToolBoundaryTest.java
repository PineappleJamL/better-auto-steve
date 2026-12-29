package org.betterautosteve.client;

import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Map;

public final class DevGenericStorageToolBoundaryTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        for(boolean machine:new boolean[]{false,true}){
            Fake fake=new Fake(machine);Map<String,Object> result=DevFurnaceChainConfigurationUiAction.runGeneric(fake.target,fake);
            check(Boolean.TRUE.equals(result.get("marked"))&&fake.rotates==1&&fake.picks==1&&fake.marks==1,"仅镜头单次旋转/真实射线/产品标记");
            check(fake.yaw==12&&fake.pitch==4,"玩家视角不改变");
            for(int phase=1;phase<=4;phase++){
                fake=new Fake(machine);fake.changeAt=phase;try{DevFurnaceChainConfigurationUiAction.runGeneric(fake.target,fake);throw new AssertionError("回调晚变必须拒绝");}catch(IllegalStateException expected){checks++;}
                check(fake.marks<=(phase==4?1:0),"失效不继续mark");
            }
            fake=new Fake(machine);fake.wrongHit=true;try{DevFurnaceChainConfigurationUiAction.runGeneric(fake.target,fake);throw new AssertionError("错真实射线必须拒绝");}catch(IllegalStateException expected){checks++;}
            check(fake.marks==0,"错射线零标记");
            fake=new Fake(machine);fake.worldName="WalkingFurnace";try{DevFurnaceChainConfigurationUiAction.runGeneric(fake.target,fake);throw new AssertionError("旧世界必须拒绝");}catch(IllegalStateException expected){checks++;}
        }
        Object server=new Object();DevActions.requireGenericAimFixture(server,1,server,1,"test-instance-1234abcd","WalkingGenericStorage");checks++;
        for(int failure=0;failure<4;failure++){
            try{DevActions.requireGenericAimFixture(failure==0?null:server,1,failure==1?new Object():server,failure==2?2:1,
                    "test-instance-1234abcd",failure==3?"WalkingGtSteam":"WalkingGenericStorage");throw new AssertionError("缓存身份应拒绝");}catch(IllegalStateException expected){checks++;}
        }
        DevActions.requireNoUnknownFixtureTransfer("prepare_generic_storage_fixture",false,null);checks++;
        for(boolean held:new boolean[]{false,true}){
            try{DevActions.requireNoUnknownFixtureTransfer("prepare_generic_storage_fixture",!held,held?new Object():null);throw new AssertionError("未知搬运必须拒绝");}catch(IllegalStateException expected){checks++;}
        }
        System.out.println("DevGenericStorageToolBoundaryTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements DevFurnaceConfigurationUiAction.Ports {
        final Object world=new Object(),player=new Object(),server=new Object(),camera=new Object(),lease=new Object();
        final boolean machine;final Endpoint target;
        int calls,changeAt,rotates,picks,marks;float yaw=12,pitch=4;boolean wrongHit;String worldName="WalkingGenericStorage";
        Fake(boolean machine){this.machine=machine;target=machine?Endpoint.block("world",0,245,4,211,FurnaceReader.ADAPTER,1,0,-1):Endpoint.inventory("world",0,245,4,211,54,0,-1);}
        public DevFurnaceConfigurationUiAction.Context context(){return new DevFurnaceConfigurationUiAction.Context(world,player,server,camera,lease,"test-instance-1234abcd",worldName,
                "world",calls>=changeAt&&changeAt>0?"changed":"episode","token","snapshot",0,1,machine?DevFurnaceConfigurationUiAction.Target.FURNACE:DevFurnaceConfigurationUiAction.Target.CHEST,true,yaw,pitch);}
        public double[] cameraEye(Object expected){check(expected==camera,"仅独占镜头");calls++;return new double[]{247.5,5,211.5};}
        public void rotateCamera(Object expected,float y,float p){check(expected==camera,"仅旋转镜头");rotates++;calls++;}
        public int[] pick(){picks++;calls++;return new int[]{0,wrongHit?246:245,4,211,5};}
        public void mark(int[] hit){marks++;calls++;}
    }
}
