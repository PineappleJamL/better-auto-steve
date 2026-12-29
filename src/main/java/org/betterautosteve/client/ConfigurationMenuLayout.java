package org.betterautosteve.client;

/** 一次原生init固定文字与点击几何；窗口重建前不随绘制状态改变。 */
final class ConfigurationMenuLayout {
    final int zoom,textLeft,textWidth,buttonWidth,panelTop;
    private final String[] labels;
    private final boolean slots;
    private final int left,top;
    private ConfigurationMenuLayout(int width,int height,int zoom){
        this(width,height,zoom,null,false);
    }
    private ConfigurationMenuLayout(int width,int height,int zoom,String[] labels,boolean slots){
        this.zoom=zoom;int virtualWidth=width/zoom,virtualHeight=height/zoom;
        this.labels=labels==null?null:labels.clone();this.slots=slots;
        int rows=labels==null?3:(slots?((Math.max(0,labels.length-27)+1)/2):(labels.length+1)/2);
        left=Math.max(4,(virtualWidth-304)/2);
        int header=slots?149:119;
        int panelHeight=header+Math.max(0,rows-1)*(slots?20:24)+25;
        panelTop=Math.max(5,(virtualHeight-panelHeight)/2);
        top=panelTop+header;
        textLeft=Math.max(8,(virtualWidth-304)/2);textWidth=Math.min(304,virtualWidth-16);
        buttonWidth=Math.min(148,(virtualWidth-16)/2);
    }
    static ConfigurationMenuLayout create(int width,int height,int scaleFactor){
        return new ConfigurationMenuLayout(width,height,scaleFactor==1&&width>=640&&height>=460?2:1);
    }
    static ConfigurationMenuLayout page(int width,int height,int scaleFactor,String[] labels,boolean slots){
        return new ConfigurationMenuLayout(width,height,scaleFactor==1&&width>=640&&height>=460?2:1,labels,slots);
    }
    int count(){return labels==null?6:labels.length;}
    int width(int id){return slots&&id<27?26:buttonWidth;}
    int height(int id){return slots&&id<27?18:20;}
    int textY(int row){return panelTop+(slots&&row>=4?123+(row-4)*12:7+row*12);}
    int virtualX(int id){return slots&&id<27?textLeft+(id%9)*30:left+((slots?id-27:id)%2)*(buttonWidth+8);}
    int virtualY(int id){return slots&&id<27?panelTop+59+(id/9)*20:top+((slots?id-27:id)/2)*(slots?20:24);}
    int x(int id){return virtualX(id)*zoom;}
    int y(int id){return virtualY(id)*zoom;}
    boolean contains(int id,int mouseX,int mouseY){return mouseX>=x(id)&&mouseX<x(id)+width(id)*zoom&&mouseY>=y(id)&&mouseY<y(id)+height(id)*zoom;}
    void paintButton(MonitorStyle.Rect rect,int id,boolean enabled,int mx,int my)throws ReflectiveOperationException {
        MonitorStyle.bevel(rect,virtualX(id),virtualY(id),width(id),height(id),
                MonitorStyle.buttonColor(enabled,contains(id,mx,my)),false);
    }
    String label(int id){
        if(labels!=null){return labels[id];}
        switch(id){case 0:return "保存位置草稿";case 1:return "取消本次修改";case 2:return "返回世界";
            case 3:return "退出并返回角色";case 4:return "上一位置";case 5:return "下一位置";default:throw new IllegalArgumentException("未知配置动作");}
    }
}
