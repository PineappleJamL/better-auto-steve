package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 预检只证明能取一件。机器节点整批被拒时仍应按实物回执逐件取足。 */
public final class SerialSourceBatchFallbackTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private enum Scenario { BULK, SINGLE, DENIED, SECOND_SLOT, UNKNOWN, ALIAS, DISTINCT, DENIED_DIRECT }
    private SerialSourceBatchFallbackTest(){}

    public static void main(String[] args)throws Exception {
        for(Scenario scenario:Scenario.values()){run(scenario);}
        System.out.println("SerialSourceBatchFallbackTest passed");
    }

    private static void run(Scenario scenario)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",1,1,
                Collections.singletonMap("copper",4L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("single-take",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint in=Endpoint.inventory("world",0,10,4,0,3,0,1);
        Endpoint out=in.inventorySlot(3,1,1);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(in,"copper"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(out,"plate"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"copper",4,in,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("in","out"),caps))));
        Endpoint chest=Endpoint.inventory("world",0,5,4,0,2,0,1);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(chest,2);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.autoProduce=false;
        access.recipeProduction=true;
        access.recipeOutputCount=1;
        access.recipeOutputs.put(in.physicalSlotId(),new SerialRouteWorldPortTest.FakeAccess.Produced("plate",out));
        access.values.put(chest.physicalSlotId(),new Stack("copper",8,64,64));
        access.bag.set(0,new Stack("private",64,64,64));
        if(scenario==Scenario.ALIAS||scenario==Scenario.DISTINCT||scenario==Scenario.DENIED_DIRECT){
            Endpoint controller=Endpoint.inventory("world",0,7,4,0,3,2,2);
            saved=saved.putStorageContainer(controller.inventorySlot(3,0,2),3);
            int count=scenario==Scenario.DENIED_DIRECT?4:2;
            access.values.put(chest.physicalSlotId(),new Stack("copper",count,64,64));
            access.values.put(controller.physicalSlotId(),new Stack("copper",count,64,64));
            access.drawerRoutes.put(controller.physicalSlotId(),controller.observedDrawer(5,4,0,scenario==Scenario.DISTINCT?1:0));
            if(scenario==Scenario.DENIED_DIRECT){access.stockSide=2;}
        }
        access.takeLimit=scenario==Scenario.BULK?64:1;
        access.allowedBusy=2;
        access.delayWalk=true;
        access.failTakeAfterMutation=scenario==Scenario.UNKNOWN;
        if(scenario==Scenario.DENIED||scenario==Scenario.SECOND_SLOT){access.deniedTakeSource=chest;}
        Endpoint second=chest.inventorySlot(2,1,1);
        if(scenario==Scenario.SECOND_SLOT){access.values.put(second.physicalSlotId(),new Stack("copper",8,64,64));}
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",saved);
        SerialRouteRun task=new SerialRouteRun(route,port);
        for(int i=0;i<250&&task.running();i++){access.sequence++;task.tick();}
        String state=scenario+" "+task.status()+" "+access.actions;
        int left=access.values.get(chest.physicalSlotId()).count;
        if(scenario==Scenario.ALIAS){
            if(!"SHORTAGE".equals(task.status().get("phase"))||task.missing()==null||task.missing().amount!=2
                    ||access.transferAttempts!=0||left!=2){
                throw new AssertionError("同一抽屉经两条路径不能把两件当四件 "+state);
            }
            return;
        }
        if(scenario==Scenario.DISTINCT||scenario==Scenario.DENIED_DIRECT){
            if(!"COMPLETED".equals(task.status().get("phase"))||!access.recipeFeeds.equals(Collections.singletonList(4))
                    ||left!=(scenario==Scenario.DISTINCT?0:4)){throw new AssertionError(state);}
            return;
        }
        if(scenario==Scenario.SECOND_SLOT){
            if(left!=8){throw new AssertionError(state);}
            left=access.values.get(second.physicalSlotId()).count;
        }
        if(!"private".equals(access.bag.get(0).item)||access.bag.get(0).count!=64){throw new AssertionError(state);}
        if(scenario==Scenario.DENIED){
            if(!"BLOCKED".equals(task.status().get("phase"))||left!=8||access.transferAttempts!=0){throw new AssertionError(state);}
        }else if(scenario==Scenario.UNKNOWN){
            if(!"BLOCKED".equals(task.status().get("phase"))||left!=7||access.transferAttempts!=1
                    ||!SerialRuntimeJournal.needsReview(access.file,"world")){throw new AssertionError(state);}
        }else if(!"COMPLETED".equals(task.status().get("phase"))||left!=4||access.permissionIds.size()!=1
                ||Collections.frequency(access.actions,"TAKE")!=(scenario==Scenario.BULK?1:4)
                ||!access.recipeFeeds.equals(Collections.singletonList(4))||access.collectedSources.size()!=1
                ||!"plate".equals(access.bag.get(1).item)||access.bag.get(1).count!=1){
            throw new AssertionError(state);
        }
    }
}
