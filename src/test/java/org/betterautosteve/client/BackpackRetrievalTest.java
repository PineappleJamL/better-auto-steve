package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 两种中间产物争用一个背包格。无论生产顺序如何，最终机器必须先投 Y，再投 X。 */
public final class BackpackRetrievalTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint STORE=Endpoint.inventory("world",0,5,64,20,3,1,2);
    private static final Endpoint SECOND=STORE.inventorySlot(3,2,2);

    public static void main(String[] args)throws Exception {
        run(false);
        run(true);
    }
    private static void run(boolean yFirst)throws Exception {
        FakeAccess access=new FakeAccess();
        access.delayWalk=true;
        access.autoProduce=false;
        access.bag.set(0,stack("raw",3));
        for(int i=2;i<36;i++){access.bag.set(i,stack("private"+i,64));}
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(int id=0;id<3;id++){
            String output=id==0?"X":id==1?"Y":"result";
            Map<String,Long> inputs=new LinkedHashMap<>();
            if(id==2){inputs.put(yFirst?"Y":"X",1L);inputs.put(yFirst?"X":"Y",1L);}
            else{inputs.put("raw",1L);}
            recipes.add(new ExecutionPlan.Node(id,output,output,1,1,inputs,Collections.emptyMap(),
                    id==2?Arrays.asList(0,1):Collections.emptyList(),true));
            Map<String,Capacity> capacities=new LinkedHashMap<>();
            List<String> ids=new ArrayList<>();
            List<String> items=new ArrayList<>(inputs.keySet());
            if(id==2&&!yFirst){Collections.reverse(items);}
            items.add(output);
            for(String item:items){
                Endpoint slot=Endpoint.inventory("world",0,10+id,64,20,3,ids.size(),1);
                String node=output+"-"+item;
                nodes.add(new SerialRoute.Node(node,item.equals(output)?SerialRoute.Kind.ITEM_OUTPUT:SerialRoute.Kind.ITEM_INPUT,
                        item,1,slot,null));
                capacities.put(SerialRecipeConfiguration.itemKey(slot,item),Capacity.item(64,64));
                ids.add(node);
            }
            groups.add(new SerialRecipeConfiguration.Group(id,output,ids,capacities));
        }
        ExecutionPlan plan=ExecutionPlan.compile("backpack-retrieval",recipes,Collections.singletonList(2));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes)
                .withRecipes(new SerialRecipeConfiguration(groups,Collections.emptyList()));
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(STORE.inventorySlot(3,0,STORE.side),3,Arrays.asList(1,2));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        port.useStorage(new ChainStorage(Collections.singletonList(saved)));
        port.manageSpace(new BackpackLedger());
        SerialRouteRun run=new SerialRouteRun(route,port);
        List<String> trace=new ArrayList<>();
        int stored=0,taken=0;
        for(int i=0;i<750&&run.running();i++){
            int before=access.actions.size();
            access.sequence++;run.tick();
            if(before==access.actions.size()){continue;}
            String action=access.actions.get(before);
            trace.add(action);
            if("DEPOSIT".equals(action)||"TAKE".equals(action)){
                boolean deposit="DEPOSIT".equals(action);
                int index=deposit?stored++:taken++;
                Stack current=access.values.get((index==0?STORE:SECOND).physicalSlotId());
                String id=yFirst&&index==0?"Y":"X";
                if(current==null||current.count!=(deposit?1:0)||deposit&&!id.equals(current.item)
                        ||!deposit&&!id.equals(access.bag.get(1).item)){
                    throw new AssertionError("取存须走同一实际授权槽 "+trace);
                }
            }
            // 仅在各输入槽都有已投实物时提供一次机器出货。
            if("FEED".equals(action)){
                produce(access,nodes,0,1);
                produce(access,nodes,2,3);
                produce(access,nodes,4,6);
            }
        }
        List<String> expected=yFirst
                ?Arrays.asList("FEED","COLLECT","FEED","DEPOSIT","COLLECT","DEPOSIT","TAKE","FEED","TAKE","FEED","COLLECT")
                :Arrays.asList("FEED","COLLECT","FEED","DEPOSIT","COLLECT","FEED","TAKE","FEED","COLLECT");
        if(!"COMPLETED".equals(run.status().get("phase"))||!expected.equals(trace)
                ||access.bag.get(0).count!=1||!"result".equals(access.bag.get(1).item)
                ||access.journalActionIds.size()!=trace.size()||SerialRuntimeJournal.evidence(access.file,"world").get("action")!=null){
            throw new AssertionError("存入和取回后不得丢失材料或重做 "+trace+" "+run.status());
        }
        System.out.println("BackpackRetrievalTest passed "+trace);
    }

    private static Stack stack(String item,int count){return new Stack(item,count,64,64);}
    private static void produce(FakeAccess access,List<SerialRoute.Node> nodes,int start,int end){
        for(int i=start;i<end;i++){
            SerialRoute.Node input=nodes.get(i);
            Stack actual=access.values.get(input.item.physicalSlotId());
            if(actual==null||actual.count!=1||!input.identity.equals(actual.item)){return;}
        }
        for(int i=start;i<end;i++){access.values.put(nodes.get(i).item.physicalSlotId(),stack(null,0));}
        SerialRoute.Node output=nodes.get(end);
        access.values.put(output.item.physicalSlotId(),stack(output.identity,1));
    }
}
