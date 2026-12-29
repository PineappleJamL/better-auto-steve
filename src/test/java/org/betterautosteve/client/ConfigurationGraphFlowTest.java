package org.betterautosteve.client;

/** 新图独立于原树；读请求仍固定原树和选择代次。 */
public final class ConfigurationGraphFlowTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        TreeConfigurationFlow flow=new TreeConfigurationFlow();Object source=new Object(),graph=new Object(),other=new Object();
        flow.open(source);flow.ready();
        TreeConfigurationFlow.class.getDeclaredMethod("graph",Object.class).invoke(flow,graph);
        check(flow.phase().name().equals("GRAPH"),"关系图有独立阶段，不冒充原树");
        check(flow.owns(source)&&!flow.owns(graph),"原树捕获来源保持唯一");
        check(flow.canEdit(source)&&flow.canEdit(graph)&&!flow.canEdit(other),"原上下文和图可编辑，外来页拒绝");
        flow.select();long selected=flow.generation();flow.world();flow.returned();
        check(flow.phase().name().equals("GRAPH")&&flow.generation()==selected,"取消世界点选返回同图");
        flow.reading();long generation=flow.generation();
        check(flow.readMatches(source,generation)&&!flow.readMatches(graph,generation),"读取回调仍核原树");
        flow.returned();flow.select();check(!flow.readMatches(source,generation),"切节点使旧回调失效");
        flow.container();flow.returned();check(flow.phase().name().equals("GRAPH"),"双端关闭后可回原图");
        flow.close();check(!flow.canEdit(graph)&&!flow.owns(source),"关闭释放全部界面身份");
        flow.open(source);flow.ready();check(!flow.canEdit(graph),"新会话不继承旧图");
        System.out.println("ConfigurationGraphFlowTest: "+checks+" checks");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
