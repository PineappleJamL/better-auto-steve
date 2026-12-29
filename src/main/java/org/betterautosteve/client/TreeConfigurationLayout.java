package org.betterautosteve.client;

/** 树侧栏独占的绘制与点击几何；不读取世界，也不改变NEI原生缩放。 */
final class TreeConfigurationLayout {
    final boolean available;
    final String reason;
    final int left,top,width,height,zoom,treeRight;
    private final Rect[] actions=new Rect[14];

    private TreeConfigurationLayout(int screenWidth,int screenHeight,int scaleFactor){
        zoom=scaleFactor==1?2:1;width=192*zoom;top=28*zoom;
        left=(int)Math.max(0L,(long)screenWidth-8-width);
        height=(int)Math.max(0L,(long)screenHeight-top-8);
        treeRight=Math.max(0,left-8);
        if(screenWidth<=0||screenHeight<=0){reason="窗口尺寸无效，无法显示树配置";}
        else if(treeRight<160){reason="窗口过窄，请放大窗口后配置";}
        else if(height<284*zoom){reason="窗口过矮，请放大窗口后配置";}
        else{reason="";}
        available=reason.isEmpty();
        for(int id=0;id<actions.length;id++){
            actions[id]=new Rect(left+(8+(id%2)*92)*zoom,top+(138+(id/2)*20)*zoom,84*zoom,18*zoom);
        }
    }

    static TreeConfigurationLayout create(int width,int height,int scaleFactor){
        return new TreeConfigurationLayout(width,height,scaleFactor);
    }
    int textY(int row){checkIndex(row,6);return 8+row*10;}
    int slotX(int index){checkIndex(index,27);return 8+(index%9)*18;}
    int slotY(int index){checkIndex(index,27);return 76+(index/9)*18;}

    int furnaceSlotX(int index){checkIndex(index,3);return 26+index*54;}
    int furnaceSlotY(int index){checkIndex(index,3);return 100;}
    /** 三个原生槽各有独立18像素点击格；列标题、间隙和余下区域不授选槽。 */
    int furnaceSlotAt(int physicalX,int physicalY){
        if(!available){return -1;}
        long x=(long)physicalX-left,y=(long)physicalY-top;
        for(int slot=0;slot<3;slot++){
            long sx=(long)furnaceSlotX(slot)*zoom,sy=(long)furnaceSlotY(slot)*zoom;
            if(x>=sx&&x<sx+18*zoom&&y>=sy&&y<sy+18*zoom){return slot;}
        }
        return -1;
    }

    /** 输入使用实际GUI坐标，输出严格对应服务端原始0至26槽号。 */
    int slotAt(int physicalX,int physicalY){
        if(!available){return -1;}
        long x=(long)physicalX-left-8*zoom,y=(long)physicalY-top-76*zoom;
        if(x<0||x>=162*zoom||y<0||y>=54*zoom){return -1;}
        return (int)(y/(18*zoom))*9+(int)(x/(18*zoom));
    }
    Rect actionRect(int id){checkIndex(id,actions.length);return actions[id];}
    int actionAt(int physicalX,int physicalY){
        if(!available){return -1;}
        for(int id=0;id<actions.length;id++){if(actions[id].contains(physicalX,physicalY)){return id;}}
        return -1;
    }
    private static void checkIndex(int index,int count){
        if(index<0||index>=count){throw new IllegalArgumentException("树配置布局索引越界");}
    }

    /** 矩形全部使用实际GUI坐标，右边和下边不包含在点击范围内。 */
    static final class Rect {
        final int x,y,width,height;
        private Rect(int x,int y,int width,int height){this.x=x;this.y=y;this.width=width;this.height=height;}
        boolean contains(int physicalX,int physicalY){
            return physicalX>=x&&physicalY>=y&&(long)physicalX<(long)x+width&&(long)physicalY<(long)y+height;
        }
    }
}
