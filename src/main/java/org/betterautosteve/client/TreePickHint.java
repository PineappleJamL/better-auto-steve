package org.betterautosteve.client;

/** 仅保存本次选点的短时错误。普通步骤说明和配方详情留在配置页。 */
final class TreePickHint {
    private String warning;
    private int since;
    private long generation;

    void warn(TreeConfigurationFlow flow,int tick,String text){
        generation=flow.generation();
        since=tick;
        warning=text;
    }
    String line(TreeConfigurationFlow flow,int tick){
        if(flow.phase()==TreeConfigurationFlow.Phase.READING){return "正在核验…";}
        if(flow.phase()!=TreeConfigurationFlow.Phase.WORLD){return null;}
        if(warning!=null&&generation==flow.generation()&&Integer.compareUnsigned(tick-since,40)<0){
            return warning;
        }
        return "左键选方块 · Esc 返回";
    }
    static int left(int width,int pixels){
        return pixels<=width-8?(width-pixels)/2:-1;
    }
    static int top(int height,int leftBar,int rightBar,int fontHeight){
        // Forge 两侧状态条从底部起算，切换手持物品时名称绘在 height-59。
        int y=height-Math.max(59,Math.max(leftBar,rightBar))-Math.max(9,fontHeight)-4;
        return y>=2?y:-1;
    }
}
