package org.betterautosteve.client;

import java.util.List;

/** 由原生碰撞盒验证相邻站位之间的脚底支撑和实体净空。 */
final class WalkingCollision {
    // 实际站立按原版玩家宽度检查，预测行走仍保留安全余量。
    static final double HALF_WIDTH=0.6f/2.0;
    static final double FOOTPRINT=0.305;
    private static final double BODY_HEIGHT=1.8;

    private WalkingCollision() { }

    static final class Box {
        final double minX,minY,minZ,maxX,maxY,maxZ;
        final boolean support;

        Box(double minX,double minY,double minZ,double maxX,double maxY,double maxZ,boolean support) {
            this.minX=minX;this.minY=minY;this.minZ=minZ;this.maxX=maxX;this.maxY=maxY;this.maxZ=maxZ;
            this.support=support;
        }

        boolean overlapsFootprint(double x,double z,double radius) {
            return minX<x+radius&&maxX>x-radius&&minZ<z+radius&&maxZ>z-radius;
        }

        boolean insideColumn(int x,int y,int z) {
            return minX>=x&&minY>=y&&minZ>=z&&maxX<=x+1.0&&maxY<=y+2.0&&maxZ<=z+1.0
                    &&minX<maxX&&minY<maxY&&minZ<maxZ;
        }
    }

    static double feet(List<Box> boxes,double x,double z,double low,double high) {
        return feet(boxes,x,z,low,high,FOOTPRINT);
    }
    static double feet(List<Box> boxes,double x,double z,double low,double high,double radius) {
        double best=Double.NEGATIVE_INFINITY;
        for(Box candidate:boxes){
            double feet=candidate.maxY;
            if(!candidate.support||feet<low||feet>high||feet<=best||!candidate.overlapsFootprint(x,z,radius)){continue;}
            if(clearBody(boxes,x,feet,z,radius)){best=feet;}
        }
        return Double.isFinite(best)?best:Double.NaN;
    }

    private static boolean clearBody(List<Box> boxes,double x,double feet,double z,double radius) {
        for(Box box:boxes){
            if(box.maxY>feet&&box.minY<feet+BODY_HEIGHT&&box.overlapsFootprint(x,z,radius)){return false;}
        }
        return true;
    }

}
