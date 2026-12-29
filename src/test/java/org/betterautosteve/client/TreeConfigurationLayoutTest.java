package org.betterautosteve.client;

public final class TreeConfigurationLayoutTest {
    private static int checks;
    public static void main(String[] args){
        minimumSizes();
        for(int[] size:new int[][]{{1280,720,1},{1920,1080,1},{640,360,2},{960,540,2},{640,360,3},{561,633,1},{369,321,2}}){
            TreeConfigurationLayout layout=TreeConfigurationLayout.create(size[0],size[1],size[2]);
            check(layout.available&&layout.reason.isEmpty(),"足够空间启用侧栏");
            check(layout.zoom==(size[2]==1?2:1),"只对Small面板局部两倍绘制");
            check(layout.left+layout.width==size[0]-8&&layout.top+layout.height==size[1]-8,"面板保留右底边距");
            check(layout.top>=26&&layout.treeRight==layout.left-8&&layout.treeRight>=160,"顶栏和可浏览树有独立空间");
            check(layout.width==192*layout.zoom&&layout.height>=284*layout.zoom,"固定宽度和全部内容高度预算");
            check(layout.textY(5)+10<=layout.slotY(0),"六行状态文字不覆盖实际槽位图");
            for(int slot=0;slot<27;slot++){
                int x=layout.left+layout.slotX(slot)*layout.zoom,y=layout.top+layout.slotY(slot)*layout.zoom;
                check(layout.slotAt(x,y)==slot,"槽左上边界映射到同一物理槽");
                check(layout.slotAt(x+18*layout.zoom-1,y+18*layout.zoom-1)==slot,"槽内右下边界映射正确");
                check(layout.slotAt(x+9*layout.zoom,y+9*layout.zoom)==slot,"图标中心点击映射正确");
                check(layout.actionAt(x+9*layout.zoom,y+9*layout.zoom)==-1,"点击槽不会触发动作按钮");
            }
            int gridX=layout.left+layout.slotX(0)*layout.zoom,gridY=layout.top+layout.slotY(0)*layout.zoom;
            check(layout.slotAt(gridX-1,gridY)==-1&&layout.slotAt(gridX,gridY-1)==-1,"网格左上外侧不误选");
            check(layout.slotAt(gridX+162*layout.zoom,gridY)==-1&&layout.slotAt(gridX,gridY+54*layout.zoom)==-1,"网格右下半开边界排除");
            for(int id=0;id<14;id++){
                TreeConfigurationLayout.Rect rect=layout.actionRect(id);
                check(rect.x>=layout.left&&rect.y>=gridY+54*layout.zoom&&rect.x+rect.width<=layout.left+layout.width
                        &&rect.y+rect.height<=layout.top+layout.height-8*layout.zoom,"14个动作都在网格下面的可见面板内");
                check(rect.contains(rect.x,rect.y)&&rect.contains(rect.x+rect.width-1,rect.y+rect.height-1),"动作包含左上及内部末像素");
                check(!rect.contains(rect.x+rect.width,rect.y)&&!rect.contains(rect.x,rect.y+rect.height),"动作右下边界为半开");
                check(layout.actionAt(rect.x,rect.y)==id&&layout.actionAt(rect.x+rect.width/2,rect.y+rect.height/2)==id,"动作物理点击与显示同源");
                check(layout.slotAt(rect.x+rect.width/2,rect.y+rect.height/2)==-1,"点击动作不会修改槽选择");
                for(int other=0;other<id;other++){
                    TreeConfigurationLayout.Rect before=layout.actionRect(other);
                    check(rect.x>=before.x+before.width||before.x>=rect.x+rect.width||rect.y>=before.y+before.height||before.y>=rect.y+rect.height,"动作按钮互不重叠");
                }
            }
            TreeConfigurationLayout.Rect first=layout.actionRect(0);
            check(layout.actionAt(first.x+first.width,first.y)==-1,"左右按钮之间保留无动作间距");
            check(layout.actionAt(first.x,first.y+first.height)==-1,"上下按钮之间保留无动作间距");
            check(layout.actionAt(layout.left,layout.top)==-1&&layout.slotAt(layout.left,layout.top)==-1,"标题不触发槽位或动作");
        }
        invalidIndices();
        System.out.println("TreeConfigurationLayoutTest: "+checks+" checks");
    }
    private static void minimumSizes(){
        check(TreeConfigurationLayout.create(560,632,1).available,"Small恰好容纳树与全部14按钮");
        check(TreeConfigurationLayout.create(368,320,2).available,"Normal恰好容纳全部内容");
        for(int[] size:new int[][]{{559,632,1},{560,631,1},{367,320,2},{368,319,2},{0,0,1},{-1,360,2},{640,Integer.MIN_VALUE,1}}){
            TreeConfigurationLayout layout=TreeConfigurationLayout.create(size[0],size[1],size[2]);
            check(!layout.available&&!layout.reason.isEmpty(),"空间不足必须有明确原因");
            check(layout.slotAt(Integer.MAX_VALUE,Integer.MAX_VALUE)==-1&&layout.actionAt(0,0)==-1,"不可用布局不能消费任何点击");
        }
        TreeConfigurationLayout huge=TreeConfigurationLayout.create(Integer.MAX_VALUE,Integer.MAX_VALUE,2);
        check(huge.available&&huge.left>0&&huge.treeRight>0,"大尺寸几何不整数溢出");
        check(huge.slotAt(Integer.MIN_VALUE,Integer.MIN_VALUE)==-1&&huge.actionAt(Integer.MIN_VALUE,Integer.MIN_VALUE)==-1,"极端负点击不会溢出命中");
    }
    private static void invalidIndices(){
        TreeConfigurationLayout layout=TreeConfigurationLayout.create(640,360,2);
        expectInvalid(()->layout.slotX(-1));expectInvalid(()->layout.slotY(27));
        expectInvalid(()->layout.actionRect(-1));expectInvalid(()->layout.actionRect(14));
        expectInvalid(()->layout.textY(-1));expectInvalid(()->layout.textY(6));
    }
    private static void expectInvalid(Runnable action){
        try{action.run();throw new AssertionError("越界索引应拒绝");}catch(IllegalArgumentException expected){checks++;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
