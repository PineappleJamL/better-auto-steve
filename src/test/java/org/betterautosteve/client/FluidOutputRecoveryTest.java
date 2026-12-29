package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.inventory.GenericFluidPort.Address;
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

/** 同一大型化反输出罐，验证本批收货和下批投料前清罐均经实际搬运、写前记录及回执。 */
public final class FluidOutputRecoveryTest {
    private static final String ACID="21:hydrochloricacid_gt5u:null",CHLORIDE="15:ironiiichloride:null";
    private static final int VOLUME=12000;
    private static final Address TANK=new Address("world",0,34,9,5,0);
    private static final Endpoint INPUT=Endpoint.inventory("world",0,35,9,5,2,0,1);
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private enum Bag { STACKS, MIXED, SHORT, FULL, SCATTERED_FULL, FIXED_FULL, FIXED_SPARE }

    public static void main(String[] args)throws Exception {
        for(boolean cleanup:new boolean[]{false,true}){
            for(Bag bag:Bag.values()){run(cleanup,bag);}
        }
        System.out.println("FluidOutputRecoveryTest passed: 12000 mB / receipt and cleanup / 14 cases");
    }

    private static void run(boolean cleanup,Bag bag)throws Exception {
        boolean mixed=bag==Bag.MIXED,full=bag==Bag.FULL||bag==Bag.SCATTERED_FULL||bag==Bag.FIXED_FULL;
        FakeAccess access=new FakeAccess();
        access.realFluid=true;access.autoProduce=false;access.combinationCarriers=true;
        access.fluidTotals=Collections.emptyMap();access.fluidName="hydrochloricacid_gt5u";
        access.fluidTankCapacity=64000;access.fluidAmount=cleanup?VOLUME:0;
        for(int i=0;i<(full?36:27);i++){access.bag.set(i,new Stack("occupied-"+i,1,64,64));}
        access.bag.set(0,new Stack("material",2,64,64));
        // 用三叠空单元模拟背包。混合情形要求动态容器和固定规格共同参与。
        if(bag==Bag.SHORT){
            addCells(access,12,2,1000,false);
        }else if(bag==Bag.SCATTERED_FULL){
            // 分散的 25 叠容器均不能原位换装。空出 1 格后可将同身份结果合并。
            for(int slot=1;slot<=25;slot++){addCells(access,slot,3,1000,false);}
        }else if(bag==Bag.FIXED_FULL||bag==Bag.FIXED_SPARE){
            // 12 件不够、13 件过量。两种固定规格互质，穷举数量分配将用尽搜索预算。
            for(int slot=1;slot<=25;slot++){addCells(access,slot,3,998+slot%2,true);}
        }else{
            addCells(access,12,mixed?3:56,mixed?750:1000,false);
            addCells(access,23,mixed?9:12,1000,true);
            addCells(access,25,mixed?2:8,1000,false);
        }

        String product=cleanup?CHLORIDE:ACID;
        int amount=cleanup?1000:VOLUME;
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"chemical",product,amount,amount,
                Collections.singletonMap("material",1L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,false);
        ExecutionPlan plan=ExecutionPlan.compile("chemical",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"material",1,INPUT,null);
        SerialRoute.Node output=new SerialRoute.Node("output",SerialRoute.Kind.FLUID_OUTPUT,product,amount,null,TANK);
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(INPUT,"material"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(TANK,product),SerialRecipeConfiguration.Capacity.fluid(64000));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Arrays.asList(feed.id,output.id),limits,Collections.emptyMap(),Collections.singletonMap(product,(long)amount));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(feed,output)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRouteRun job=new SerialRouteRun(route,port);
        boolean produced=false,recovered=false;
        for(int tick=0;tick<2400&&job.running();tick++){
            if(access.fluidGate!=null){access.fluidGate.complete(null);}
            if(!cleanup&&!produced&&Boolean.TRUE.equals(job.status().get("waiting"))){
                check(access.actions.equals(Collections.singletonList("FEED")),"尚未完成投料");
                access.fluidAmount=VOLUME;produced=true;
            }
            access.fluidTotals=Collections.singletonMap(ACID,stored(access));
            access.sequence++;job.tick();
            if(cleanup&&access.fluidAmount>0){check(access.actions.isEmpty(),"旧液未收完即投料");}
            if(!recovered&&String.valueOf(job.status().get("reason")).contains("等待可装")){
                check(access.actions.size()==(cleanup?0:1),"等待容器时投料次数异常");
                if(full){
                    check(access.fluidWrites==0&&access.fluidAmount==VOLUME&&stored(access)==0,"满包不得抽液");
                    if(bag==Bag.FIXED_FULL){addCells(access,1,12,1000,true);}
                    access.bag.set(35,new Stack(null,0,64,64));
                }else if(bag==Bag.FIXED_SPARE){
                    int left=access.fluidAmount;
                    check(left>0&&left<998&&stored(access)==VOLUME-left,"整件收货后应保留不能装下的尾量");
                    check(access.fluidWrites==12&&access.fluidReplaces==12&&access.movedFluidAmounts.stream()
                            .allMatch(value->value==998||value==999),"超限回退时必须按固定规格逐件收货");
                    check(!SerialRuntimeJournal.needsReview(access.file,"world"),"等候尾量时不得遗留待确认动作");
                    addCells(access,35,1,left,true);
                }else{
                    check(bag==Bag.SHORT&&access.fluidAmount==10000&&stored(access)==2000,"容器不足应保留余液");
                    addCells(access,35,10,1000,false);
                }
                recovered=true;
            }
            if(cleanup&&Boolean.TRUE.equals(job.status().get("waiting"))&&!access.actions.isEmpty()){break;}
        }
        String context="cleanup="+cleanup+" bag="+bag+" "+job.status()
                +" writes="+access.fluidWrites+" replaces="+access.fluidReplaces+" journal="+access.fluidJournalWrites;
        check(recovered==(full||bag==Bag.SHORT||bag==Bag.FIXED_SPARE),context);
        check(cleanup?Boolean.TRUE.equals(job.status().get("waiting")):"COMPLETED".equals(job.status().get("phase")),context);
        check(access.actions.equals(Collections.singletonList("FEED"))&&access.fluidAmount==0&&stored(access)==VOLUME,context);
        check(ACID.equals(access.lastDrainedIdentity)&&access.movedFluidAmounts.stream().mapToInt(Integer::intValue).sum()==VOLUME,context);
        check(access.fluidWrites==access.fluidReplaces&&access.fluidJournalWrites==(access.fluidWrites+1)*2
                &&!SerialRuntimeJournal.needsReview(access.file,"world"),context);
        if(mixed){check(access.drainedSlots.contains(12)&&access.drainedSlots.contains(23),context);}
    }

    private static void addCells(FakeAccess access,int slot,int count,int capacity,boolean fixed){
        access.bag.set(slot,new Stack("empty",count,64,64));access.carrierCapacities.put(slot,capacity);
        if(fixed){access.fixedCarriers.add(slot);}
    }
    private static long stored(FakeAccess access){
        long total=0;
        for(Stack stack:access.bag){
            if(stack.item!=null&&stack.item.startsWith("filled-")){total+=(long)stack.count*Integer.parseInt(stack.item.substring(7));}
        }
        return total;
    }
    private static void check(boolean ok,String detail){if(!ok){throw new AssertionError(detail);}}
}
