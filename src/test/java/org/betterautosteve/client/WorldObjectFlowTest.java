package org.betterautosteve.client;

/** 对象面板仍属于同一原树代次；不包含库存或运行资格。 */
public final class WorldObjectFlowTest {
    private static int checks;
    public static void main(String[] args) {
        TreeConfigurationFlow flow=new TreeConfigurationFlow();Object tree=new Object();
        flow.open(tree);flow.ready();flow.world();long before=flow.generation();
        flow.returned();flow.object();
        check(flow.phase()==TreeConfigurationFlow.Phase.OBJECT,"世界点中对象后必须进入独立用途状态");
        check(flow.owns(tree)&&flow.canEdit(tree),"对象面板仍锚原树，不能丢掉完整计划身份");
        flow.select();check(flow.generation()>before,"显式用途变化撤销旧读代次");
        long generation=flow.generation();flow.reading();
        check(flow.readMatches(tree,generation),"用途明确后仍使用原有读结果门");
        check(!flow.readMatches(new Object(),generation),"另一棵树不能认领结果");
        flow.returned();flow.object();flow.world();
        check(!flow.readMatches(tree,generation),"重新选对象后不接晚读结果");
        flow.returned();flow.object();flow.container();
        check(flow.phase()==TreeConfigurationFlow.Phase.CONTAINER,"对象用途可进入原生机器详情");
        flow.returned();flow.object();flow.close();
        check(!flow.active()&&!flow.canEdit(tree),"退出面板撤销配置资格");
        try{flow.object();throw new AssertionError("关闭后不能冒出对象面板");}catch(IllegalStateException expected){checks++;}
        System.out.println("WorldObjectFlowTest: "+checks+" checks");
    }
    private static void check(boolean result,String message){checks++;if(!result){throw new AssertionError(message);}}
}
