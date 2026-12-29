package org.betterautosteve.client;

import java.lang.reflect.Method;

/** 助手面板共用浅灰底、凹槽与选中色，坐标均为当前界面的逻辑像素。 */
final class MonitorStyle {
    static final int PANEL=0xFFC6C6C6, BUTTON=0xFFD8D8D8, HOVER=0xFFC4E3FF, DISABLED=0xFFB6B6B6,
            SLOT=0xFF8B8B8B, LIST=0xFFE2E2E2, SELECTED=0xFFA8CFF3, DARK=0xFF35383E, EDGE=0xFF161616,
            LIGHT=0xFFFFFFFF, SHADE=0xFF555555, INK=0xFF282D34, MUTED=0xFF454952,
            BLUE=0xFF124E88, GREEN=0xFF10572F, RED=0xFF8E1E23, GOLD=0xFF75420C,
            WHITE=0xFFFFFFFF, SCRIM=0x780B1019;
    private MonitorStyle(){ }
    interface Rect {
        void rectangle(int x,int y,int right,int bottom,int color)throws ReflectiveOperationException;
    }
    static int buttonColor(boolean enabled,boolean hover){return enabled?(hover?HOVER:BUTTON):DISABLED;}
    static void bevel(Method rect,int x,int y,int w,int h,int face,boolean inset)throws ReflectiveOperationException{
        bevel((l,t,r,b,color)->rect.invoke(null,l,t,r,b,color),x,y,w,h,face,inset);
    }
    static void bevel(Rect rect,int x,int y,int w,int h,int face,boolean inset)throws ReflectiveOperationException{
        if(w<=0||h<=0){return;}
        if(face==PANEL&&!inset&&w>=5&&h>=5){
            rect.rectangle(x,y,x+w,y+h,EDGE);
            x++;y++;w-=2;h-=2;
        }
        rect.rectangle(x,y,x+w,y+h,inset?0xFF373737:LIGHT);
        if(w<2||h<2){return;}
        rect.rectangle(x+1,y+1,x+w,y+h,inset?LIGHT:SHADE);
        if(w>2&&h>2){rect.rectangle(x+1,y+1,x+w-1,y+h-1,face);}
    }
}
