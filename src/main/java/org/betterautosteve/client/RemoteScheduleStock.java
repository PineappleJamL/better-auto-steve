package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.network.RemoteScope;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.task.CatalystRouteBindings.Stage;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 每轮只接纳本次核验的库存回执。库存去重按物理槽，实际操作仍带原绑定。 */
final class RemoteScheduleStock {
    final RemoteBackpack backpack;
    final ArrayDeque<RemoteOp> visits=new ArrayDeque<>();
    private final Map<String,Map<Integer,Endpoint>> views=new LinkedHashMap<>();
    private final Map<RemoteOp,Integer> surveys=new LinkedHashMap<>();
    int survey(RemoteOp op){return surveys.getOrDefault(op,0);}
    private final Map<String,Set<String>> machineSlots=new LinkedHashMap<>();
    private final Map<String,Endpoint> sources=new LinkedHashMap<>(),sharedStores=new LinkedHashMap<>();
    private final Set<String> fixedProof=new LinkedHashSet<>();
    private final Set<String> inaccessible=new LinkedHashSet<>();
    private final Set<String> invalidViews=new LinkedHashSet<>();
    private final Set<RemoteOp> storeReads=new LinkedHashSet<>();
    private final Set<RemoteOp> boundReads=new LinkedHashSet<>();
    boolean boundRead(RemoteOp op){return boundReads.contains(op)||refreshing(op);}
    private final Set<String> skippedStores=new LinkedHashSet<>();
    private final Map<String,RemoteOp> boundInputs=new LinkedHashMap<>();
    private final Set<RemoteOp> refreshing=new LinkedHashSet<>();
    private final Map<String,Address> tanks=new LinkedHashMap<>();
    private final Map<String,Set<String>> restricted=new LinkedHashMap<>();
    private final Map<String,Map<String,Long>> liquids=new LinkedHashMap<>();
    private final Map<String,Stack> observed=new LinkedHashMap<>();
    private final Map<String,List<Stage>> moldStages=new LinkedHashMap<>();
    private final Map<String,Endpoint> moldSlots=new LinkedHashMap<>();
    private final Map<String,Map<String,Endpoint>> savedMolds=new LinkedHashMap<>();
    private final String player;
    private Future<Map<String,Map<String,Endpoint>>> lookup;
    private Future<Map<String,Endpoint>> recheck;
    private RemoteOp checkedReturn;
    final RemoteDisplacedInputs displaced=new RemoteDisplacedInputs();
    boolean reservedInput(Address at,String id){return displaced.local(at,id);}
    final Map<String,Tank> inputs=new LinkedHashMap<>();
    final Set<String> emptyCarriers=new LinkedHashSet<>();
    final Map<String,Contents> contents=new LinkedHashMap<>();
    private final Map<String,Set<String>> failedOutputs=new LinkedHashMap<>();
    private final Set<String> failedItems=new LinkedHashSet<>(),failedFluids=new LinkedHashSet<>();
    List<Stack> bag=Collections.emptyList();

    // 位置只给本轮已授权的等价端口排序。实际到站和写前校验仍由各端独立执行。
    private double eyeX=Double.NaN,eyeY,eyeZ;
    void position(double x,double y,double z){eyeX=x;eyeY=y;eyeZ=z;}
    double distance(Endpoint at){return distance(at.x,at.y,at.z,at.doubleChestAxis);}
    double distance(Address at){return distance(at.x,at.y,at.z,0);}
    private double distance(int x,int y,int z,int axis){
        if(!Double.isFinite(eyeX+eyeY+eyeZ)){return 0;}
        double dx=Math.max(0,Math.max(x-eyeX,eyeX-x-(axis==1?2:1)));
        double dy=Math.max(0,Math.max(y-eyeY,eyeY-y-1));
        double dz=Math.max(0,Math.max(z-eyeZ,eyeZ-z-(axis==2?2:1)));
        return dx*dx+dy*dy+dz*dz;
    }

    RemoteScheduleStock(List<Job> jobs){
        player=jobs.isEmpty()?null:jobs.get(0).route.playerUuid;
        List<StationBindings> stations=new ArrayList<>();
        for(Job job:jobs){if(job.stations!=null){stations.add(job.stations);}}
        ChainStorage storage=new ChainStorage(stations,ChainStorageSearch.requiresCarriers(jobs));
        for(Job job:jobs){storage.excludeMachines(job.route);}
        List<Endpoint> destinations=new ArrayList<>();
        for(List<Endpoint> group:storage.items){
            for(Endpoint e:group){
                authorize(e,true);
                if(storage.canStoreAt(e)&&!e.hasDrawerSource()){destinations.add(e);}
            }
        }
        backpack=new RemoteBackpack(this,destinations);
        // 整仓按方块去重。旧绑定本身仅授权指定液种，不能遮住同址另有的整仓授权。
        Map<String,Address> stores=new LinkedHashMap<>();
        for(StationBindings saved:stations){
            for(Address at:saved.fluidStores()){stores.putIfAbsent(at.physicalOwnerId(),at);}
        }
        Set<String> required=new LinkedHashSet<>(stores.keySet());
        if(storage.inspectCarriers){
            for(StationBindings saved:stations){
                for(Endpoint container:saved.storageContainers){
                    Address at=storage.pendingAt(container);
                    if(at!=null){stores.putIfAbsent(at.physicalOwnerId(),at);}
                }
            }
        }
        Set<String> whole=new LinkedHashSet<>();
        for(Address at:stores.values()){tanks.put(fluidKey(at),at);whole.add(fluidKey(at));}
        storage.fluids.values().forEach(binding->{
            String owner=binding.address.physicalOwnerId();
            required.add(owner);
            if(!stores.containsKey(owner)){output(binding.address,binding.fluidIdentity);}
        });
        Map<String,RemoteOp> readInputs=boundInputs;
        Set<String> catalysts=new LinkedHashSet<>();
        for(Job job:jobs){
            displaced.include(job);
            RecipeOutputSources.visit(job.plan,job.route,this::machineOutput,(recipe,at,id)->output(at,id));
            for(SerialRoute.Node n:job.route.nodes){
                if(n.kind==SerialRoute.Kind.FLUID_INPUT){
                    readInputs.putIfAbsent(fluidKey(n.fluid)+"|"+n.identity,new RemoteOp(Kind.READ,null,n.fluid,n.identity,1,null));
                }
            }
            job.route.catalystBindings.forEach(binding->binding.catalystSlots.values().forEach(e->{
                authorize(e,false);catalysts.add(e.stockSlotId());moldSlots.putIfAbsent(e.stockSlotId(),e);
            }));
            if(!job.route.catalystBindings.isEmpty()&&job.route.playerUuid.equals(player)){
                for(Stage stage:new LinkedHashSet<>(SerialRecipeConfiguration.catalystStages(job.plan,job.route).values())){
                    for(Endpoint at:stage.binding.catalystSlots.values()){
                        moldStages.computeIfAbsent(at.stockSlotId(),k->new ArrayList<>()).add(stage);
                    }
                }
            }
        }
        // 即使另一条链接误把模具输入槽也标作来源，只读模具证据也不能转为提取授权。
        catalysts.forEach(sources::remove);
        // 同址连续核实，避免为探测普通容器再走一圈。整轮使用同一个实体罐去重表。
        for(Map<Integer,Endpoint> group:views.values()){
            Map<Integer,Endpoint> fixed=new LinkedHashMap<>(),automatic=new LinkedHashMap<>();
            group.forEach((slot,e)->{
                String key=e.stockSlotId();
                if(catalysts.contains(key)){automatic.put(slot,e);}
                else if(!machineSlots.containsKey(key)){fixed.put(slot,e);}
                else if(view(sources.get(key)).equals(view(e))){automatic.put(slot,sources.get(key));}
            });
            if(!fixed.isEmpty()){visits.add(new RemoteOp(fixed,catalysts));}
            if(!automatic.isEmpty()){
                RemoteOp read=new RemoteOp(automatic,catalysts,true);
                boundReads.add(read);visits.add(read);
            }
            Address pending=storage.pendingAt(group.values().iterator().next());
            Address at=pending==null?null:stores.remove(pending.physicalOwnerId());
            if(at!=null){survey(at,whole.size(),!required.contains(at.physicalOwnerId()));}
        }
        for(Address at:stores.values()){survey(at,whole.size(),!required.contains(at.physicalOwnerId()));}
        tanks.forEach((key,at)->{
            if(!whole.contains(key)){
                RemoteOp read=new RemoteOp(Kind.READ,null,at,null,0,null);
                boundReads.add(read);visits.add(read);
            }
        });
        // 只记本次盘点生成的独立仓储请求。机器、共址端口和执行阶段重读不能凭相同坐标跳过。
        for(RemoteOp op:visits){
            if(op.item!=null?storage.canStoreAt(op.item)&&!op.automaticItemSide&&op.catalystSlots.isEmpty()
                    :storage.canStoreAt(op.fluid)){storeReads.add(op);}
        }
        boundReads.addAll(readInputs.values());visits.addAll(readInputs.values());
        visits.add(new RemoteOp(Kind.BAG,null,null,null,0,null));
    }

    ArrayDeque<RemoteScope.Packet> scope(String world,int dimension,List<Job> jobs){
        RemoteScope scope=new RemoteScope(world,dimension);
        for(RemoteOp op:visits){
            if(op.item!=null){
                Port p=Port.item(op.item);
                for(int slot:op.readSlots){
                    scope.add(p,slot,op.catalystSlots.contains(slot)?RemoteScope.MOLD:
                            op.automaticItemSide?RemoteScope.OUTPUT:RemoteScope.STORE);
                }
            }else if(op.fluid!=null){
                scope.add(Port.fluid(op.fluid),0,op.identity==null?RemoteScope.FLUID:RemoteScope.INPUT);
            }
        }
        for(Endpoint at:sharedStores.values()){scope.add(Port.item(at),at.slot,RemoteScope.STORE);}
        for(Job job:jobs){
            for(SerialRoute.Node node:job.route.nodes){
                if(node.kind==SerialRoute.Kind.ITEM_INPUT){scope.add(Port.item(node.item),node.item.slot,RemoteScope.CLEANUP);}
                if(node.kind==SerialRoute.Kind.ITEM_OUTPUT){authorizeOutput(scope,node.item);}
                if(node.kind==SerialRoute.Kind.FLUID_OUTPUT){authorizeOutput(scope,node.fluid);}
                if(node.kind.collection()){
                    for(Endpoint at:node.collection.itemSlots){authorizeOutput(scope,at);}
                    for(Address at:node.collection.fluidPorts){authorizeOutput(scope,at);}
                }
            }
        }
        return scope.packets();
    }

    private static void authorizeOutput(RemoteScope scope,Endpoint at){
        scope.add(Port.item(at),at.slot,RemoteScope.OUTPUT);
        if(at.side<0||at.doubleChestAxis!=0){scope.add(Port.item(at),at.slot,RemoteScope.STORE);}
    }
    private static void authorizeOutput(RemoteScope scope,Address at){
        scope.add(Port.fluid(at),0,RemoteScope.FLUID);
        scope.add(Port.fluid(at),0,RemoteScope.BOUND_OUTPUT);
    }

    private void survey(Address at,int count,boolean optional){
        RemoteOp op=new RemoteOp(Kind.READ,null,at,null,0,null);
        visits.add(op);
        int flags=(surveys.isEmpty()?1:2)|(surveys.size()+1==count?4:0);
        surveys.put(op,optional?flags|RemoteProtocol.Query.OPTIONAL_FLUID:flags);
    }

    static String fluidKey(Address at){return at.physicalOwnerId()+":"+at.side;}

    private void output(Address at,String id){
        String key=fluidKey(at);
        if(tanks.putIfAbsent(key,at)==null||restricted.containsKey(key)){
            restricted.computeIfAbsent(key,k->new LinkedHashSet<>()).add(id);
        }
    }
    static String view(Endpoint at){
        return at.physicalInventoryId()+"|"+at.adapter+"|"+at.adapterVersion+"|"+at.inventorySlots+"|"+at.side;
    }
    Iterable<Endpoint> pickupStores(){return sources.values();}
    boolean inaccessible(Endpoint at){
        return inaccessible.contains(at.physicalInventoryId())||!invalidViews.isEmpty()&&invalidViews.contains(view(at));
    }
    boolean pickupStore(Endpoint at){
        String key=at.stockSlotId();
        return sources.containsKey(key)&&!machineSlots.containsKey(key)&&!moldSlots.containsKey(key)
                &&!inaccessible(at);
    }
    boolean skipInvalidStore(RemoteOp op,String reason){
        if(!storeReads.remove(op)){return false;}
        if(op.item!=null){invalidViews.add(view(op.item));}
        else if((survey(op)&RemoteProtocol.Query.OPTIONAL_FLUID)!=0){return true;}
        String kind=op.item!=null?"物品仓储":"流体仓储";
        skippedStores.add(kind+" ("+op.x()+","+op.y()+","+op.z()+") · "+reason);
        return true;
    }
    boolean skipUnreachable(RemoteOp op){
        if((op.kind!=Kind.TAKE&&op.kind!=Kind.STOW)||op.item==null||op.automaticItemSide||!pickupStore(op.item)){return false;}
        String owner=op.item.physicalInventoryId();
        if(!inaccessible.add(owner)){return false;}
        for(Endpoint at:sources.values()){
            if(owner.equals(at.physicalInventoryId())){observed.remove(at.stockSlotId());}
        }
        failedItems.add(where(op)+" 仓储无安全通路");
        return true;
    }
    boolean canReselect(RemoteOp op,RemoteOp.Result result){
        // 明确零写入且已核对原槽实物变化。不能将拒绝、无回执、原物仍在等情况当作可重试。
        if(op.kind!=Kind.TAKE||op.item==null||result.moved!=0||result.unavailable!=null
                ||result.bag.size()!=36||result.slots.size()!=1){return false;}
        Stack actual=result.slots.get(op.item.slot);
        return actual!=null&&!op.identity.equals(actual.item)&&at(op.item)==actual;
    }

    boolean refreshing(RemoteOp op){return refreshing.contains(op);}
    boolean refreshInputs(org.betterautosteve.task.RemoteMachineRoute scope){
        Set<String> owners=new LinkedHashSet<>();
        for(SerialRoute.Node node:scope.batch.nodes){
            if(node.kind==SerialRoute.Kind.FLUID_INPUT){owners.add(node.fluid.physicalOwnerId());}
        }
        if(owners.isEmpty()){return false;}
        // 只重读本批碰过的共用罐或留有抵扣记录的原罐。不能从收货成功推断原液已经消耗。
        owners.removeIf(owner->boundInputs.values().stream().filter(read->owner.equals(read.fluid.physicalOwnerId())).limit(2).count()<2
                &&scope.credits.keySet().stream().noneMatch(node->owner.equals(node.fluid.physicalOwnerId())));
        if(owners.isEmpty()){return false;}
        for(String owner:owners){displaced.invalidate(owner);}
        inputs.keySet().removeIf(key->owners.contains(key.substring(0,key.lastIndexOf(':'))));
        for(RemoteOp input:boundInputs.values()){
            if(!owners.contains(input.fluid.physicalOwnerId())){continue;}
            RemoteOp read=new RemoteOp(Kind.READ,null,input.fluid,input.identity,1,null);
            refreshing.add(read);visits.addLast(read);
        }
        return true;
    }
    private void machineOutput(Endpoint e,String identity){
        String key=e.stockSlotId();
        // 同槽先核机器输出。只有实物不匹配且另有仓储授权时，才需再按原仓储面核验。
        if(sources.containsKey(key)&&!machineSlots.containsKey(key)){
            sharedStores.put(key,sources.put(key,e));
        }
        machineSlots.computeIfAbsent(key,k->new LinkedHashSet<>()).add(identity);
        authorize(e,true);
    }
    private Stack source(Endpoint at){
        Stack stack=at(at);
        Set<String> allowed=machineSlots.get(at.stockSlotId());
        return stack==null||allowed!=null&&!allowed.contains(stack.item)&&!fixedProof.contains(at.stockSlotId())?null:stack;
    }
    private void authorize(Endpoint at,boolean source){
        views.computeIfAbsent(view(at),k->new LinkedHashMap<>()).putIfAbsent(at.slot,at);
        if(source){sources.putIfAbsent(at.stockSlotId(),at);}
    }

    static String where(RemoteOp op){
        return op.kind==Kind.BAG?"背包":"("+op.x()+","+op.y()+","+op.z()+")"+(op.item==null?" 流体接口":" 槽 "+op.item.slot);
    }
    void update(RemoteOp op,RemoteOp.Result result){update(op,result,backpack.auditing(op));}
    void update(RemoteOp op,RemoteOp.Result result,boolean audit){
        boolean initialStore=storeReads.remove(op);
        if(refreshing.remove(op)&&result.tank==null){throw new IllegalStateException("未确认收货后原输入罐余量");}
        if(result.unavailable!=null){
            String reason=where(op)+" "+result.unavailable;
            if(op.kind!=Kind.READ){throw new IllegalStateException(reason);}
            if(op.fluid!=null){failedFluids.add(reason);}
            else{
                Map<Integer,Endpoint> group=views.getOrDefault(view(op.item),Collections.emptyMap());
                for(int slot:op.readSlots){
                    Endpoint at=group.get(slot);
                    if(audit&&at!=null){observed.remove(at.stockSlotId());}
                    failedItem(at,reason);
                }
            }
            return;
        }
        if(op.kind!=Kind.READ||!result.bag.isEmpty()){bag=result.bag;}
        result.contents.forEach((item,liquid)->liquid.record(contents,item));
        emptyCarriers.addAll(result.emptyCarriers);
        // 已核准输入的回执只更新背包，不授予相同坐标新的仓储来源权限。
        if(op.inputCleanup||op.boundOutput){return;}
        if(op.item!=null){
            Map<Integer,Endpoint> fallback=new LinkedHashMap<>();
            for(Endpoint e:views.getOrDefault(view(op.item),Collections.emptyMap()).values()){
                if(op.kind==Kind.READ?!op.readSlots.contains(e.slot):e.slot!=op.item.slot){continue;}
                String key=e.stockSlotId();
                Stack stack=result.slots.get(e.slot);
                // 同一物理槽在多条已保存线路中可以使用不同面。初次盘点不能让后读覆盖矛盾的旧件证据。
                Stack earlier=observed.get(key);
                if(!visits.isEmpty()&&op.catalystSlots.contains(e.slot)&&earlier!=null&&stack!=null
                        &&(earlier.count!=stack.count||!java.util.Objects.equals(earlier.item,stack.item))){
                    throw new IllegalStateException("同一模具槽不同面的物品或数量已改变 "+where(op));
                }
                Endpoint fixed=sharedStores.get(key);
                if(!op.outputCleanup&&fixed!=null&&sources.containsKey(key)&&stack!=null&&op.kind==Kind.READ){
                    if(!op.automaticItemSide&&view(fixed).equals(view(op.item))){
                        fixedProof.add(key);
                    }else if(stack.count>0&&!machineSlots.get(key).contains(stack.item)){
                        fixedProof.remove(key);
                        fallback.put(e.slot,fixed);
                    }
                }
                if(stack!=null){
                    // 同一仓位可被多棵树以不同的历史布局授权。保留第一份有效回执所对应的真实端口。
                    if(initialStore&&earlier==null){sources.replace(key,e);}
                    observed.put(e.stockSlotId(),stack);
                }else if(op.kind==Kind.READ&&op.readSlots.contains(e.slot)){
                    failedItem(e,where(new RemoteOp(Kind.READ,e,null,null,0,null))+" 服务器未同步槽位");
                }else if(e.slot==op.item.slot&&(result.moved>0||op.kind==Kind.STOW)){
                    // 暂存被明确拒绝时，背包已复核，但原仓位不再有可用的实物证明。
                    observed.remove(e.stockSlotId());
                }
            }
            if(!fallback.isEmpty()){
                Map<String,Map<Integer,Endpoint>> grouped=new LinkedHashMap<>();
                fallback.forEach((slot,e)->grouped.computeIfAbsent(view(e),k->new LinkedHashMap<>()).put(slot,e));
                for(Map<Integer,Endpoint> group:grouped.values()){visits.addFirst(new RemoteOp(group));}
            }
        }else if(op.fluid!=null){
            String key=fluidKey(op.fluid);
            if(op.kind==Kind.FLUID_CLEAR||op.kind==Kind.FLUID_FEED||op.expectedInputAmount>0||op.kind==Kind.READ&&op.amount==1){
                if(op.kind==Kind.READ&&result.tank!=null){
                    Tank before=inputs.put(key,result.tank);
                    if(op.verifyDisplaced&&before==null){throw new IllegalStateException("缺少原绑定输入罐的盘点");}
                    if(before!=null&&(before.amountMb!=result.tank.amountMb||before.capacityMb!=result.tank.capacityMb
                            ||!java.util.Objects.equals(before.identity,result.tank.identity)||op.separateInput!=displaced.separate(op.fluid))){
                        throw new IllegalStateException("同面输入罐回执不一致");
                    }
                    displaced.observed(this,op,result.tank);
                }else{
                    displaced.moved(op,result.moved,inputs);
                    if(op.expectedInputAmount==0){inputs.keySet().removeIf(other->other.startsWith(op.fluid.physicalOwnerId()+":"));}
                }
            }else{
                Map<String,Long> allowed=new LinkedHashMap<>();
                result.fluids.forEach((id,count)->{
                    if(count>0&&(!restricted.containsKey(key)||restricted.get(key).contains(id))){allowed.put(id,count);}
                });
                if(op.kind!=Kind.READ){
                    String owner=op.fluid.physicalOwnerId()+":";
                    liquids.keySet().removeIf(other->other.startsWith(owner));
                }
                liquids.put(key,allowed);
            }
        }
    }

    // 仅回收旧件时查询同玩家、同维度、同物理槽的原授权。该证据不能增加仓储或本配方候选。
    private Endpoint localReturn(Endpoint at,String id){
        return CatalystPreflight.boundReturn(moldStages.getOrDefault(at.stockSlotId(),Collections.emptyList()),at,id);
    }
    Endpoint moldReturn(Endpoint at,String id){
        Endpoint original=localReturn(at,id);
        if(original==null){original=savedMolds.getOrDefault(at.stockSlotId(),Collections.emptyMap()).get(id);}
        if(!at.sameInventorySlot(original)){throw new IllegalStateException("催化剂槽里有未授权取出的物品 "+id);}
        return original;
    }
    void findSavedMolds(Path folder,Set<String> scopes,ExecutorService files){
        if(scopes.isEmpty()||lookup!=null){return;}
        List<Endpoint> missing=new ArrayList<>();
        for(Endpoint at:moldSlots.values()){
            Stack stack=at(at);
            if(stack!=null&&stack.count>0&&localReturn(at,stack.item)==null){missing.add(at);}
        }
        if(missing.isEmpty()){return;}
        lookup=files.submit(()->{
            Map<String,Map<String,Endpoint>> result=new LinkedHashMap<>();
            for(Endpoint at:missing){
                result.put(at.stockSlotId(),SerialRouteStore.readSavedCatalystReturns(folder,player,at,scopes));
            }
            return result;
        });
    }
    boolean findingMolds(){return lookup!=null;}
    boolean savedMoldsReady()throws Exception{
        if(lookup==null){return true;}
        if(!lookup.isDone()){return false;}
        savedMolds.putAll(lookup.get());lookup=null;
        return true;
    }
    boolean recheckMold(RemoteOp op,Path folder,Set<String> scopes,ExecutorService files)throws Exception{
        if(op.kind!=Kind.RETURN||!op.inputCleanup||checkedReturn==op||localReturn(op.item,op.identity)!=null
                ||!savedMolds.containsKey(op.item.stockSlotId())){return true;}
        if(recheck==null){recheck=files.submit(()->SerialRouteStore.readSavedCatalystReturns(folder,player,op.item,scopes));}
        if(!recheck.isDone()){return false;}
        Endpoint original=recheck.get().get(op.identity);recheck=null;
        if(!op.item.sameInventorySlot(original)||original.side!=op.item.side){throw new IllegalStateException("原模具槽授权已变化");}
        checkedReturn=op;
        return true;
    }
    void returnedMold(Endpoint at,Stack stack){
        if(stack==null||stack.count!=0){throw new IllegalStateException("取回旧模具后原槽未确认清空");}
        observed.put(at.stockSlotId(),stack);
    }
    Stack at(Endpoint at){return inaccessible(at)?null:observed.get(at.stockSlotId());}
    Map<String,Long> at(Address at){return liquids.getOrDefault(fluidKey(at),Collections.emptyMap());}
    Map<String,Long> carried(){
        Map<String,Long> items=new LinkedHashMap<>();
        for(Stack stack:bag){if(stack.count>0){items.merge(stack.item,(long)stack.count,Math::addExact);}}
        return items;
    }
    Map<String,Long> items(){
        Map<String,Long> items=carried();
        for(Endpoint e:sources.values()){
            Stack stack=source(e);
            if(stack!=null&&stack.count>0){items.merge(stack.item,(long)stack.count,Math::addExact);}
        }
        return items;
    }
    Map<String,Long> storedFluids(){
        Map<String,Long> result=new LinkedHashMap<>();
        // 面只决定访问许可。没有独立罐的证据时，同一方块的同种液体只算一次。
        Map<String,Map<String,Long>> physical=new LinkedHashMap<>();
        liquids.forEach((key,row)->{
            String owner=key.substring(0,key.lastIndexOf(':'));
            Map<String,Long> amounts=physical.computeIfAbsent(owner,k->new LinkedHashMap<>());
            row.forEach((id,count)->amounts.merge(id,count,Math::max));
        });
        physical.values().forEach(row->row.forEach((id,count)->result.merge(id,count,Math::addExact)));
        return result;
    }
    boolean hasPhysicalFluid(Address at,String id){
        return liquids.entrySet().stream().anyMatch(row->row.getKey().startsWith(at.physicalOwnerId()+":")
                &&row.getValue().getOrDefault(id,0L)>0);
    }
    Map<String,Long> fluids(Map<String,Long> items,boolean carriedOnly){
        return fluids(items,carriedOnly,null);
    }
    Map<String,Long> fluids(Map<String,Long> items,boolean carriedOnly,Job job){
        Map<String,Long> result=new LinkedHashMap<>();
        items.forEach((id,count)->{
            Contents content=contents.get(id);
            if(content!=null){result.merge(content.identity,Math.multiplyExact(count,content.amountMb),Math::addExact);}
        });
        if(!carriedOnly){
            storedFluids().forEach((id,count)->result.merge(id,count,Math::addExact));
            displaced.totals(result,job);
        }
        return result;
    }

    // 先按整件总需求扣仓储，再确定主背包中必须保留的件数。只把当前实有身份发送给服务端。
    Map<String,Long> protectedBag(Map<String,Long> held){
        Map<String,Long> bag=carried(),total=items(),reserved=new LinkedHashMap<>();
        bag.forEach((id,n)->{
            long keep=held.getOrDefault(id,0L)-(total.get(id)-n);
            if(keep>0){reserved.put(id,keep);}
        });
        return Collections.unmodifiableMap(reserved);
    }
    RemoteOp take(String id,boolean fluid,long amount){
        return take(id,fluid,amount,Collections.emptyMap());
    }
    RemoteOp take(String id,boolean fluid,long amount,Map<String,Long> held){
        return take(id,fluid,amount,held,null);
    }
    RemoteOp take(String id,boolean fluid,long amount,Map<String,Long> held,org.betterautosteve.task.RemoteMachineRoute scope){
        Map<String,Long> total=fluid?items():Collections.emptyMap();
        Map<String,Long> bag=fluid?carried():Collections.emptyMap();
        RemoteOp best=null,whole=null;
        int smallest=Integer.MAX_VALUE;
        double nearest=Double.POSITIVE_INFINITY;
        for(Endpoint at:sources.values()){
            Stack stack=source(at);
            if(stack==null||stack.count==0){continue;}
            // 只比较同一实物和同类授权，不能因距离改选另一种载体或把仓储改成机器输出。
            if(best!=null&&!best.identity.equals(stack.item)){continue;}
            long count=Math.min(stack.count,amount);
            if(fluid){
                Contents carrier=contents.get(stack.item);
                if(carrier==null||!id.equals(carrier.identity)){continue;}
                // 可部分排液的容器按件向上取整，实际注液仍只允许本次缺量，余液留在背包。
                long need=carrier.partial?1+(amount-1)/carrier.amountMb:amount/carrier.amountMb;
                long free=total.get(stack.item)-held.getOrDefault(stack.item,0L)-bag.getOrDefault(stack.item,0L);
                if(free<=0){continue;}
                if(need==0){
                    // 其它来源不能精确补足时只取一件，余液须由服务端另行换装确认。
                    String source=at.stockSlotId();
                    Endpoint from=fixedProof.contains(source)?sharedStores.get(source):at;
                    if(whole==null||carrier.amountMb<smallest||carrier.amountMb==smallest&&distance(from)<distance(whole.item)){
                        whole=RemoteOp.take(from,stack.item,1,machineSlots.containsKey(source)&&!fixedProof.contains(source));
                        smallest=carrier.amountMb;
                    }
                    continue;
                }
                count=Math.min(free,Math.min(stack.count,need));
            }else if(!id.equals(stack.item)){continue;}
            String key=at.stockSlotId();
            Endpoint from=fixedProof.contains(key)?sharedStores.get(key):at;
            boolean machine=machineSlots.containsKey(key)&&!fixedProof.contains(key);
            if(best!=null&&machine!=best.automaticItemSide){continue;}
            double distance=distance(from);
            if(distance<nearest){
                nearest=distance;best=RemoteOp.take(from,stack.item,count,machine);
                if(nearest==0){break;}
            }
        }
        if(best!=null){return best;}
        if(fluid){
            for(Address at:tanks.values()){
                long available=at(at).getOrDefault(id,0L);
                if(available<=0||best!=null&&restricted.containsKey(fluidKey(at))!=restricted.containsKey(fluidKey(best.fluid))){continue;}
                double distance=distance(at);
                if(distance<nearest){
                    nearest=distance;best=new RemoteOp(Kind.FLUID_TAKE,null,at,id,Math.min(available,amount),null);
                    if(nearest==0){break;}
                }
            }
            if(best!=null){return best;}
            if(scope!=null){
                RemoteOp source=displaced.take(scope,id,amount);
                if(source!=null){return source;}
            }
        }
        if(whole!=null){return whole;}
        throw shortage(id,fluid,amount);
    }
    // 批次与整链复核用同一实物口径。先占用整件，再按剩余件数统计可用液量。
    void requireEnough(Map<String,Long> needItems,Map<String,Long> needFluids){
        Map<String,Long> actual=items();
        requireEnough(actual,needItems,false);
        if(needFluids.isEmpty()){return;}
        needItems.forEach((id,count)->actual.computeIfPresent(id,(key,total)->total>count?total-count:null));
        requireEnough(fluids(actual,false),needFluids,true);
    }
    private void requireEnough(Map<String,Long> actual,Map<String,Long> need,boolean fluid){
        for(Map.Entry<String,Long> entry:need.entrySet()){
            long missing=entry.getValue()-actual.getOrDefault(entry.getKey(),0L);
            if(missing>0){throw shortage(entry.getKey(),fluid,missing);}
        }
    }
    static final class Shortage extends IllegalStateException {
        private static final long serialVersionUID=1L;
        final String identity;
        final boolean fluid;
        final long amount;
        final String skipped;
        Shortage(String id,boolean fluid,long amount,Set<String> skippedStores){
            super("缺料 · "+id+" × "+amount+(fluid?" mB":""));
            identity=id;this.fluid=fluid;this.amount=amount;
            skipped=skippedStores.isEmpty()?"":"已跳过失效仓储 "+String.join("；",skippedStores);
        }
    }
    private void failedItem(Endpoint slot,String reason){
        String key=slot==null?null:slot.stockSlotId();
        Set<String> allowed=machineSlots.get(key);
        if(allowed==null||sharedStores.containsKey(key)){failedItems.add(reason);return;}
        failedOutputs.computeIfAbsent(reason,k->new LinkedHashSet<>()).addAll(allowed);
    }
    StorageUnavailable.Impact impact(Job job){
        StorageUnavailable.Impact impact=new StorageUnavailable.Impact();
        skippedStores.forEach(impact::skippedStore);
        failedItems.forEach(impact::store);
        failedOutputs.forEach(impact::output);
        impact.fluidStores(failedFluids,job.plan);
        return impact;
    }
    boolean incomplete(){return !failedItems.isEmpty()||!failedOutputs.isEmpty()||!failedFluids.isEmpty();}
    String unavailable(boolean fluid){
        Set<String> unknown=new LinkedHashSet<>(failedItems);
        unknown.addAll(failedOutputs.keySet());
        if(fluid){unknown.addAll(failedFluids);}
        return unknown.isEmpty()?"":"未核实仓库或端口 "+String.join("、",unknown);
    }
    IllegalStateException shortage(String id,boolean fluid,long amount){
        String unknown=unavailable(fluid);
        return unknown.isEmpty()?new Shortage(id,fluid,amount,skippedStores):
                new IllegalStateException("已核实库存不足 · "+id+" × "+amount+(fluid?" mB":"")+" · "+unknown);
    }
}
