package org.betterautosteve.client;

/** 只看世界中的一行提示。原生界面与返回过程不复用上一次错误。 */
public final class TreePickHintTest {
    private TreePickHintTest(){}
    private static int checks;
    private static void check(boolean ok,String message){
        if(!ok){throw new AssertionError(message);}
        checks++;
    }
    public static void main(String[] args){
        TreeConfigurationFlow flow=new TreeConfigurationFlow();
        TreePickHint hint=new TreePickHint();
        check(hint.line(flow,0)==null,"配置关闭");
        flow.open(new Object());flow.ready();flow.graph(new Object());
        check(hint.line(flow,1)==null,"图页不显示世界提示");
        flow.select();flow.world();
        check("左键选方块 · Esc 返回".equals(hint.line(flow,2)),"首帧只提示选方块");
        hint.warn(flow,3,"请走近方块");
        check("请走近方块".equals(hint.line(flow,42)),"错误短暂替换操作");
        check("左键选方块 · Esc 返回".equals(hint.line(flow,43)),"40 刻后恢复");
        hint.warn(flow,44,"请对准方块");
        hint.warn(flow,45,"请对准原机器");
        check("请对准原机器".equals(hint.line(flow,45)),"重复点击只保留新提示");
        flow.returned();flow.select();flow.reading();
        check("正在核验…".equals(hint.line(flow,46)),"读取时覆盖旧提示");
        flow.returned();flow.select();flow.world();
        check("左键选方块 · Esc 返回".equals(hint.line(flow,47)),"再次选点清除旧错误");
        hint.warn(flow,48,"请走近方块");flow.returned();flow.container();
        check(hint.line(flow,49)==null,"原生窗口不显示选点提示");
        flow.close();flow.open(new Object());flow.ready();flow.world();
        check("左键选方块 · Esc 返回".equals(hint.line(flow,50)),"换树不复用旧错误");
        for(int width:new int[]{160,320,417,640,960}){
            for(int height:new int[]{120,236,360,540}){
                for(int bar:new int[]{39,49,59,79}){
                    int y=TreePickHint.top(height,bar,39,9);
                    check(y>=2&&y+10<=height-Math.max(59,bar)-2,"避开切换物品名、左侧血条与盔甲");
                    check(TreePickHint.top(height,bar,39,16)+17<=height-Math.max(59,bar)-2,"较大字体仍不碰物品名");
                    check(y==TreePickHint.top(height,39,bar,9),"同样避开右侧饥饿、水下气泡等状态条");
                    int x=TreePickHint.left(width,109);
                    check(Math.abs(2*x+109-width)<=1&&x>=4,"按实际文字宽度居中");
                }
            }
        }
        check(TreePickHint.left(90,100)<0&&TreePickHint.top(60,80,39,9)<0,"空间不足不溢出或盖住状态条");
        System.out.println("TreePickHintTest: "+checks+" checks passed");
    }
}
