package org.betterautosteve.client;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.network.RemoteProtocol.Snapshot;
import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.task.SupplyLink;

/** 联机调度只接收已核实的窗口回执。未收齐的批次保留在队列中，不能再次参与投料规划。 */
final class RemoteSchedule {
    private final Job root;
    private final List<Job> jobs;
    private final Map<String,List<SupplyLink>> selections;
    private final Map<Integer,Long> incidentalRunsLeft=new LinkedHashMap<>();
    private final Map<String,Long> goals=new LinkedHashMap<>();
    private final boolean fluidGoals;
    final RemoteScheduleStock stock;
    private final Map<String,Map<SupplyLink,Job>> links;
    private final Map<String,List<WorkbenchSelection>> choices;
    private final ArrayDeque<RemoteScheduleBatch> ready=new ArrayDeque<>(),waiting=new ArrayDeque<>();
    private RemoteScheduleBatch current;
    private RemoteScheduleBatch finishing;
    private boolean guardMachines;
    private long retryMachine;
    private String waitingForMachine;
    void requireServerGuards(){guardMachines=true;}
    RemoteMachine machine(){return current.machine;}
    RemoteOp approach(){return current==null?null:current.machine.approach();}
    String machineName(){return current==null?"":current.machineName;}
    RemoteOp.Result circuitReceipt(){
        return new RemoteOp.Result(stock.bag,java.util.Collections.emptyMap(),java.util.Collections.emptyMap(),
                java.util.Collections.emptyMap(),1,null);
    }
    private RemoteTaskMonitor monitor;
    void monitor(RemoteTaskMonitor value){monitor=value;}
    private RemoteSchedulePlan plan;
    private RemoteFailure failure;
    private String stage="核对仓储和输出端口";
    private RemoteOp pending;
    private long tick;
    private boolean done,blocked,planned;
    private String status="核对联机仓储和输出端口";

    RemoteSchedule(List<Job> jobs,Map<String,Map<SupplyLink,Job>> links,Map<String,List<WorkbenchSelection>> choices){
        this(jobs,links,choices,java.util.Collections.emptyMap());
    }
    RemoteSchedule(List<Job> jobs,Map<String,Map<SupplyLink,Job>> links,Map<String,List<WorkbenchSelection>> choices,
            Map<String,List<SupplyLink>> selections){
        this.selections=selections;
        if(jobs.isEmpty()){throw new IllegalArgumentException("没有联机主任务");}
        this.jobs=new java.util.ArrayList<>(jobs);
        root=jobs.get(0);
        stock=new RemoteScheduleStock(jobs);
        this.links=links;this.choices=choices;
        // 与单人一致，只对纯物品或纯流体目标提前结束。混合目标必须完整试算，防止整件与内含液量双算。
        boolean items=false,fluids=false;
        if(root.plan.stockOnlyTargets.isEmpty()){
            for(ExecutionPlan.Step step:root.plan.treeSteps){
                if(!root.plan.treeRoots.contains(step.node.id)||step.node.target<=0){continue;}
                if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){fluids=true;}else{items=true;}
                goals.merge(step.node.output,step.node.target,Math::addExact);
            }
        }
        fluidGoals=fluids;
        if(items&&fluids){goals.clear();}
        if(!goals.isEmpty()&&stock.visits.size()>1){stock.visits.addFirst(new RemoteOp(RemoteOp.Kind.BAG,null,null,null,0,null));}
    }
    private void checkGoal(RemoteOp.Result result){
        if(goals.isEmpty()||stock.incomplete()){return;}
        boolean bag=pending.kind==RemoteOp.Kind.BAG;
        if(!bag&&(stock.visits.size()<=1||(fluidGoals
                ?result.fluids.keySet().stream().noneMatch(goals::containsKey)
                    &&result.contents.values().stream().noneMatch(content->goals.containsKey(content.identity))
                :result.slots.values().stream().noneMatch(stack->goals.containsKey(stack.item))))){return;}
        Map<String,Long> items=stock.items();
        Map<String,Long> totals=fluidGoals?stock.fluids(items,false,root):items;
        for(Map.Entry<String,Long> goal:goals.entrySet()){
            if(totals.getOrDefault(goal.getKey(),0L)<goal.getValue()){return;}
        }
        // 走访期间背包可能改变，只有最新背包回执才能判定目标已满足。
        if(bag){
            done=true;status="目标已满足";
            if(monitor!=null){monitor.satisfied(stock);}
        }
        else{stock.visits.addFirst(new RemoteOp(RemoteOp.Kind.BAG,null,null,null,0,null));}
    }
    boolean initialStockReady(){return !blocked&&!done&&plan==null&&pending==null&&stock.visits.isEmpty();}
    RemoteReportStock reportStock(){
        if(!initialStockReady()){throw new IllegalStateException("盘点尚未结束或已进入执行");}
        return new RemoteReportStock(stock,choices);
    }
    int survey(){return stock.survey(pending);}
    boolean skipInvalidStore(RemoteOp op,Snapshot receipt){
        if(blocked||done||plan!=null||current!=null||op==null||pending!=op||op.kind!=RemoteOp.Kind.READ
                ||receipt.status!=Snapshot.INVALID_STORE||receipt.nativeCleanup||!receipt.rows.isEmpty()
                ||!receipt.fluids.isEmpty()||receipt.reason==null||receipt.reason.isEmpty()
                ||!stock.skipInvalidStore(op,receipt.reason)){return false;}
        pending=null;
        return true;
    }
    // 仅由未派发、无在途回执且已松键的导航分支调用。移除不可达仓储后复核全链，不推进原动作。
    boolean skipUnreachable(RemoteOp op){
        if(blocked||done||op==null||pending!=op||current==null||plan==null||!stock.skipUnreachable(op)){return false;}
        try{
            if(op.kind==RemoteOp.Kind.STOW){stock.backpack.skipStore();}
            if(op.borrow!=null){current.carriers.skip(op);}
            confirmPlan(op,new RemoteOp.Result(stock.bag,java.util.Collections.emptyMap(),
                    java.util.Collections.emptyMap(),java.util.Collections.emptyMap(),0,null));
            pending=null;
            return true;
        }catch(RuntimeException failure){blocked=true;throw failure;}
    }
    boolean auditing(RemoteOp op){
        return stock.backpack.auditing(op)||current!=null&&current.carriers.auditing(op);
    }
    boolean done(){return done;}
    String status(){return status;}
    RemoteFailure failure(RemoteOp op){
        if(failure!=null){return failure;}
        if(current!=null){return current.failure(op,stage,stage);}
        if(finishing!=null&&op==null){return finishing.failure(null,stage,stage);}
        if(op!=null&&stock.boundRead(op)&&(op.item==null||op.readSlots.size()==1)){
            RemoteFailure bound=boundReadFailure(op);
            if(bound!=null){return bound;}
        }
        return new RemoteFailure(root,-1,null,stage,op==null?stage:op.failureAction(),op,null);
    }
    private RemoteFailure boundReadFailure(RemoteOp op){
        Job tree=null;
        int recipeId=-1;
        String step=null;
        // 同一物理盘点请求可能同时服务多条路线。只定位所有已匹配读槽都指向的位置。
        for(Job job:jobs){
            if(job.route.recipes==null){continue;}
            for(org.betterautosteve.task.SerialRoute.Node node:job.route.nodes){
                if(!op.matchesSurveyNode(node)){continue;}
                org.betterautosteve.task.SerialRecipeConfiguration.Group group=job.route.recipes.groupFor(node.id);
                int matched=group==null?-1:group.recipeNodeId;
                if(tree!=null&&(!tree.scope.equals(job.scope)||recipeId!=matched)){return null;}
                step=tree==null?node.id:java.util.Objects.equals(step,node.id)?step:null;
                recipeId=matched;tree=job;
            }
        }
        return tree==null?null:new RemoteFailure(tree,recipeId,step,stage,op.failureAction(),op,null);
    }

    RemoteOp next(){
        if(done||blocked||pending!=null){return null;}
        tick++;
        try{
            if(finishing!=null){
                stage="确认机器收尾";
                if(!finishing.machine.finish()){status="正在核实本批机器收尾";return null;}
                if(stock.refreshInputs(finishing.machine.scope)){ready.clear();}
                finishing=null;retryMachine=0;
            }
            if(!stock.visits.isEmpty()){
                pending=stock.visits.removeFirst();
                stage=stock.refreshing(pending)?"刷新本轮库存":"核对仓储和输出端口";
                status="核对联机仓储和输出端口 · 剩余 "+(stock.visits.size()+1)+" 处";
                return pending;
            }
            if(current==null&&waiting.isEmpty()&&!planned){
                // 上一批已收齐，后续批次必须按新回执重算。旧候选失去实物时不能陷入等待零批次。
                ready.clear();
                stage="核算配方与本轮库存";
                plan=new RemoteSchedulePlan(stock,links,choices,selections);
                try{ready.addAll(plan.batches(root,incidentalRunsLeft));}
                catch(RuntimeException problem){failure=plan.failure();throw problem;}
                planned=true;
                if(ready.isEmpty()){
                    done=true;status="目标已满足";
                    if(monitor!=null){monitor.satisfied(stock);}
                    return null;
                }
                if(monitor!=null){monitor.planned(ready,stock);}
            }
            // 先完成当前批次投料。其它分支启动时必须扣除已移出仓库和背包的实物。
            int candidates=tick>=retryMachine&&!stock.backpack.parked()
                    &&waiting.stream().noneMatch(batch->batch.carriers.waiting())?ready.size():0;
            ArrayDeque<RemoteScheduleBatch> deferred=new ArrayDeque<>();
            while(current==null&&candidates-->0){
                RemoteScheduleBatch batch=ready.removeFirst();
                boolean conflicts=false;
                for(RemoteScheduleBatch inFlight:waiting){
                    if(batch.conflicts(inFlight)){conflicts=true;break;}
                }
                if(conflicts){deferred.addLast(batch);continue;}
                Map<String,Long> items=stock.items();
                if(batch.available(items,stock.fluids(items,false))){current=batch;}
                else{deferred.addLast(batch);}
            }
            ready.addAll(deferred);
            if(current!=null&&guardMachines){
                stage="核对机器端口与配方";
                status="正在核对机器端口和配方 · "+current.label();
                if(!current.machine.enter()){return null;}
                if(current.machine.conflict()){
                    waitingForMachine=current.machine.reason();
                    ready.addLast(current);current=null;retryMachine=tick+10;
                }else{waitingForMachine=null;}
            }
            if(current!=null){
                pending=nextAction();
                if(stock.backpack.waiting()){return waitingForSpace();}
                if(current.carriers.waiting()){return waitingForCarrier();}
                status=(current.collecting()?"收货 · ":"准备配方 · ")+current.label();
                if(pending==null){yieldBatch();}
                return pending;
            }
            for(int i=waiting.size();i>0;i--){
                current=waiting.removeFirst();
                if(!stock.backpack.resume(current,tick)){yieldBatch();continue;}
                pending=nextAction();
                if(stock.backpack.waiting()){return waitingForSpace();}
                if(current.carriers.waiting()){return waitingForCarrier();}
                if(pending!=null){status=(current.collecting()?"收货或归还模具 · ":"准备配方 · ")+current.label();return pending;}
                yieldBatch();
            }
            if(waiting.isEmpty()&&tick<retryMachine){status=waitingForMachine;return null;}
            if(waiting.isEmpty()){
                stage="核算下一批材料";
                throw new IllegalStateException("当前库存不足以启动下一批，未重复投料");
            }
            status=stock.backpack.parked()?stock.backpack.status():"等待 "+waiting.size()+" 个已投批次收货";
            return null;
        }catch(RuntimeException failure){blocked=true;throw failure;}
    }
    private RemoteOp waitingForCarrier(){
        status=current.carriers.status();
        // 载体需求、重查队列归当前批次所有。没有在途操作时可先收其它已投产物。
        if(pending==null&&!waiting.isEmpty()){yieldBatch();}
        return pending;
    }
    private RemoteOp waitingForSpace(){
        status=stock.backpack.status();
        // 取料和收货遇到缺位时，均可在没有在途动作后保锁让出。只轮询已启动批次，不回新批队列。
        if(pending==null&&!waiting.isEmpty()&&stock.backpack.park(current,tick)){yieldBatch();}
        return pending;
    }
    private RemoteOp nextAction(){
        stage=current.collecting()?"收货与归还催化剂":"准备配方批次";
        RemoteOp next=current.carriers.waiting()
                ?current.carriers.next(stock,tick,plan.heldItems(),plan.heldFluids()):current.next(tick,plan.heldItems());
        try{return stock.backpack.prepare(next,tick,current.spaceHolds(next,plan.heldItems()),plan.heldFluids());}
        catch(RuntimeException problem){failure=current.failure(next,stage,"核对背包空间");throw problem;}
    }
    private void confirmPlan(RemoteOp observed,RemoteOp.Result result){
        try{plan.confirm(observed,result);}
        catch(RuntimeException problem){
            // 已确认动作与整链预留校验是不同阶段。缺料可能来自另一分支。
            failure=new RemoteFailure(root,-1,null,"复核整链库存","核对材料",null);
            throw problem;
        }
    }
    void accept(RemoteOp.Result result){
        if(pending==null||blocked){throw new IllegalStateException("联机回执没有对应的待确认动作");}
        RemoteScheduleBatch owner=current;
        RemoteOp action=pending;
        try{
            if(owner!=null){owner.observedFeed(action,result);}
            // 未写入的缺位回执和独立合堆只刷新背包，不能据此清空罐、扣预留或推进原批次。
            boolean mismatch=pending.kind==RemoteOp.Kind.CRAFT&&pending.craft!=null&&pending.craft.mismatch(result);
            boolean bagOnly=result.noSpace||pending.kind==RemoteOp.Kind.MERGE||mismatch
                    ||result.need!=null||result.exchangeBefore!=null||result.borrowRejected;
            RemoteOp observed=bagOnly?new RemoteOp(RemoteOp.Kind.BAG,null,null,null,0,null):pending;
            stock.update(observed,result,auditing(pending));
            if(stock.backpack.accept(pending,result,tick)){
                confirmPlan(observed,result);
                pending=null;return;
            }
            if(current!=null&&current.carriers.accept(pending,result,tick)){
                confirmPlan(observed,result);
                pending=null;return;
            }
            if(mismatch){
                confirmPlan(observed,result);
                pending.craft.nextVariant(result);
                pending=null;return;
            }
            pending=stock.backpack.toBatch(pending);
            boolean finished=false;
            if(current==null&&plan==null&&!planned){checkGoal(result);}
            if(current!=null){
                // 确认零搬运也带回现场库存。先核全链预留，仍有足量实物才归为其它取料障碍。
                if(result.moved==0&&(pending.kind==RemoteOp.Kind.TAKE||pending.kind==RemoteOp.Kind.FLUID_TAKE)){
                    confirmPlan(pending,result);
                }
                current.accept(pending,result,tick);
                finished=current.done();
                if(current.collecting()){yieldBatch();}
                // 合成可能改变工具身份和容器。放弃旧分配，收齐已投批次后再按新背包计算。
                // 原罐实量也已随取回改变，兄弟批次不得继续使用先前的清理或取回额度。
                if(pending.kind==RemoteOp.Kind.CRAFT||pending.expectedInputAmount>0||pending.kind==RemoteOp.Kind.FLUID_CLEAR){ready.clear();}
                confirmPlan(pending,result);
            }
            pending=null;
            if(finished){planned=false;}
        }catch(RuntimeException problem){
            if(failure==null){
                failure=problem instanceof RemoteScheduleStock.Shortage&&owner!=null
                        ?owner.shortage((RemoteScheduleStock.Shortage)problem)
                        :owner==null?failure(action):owner.failure(action,"处理动作回执","核对动作结果");
            }
            blocked=true;throw problem;
        }
    }
    private void yieldBatch(){
        if(!current.done()){waiting.addLast(current);}
        else if(guardMachines){finishing=current;}
        current=null;
    }
}
