package org.betterautosteve.client;

public final class ConfigurationMenuLayoutTest {
    private static int checks;
    public static void main(String[] args){
        check(ConfigurationMenuLayout.create(640,460,1).zoom==2,"Small最小安全尺寸放大两倍");
        check(ConfigurationMenuLayout.create(639,460,1).zoom==1,"宽度不足不放大");
        check(ConfigurationMenuLayout.create(640,459,1).zoom==1,"高度不足不放大");
        check(ConfigurationMenuLayout.create(960,540,2).zoom==1,"Normal不再叠加放大");
        check(ConfigurationMenuLayout.create(960,540,3).zoom==1,"Large不再叠加放大");
        for(int[] size:new int[][]{{640,460},{641,461},{960,540},{1920,1080}}){
            ConfigurationMenuLayout layout=ConfigurationMenuLayout.create(size[0],size[1],1);
            check((layout.textY(8)+9)*layout.zoom<layout.y(0),"九行含保存文件名不与按钮重叠");
            for(int id=0;id<6;id++){
                check(layout.x(id)>=0&&layout.y(id)>=0&&layout.x(id)+layout.buttonWidth*layout.zoom<=size[0]
                        &&layout.y(id)+20*layout.zoom<=size[1],"六个原生按钮都在窗口内");
                int centerX=layout.x(id)+layout.buttonWidth*layout.zoom/2,centerY=layout.y(id)+10*layout.zoom;
                check(layout.contains(id,centerX,centerY),"文字中心处于真实点击范围");
                check(layout.contains(id,layout.x(id),layout.y(id)),"原生点击包含左上边界");
                check(!layout.contains(id,layout.x(id)+layout.buttonWidth*layout.zoom,centerY),"原生点击排除右边界");
                check(!layout.contains(id,centerX,layout.y(id)+20*layout.zoom),"原生点击排除下边界");
                check(layout.label(id).length()>0,"所有动作保留可见中文标签");
                for(int other=0;other<6;other++){if(other!=id){check(!layout.contains(other,centerX,centerY),"按钮中心不串到其它动作");}}
            }
        }
        ConfigurationMenuLayout normal=ConfigurationMenuLayout.create(480,270,2);
        check(normal.zoom==1&&normal.x(0)==88&&normal.buttonWidth==148,"Normal保持双列宽度");
        check(Math.abs(normal.textY(0)-7-(270-normal.virtualY(5)-25))<=1,"正文和按钮作为一个面板居中");
        ConfigurationMenuLayout slots=ConfigurationMenuLayout.page(1280,720,2,new String[31],true);
        check(slots.textY(3)+9<slots.virtualY(0)&&slots.virtualY(26)+18<slots.textY(4)
                &&slots.textY(5)+9<slots.virtualY(27),"槽位、说明及操作区不重叠");
        check(Math.abs(slots.textY(0)-7-(720-slots.virtualY(30)-25))<=1,"槽位页按实际按钮数量居中");
        System.out.println("ConfigurationMenuLayoutTest: "+checks+" checks");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
