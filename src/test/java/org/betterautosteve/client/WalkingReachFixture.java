package org.betterautosteve.client;

/** 到站测试的单方块世界。只模拟射线命中与玩家实际范围，不提供库存接口。 */
public final class WalkingReachFixture {
    public boolean isRemote;
    double range=5,visibleFrom=Double.NEGATIVE_INFINITY;
    boolean blocked;
    final int x,y,z;
    WalkingReachFixture(int x,int y,int z){this.x=x;this.y=y;this.z=z;}
    public boolean isCreative(){return false;}
    public double getBlockReachDistance(){return range;}
    public boolean blockExists(int bx,int by,int bz){return true;}
    public enum Type { BLOCK }
    public static final class Vec {
        public final double xCoord,yCoord,zCoord;
        Vec(double x,double y,double z){xCoord=x;yCoord=y;zCoord=z;}
        public static Vec createVectorHelper(double x,double y,double z){return new Vec(x,y,z);}
    }
    public static final class Hit {
        public final int blockX,blockY,blockZ;
        public final Vec hitVec;
        public final Type typeOfHit=Type.BLOCK;
        Hit(int x,int y,int z,Vec vector){blockX=x;blockY=y;blockZ=z;hitVec=vector;}
    }
    public Hit rayTraceBlocks(Vec eye,Vec end){
        return new Hit(blocked||eye.xCoord<visibleFrom?x-1:x,y,z,end);
    }
}
