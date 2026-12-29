package org.betterautosteve.client;

/** 世界叠加层必须和原生render-view使用同一帧插值原点。 */
public final class ConfigurationCameraRenderTest {
    public static void main(String[] args)throws Exception {
        Entity entity=new Entity();double[] halfway=ConfigurationCamera.renderPosition(entity,0.5f);
        if(halfway[0]!=12||halfway[1]!=5||halfway[2]!=-8){throw new AssertionError("移动中必须按partialTicks插值，不能用当前tick位置");}
        if(ConfigurationCamera.renderPosition(entity,0)[0]!=10||ConfigurationCamera.renderPosition(entity,1)[0]!=14){throw new AssertionError("帧端点必须精确");}
        boolean rejected=false;try{ConfigurationCamera.renderPosition(entity,Float.NaN);}catch(IllegalArgumentException expected){rejected=true;}
        if(!rejected){throw new AssertionError("非有限帧位置不能发布");}
        if(entity.posX!=14||entity.lastTickPosX!=10){throw new AssertionError("绘制不得修改相机或玩家");}
        System.out.println("ConfigurationCameraRenderTest: 5 checks");
    }
    static final class Entity {
        double lastTickPosX=10,lastTickPosY=4,lastTickPosZ=-10;
        double posX=14,posY=6,posZ=-6;
    }
}
