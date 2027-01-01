package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 一个批次只投一次。端口锁一直持有至收齐及归还借用模具。 */
final class RemoteScheduleBatch {
    final RemoteMachine machine;
    private final RemoteOutputCheck beforeFeed;
    final RemoteCarrierRecovery carriers=new RemoteCarrierRecovery();
    private final RemoteBatchPickup pickup=new RemoteBatchPickup();
    final String machineName;
    private final Set<String> locks=new HashSet<>();
    private final ArrayDeque<RemoteOp> feed=new ArrayDeque<>(),returns=new ArrayDeque<>();
    private final List<RemoteOp> molds=new ArrayList<>();
    private int checkedMolds;
    private final ArrayDeque<RemoteOp> oldMolds=new ArrayDeque<>();
    private boolean oldMoldChecked;
    private final ArrayDeque<Output> outputs=new ArrayDeque<>();
    private final Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
    private final RemoteScheduleStock stock;
    final ExecutionPlan plan;
    final Job job;
    final SerialRecipePlan.Result actual;
    private final SerialRecipePlan.Batch batch;
    TaskMonitor monitor;
    private final ExecutionPlan.Node recipe;
    private String displayName;
    private boolean ready=true,collecting,fed;
    private int polls;
    private long retryAt;

    private static final class Output {
        final List<Endpoint> items;
        final List<Address> fluids;
        final String id;
        final List<String> identities;
        int cursor;
        long remaining,collectible=-1;
        boolean retryGrowth,optional;
        final String nodeId;
        Output(List<Endpoint> items,List<Address> fluids,String id,long amount,String nodeId){
            this(items,fluids,Collections.singletonList(id),amount,nodeId);
        }
        Output(List<Endpoint> items,List<Address> fluids,List<String> identities,long amount,String nodeId){
            this.nodeId=nodeId;
            this.items=items.size()>1?new ArrayList<>(items):items;
            this.fluids=fluids.size()>1?new ArrayList<>(fluids):fluids;
            this.identities=identities;this.id=identities.get(0);remaining=amount;
            if(items.isEmpty()&&fluids.isEmpty()){throw new IllegalStateException("共用收货没有可用端口");}
        }
        RemoteOp next(RemoteScheduleStock stock){
            // 一轮只在起点重排同一收货池，保持槽内候选顺序和读液、抽液的端口一致。
            if(cursor==0&&collectible<0&&!retryGrowth){
                if(items.size()>1){items.sort(java.util.Comparator.comparingDouble(stock::distance));}
                if(fluids.size()>1){fluids.sort(java.util.Comparator.comparingDouble(stock::distance));}
            }
            int index=cursor/identities.size();
            String identity=identities.get(cursor%identities.size());
            if(!items.isEmpty()){return new RemoteOp(Kind.COLLECT,items.get(index),null,identity,Math.max(64,remaining),null).forNode(nodeId);}
            Address at=fluids.get(index);
            if(collectible<0){return new RemoteOp(Kind.READ,null,at,null,0,null).forNode(nodeId);}
            // 只读盘点不发布拒抽的液体。零库存仍由服务端区分暂空和拒绝抽取。
            return new RemoteOp(Kind.FLUID_COLLECT,null,at,identity,collectible==0?remaining:collectible,null).forNode(nodeId);
        }
        boolean advance(){
            int endpoints=items.size()+fluids.size(),total=endpoints*identities.size();
            // 候选产物先换身份，再在下一轮换接口。否则第一个槽位的缺料会重复检查同一身份。
            cursor=(cursor+1)%total;
            return cursor==0;
        }
    }

    RemoteScheduleBatch(Job job,SerialRecipePlan.Batch batch,WorkbenchSelection bench,RemoteScheduleStock stock,
            SerialRecipePlan.Result actual,Map<String,Long> available,Map<String,String> selectedMolds){
        this.stock=stock;this.plan=job.plan;this.job=job;this.batch=batch;this.actual=actual;
        recipe=SerialRecipeConfiguration.recipe(job.plan,batch.recipeNodeId);
        machine=new RemoteMachine(job.route,batch,recipe,actual,stock);
        machineName=SerialRouteWorldPort.machineName(job.route.recipes.group(recipe.id));
        Map<String,ArrayDeque<RemoteOp>> setups=new LinkedHashMap<>();
        for(Binding binding:job.route.catalystBindings){
            if(binding.recipeNodeId!=recipe.id){continue;}
            binding.catalystSlots.forEach((bound,at)->{
                lock(at);
                String setup=binding.setup==null?binding.inputs.get(0):binding.setup;
                long amount=recipe.catalysts.get(bound);
                Stack previous=stock.at(at);
                if(previous==null){throw new IllegalStateException("模具槽尚未核实 "+place(at));}
                List<String> candidates=binding.candidates(recipe,bound);
                int installed=previous.count;
                if(installed>0&&!candidates.contains(previous.item)){
                    Endpoint original=stock.moldReturn(at,previous.item);
                    RemoteOp prior=new RemoteOp(Kind.RETURN,original,null,previous.item,installed,null).forNode(setup);
                    prior.inputCleanup=true;
                    oldMolds.add(prior);
                    installed=0;
                }
                String selected=installed>=amount?previous.item:selectedMolds==null?null:selectedMolds.get(bound);
                if(selected==null||!candidates.contains(selected)||installed>0&&!selected.equals(previous.item)){
                    throw new IllegalStateException("模具分配尚未核实 "+place(at));
                }
                // 预装只抵扣当前槽。临投复核和收货后取回都按完整配方量，超额仍留在机器。
                RemoteOp mold=new RemoteOp(Kind.RETURN,at,null,selected,amount,null).forNode(setup);
                molds.add(mold);
                returns.add(mold);
                long missing=amount-installed;
                if(missing<=0){return;}
                items.merge(selected,missing,Math::addExact);
                RemoteOp install=new RemoteOp(Kind.INSTALL,at,null,selected,missing,null).forNode(setup);
                install.installed=installed;
                setups.computeIfAbsent(setup,key->new ArrayDeque<>()).add(install);
            });
        }
        for(Node n:batch.nodes){
            ArrayDeque<RemoteOp> setup=setups.remove(n.id);
            if(setup!=null){feed.addAll(setup);}
            if(n.item!=null){lock(n.item);}
            if(n.fluid!=null){lock(n.fluid);}
            if(n.kind.circuit()){
                feed.add(new RemoteOp(Kind.CIRCUIT,n.item,null,null,n.amount,null).forNode(n.id));
            }else if(n.kind.input()){
                long credit=n.kind.fluid()&&n.identity.equals(actual.inputFluidIdentities.get(n.id))?
                        Math.min(n.amount,actual.inputFluidCredits.getOrDefault(n.id,0L)):0;
                long amount=n.amount-credit;
                if(amount==0){continue;}
                (n.kind.fluid()?fluids:items).merge(n.identity,amount,Math::addExact);
                feed.add((n.kind.fluid()?new RemoteOp(Kind.FLUID_FEED,null,n.fluid,n.identity,amount,null):
                        itemFeed(n,amount,batch.recipeNodeId,job.route.recipes)).forNode(n.id));
            }else if(n.kind.craft()){
                if(bench==null||!recipe.recipeKey.equals(bench.recipeKey)){throw new IllegalStateException("工作台配方原生九格未核实");}
                RemoteOp op=new RemoteOp(Kind.CRAFT,n.item,null,recipe.output,1,bench).forNode(n.id);
                op.craft=new RemoteCraft(bench,actual.runs.get(recipe.id),actual.recipeItems.get(recipe.id),available,stock.carried());
                for(int cell=0;cell<bench.grid.size();cell++){
                    if(bench.grid.get(cell)==null){continue;}
                    String id=op.craft.grid.get(cell);
                    if(id==null){ready=false;}else{items.merge(id,1L,Math::addExact);}
                }
                feed.add(op);
            }else if(n.kind.collection()){
                n.collection.itemSlots.forEach(this::lock);n.collection.fluidPorts.forEach(this::lock);
                Set<String> pool=new LinkedHashSet<>();
                if(recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&recipe.verifiedOutputAlternatives.size()>1
                        &&n.collection.fluidPorts.isEmpty()){
                    for(SerialRoute.Resource resource:n.collection.resources){
                        if(!resource.fluid){pool.add(resource.identity);}
                    }
                    // NEI 可选产物由同一收货槽承载。配置中的一个已选身份不能丢掉其它合法候选。
                    if(!pool.isEmpty()&&RecipeOutputSources.candidates(job.plan,job.route,n,recipe.output).size()>1
                            &&recipe.verifiedOutputAlternatives.containsAll(pool)){
                        pool.clear();pool.addAll(recipe.verifiedOutputAlternatives);
                    }else{pool.clear();}
                }
                if(!pool.isEmpty()){
                    long amount=n.collection.resources.get(0).amount;
                    List<String> ordered=new ArrayList<>();
                    for(String identity:recipe.verifiedOutputAlternatives){if(pool.contains(identity)){ordered.add(identity);}}
                    outputs.add(new Output(n.collection.itemSlots,Collections.emptyList(),
                            ordered,required(batch,n,recipe.output,amount),n.id));
                }else{
                    for(SerialRoute.Resource resource:n.collection.resources){
                        outputs.add(new Output(resource.fluid?Collections.emptyList():n.collection.itemSlots,
                                resource.fluid?n.collection.fluidPorts:Collections.emptyList(),resource.identity,
                                required(batch,n,resource.identity,resource.amount),n.id));
                    }
                }
            }else if(!n.kind.catalyst()){
                outputs.add(new Output(n.item==null?Collections.emptyList():Collections.singletonList(n.item),
                        n.fluid==null?Collections.emptyList():Collections.singletonList(n.fluid),
                        n.kind==SerialRoute.Kind.ITEM_OUTPUT?RecipeOutputSources.candidates(job.plan,job.route,n,n.identity):
                                Collections.singletonList(n.identity),
                        required(batch,n,n.identity,n.pickupThreshold()),n.id));
            }
        }
        beforeFeed=feed.stream().anyMatch(op->op.kind==Kind.FEED||op.kind==Kind.FLUID_FEED)?
                new RemoteOutputCheck(job,batch,stock,fluids):null;
        if(!setups.isEmpty()){throw new IllegalStateException("模具安装步骤不在本次投料范围");}
    }

    /** 与单人投料一致，仅冻结当前树、路线节点和物理输入槽中等用量的消耗候选。 */
    static RemoteOp itemFeed(Node node,long amount,int recipeId,SerialRecipeConfiguration config){
        if(config!=null){
            for(SerialRecipeConfiguration.SlotCandidates slot:config.slotCandidates){
                if(slot.recipeNodeId!=recipeId||!slot.input||slot.fluid||!slot.routeNodeId.equals(node.id)
                        ||!slot.item.sameInventorySlot(node.item)){continue;}
                for(SerialRecipeConfiguration.Candidate selected:slot.candidates){
                    if(!selected.consumed||!selected.identity.equals(node.identity)){continue;}
                    List<String> permitted=new ArrayList<>();
                    for(SerialRecipeConfiguration.Candidate other:slot.candidates){
                        if(other.consumed&&other.amount==selected.amount){permitted.add(other.identity);}
                    }
                    return new RemoteOp(node.item,node.identity,amount,permitted);
                }
            }
        }
        return new RemoteOp(Kind.FEED,node.item,null,node.identity,amount,null);
    }

    // 仅主树已需的正常批次才可能顺带掉落副产物。收完保证产物后只核对一次已配置的收货范围。
    void incidental(SerialRecipePlan.Batch batch,List<SerialRecipePlan.Missing> missing){
        Map<String,Endpoint> ports=new LinkedHashMap<>();
        for(Node node:batch.nodes){
            if(node.kind==SerialRoute.Kind.ITEM_OUTPUT){ports.putIfAbsent(node.item.stockSlotId(),node.item);}
            if(node.kind.collection()){
                for(Endpoint slot:node.collection.itemSlots){ports.putIfAbsent(slot.stockSlotId(),slot);}
            }
        }
        if(ports.isEmpty()){return;}
        Set<String> checked=new HashSet<>();
        for(SerialRecipePlan.Missing need:missing){
            if(need.fluid||!recipe.optionalItemsPerRun.containsKey(need.identity)||!checked.add(need.identity)){continue;}
            Output extra=new Output(new ArrayList<>(ports.values()),Collections.emptyList(),need.identity,need.amount,null);
            extra.optional=true;
            outputs.add(extra);
        }
    }

    private long required(SerialRecipePlan.Batch batch,Node n,String identity,long count){
        return n.id.equals(batch.chanceCollectionId)&&recipe.output.equals(identity)?batch.guaranteedPrimaryItems:count;
    }
    private static String place(Endpoint at){return "("+at.x+","+at.y+","+at.z+") 槽 "+at.slot;}
    private void lock(Endpoint at){locks.add(at.x+","+at.y+","+at.z);}
    private void lock(Address at){locks.add(at.x+","+at.y+","+at.z);}
    void reserveOutputs(ChainStock ledger){
        if(beforeFeed!=null){beforeFeed.reserve(ledger);}
    }
    void authorizeInputs(Job job,ChainStock ledger){
        stock.displaced.authorize(job,ledger,machine.scope);
        machine.scope.displaced.values().forEach(source->lock(source.at));
    }
    boolean conflicts(RemoteScheduleBatch other){
        return batch.nodes.stream().anyMatch(n->n.kind.craft())||!Collections.disjoint(locks,other.locks);
    }
    boolean available(Map<String,Long> physicalItems,Map<String,Long> physicalFluids){
        return ready&&enough(physicalItems,items)&&enough(physicalFluids,fluids);
    }
    private static boolean enough(Map<String,Long> actual,Map<String,Long> need){
        for(Map.Entry<String,Long> entry:need.entrySet()){
            if(actual.getOrDefault(entry.getKey(),0L)<entry.getValue()){return false;}
        }
        return true;
    }
    // 只重算本轮已核验的库存，不追加走访。部分取料或投料后，后续任何一种材料不足都应立即停下。
    private void requireRemaining(){
        stock.requireEnough(items,fluids);
    }
    SerialRecipePlan.Batch plannedBatch(){return batch;}
    boolean collecting(){return collecting;}
    boolean fed(){return fed;}
    boolean waitingReturn(){return collecting&&outputs.isEmpty()&&!returns.isEmpty();}
    RemoteFailure shortage(RemoteScheduleStock.Shortage shortage){
        String step=null;
        for(RemoteOp candidate:feed){
            if(candidate.kind!=Kind.CRAFT&&candidate.kind!=Kind.CIRCUIT
                    &&shortage.identity.equals(candidate.identity)&&shortage.fluid==(candidate.kind==Kind.FLUID_FEED)){
                if(step!=null&&!step.equals(candidate.routeNodeId())){step=null;break;}
                step=candidate.routeNodeId();
            }
        }
        return new RemoteFailure(job,recipe.id,step,"复核当前批次库存","核对材料",null,null);
    }
    RemoteFailure failure(RemoteOp op,String stage,String action){
        return new RemoteFailure(job,recipe.id,op==null?null:op.routeNodeId(),stage,
                op==null?action:op.failureAction(),op,this);
    }
    boolean done(){return collecting&&outputs.isEmpty()&&returns.isEmpty();}
    String label(){
        if(displayName==null){displayName=GameDisplayNames.resource(recipe.output).name;}
        return displayName;
    }
    // 全链保留量约束实际消耗，不要求后续机器投入始终留在背包。已经暂存的物品仍计入
    // stock.items()，下次轮到该节点时 choose 会按当时的背包缺量从原授权仓位取回。
    Map<String,Long> spaceHolds(RemoteOp next,Map<String,Long> held){
        RemoteOp current=feed.peek();
        if(next==null||current==null||held.isEmpty()
                ||current.kind!=Kind.FEED&&current.kind!=Kind.FLUID_FEED
                ||next.kind!=Kind.TAKE&&next.kind!=Kind.FLUID_TAKE&&next.kind!=Kind.FLUID_FEED){
            return held;
        }
        Map<String,Long> protectedItems=new LinkedHashMap<>(held);
        for(RemoteOp later:feed){
            if(later==current||later.kind!=Kind.FEED||later.identity.equals(current.identity)){continue;}
            protectedItems.computeIfPresent(later.identity,(key,total)->total>later.amount?total-later.amount:null);
        }
        return protectedItems;
    }
    RemoteOp next(long tick,Map<String,Long> held){
        if(machine.cleanup()!=null){
            RemoteOp cleanup=machine.cleanup();
            if(cleanup.fluid!=null){cleanup.reservedItems=stock.protectedBag(held);}
            return cleanup;
        }
        if(!oldMolds.isEmpty()){
            RemoteOp prior=oldMolds.getFirst();
            if(oldMoldChecked){return prior;}
            Endpoint at=prior.item;
            return new RemoteOp(Collections.singletonMap(at.slot,at),Collections.singleton(at.stockSlotId())).forNode(prior.routeNodeId());
        }
        Endpoint clear=machine.nextCircuit();
        if(clear!=null){return new RemoteOp(Kind.CIRCUIT,clear,null,null,-1,null);}
        RemoteOp op=beforeFeed==null||!machine.entered()?null:beforeFeed.next();
        if(op==null){op=choose(tick,held);}
        if(op!=null&&op.fluid!=null&&op.write()){op.reservedItems=stock.protectedBag(held);}
        return op;
    }
    private RemoteOp choose(long tick,Map<String,Long> held){
        if(!collecting){
            if(!feed.isEmpty()){
                RemoteOp op=feed.peek();
                RemoteOp trip=pickup.next(op,batch,feed,stock,held,machine.scope);
                if(trip!=null){return trip;}
                if(op.kind==Kind.CRAFT){
                    Map<String,Long> bag=stock.carried();
                    for(Map.Entry<String,Long> entry:items.entrySet()){
                        long left=entry.getValue()-bag.getOrDefault(entry.getKey(),0L);
                        if(left>0){return stock.take(entry.getKey(),false,left).forNode(op.routeNodeId());}
                    }
                }else if(op.kind!=Kind.CIRCUIT){
                    boolean fluid=op.kind==Kind.FLUID_FEED;
                    Map<String,Long> bag=stock.carried();
                    if(fluid){stock.protectedBag(held).forEach((id,count)->bag.compute(id,(key,n)->Math.subtractExact(n,count)));}
                    long left=op.amount-(fluid?stock.fluids(bag,true):bag).getOrDefault(op.identity,0L);
                    if(left>0){return stock.take(op.identity,fluid,left,held,machine.scope).forNode(op.routeNodeId());}
                }
                // 取齐实际原料后再到站复核模具。包括预装和本轮借用的模具，不把输入槽当作来源。
                if((op.kind==Kind.FEED||op.kind==Kind.FLUID_FEED)&&checkedMolds<molds.size()){
                    Endpoint at=molds.get(checkedMolds).item;
                    return new RemoteOp(Collections.singletonMap(at.slot,at),Collections.singleton(at.stockSlotId()),true)
                            .forNode(molds.get(checkedMolds).routeNodeId());
                }
                return op;
            }
            collecting=true;
        }
        if(outputs.isEmpty()){return returns.peek();}
        if(tick<retryAt){return null;}
        return outputs.peek().next(stock);
    }
    void observedFeed(RemoteOp op,RemoteOp.Result result){
        if(op.feeds()&&result.moved>0){fed=true;}
    }
    void accept(RemoteOp op,RemoteOp.Result result,long tick){
        if(op.kind==Kind.CIRCUIT&&op.amount<0){
            if(result.moved!=1){throw new IllegalStateException("清空电路未确认");}
            if(monitor!=null){monitor.circuitCleared(op.item);}
            return;
        }
        if(machine.cleaned(op,result)){return;}
        if(!oldMolds.isEmpty()){
            RemoteOp prior=oldMolds.getFirst();
            Stack seen=result.slots.get(prior.item.slot);
            if(!oldMoldChecked){
                if(op.kind!=Kind.READ||!op.item.sameInventorySlot(prior.item)||op.item.side!=prior.item.side
                        ||seen==null||seen.count!=prior.amount||!prior.identity.equals(seen.item)){
                    throw new IllegalStateException("取回前旧模具已变化 "+place(prior.item));
                }
                oldMoldChecked=true;
            }else{
                if(op!=prior||result.moved!=prior.amount){throw new IllegalStateException("旧模具未按原数量取回");}
                stock.returnedMold(prior.item,seen);
                oldMolds.removeFirst();oldMoldChecked=false;
            }
            return;
        }
        if(beforeFeed!=null&&beforeFeed.accept(op,result)){return;}
        boolean wasCollecting=collecting;
        receive(op,result,tick);
        if(monitor==null){return;}
        if(op.kind==Kind.CRAFT){monitor.collected(recipe.output,false,recipe.outputPerRun);}
        else if(!wasCollecting&&collecting){monitor.fed(batch,recipe);}
        if(done()){monitor.batch(batch.runs,false);}
    }
    private void receive(RemoteOp op,RemoteOp.Result result,long tick){
        if(result.unavailable!=null){throw new IllegalStateException(RemoteScheduleStock.where(op)+" "+result.unavailable);}
        if(op.kind==Kind.READ){
            if(op.fluid!=null){
                Output output=outputs.getFirst();
                // 配方门槛决定何时收齐。与单人一致，固定容量载体按本站同液可抽量试装。
                output.collectible=result.fluids.getOrDefault(output.id,0L);
                return;
            }
            RemoteOp mold=molds.get(checkedMolds);
            Stack seen=result.slots.get(mold.item.slot);
            if(!op.item.sameInventorySlot(mold.item)||seen==null||!mold.identity.equals(seen.item)||seen.count<mold.amount){
                throw new IllegalStateException("投料前模具已变化 "+place(mold.item));
            }
            checkedMolds++;
            return;
        }
        checkedMolds=0;
        if((op.kind==Kind.FLUID_COLLECT||op.kind==Kind.FLUID_TAKE)&&result.moved==0
                &&result.fluids.getOrDefault(op.identity,0L)>op.amount){
            // 只在收液零写入且回执证实新产液时复核一次。取料不能因库存增加而扩大需求。
            if(op.kind==Kind.FLUID_TAKE||outputs.getFirst().retryGrowth){
                throw new IllegalStateException(RemoteScheduleStock.where(op)+" 没有能按请求数量搬运的载体或缺少返还空间");
            }
            Output output=outputs.getFirst();
            output.retryGrowth=true;output.collectible=-1;
            return;
        }
        if(op.kind==Kind.COLLECT||op.kind==Kind.FLUID_COLLECT){
            Output output=outputs.removeFirst();
            if(monitor!=null&&result.moved>0){
                monitor.collected(op.identity,op.kind==Kind.FLUID_COLLECT,result.moved,output.id);
            }
            output.collectible=-1;output.retryGrowth=false;
            output.remaining-=Math.min(output.remaining,result.moved);
            if(output.remaining>0){
                if(output.optional){
                    if(!output.advance()){outputs.addFirst(output);}
                }else if(result.moved==0){
                    boolean wrapped=output.advance();
                    if(wrapped){outputs.addLast(output);}else{outputs.addFirst(output);}
                    if(wrapped&&++polls>=outputs.size()){polls=0;retryAt=tick+20;}
                }else{outputs.addFirst(output);polls=0;}
            }
            return;
        }
        if(op.kind==Kind.CRAFT&&!op.craft.grid.equals(result.grid)){
            throw new IllegalStateException("工作台实际选材与本批分配不符");
        }
        if(result.moved==0){
            if(op.kind==Kind.TAKE||op.kind==Kind.FLUID_TAKE){requireRemaining();}
            if(op.kind==Kind.TAKE&&stock.canReselect(op,result)){return;}
            throw new IllegalStateException(RemoteScheduleStock.where(op)+" 未取到预期材料 "+GameDisplayNames.resource(op.identity).name);
        }
        if(op.kind==Kind.TAKE||op.kind==Kind.FLUID_TAKE){requireRemaining();return;}
        ArrayDeque<RemoteOp> queue=op.kind==Kind.RETURN?returns:feed;
        if(queue.removeFirst()!=op){throw new IllegalStateException("回执与当前批次动作不符");}
        if(op.kind==Kind.FEED||op.kind==Kind.FLUID_FEED){pickup.fed();}
        if(op.kind!=Kind.CIRCUIT&&op.kind!=Kind.CRAFT&&result.moved<op.amount){
            queue.addFirst(op.withAmount(op.amount-result.moved));
        }
        if(feed.isEmpty()){collecting=true;return;}
        if(op.kind==Kind.INSTALL||op.kind==Kind.FEED||op.kind==Kind.FLUID_FEED){
            Map<String,Long> need=op.kind==Kind.FLUID_FEED?fluids:items;
            long remaining=need.get(op.identity)-result.moved;
            if(remaining<0){throw new IllegalStateException("本批回执超过剩余用量");}
            if(remaining==0){need.remove(op.identity);}else{need.put(op.identity,remaining);}
        }
        requireRemaining();
    }
}
