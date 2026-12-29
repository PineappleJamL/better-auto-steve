package org.betterautosteve.client;

public final class TreeConfigurationFlowTest {
    private static int checks;
    public static void main(String[] args){
        TreeConfigurationFlow flow=new TreeConfigurationFlow();Object tree=new Object(),other=new Object();
        check(!flow.active()&&!flow.owns(tree),"未启用不接受树");
        flow.open(tree);check(flow.phase()==TreeConfigurationFlow.Phase.STARTING&&flow.owns(tree),"等租约时拥有唯一原树");
        check(!flow.canEdit(tree)&&!flow.canEdit(other),"租约确认前不能编辑");
        flow.ready();check(flow.canEdit(tree)&&!flow.canEdit(other),"确认后只编辑原树");
        flow.select();long selected=flow.generation();flow.world();
        check(flow.phase()==TreeConfigurationFlow.Phase.WORLD&&!flow.canEdit(tree),"世界选择期间不编辑树");
        flow.returned();check(flow.canEdit(tree)&&flow.generation()==selected,"取消世界选择保留同一编辑上下文");
        flow.reading();long request=flow.generation();check(flow.readMatches(tree,request),"暂收读取保留精确来源");
        check(!flow.readMatches(other,request)&&!flow.readMatches(tree,request-1),"旧树与旧选择结果被拒绝");
        flow.returned();check(!flow.readMatches(tree,request),"读取已结束不再次消费结果");
        flow.select();check(flow.generation()!=request,"切节点或用途使旧读取代次失效");
        flow.reading();long interrupted=flow.generation();flow.close();
        check(!flow.active()&&!flow.owns(tree)&&!flow.readMatches(tree,interrupted),"退出后所有回调失效");
        flow.open(tree);flow.ready();check(flow.generation()!=interrupted,"重新打开同树也不复用旧代次");
        flow.graph(other);flow.select();flow.world();
        check(!flow.canEdit(tree),"点选期间不能直接交接原生窗口");
        flow.returned();flow.select();long machine=flow.generation();flow.container();
        check(flow.phase()==TreeConfigurationFlow.Phase.CONTAINER&&flow.generation()!=machine,"点选回执交接后可以直接打开原生窗口");
        flow.returned();flow.select();flow.container();flow.returned();
        check(flow.canEdit(other),"后续选槽窗口各自交接并返回同一关系图");
        System.out.println("TreeConfigurationFlowTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
