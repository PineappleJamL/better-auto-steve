package org.betterautosteve.client;

import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Map;

/** 纯镜头端口测试，不运行客户端、改绑定、移动玩家或写库存。 */
public final class DevFurnaceChainConfigurationUiActionTest {
    private static int checks;
    private DevFurnaceChainConfigurationUiActionTest(){}
    public static void main(String[] args)throws Exception {
        Fake fake=new Fake();Map<String,Object> result=DevFurnaceChainConfigurationUiAction.run(fake.target,fake);
        check(fake.rotations==1&&fake.picks==1&&fake.marks==1,"只一次镜头旋转、真实pick和产品mark");
        check(result.get("hit").equals(Arrays.asList(0,245,4,211,5)),"保留真实命中面");
        check(Boolean.TRUE.equals(result.get("marked"))&&"FURNACE".equals(result.get("target")),"仅发布已走产品mark的纯结果");
        check(fake.playerYaw==12&&fake.playerPitch==4,"玩家视角不改");
        immutable(result);
        try{DevFurnaceChainConfigurationUiAction.run(null,fake);throw new AssertionError("空端点必须拒");}catch(IllegalStateException expected){checks++;}
        try{DevFurnaceChainConfigurationUiAction.run(fake.target,null);throw new AssertionError("空端口必须拒");}catch(IllegalStateException expected){checks++;}
        fake=new Fake();fake.nullContext=true;reject(fake);check(fake.rotations==0,"上下文未知零旋转");
        Fake chest=new Fake();chest.role=DevFurnaceConfigurationUiAction.Target.CHEST;
        chest.target=Endpoint.block("world",0,245,4,211,NearbyInventoryAdapter.CHEST,1,0,-1);
        DevFurnaceChainConfigurationUiAction.run(chest.target,chest);check(chest.marks==1,"同一有界流程接受内部真实箱端点");
        for(String invalid:new String[]{"old-instance","old-world","role","world-key","target-world","target-dim","target-slot","target-side","target-version","target-player","target-adapter","target-y","ready","same-camera","null-lease","null-server","null-player","null-world","yaw","pitch"}){
            fake=new Fake();fake.invalid=invalid;reject(fake);
            check(fake.rotations==0&&fake.marks==0,"目标或身份错误零动作："+invalid);
        }
        for(int stage=1;stage<=4;stage++){
            for(String change:new String[]{"world","player","server","camera","lease","token","episode","snapshot","revision","role","yaw","pitch","ready"}){
                fake=new Fake();fake.change=change;fake.changeAt=stage;
                if(stage==4&&"ready".equals(change)){
                    DevFurnaceChainConfigurationUiAction.run(fake.target,fake);check(fake.marks==1,"mark后正常离开WORLD不误拒");
                }else{
                    reject(fake);check(fake.marks==(stage==4?1:0)&&fake.rotations<=1&&fake.picks<=1,"晚回调变化不重发/谎报："+stage+change);
                }
            }
        }
        for(int[] hit:new int[][]{null,{}, {0,245,4,211},{1,245,4,211,5},{0,246,4,211,5},{0,245,5,211,5},{0,245,4,212,5},{0,245,4,211,-1},{0,245,4,211,6}}){
            fake=new Fake();fake.hit=hit;reject(fake);check(fake.marks==0&&fake.picks==1,"真实pick不符不mark");
        }
        for(double[] eye:new double[][]{null,{}, {0,0}, {Double.NaN,5,211}, {247,Double.POSITIVE_INFINITY,211}, {245.5,4.5,211.5}, {280,5,211}}){
            fake=new Fake();fake.eye=eye;reject(fake);check(fake.rotations==0,"镜头位置未知或超距零旋转");
        }
        for(String fail:new String[]{"eye","rotate","pick","mark"}){
            fake=new Fake();fake.fail=fail;reject(fake);check(fake.rotations<=1&&fake.picks<=1&&fake.marks<=1,"异常单次结束："+fail);
        }
        fake=new Fake();fake.mutateHit=true;result=DevFurnaceChainConfigurationUiAction.run(fake.target,fake);
        check(result.get("hit").equals(Arrays.asList(0,245,4,211,5)),"mark拿命中副本，结果不受回调数组改写");
        for(DevFurnaceConfigurationUiAction.Target role:DevFurnaceConfigurationUiAction.Target.values()){
            fake=new Fake();fake.fluid=true;fake.role=role;fake.target=Endpoint.inventory("world",0,245,4,211,13,0,-1);
            DevFurnaceChainConfigurationUiAction.runFluid(fake.target,fake);
            check(fake.marks==1&&fake.playerYaw==12&&fake.playerPitch==4,"新流体对象点选不取决于旧用途索引，仍只转独占镜头");
        }
        fake=new Fake();fake.fluid=true;fake.invalid="old-instance";fake.target=Endpoint.inventory("world",0,245,4,211,13,0,-1);
        try{DevFurnaceChainConfigurationUiAction.runFluid(fake.target,fake);throw new AssertionError("流体点选拒绝其它实例");}
        catch(IllegalStateException expected){check(fake.rotations==0,"旧实例零旋转");}
        System.out.println("DevFurnaceChainConfigurationUiActionTest: "+checks+" checks passed");
    }
    private static void reject(Fake fake)throws Exception {
        Endpoint target=fake.target;
        if("target-world".equals(fake.invalid)){target=Endpoint.block("other",0,245,4,211,FurnaceReader.ADAPTER,1,0,-1);}
        if("target-dim".equals(fake.invalid)){target=Endpoint.block("world",1,245,4,211,FurnaceReader.ADAPTER,1,0,-1);}
        if("target-slot".equals(fake.invalid)){target=Endpoint.block("world",0,245,4,211,FurnaceReader.ADAPTER,1,2,-1);}
        if("target-side".equals(fake.invalid)){target=Endpoint.block("world",0,245,4,211,FurnaceReader.ADAPTER,1,0,1);}
        if("target-version".equals(fake.invalid)){target=Endpoint.block("world",0,245,4,211,FurnaceReader.ADAPTER,2,0,-1);}
        if("target-player".equals(fake.invalid)){target=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001",FurnaceReader.ADAPTER,1,0);}
        if("target-adapter".equals(fake.invalid)){target=Endpoint.block("world",0,245,4,211,NearbyInventoryAdapter.CHEST,1,0,-1);}
        if("target-y".equals(fake.invalid)){target=Endpoint.block("world",0,245,256,211,FurnaceReader.ADAPTER,1,0,-1);}
        try{DevFurnaceChainConfigurationUiAction.run(target,fake);throw new AssertionError("链镜头辅助必须拒绝");}
        catch(IllegalStateException expected){checks++;}
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    @SuppressWarnings("unchecked")
    private static void immutable(Map<String,Object> result){
        try{result.put("marked",false);throw new AssertionError("结果不应可变");}catch(UnsupportedOperationException expected){checks++;}
        try{((java.util.List<Integer>)result.get("hit")).clear();throw new AssertionError("命中不应可变");}catch(UnsupportedOperationException expected){checks++;}
    }
    private static final class Fake implements DevFurnaceConfigurationUiAction.Ports {
        final Object world=new Object(),player=new Object(),server=new Object(),camera=new Object(),lease=new Object(),replacement=new Object();
        Endpoint target=Endpoint.block("world",0,245,4,211,FurnaceReader.ADAPTER,1,0,-1);
        DevFurnaceConfigurationUiAction.Target role=DevFurnaceConfigurationUiAction.Target.FURNACE;
        int completed,changeAt,rotations,picks,marks;String invalid="",change="",fail="";
        float playerYaw=12,playerPitch=4;double[] eye={247.5,5,211.5};int[] hit={0,245,4,211,5};boolean mutateHit,nullContext,fluid;
        @Override public DevFurnaceConfigurationUiAction.Context context(){
            if(nullContext){return null;}
            boolean late=changeAt>0&&completed>=changeAt;
            return new DevFurnaceConfigurationUiAction.Context(
                    "null-world".equals(invalid)?null:late&&"world".equals(change)?replacement:world,
                    "null-player".equals(invalid)?null:late&&"player".equals(change)?replacement:player,
                    "null-server".equals(invalid)?null:late&&"server".equals(change)?replacement:server,
                    "same-camera".equals(invalid)?player:late&&"camera".equals(change)?replacement:camera,
                    "null-lease".equals(invalid)?null:late&&"lease".equals(change)?replacement:lease,
                    "old-instance".equals(invalid)?"test-instance-4580fd3b":fluid?"test-instance-d3fefdfa":"test-instance-e9384149",
                    "old-world".equals(invalid)?"WalkingFurnace":fluid?"WalkingGenericStorage":"WalkingFurnaceChain",
                    "world-key".equals(invalid)?"other":"world",late&&"episode".equals(change)?"new":"episode",
                    late&&"token".equals(change)?"new":"token",late&&"snapshot".equals(change)?"new":"snapshot",0,
                    late&&"revision".equals(change)?2:1,
                    "role".equals(invalid)||late&&"role".equals(change)?DevFurnaceConfigurationUiAction.Target.CHEST:role,
                    !"ready".equals(invalid)&&!(late&&"ready".equals(change)),
                    "yaw".equals(invalid)?Float.NaN:late&&"yaw".equals(change)?13:playerYaw,
                    "pitch".equals(invalid)?Float.NaN:late&&"pitch".equals(change)?5:playerPitch);
        }
        @Override public double[] cameraEye(Object expected){check(expected==camera,"只读独占镜头眼位");after("eye");return eye;}
        @Override public void rotateCamera(Object expected,float yaw,float pitch){check(expected==camera,"只转独占镜头");rotations++;after("rotate");}
        @Override public int[] pick(){picks++;after("pick");return hit;}
        @Override public void mark(int[] expected){marks++;check(Arrays.equals(hit,expected),"产品收到实际命中供二次pick");if(mutateHit){hit[1]=-1;expected[1]=-2;}after("mark");}
        private void after(String phase){completed++;if(phase.equals(fail)){throw new IllegalStateException("未知原生结果");}}
    }
}
