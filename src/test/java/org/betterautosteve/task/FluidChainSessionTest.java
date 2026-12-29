package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 两节点仅转移已确认满载产物；容器真实身份由联合存档另证。 */
public final class FluidChainSessionTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null";
    private static int checks;
    private FluidChainSessionTest() { }
    public static void main(String[] args){
        flow(false);flow(true);
        TaskSession s=fresh(false);
        check(s.backpackFluidChain()&&version(s)==15&&!s.backpackItemOutput(),"跨节点模式独立格式及当前单位");
        collect(s,"first",WATER,1000,0);
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"same-node",WATER,1000,0));
        s.finishBatch();ready(s);
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"partial",WATER,999,0));
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"wrong",STEAM,1000,0));
        TaskSession.Pending p=s.beginFluid(TaskSession.Kind.FLUID_FEED,"unknown",WATER,1000,0);
        s.confirmUnknown(p.actionId);
        check(TaskSession.restore(s.checkpoint(),"world").pending()!=null,"未知下游注液保留pending");
        check(s.productCarriers().containsKey(0),"未知不释放上游满载产物");
        reject(()->s.beginFluid(TaskSession.Kind.FLUID_FEED,"retry",WATER,1000,0));
        for(long old:new long[]{10,11,12,13,14}){
            Map<String,Object> cp=new LinkedHashMap<String,Object>(s.checkpoint());cp.put("schemaVersion",old);
            reject(()->TaskSession.restore(cp,"world"));
        }
        reject(()->TaskSession.backpackFluidLogistics(plan(false,1000),"old","world",Collections.emptyList()));
        reject(()->TaskSession.backpackFluidChainLogistics(plan(false,999),"under","world",Collections.emptyList()));
        ExecutionPlan single=ExecutionPlan.compile("single",Collections.singletonList(node(0,WATER,1000,1000,Collections.emptyMap(),Collections.emptyList(),ExecutionPlan.OutputKind.FLUID_MB)),Collections.singletonList(0));
        reject(()->TaskSession.backpackFluidChainLogistics(single,"single","world",Collections.emptyList()));
        System.out.println("FluidChainSessionTest: "+checks+" checks passed");
    }
    private static void flow(boolean fluid){
        TaskSession s=fresh(fluid);collect(s,"water",WATER,1000,0);s.finishBatch();
        check(s.stepIndex()==1&&s.productCarriers().containsKey(0),"节点切换保留真实上游满载容器");
        s=TaskSession.restore(s.checkpoint(),"world");ready(s);
        check(s.backpackItemOutput()!=fluid,"当前下游按真实产物单位识别");
        TaskSession.Pending p=s.beginFluid(TaskSession.Kind.FLUID_FEED,"feed",WATER,1000,0);
        check(TaskSession.restore(s.checkpoint(),"world").state()==TaskSession.State.NEEDS_CONFIRMATION,"跨节点投入pending恢复不重发");
        check(!s.confirmFluid(p.actionId,p.generation+1,1000),"错误代次不释放产物");
        check(s.confirmFluid(p.actionId,p.generation,1000)&&s.productCarriers().isEmpty(),"精确确认后释放上游产物槽为原空容器");
        if(fluid){collect(s,"steam",STEAM,1000,0);}else{TaskSession.Pending output=s.begin(TaskSession.Kind.COLLECT,"product",1,0);check(s.confirm(output.actionId,output.generation,1),"下游物品按件收货");}
        s.finishBatch();
        check(s.state()==TaskSession.State.COMPLETED&&TaskSession.restore(s.checkpoint(),"world").stepIndex()==2,"完整两节点日志严格恢复");
        check(s.productCarriers().size()==(fluid?1:0),"最终流体产物保留，物品不造满载槽");
    }
    private static void collect(TaskSession s,String id,String identity,int amount,int slot){TaskSession.Pending p=s.beginFluid(TaskSession.Kind.FLUID_COLLECT,id,identity,amount,slot);check(s.confirmFluid(p.actionId,p.generation,amount),"精确产物收货");}
    private static TaskSession fresh(boolean fluid){TaskSession s=TaskSession.backpackFluidChainLogistics(plan(fluid,1000),"chain","world",Collections.emptyList());s.start();ready(s);return s;}
    private static void ready(TaskSession s){check(s.approvePrecheck(s.generation(),s.taskId,s.plan.snapshotId,"world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR),"节点完整预检");s.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);}
    private static ExecutionPlan plan(boolean fluid,long source){return ExecutionPlan.compile("chain",Arrays.asList(node(0,WATER,source,1000,Collections.emptyMap(),Collections.emptyList(),ExecutionPlan.OutputKind.FLUID_MB),node(1,fluid?STEAM:"product",fluid?1000:1,fluid?1000:1,Collections.singletonMap(WATER,1000L),Collections.singletonList(0),fluid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT)),Collections.singletonList(1));}
    private static ExecutionPlan.Node node(int id,String output,long target,long yield,Map<String,Long> fluids,java.util.List<Integer> deps,ExecutionPlan.OutputKind kind){return new ExecutionPlan.Node(id,"recipe"+id,output,target,yield,Collections.emptyMap(),Collections.emptyMap(),fluids,deps,true,kind);}
    private static long version(TaskSession s){return ((Number)s.checkpoint().get("schemaVersion")).longValue();}
    private static void check(boolean value,String why){if(!value){throw new AssertionError(why);}checks++;}
    private static void reject(Runnable run){try{run.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError("必须拒绝不符链路或数量");}
}
