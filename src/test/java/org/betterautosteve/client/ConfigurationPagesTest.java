package org.betterautosteve.client;

public final class ConfigurationPagesTest {
    private static int checks;
    public static void main(String[] args) {
        for(int[] size:new int[][]{{854,482,1},{640,460,1},{427,241,2},{640,360,2}}){
            String[] labels=new String[33];for(int i=0;i<labels.length;i++){labels[i]="动作"+i;}
            ConfigurationMenuLayout layout=ConfigurationMenuLayout.page(size[0],size[1],size[2],labels,true);
            check(layout.count()==33,"保留全部27槽及六动作");
            for(int id=0;id<33;id++){
                check(layout.x(id)>=0&&layout.y(id)>=0&&layout.x(id)+(layout.width(id)*layout.zoom)<=size[0]
                        &&layout.y(id)+layout.height(id)*layout.zoom<=size[1],"按钮全部在屏幕内");
                check(layout.contains(id,layout.x(id),layout.y(id))&&!layout.contains(id,layout.x(id)+layout.width(id)*layout.zoom,layout.y(id)),"显示与点击采用相同几何");
                for(int other=0;other<id;other++){
                    boolean separate=layout.virtualX(id)>=layout.virtualX(other)+layout.width(other)
                            ||layout.virtualX(other)>=layout.virtualX(id)+layout.width(id)
                            ||layout.virtualY(id)>=layout.virtualY(other)+layout.height(other)
                            ||layout.virtualY(other)>=layout.virtualY(id)+layout.height(id);
                    check(separate,"槽格与动作按钮不能重叠");
                }
            }
            check(layout.virtualY(27)>=layout.textY(5)+10,"槽详情和底部动作分开");
            labels[0]="外部变更";check(!layout.label(0).equals(labels[0]),"按钮文本快照不可被外部改写");
        }
        ConfigurationMenuLayout overview=ConfigurationMenuLayout.page(640,460,1,new String[8],false);
        check(overview.virtualY(0)>108&&overview.y(7)+overview.height(7)*overview.zoom<=460,"八按钮不覆盖九行反馈且不出界");
        System.out.println("ConfigurationPagesTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
