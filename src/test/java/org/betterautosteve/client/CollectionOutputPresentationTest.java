package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 多资源必须全部收齐，单项确认不能把串行游标推进至下一步。 */
public final class CollectionOutputPresentationTest {
    private static int checks;
    private CollectionOutputPresentationTest() { }
    public static void main(String[] args)throws Exception {
        Endpoint slot=Endpoint.inventory("world",0,1,4,2,8,1,2);
        SerialRoute.Node group=SerialRoute.Node.collection("shared",new SerialRoute.CollectionOutput(Arrays.asList(
                new SerialRoute.Resource(false,"item",2),new SerialRoute.Resource(true,"water",1000)),
                Collections.singletonList(slot),Collections.singletonList(new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,4,2,2))));
        SerialRoute.Node after=new SerialRoute.Node("after",SerialRoute.Kind.ITEM_INPUT,"item",1,slot,null);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(group,after));
        final int[] stage={0},next={0};
        SerialRouteRun run=new SerialRouteRun(route,new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){
                if(!node.kind.collection()){next[0]++;return SerialRouteRun.Progress.verified(1);}
                if(stage[0]++==0){return SerialRouteRun.Progress.verified(2);}
                return stage[0]<4?SerialRouteRun.Progress.waiting():SerialRouteRun.Progress.done();
            }
            public SerialRouteRun.Progress finishRound(){return SerialRouteRun.Progress.done();}
            public List<Map<String,Object>> collectionProgress(){return Arrays.asList(row(false,"item",2,2),row(true,"water",1000,stage[0]>=4?1000:500));}
        });
        run.tick();run.tick();
        check("shared".equals(run.status().get("nodeId"))&&next[0]==0,"单项verified不推进共用收货步骤");
        run.tick();Map<String,Object> waiting=run.status();
        check(Boolean.TRUE.equals(waiting.get("waiting"))&&waiting.get("nodeAmount")==null,"共用收货无旧门槛，等待不崩溃");
        List<String> lines=SerialRouteStatus.lines(waiting);String text=String.valueOf(lines);
        check(text.contains("共用收货")&&text.contains("2 / 2 件")&&text.contains("500 / 1000 mB")&&text.contains("缺 500"),"面板各资源数量、已齐与缺项同时可见");
        run.tick();check(next[0]==0,"流体缺项时下一步骤零动作");
        run.tick();check("after".equals(run.status().get("nodeId")),"仅group done才进入下一步");
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","item",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode",route.playerUuid,0)).withSerialOperations(route);
        LogisticsConfigurationGraph.Node projected=graph.node("operation:shared");
        check(projected.kind==LogisticsConfigurationGraph.Kind.COLLECT_OUTPUT&&projected.kind.operation()&&!projected.missing,"共用收货保留编号、拖动与绑定展示");
        check("共用收货".equals(ConfigurationGraphPanel.kind(projected.kind)),"新入口与图标题一致");
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,320,240,1,true);
        java.lang.reflect.Method kinds=ConfigurationGraphPanel.class.getDeclaredMethod("addKinds",ConfigurationGraphLayout.class);kinds.setAccessible(true);
        @SuppressWarnings("unchecked") List<LogisticsConfigurationGraph.Kind> menu=(List<LogisticsConfigurationGraph.Kind>)kinds.invoke(null,layout);
        check(menu.contains(projected.kind)&&ConfigurationGraphPanel.popup(layout).encloses(ConfigurationGraphPanel.addChoice(layout,menu.indexOf(projected.kind))),"共用收货新增入口完整可点，不超出旧五项菜单底边");
        System.out.println("CollectionOutputPresentationTest: "+checks+" checks");
    }
    private static Map<String,Object> row(boolean fluid,String identity,long amount,long collected){Map<String,Object> row=new LinkedHashMap<>();row.put("fluid",fluid);row.put("identity",identity);row.put("amount",amount);row.put("collected",collected);return row;}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
