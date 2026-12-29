package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.List;

/** 直接使用虚拟坐标画按钮，原生控件只持有物理点击区域。 */
public final class ConfigurationMenuButtonTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        for(int width:new int[]{320,854}){
            ConfigurationMenuLayout layout=ConfigurationMenuLayout.create(width,482,1);
            for(int id=0;id<layout.count();id++){
                int x=layout.x(id),y=layout.y(id),right=x+layout.width(id)*layout.zoom,bottom=y+layout.height(id)*layout.zoom;
                List<Integer> colors=new ArrayList<>();
                MonitorStyle.Rect rect=(l,t,r,b,color)->{
                    check(l*layout.zoom>=x&&t*layout.zoom>=y&&r*layout.zoom<=right&&b*layout.zoom<=bottom&&r>l&&b>t,"每层均在物理命中区内");
                    colors.add(color);
                };
                layout.paintButton(rect,id,true,right-1,bottom-1);
                check(colors.size()==3&&colors.get(2)==MonitorStyle.HOVER,"右下内边界悬停");
                layout.paintButton(rect,id,true,right,bottom);
                check(colors.get(5)==MonitorStyle.BUTTON,"外边界不悬停");
                layout.paintButton(rect,id,false,x,y);
                check(colors.get(8)==MonitorStyle.DISABLED,"禁用时不显示悬停高亮");
                check(layout.x(id)==x&&layout.y(id)==y,"绘制不改写原生几何");
            }
        }
        for(int size=0;size<=3;size++){
            final int n=size;
            MonitorStyle.bevel((l,t,r,b,color)->check(l>=0&&t>=0&&r<=n&&b<=n&&l<r&&t<b,"微小边框不越界"),0,0,n,n,MonitorStyle.DARK,true);
        }
        System.out.println("ConfigurationMenuButtonTest: "+checks+" checks");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
