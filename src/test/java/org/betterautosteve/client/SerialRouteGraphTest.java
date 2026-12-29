package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class SerialRouteGraphTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        String player="00000000-0000-0000-0000-000000000001";
        String world="world";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","powder",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.singletonMap("water",50L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        List<String> items=SerialRouteGraph.candidates(plan,SerialRoute.Kind.ITEM_OUTPUT);
        check(items.equals(Collections.singletonList("powder")),"输出候选按配方产物列出");
        recipeAmounts();
        savedSampleRestoresRecipeAmount();
        check(SerialRouteGraph.candidates(plan,SerialRoute.Kind.FLUID_INPUT).equals(Collections.singletonList("water")),"流体候选独立");
        check(SerialRouteGraph.candidates(plan,SerialRoute.Kind.SET_CIRCUIT).isEmpty(),"电路编号不混入配方物品候选");
        TaskConfiguration.Endpoint slot=TaskConfiguration.Endpoint.inventory(world,0,10,64,10,8,3,1);
        SerialRoute.Node first=new SerialRoute.Node("a",SerialRoute.Kind.ITEM_INPUT,null,0,null,null);
        SerialRoute.Node second=new SerialRoute.Node("b",SerialRoute.Kind.ITEM_OUTPUT,"powder",0,slot,null);
        SerialRoute route=new SerialRoute(world,player,0,Arrays.asList(first,second));
        LogisticsConfigurationGraph base=LogisticsConfigurationGraph.from(StationBindings.empty(plan,world,"episode",player,0));
        LogisticsConfigurationGraph graph=base.withSerialOperations(route);
        check(graph.nodeIds().equals(Arrays.asList("operation:a","operation:b")),"同树独立卡片不使用配方步骤号");
        check(graph.edges.size()==1&&graph.edges.get(0).from.equals("operation:a"),"相邻独立操作按同一顺序连线");
        check(graph.nodes.get(0).missing&&!graph.nodes.get(1).missing,"未绑定和已绑定操作均可显示");
        SerialRoute ordered=SerialRouteGraph.reorder(route,graph.move("operation:b",0));
        check(ordered.nodes.equals(Arrays.asList(second,first))&&route.nodes.equals(Arrays.asList(first,second)),"拖动只构造新路线");
        LogisticsConfigurationGraph mixed=LogisticsConfigurationGraph.from(StationBindings.empty(plan,world,"episode",player,0)
                .addUnboundNode(StationBindings.UnboundKind.STORAGE)).withSerialOperations(route);
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(mixed,1200,400,1);
        ConfigurationGraphLayout.Rect legacy=layout.nodeRect(mixed.nodes.get(0)),last=layout.nodeRect(mixed.nodes.get(2));
        check(layout.dropColumn("operation:b",legacy.x+8,legacy.y+8)==1,"独立操作靠近旧节点时只落入可保存的组内范围");
        check(layout.dropColumn(mixed.nodes.get(0).id,last.x+8,last.y+8)==0,"旧节点不能被移入独立操作组");
        achievementCards(base,world,player);
        SerialRoute cleared=SerialRouteGraph.replace(SerialRouteGraph.replace(ordered,first,null),second,null);
        check(base.withSerialOperations(cleared).nodes.isEmpty(),"最后一张独立卡可删除");
        ConfigurationRead.Request request=new ConfigurationRead.Request("token",world,"episode",player,plan.snapshotId,0,
                10,64,10,0,ConfigurationRead.Kind.INVENTORY,1,null,false,true);
        List<TaskConfiguration.Endpoint> endpoints=Arrays.asList(
                TaskConfiguration.Endpoint.inventory(world,0,10,64,10,3,0,1),
                TaskConfiguration.Endpoint.inventory(world,0,10,64,10,3,1,1),
                TaskConfiguration.Endpoint.inventory(world,0,10,64,10,3,2,1));
        java.util.Map<Integer,List<Integer>> faces=new java.util.LinkedHashMap<Integer,List<Integer>>();
        faces.put(1,Collections.singletonList(0));faces.put(5,Collections.singletonList(2));
        ConfigurationRead.Result layoutRead=ConfigurationRead.Result.structure(request,endpoints,Arrays.asList(0,2),faces);
        check(SerialRouteGraph.itemSlot(layoutRead,2,5).side==5,"保存精确槽位时使用实际选定且已经认证的访问面");
        check(SerialRouteGraph.itemSlot(layoutRead,2,1)==null&&SerialRouteGraph.itemSlot(layoutRead,1,5)==null,"拒绝读取结果未授权的侧面或槽");
        System.out.println("SerialRouteGraphTest: "+checks+" checks");
    }
    private static void savedSampleRestoresRecipeAmount()throws Exception {
        Class<?> unsafeType=Class.forName("sun.misc.Unsafe");
        java.lang.reflect.Field singleton=unsafeType.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        Object unsafe=singleton.get(null);
        ConfigurationClient client=(ConfigurationClient)unsafeType.getMethod("allocateInstance",Class.class).invoke(unsafe,ConfigurationClient.class);
        java.lang.reflect.Field draft=ConfigurationClient.class.getDeclaredField("serialDraft"),text=ConfigurationClient.class.getDeclaredField("serialAmountText");
        draft.setAccessible(true);text.setAccessible(true);
        SerialRoute.Node saved=new SerialRoute.Node("saved",SerialRoute.Kind.ITEM_INPUT,"ore",5,null,null);
        draft.set(client,saved);text.set(client,"11");
        java.lang.reflect.Method choose=ConfigurationClient.class.getDeclaredMethod("chooseSerialResource",String.class,SerialRouteGraph.Candidate.class);
        choose.setAccessible(true);choose.invoke(client,"ore",null);
        check(draft.get(client)==saved&&"5".equals(text.get(client)),"无候选时恢复原资源显示，不使用手填数字");
        java.lang.reflect.Method quantity=ConfigurationClient.class.getDeclaredMethod("serialQuantityText",SerialRoute.Node.class);quantity.setAccessible(true);
        check("5".equals(quantity.invoke(null,saved)),"重开已存节点沿用上次保存量");
    }
    private static void recipeAmounts(){
        ExecutionPlan.Node first=new ExecutionPlan.Node(0,"first","powder",1,2,Collections.singletonMap("ore",3L),
                Collections.singletonMap("bucket",1L),Collections.singletonMap("water",50L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan.Node second=new ExecutionPlan.Node(1,"second","other",1,4,Collections.singletonMap("ore",7L),
                Collections.emptyMap(),Collections.singletonMap("water",125L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("sample",Arrays.asList(first,second),Arrays.asList(0,1));
        List<SerialRouteGraph.Candidate> inputs=SerialRouteGraph.resourceCandidates(plan,SerialRoute.Kind.ITEM_INPUT);
        check(inputs.size()==2&&inputs.get(0).identity.equals(inputs.get(1).identity),"同资源在两个配方保留两个候选");
        check(inputs.get(0).amount==3&&inputs.get(1).amount==7&&inputs.get(0).recipeId!=inputs.get(1).recipeId,"输入候选保留来源和单次耗量");
        List<SerialRouteGraph.Candidate> outputs=SerialRouteGraph.resourceCandidates(plan,SerialRoute.Kind.ITEM_OUTPUT);
        check(outputs.get(0).amount==2&&outputs.get(1).identity.equals("bucket")&&outputs.get(1).amount==1,"输出候选包括单次主产物与返还量");
        List<SerialRouteGraph.Candidate> fluids=SerialRouteGraph.resourceCandidates(plan,SerialRoute.Kind.FLUID_INPUT);
        check(fluids.get(0).amount==50&&fluids.get(1).amount==125,"流体按各配方的真实mB量列候选");
        check(SerialRouteGraph.resourceCandidates(plan,SerialRoute.Kind.FLUID_OUTPUT).isEmpty(),"物品主产物不混入流体输出");
        check(SerialRouteGraph.defaultAmount(120,16)==16&&SerialRouteGraph.defaultAmount(7,16)==7,"默认物品量不超过其堆叠上限");
        check(SerialRouteGraph.validAmount(16,16)&&!SerialRouteGraph.validAmount(17,16)&&!SerialRouteGraph.validAmount(0,16),"手改数量保存时也遵守堆叠上限");
    }
    private static void achievementCards(LogisticsConfigurationGraph base,String world,String player){
        List<SerialRoute.Node> operations=new java.util.ArrayList<SerialRoute.Node>();
        for(SerialRoute.Kind kind:SerialRoute.Kind.values()){
            operations.add(kind.collection()?SerialRoute.Node.collection(kind.name(),new SerialRoute.CollectionOutput(
                    java.util.Collections.singletonList(new SerialRoute.Resource(false,"resource",1)),
                    java.util.Collections.singletonList(TaskConfiguration.Endpoint.inventory(world,0,1,4,1,1,0,0)),
                    java.util.Collections.emptyList())):
                    kind.craft()?SerialRoute.Node.craft(kind.name(),0,1,null):
                    new SerialRoute.Node(kind.name(),kind,kind.circuit()||kind.catalyst()?null:"resource",0,null,null));
        }
        LogisticsConfigurationGraph graph=base.withSerialOperations(new SerialRoute(world,player,0,operations));
        check(graph.node("operation:SET_CIRCUIT").output.equals("0"),"卡片电路编号零不会丢失或伪装为物品身份");
        check(graph.node("operation:BIND_CATALYST").kind==LogisticsConfigurationGraph.Kind.BIND_CATALYST,
                "催化剂有自己的路线卡片");
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,1500,620,1);
        double previousY=Double.NEGATIVE_INFINITY;int number=0;
        for(LogisticsConfigurationGraph.Node node:graph.nodes){
            ConfigurationGraphLayout.Rect card=layout.nodeRect(node);
            check(card.y>previousY&&layout.operationNumber(node)==++number,"串行卡片按保存次序纵排编号");previousY=card.y;
        }
        ConfigurationGraphLayout.Rect lastRemove=layout.deleteRect(graph.nodes.get(graph.nodes.size()-1));
        check(layout.hit(lastRemove.x+2,lastRemove.y+2).kind==ConfigurationGraphLayout.HitKind.NONE,"屏外卡片无法误删");
        for(LogisticsConfigurationGraph.Node node:graph.nodes){
            for(int step=0;step<3&&!layout.graphRect.encloses(layout.nodeRect(node));step++){
                layout.zoomAt(layout.graphRect.x+8,layout.graphRect.y+8,-120);
            }
            ConfigurationGraphLayout.Rect card=layout.nodeRect(node);
            check(layout.graphRect.encloses(card),"滚动后每个步骤都能完整进入视口");
            ConfigurationGraphLayout.Rect block=layout.iconRect(node),resource=layout.resourceRect(node);
            check(card.encloses(block)&&card.encloses(resource),"资源与端点图标保留在卡片内");
            ConfigurationGraphLayout.Rect remove=layout.deleteRect(node);
            check(card.encloses(remove)&&!remove.overlaps(block)&&layout.hit(remove.x+2,remove.y+2).id.equals(node.id),"卡片右侧的删除入口指向实际选中的卡片，且不覆盖方块图标");
            if(node.kind.operation()){
                int position=layout.operationNumber(node)-1;
                ConfigurationGraphLayout.Rect moveUp=layout.moveUpRect(node),moveDown=layout.moveDownRect(node);
                check(layout.hit(moveUp.x+2,moveUp.y+2).kind==(position==0?ConfigurationGraphLayout.HitKind.NONE:ConfigurationGraphLayout.HitKind.MOVE_UP),
                        "卡片上移按钮命中对应步骤并禁用首步");
                check(layout.hit(moveDown.x+2,moveDown.y+2).kind==(position==operations.size()-1?ConfigurationGraphLayout.HitKind.NONE:ConfigurationGraphLayout.HitKind.MOVE_DOWN),
                        "卡片下移按钮命中对应步骤并禁用末步");
            }
            check(layout.hit(card.x+card.width/2,card.y+6).kind==ConfigurationGraphLayout.HitKind.NODE,"卡片主体只选择节点");
        }
        check(layout.visibleEdgeArrows().isEmpty(),"纵排串行列表不沿用旧横向关系箭头");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
