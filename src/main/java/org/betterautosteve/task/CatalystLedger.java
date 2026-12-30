package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import com.google.gson.Gson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static org.betterautosteve.task.TaskConfiguration.*;

/** 单次任务的写前记录。其它任务不会读取此文件作为执行状态。 */
public final class CatalystLedger {
    private static final Gson JSON=new Gson();
    private static final int MAX_BYTES=512*1024;
    private static final int MAX_DEBTS=4096;

    private final SerialRoute route;
    private final UUID runId;
    private final ExecutionPlan plan;
    private final Map<String,FrozenBatch> batchCache=new java.util.concurrent.ConcurrentHashMap<>();
    private final Path file;
    private final String context;
    private final Map<String,Debt> authorized=new LinkedHashMap<>();

    public CatalystLedger(Path directory,SerialRoute route,ExecutionPlan plan){
        this(directory,route,plan,UUID.randomUUID());
    }

    CatalystLedger(Path directory,SerialRoute route,ExecutionPlan plan,UUID runId) {
        this.route=Objects.requireNonNull(route);
        this.plan=Objects.requireNonNull(plan);
        this.runId=Objects.requireNonNull(runId);
        Map<String,CatalystRouteBindings.Stage> stages=SerialRecipeConfiguration.catalystStages(plan,route);
        Map<String,Object> tree=new LinkedHashMap<>(plan.toData());
        tree.remove("snapshotId");
        file=Objects.requireNonNull(directory).toAbsolutePath().normalize().resolve("catalyst-run-"+runId+".json");
        List<Object> bindings=new ArrayList<>();
        for(CatalystRouteBindings.Binding configured:route.catalystBindings){
            CatalystRouteBindings.Stage stage=stages.get(configured.setup==null?configured.inputs.get(0):configured.setup);
            CatalystRouteBindings.Binding binding=stage==null?configured:stage.binding;
            Map<String,Object> slots=new LinkedHashMap<>();
            binding.catalystSlots.forEach((identity,slot)->{
                if(stage!=null){
                    for(String actual:stage.candidates(identity)){
                        Debt debt=new Debt(binding.inputs.get(0),binding.collection,slot,actual,stage.recipe.catalysts.get(identity));
                        authorized.put(debt.permitKey(),debt);
                    }
                }
                slots.put(identity,slot.toData());
            });
            Map<String,Object> scope=new LinkedHashMap<>(data("recipe",binding.recipeNodeId,"recipeKey",binding.recipeKey,"setup",binding.setup,
                    "inputs",binding.inputs,"collection",binding.collection,"slots",slots));
            if(configured.independent()){scope.put("independent",true);}
            bindings.add(scope);
        }
        Map<String,Object> permits=new TreeMap<>();
        authorized.forEach((key,debt)->permits.put(key,debt.toData()));
        List<Object> nodes=new ArrayList<>();
        for(SerialRoute.Node node:route.nodes){nodes.add(nodeData(node));}
        context=digest(data("tree",tree,"route",nodes,"bindings",bindings,"permits",permits,
                "receiver",route.receiver==null?null:route.receiver.toData(),"receivingSlots",route.receivingSlots,
                "world",route.worldKey,"player",route.playerUuid,"dimension",route.dimension,"run",runId.toString()));
        if(route.recipes!=null){
            List<Object> groups=new ArrayList<>();
            for(SerialRecipeConfiguration.Group group:route.recipes.groups){
                Map<String,Object> capacities=new LinkedHashMap<>();group.capacities.forEach((name,capacity)->capacities.put(name,capacity.toData()));
                groups.add(data("id",group.recipeNodeId,"key",group.recipeKey,"nodes",group.nodeIds,"capacities",capacities,
                        "itemOutputs",group.itemOutputs,"fluidOutputs",group.fluidOutputs));
            }
            // 新配置的容量与分组也是本轮冻结依据，不能以同路线数量换绑覆盖。
            recipeContext=digest(data("context",context,"recipes",groups));
        }else{recipeContext=context;}
    }
    private final String recipeContext;

    /** 首次写入前，将到站核实的输入容量纳入本轮上下文。原节点、权限、批次和任务编号不变。 */
    public CatalystLedger withInputCapacities(SerialRecipeConfiguration verified){
        SerialRecipeConfiguration current=route.recipes;
        for(SerialRecipeConfiguration.Group group:route.recipes.groups){
            SerialRecipeConfiguration.Group next=verified.group(group.recipeNodeId);
            if(next==null||!next.capacities.entrySet().containsAll(group.capacities.entrySet())){
                throw new IllegalArgumentException("已保存的绑定容量发生变化");
            }
            if(group.capacities.equals(next.capacities)){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            Set<String> allowed=new java.util.HashSet<>();
            for(SerialRoute.Node node:route.nodes){
                if(node.kind!=SerialRoute.Kind.FLUID_INPUT||!group.nodeIds.contains(node.id)){continue;}
                for(String actual:recipe.verifiedFluidAlternatives.getOrDefault(node.identity,Collections.singletonList(node.identity))){
                    allowed.add(SerialRecipeConfiguration.alternativeFluidKey(node.fluid,node.identity,actual));
                }
            }
            next.capacities.forEach((key,capacity)->{
                if(!group.capacities.containsKey(key)&&(!capacity.fluid||!allowed.contains(key))){
                    throw new IllegalArgumentException("到站容量超出当前配方的流体输入范围");
                }
            });
            current=current.withGroup(group.withCapacities(next.capacities));
        }
        return new CatalystLedger(file.getParent(),route.withRecipes(current),plan,runId);
    }

    public Path file(){return file;}

    /** 对照原生请求与从 JSON 恢复的原请求，整数表示不同但数值必须完全一致。 */
    public static boolean sameRequest(Map<String,Object> first,Map<String,Object> second){
        return first!=null&&second!=null&&canonical(first,0).equals(canonical(second,0));
    }

    public List<Debt> permittedDebts(){return Collections.unmodifiableList(new ArrayList<>(authorized.values()));}

    public Snapshot empty(){return new Snapshot(recipeContext,0,-1,0,0,Collections.emptyList(),Collections.emptyList(),null);}

    public Snapshot read()throws IOException {
        checkDirectory();
        try{
            BasicFileAttributes attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!attrs.isRegularFile()||attrs.size()>MAX_BYTES){throw new IOException("催化剂记录不是有界普通文件");}
        }catch(NoSuchFileException missing){return empty();}
        return decode(TaskSessionStore.readValidated(file,this::decode));
    }

    /** 从已读取的版本提交新检查点，不能用旧进度覆盖一个较新的动作。 */
    public Snapshot write(Snapshot draft)throws IOException {
        synchronized(CatalystLedger.class){
            return writeCurrent(draft);
        }
    }

    private Snapshot writeCurrent(Snapshot draft)throws IOException {
        Objects.requireNonNull(draft);
        validate(draft);
        Snapshot stored=read();
        if(stored.completed){throw new IOException("催化剂任务已经结束");}
        if(stored.revision!=draft.revision){throw new IOException("催化剂记录已有较新确认，禁止覆盖");}
        boolean cancelled=draft.window.compareAndSet(Window.CANCELLED,Window.NONE);
        if(cancelled&&(stored.pending==null||!stored.pending.equals(draft.pending)||!stored.sameProgress(draft))){
            throw new IOException("撤销前原生窗口请求或任务进度已变化");
        }
        boolean renewed=draft.window.compareAndSet(Window.REBOUND,Window.NONE);
        if(renewed&&!sameWindowAction(stored.pending,draft.pending)){
            throw new IOException("更换原生窗口时在途请求或任务进度已变化");
        }
        if(stored.pending!=null){
            if(renewed||stored.pending.equals(draft.pending)){
                if(!stored.sameProgress(draft)){throw new IOException("在途催化剂动作阻止推进或变更归还记录");}
            }else if(draft.pending!=null||!stored.pending.equals(draft.settledRequest)){
                throw new IOException("在途催化剂动作缺少同一请求的确认，禁止覆盖");
            }
        }
        if(stored.pending==null&&draft.settledRequest!=null){
            throw new IOException("未持久保存的催化剂动作不能确认");
        }
        if(!draft.debts.containsAll(stored.debts)){
            List<Debt> removed=new ArrayList<>(stored.debts);
            removed.removeAll(draft.debts);
            List<Debt> added=new ArrayList<>(draft.debts);
            added.removeAll(stored.debts);
            boolean partialInstall=removed.size()==1&&added.size()==1
                    &&matchesInstallProgress(removed.get(0),added.get(0),draft.settledRequest);
            if(!partialInstall&&(removed.size()!=1||!matchesReturn(removed.get(0),draft.settledRequest))){
                throw new IOException("仅能清除同一已确认取回动作对应的催化剂");
            }
        }
        validateTransition(stored,draft);
        Snapshot next=new Snapshot(recipeContext,Math.addExact(draft.revision,1),draft.nextNode,draft.remaining,
                draft.rounds,draft.collected,draft.debts,cancelled?null:draft.pending,null,draft.completed,draft.batch);
        Map<String,Object> payload=next.toData(route.recipes!=null);
        TaskSessionStore.writeValidated(file,data("payload",payload,"checksum",digest(payload)),MAX_BYTES,this::decode);
        if((stored.pending==null||renewed)&&next.pending!=null&&nativeInputMove(next.pending)){
            next.window.set(Window.UNSENT);
        }
        return next;
    }

    private static boolean matchesReturn(Debt debt,Map<String,Object> request){
        if(request==null||!Boolean.FALSE.equals(request.get("install"))||!debt.identity.equals(request.get("item"))
                ||!Long.valueOf(debt.slot.slot).equals(request.get("machineSlot"))){return false;}
        if("GT_INPUT_CLEANUP".equals(request.get("kind"))){
            return request.get("count") instanceof Long&&((Long)request.get("count"))>=debt.amount
                    &&debt.slot.sameInventorySlot(Endpoint.fromData(map(request.get("station"))));
        }
        return "GT_CATALYST".equals(request.get("kind"))&&Long.valueOf(debt.amount).equals(request.get("count"))
                &&canonical(debt.slot.toData(),0).equals(request.get("station"));
    }

    private boolean matchesInstallProgress(Debt previous,Debt next,Map<String,Object> request){
        if(request==null||!previous.identity.equals(next.identity)
                ||!previous.slot.toData().equals(next.slot.toData())||next.amount<=previous.amount
                ||!Boolean.TRUE.equals(request.get("install"))||!"GT_CATALYST".equals(request.get("kind"))
                ||!next.identity.equals(request.get("item"))||!Long.valueOf(next.slot.slot).equals(request.get("machineSlot"))
                ||!Long.valueOf(previous.amount).equals(map(request.get("target")).get("count"))
                ||!Long.valueOf(next.amount-previous.amount).equals(request.get("count"))
                ||!canonical(next.slot.toData(),0).equals(request.get("station"))
                ||!next.nodeId.equals(request.get("catalystNodeId"))
                ||!next.collectionNodeId.equals(request.get("catalystCollectionId"))){return false;}
        Debt previousPermit=authorized.get(previous.permitKey()),nextPermit=authorized.get(next.permitKey());
        if(previousPermit==null||nextPermit==null||previous.amount>previousPermit.amount||next.amount>nextPermit.amount){return false;}
        return true;
    }

    // 只在当前进程内随成功的写前回执签发。落盘回读的在途请求永远没有派发或换窗许可。
    private enum Window { NONE, UNSENT, REBOUND, CANCELLED }

    private static boolean sameWindowAction(Map<String,Object> previous,Map<String,Object> current){
        if(previous==null||current==null||!nativeInputMove(previous)){return false;}
        Map<String,Object> expected=new LinkedHashMap<>(previous);
        int oldId=integer(previous,"windowId"),newId=integer(current,"windowId");
        if(oldId<1||oldId>100||newId<1||newId>100){return false;}
        expected.put("windowId",newId);
        return sameRequest(expected,current);
    }

    private static boolean nativeInputMove(Map<String,Object> request){
        Object kind=request.get("kind");
        return "GT_CATALYST".equals(kind)||"GT_INPUT_CLEANUP".equals(kind);
    }

    private void validateTransition(Snapshot stored,Snapshot draft)throws IOException {
        int returning=route.nodes.size()+1;
        if(stored.nextNode==returning){
            if(draft.rounds!=stored.rounds||draft.nextNode!=returning&&!(draft.completed&&draft.nextNode==-1)
                    ||!stored.debts.containsAll(draft.debts)){
                throw new IOException("催化剂归还期间不能增加投料或归还义务");
            }
            return;
        }
        if(draft.nextNode==returning){
            if(stored.nextNode!=-1||stored.pending!=null||draft.pending!=null||draft.rounds!=stored.rounds
                    ||!stored.debts.equals(draft.debts)){
                throw new IOException("原路线未确认结束，不能进入催化剂归还阶段");
            }
            return;
        }
        if(route.recipes!=null){validateRecipeTransition(stored,draft);return;}
        boolean oneRoundFinished=stored.nextNode==route.nodes.size()&&draft.nextNode==-1
                &&stored.rounds!=Long.MAX_VALUE&&draft.rounds==stored.rounds+1;
        boolean forward=draft.rounds==stored.rounds
                &&(draft.nextNode==stored.nextNode||draft.nextNode==stored.nextNode+1);
        if(!oneRoundFinished&&!forward){throw new IOException("催化剂检查点不能跳过、倒退或重放已确认节点");}
        if(draft.nextNode!=stored.nextNode){
            if(forward&&draft.nextNode<route.nodes.size()){
                SerialRoute.Node next=route.nodes.get(draft.nextNode);
                if((next.kind.input()||next.kind.craft())&&draft.remaining!=next.amount){
                    throw new IOException("新节点必须从完整的配置数量开始");
                }
            }
            if(forward&&stored.nextNode>=0&&stored.nextNode<route.nodes.size()){
                SerialRoute.Node node=route.nodes.get(stored.nextNode);
                if(stored.remaining!=0||!collectedAll(node,stored.collected)){
                    throw new IOException("节点仍有剩余投入或待收产物，不能进入下一步");
                }
            }
            return;
        }
        if(stored.nextNode>=0&&stored.nextNode<route.nodes.size()){
            SerialRoute.Kind kind=route.nodes.get(stored.nextNode).kind;
            if((kind.input()||kind.craft())&&draft.remaining>stored.remaining
                    ||!kind.input()&&!kind.craft()&&stored.remaining>0&&draft.remaining>stored.remaining){
                throw new IOException("剩余数量不能覆盖已确认进度");
            }
        }
        for(int i=0;i<stored.collected.size();i++){
            if(i>=draft.collected.size()||draft.collected.get(i)<stored.collected.get(i)){
                throw new IOException("不能撤销已确认收取数量");
            }
        }
        if(stored.nextNode>=0&&stored.nextNode<route.nodes.size()){
            SerialRoute.Node node=route.nodes.get(stored.nextNode);
            if(singleOutput(node)||draft.outputIndex>=0){requireOutputReceipt(stored,draft,node);}
        }
    }
    private void validateRecipeTransition(Snapshot stored,Snapshot draft)throws IOException {
        boolean roundFinished=stored.nextNode==route.nodes.size()&&draft.nextNode==-1
                &&stored.rounds!=Long.MAX_VALUE&&draft.rounds==stored.rounds+1&&draft.batch==null;
        if(roundFinished){return;}
        if(stored.rounds!=draft.rounds){throw new IOException("配方批次未完成，不能改变已确认轮次");}
        if(stored.nextNode<0){
            if(draft.nextNode<0){if(!sameBatch(stored,draft)){throw new IOException("核对目标时不能单独替换配方批次");}return;}
            Map<String,SerialRoute.Node> nodes=batchNodes(draft);String first=nodes.keySet().iterator().next();
            if(draft.nextNode>=route.nodes.size()||!route.nodes.get(draft.nextNode).id.equals(first)){
                throw new IOException("新配方批次必须从第一个已冻结步骤开始");
            }
            requireFullNode(draft,nodes.get(first));return;
        }
        if(!sameBatch(stored,draft)){throw new IOException("在途配方批次不能替换、扩大或丢弃");}
        FrozenBatch frozen=frozenBatch(stored);
        Map<String,SerialRoute.Node> nodes=frozen.nodes;
        if(stored.nextNode==draft.nextNode){
            if(stored.nextNode<route.nodes.size()){
                SerialRoute.Node node=nodes.get(route.nodes.get(stored.nextNode).id);
                validateMonotonic(stored,draft,node);
                if(stored.batch.slotInputs.containsKey(node.id)&&draft.remaining<stored.remaining){
                    if(!sameRequest(stored.pending,draft.settledRequest)
                            ||!TaskSession.Kind.FEED.name().equals(stored.pending.get("kind"))
                            ||TransferIntent.fromData(stored.pending).count!=stored.remaining-draft.remaining){
                        throw new IOException("逐槽投入进度缺少同一请求的准确投料回执");
                    }
                }
                if(node.collection!=null||singleOutput(node)){requireOutputReceipt(stored,draft,node);}
            }
            return;
        }
        if(stored.nextNode>=route.nodes.size()){throw new IOException("批次确认前不能重新进入已执行节点");}
        SerialRoute.Node current=nodes.get(route.nodes.get(stored.nextNode).id);
        boolean collected=frozen.chanceCollection(current)?chanceCollectedAll(frozen.batch,current,stored.collected)
                :collectedAll(current,stored.collected);
        if(stored.remaining!=0||!collected){
            throw new IOException("当前配方步骤未投完或未收齐，不能跳过");
        }
        List<String> ids=new ArrayList<>(nodes.keySet());int at=ids.indexOf(current.id);
        int expected=at+1==ids.size()?route.nodes.size():indexOf(ids.get(at+1));
        if(draft.nextNode!=expected){throw new IOException("只能进入本批已冻结的下一个步骤");}
        if(expected<route.nodes.size()){requireFullNode(draft,nodes.get(ids.get(at+1)));}
    }
    private static boolean sameBatch(Snapshot first,Snapshot second){
        return first.batch==null?second.batch==null:second.batch!=null&&first.batch.toData().equals(second.batch.toData());
    }
    private int indexOf(String id){for(int i=0;i<route.nodes.size();i++){if(route.nodes.get(i).id.equals(id)){return i;}}throw new IllegalArgumentException("批次节点已失效");}
    private static void requireFullNode(Snapshot snapshot,SerialRoute.Node node)throws IOException {
        long required=node.kind.input()||node.kind.craft()?node.amount:0;
        if(snapshot.remaining!=required||!snapshot.collected.isEmpty()){throw new IOException("新配方步骤必须从完整冻结批量开始");}
    }
    private static void validateMonotonic(Snapshot stored,Snapshot draft,SerialRoute.Node node)throws IOException {
        if(node==null){throw new IOException("检查点节点不属于当前配方批次");}
        if((node.kind.input()||node.kind.craft())&&draft.remaining>stored.remaining
                ||!node.kind.input()&&!node.kind.craft()&&stored.remaining>0&&draft.remaining>stored.remaining){
            throw new IOException("剩余数量不能覆盖已确认进度");
        }
        for(int i=0;i<stored.collected.size();i++){
            if(i>=draft.collected.size()||draft.collected.get(i)<stored.collected.get(i)){throw new IOException("不能撤销已确认收取数量");}
        }
    }
    private boolean chanceCollectedAll(SerialRecipePlan.Batch batch,SerialRoute.Node node,List<Long> collected){
        if(node.collection==null){return collected.size()==1&&collected.get(0)>=batch.guaranteedPrimaryItems;}
        if(collected.size()!=node.collection.resources.size()){return false;}
        String primary=SerialRecipeConfiguration.recipe(plan,batch.recipeNodeId).output;
        for(int index=0;index<collected.size();index++){
            SerialRoute.Resource row=node.collection.resources.get(index);
            long required=!row.fluid&&primary.equals(row.identity)?batch.guaranteedPrimaryItems:row.amount;
            if(collected.get(index)<required){return false;}
        }
        return true;
    }
    private void requireOutputReceipt(Snapshot stored,Snapshot draft,SerialRoute.Node node)throws IOException {
        long received=0;
        int resourceIndex=-1;
        for(int index=0;index<draft.collected.size();index++){
            long previous=index<stored.collected.size()?stored.collected.get(index):0;
            long delta=draft.collected.get(index)-previous;
            if(delta==0){continue;}
            if(delta<0||resourceIndex>=0){throw new IOException("单次收货只能确认一种产物");}
            resourceIndex=index;received=delta;
        }
        // 收货的实搬量包含盘点已抵扣的库存，批次进度只计其余部分。净增为零也要核对真实来源。
        if(draft.outputIndex>=0){
            if(draft.outputIndex>=draft.collected.size()||resourceIndex>=0&&resourceIndex!=draft.outputIndex
                    ||draft.countedOutput<0||draft.countedOutput>Long.MAX_VALUE-received){
                throw new IOException("收货抵扣与本次产物进度不符");
            }
            resourceIndex=draft.outputIndex;
            received+=draft.countedOutput;
        }
        if(resourceIndex<0){return;}
        if(stored.pending==null||!sameRequest(stored.pending,draft.settledRequest)){
            throw new IOException("产物收取必须有同一已落盘请求的实物回执");
        }
        SerialRoute.Resource resource=node.collection==null?null:node.collection.resources.get(resourceIndex);
        List<String> candidates=candidateOutputPool(node);
        String identity=resource==null?(candidates.size()>1?candidates.get(resourceIndex):node.identity):resource.identity;
        if(resource==null?node.kind==SerialRoute.Kind.FLUID_OUTPUT:resource.fluid){
            GenericFluidTransfer.Request request=GenericFluidTransfer.Request.fromData(draft.settledRequest);
            boolean permitted=resource==null?node.fluid.toData().equals(request.address.toData())
                    :node.collection.fluidPorts.stream().anyMatch(port->port.toData().equals(request.address.toData()));
            if(request.direction!=GenericFluidTransfer.Direction.TANK_TO_CARRIER||request.amountMb!=received
                    ||!identity.equals(request.fluidIdentity)||!permitted){
                throw new IOException("流体收取回执数量或位置与冻结批次不符");
            }
            return;
        }
        TransferIntent request=TransferIntent.fromData(draft.settledRequest);
        boolean permitted=node.collection==null?node.item.sameInventorySlot(request.source)
                :node.collection.itemSlots.stream().anyMatch(slot->slot.sameInventorySlot(request.source));
        if(!permitted||request.kind!=TaskSession.Kind.COLLECT||request.count!=received||!identity.equals(request.item)
                ||request.target.location!=Location.PLAYER||!route.playerUuid.equals(request.target.playerUuid)
                ||!route.worldKey.equals(request.target.worldKey)||route.dimension!=request.target.dimension){
            throw new IOException("物品收取回执数量或位置与冻结批次不符");
        }
    }
    private static final class FrozenBatch {
        final SerialRecipePlan.Batch batch;
        final Map<String,SerialRoute.Node> nodes;
        FrozenBatch(SerialRecipePlan.Batch batch){
            this.batch=batch;
            Map<String,SerialRoute.Node> ordered=new LinkedHashMap<>();
            for(SerialRoute.Node node:batch.nodes){ordered.put(node.id,node);}
            this.nodes=Collections.unmodifiableMap(ordered);
        }
        boolean chanceCollection(SerialRoute.Node node){return node!=null&&node.id.equals(batch.chanceCollectionId);}
    }
    private Map<String,SerialRoute.Node> batchNodes(Snapshot snapshot){
        return frozenBatch(snapshot).nodes;
    }
    private FrozenBatch frozenBatch(Snapshot snapshot){
        if(snapshot.batch==null){throw new IllegalArgumentException("执行检查点缺少已冻结的配方批次");}
        String key=digest(snapshot.batch.toData());
        if(batchCache.size()>=128&&!batchCache.containsKey(key)){batchCache.clear();}
        FrozenBatch frozen=batchCache.computeIfAbsent(key,ignored->{
            BatchEvidence saved=snapshot.batch;
            // 旧记录没有布局时沿用原容量分配。新布局重走配方和容量核验，不把液格证据当作投料进度。
            Map<String,Long> positions=new LinkedHashMap<>();
            Map<String,String> identities=new LinkedHashMap<>();
            saved.inputFluidLayout.forEach((id,amounts)->amounts.forEach((identity,amount)->{
                positions.put(id,amount);identities.put(id,identity);
            }));
            SerialRecipePlan.Batch batch=saved.slotInputs.isEmpty()
                    ?SerialRecipePlan.batch(plan,route,saved.recipeNodeId,saved.runs,saved.chanceCollectLimit,
                            saved.machineItemUse,saved.machineFluidUse,positions,identities)
                    :SerialRecipePlan.batchWithSlotInputs(plan,route,saved.recipeNodeId,saved.runs,saved.chanceCollectLimit,saved.slotInputs);
            if(batch.runs!=snapshot.batch.runs||snapshot.batch.chanceCollectLimit!=batch.maximumPrimaryItems
                    ||!batch.slotInputs.equals(saved.slotInputs)||!batch.inputFluidLayout.equals(saved.inputFluidLayout)
                    ||!batch.machineItemUse.equals(snapshot.batch.machineItemUse)||!batch.machineFluidUse.equals(snapshot.batch.machineFluidUse)){
                throw new IllegalArgumentException("冻结批次数量超出已保存容量或缺少保底收货上限");
            }
            return new FrozenBatch(batch);
        });
        if(!new ArrayList<>(frozen.nodes.keySet()).equals(snapshot.batch.nodeIds)){throw new IllegalArgumentException("冻结批次的步骤与配方和容量不符");}
        return frozen;
    }
    private boolean collectedAll(SerialRoute.Node node,List<Long> collected){
        List<String> candidates=candidateOutputPool(node);
        if(singleOutput(node)){
            if(candidates.size()>1){return collected.size()==candidates.size()&&sum(collected)>=node.pickupThreshold();}
            return collected.size()==1&&collected.get(0)>=node.pickupThreshold();
        }
        if(node.collection==null){return true;}
        if(collected.size()!=node.collection.resources.size()){return false;}
        if(candidates.size()>1){
            long total=0,goal=0;
            for(int i=0;i<collected.size();i++){
                SerialRoute.Resource resource=node.collection.resources.get(i);
                if(!resource.fluid&&candidates.contains(resource.identity)){
                    total=Math.addExact(total,collected.get(i));goal=Math.max(goal,resource.amount);
                }else if(collected.get(i)<resource.amount){return false;}
            }
            return total>=goal;
        }
        for(int i=0;i<collected.size();i++){
            if(collected.get(i)<node.collection.resources.get(i).amount){return false;}
        }
        return true;
    }

    private static boolean singleOutput(SerialRoute.Node node){
        return node.kind==SerialRoute.Kind.ITEM_OUTPUT||node.kind==SerialRoute.Kind.FLUID_OUTPUT;
    }

    private List<String> candidateOutputPool(SerialRoute.Node node){
        if(route.recipes==null||node==null){return Collections.emptyList();}
        SerialRecipeConfiguration.Group group=route.recipes.groupFor(node.id);
        ExecutionPlan.Node recipe=group==null?null:SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
        if(recipe==null||recipe.outputKind!=ExecutionPlan.OutputKind.ITEM_COUNT||recipe.verifiedOutputAlternatives.size()<2
                ||!group.itemOutputs.keySet().equals(new HashSet<>(recipe.verifiedOutputAlternatives))){
            return Collections.emptyList();
        }
        if(node.kind==SerialRoute.Kind.ITEM_OUTPUT&&recipe.verifiedOutputAlternatives.contains(node.identity)){
            return recipe.verifiedOutputAlternatives;
        }
        if(node.collection!=null){
            Set<String> resources=new HashSet<>();
            for(SerialRoute.Resource resource:node.collection.resources){if(!resource.fluid){resources.add(resource.identity);}}
            if(resources.containsAll(recipe.verifiedOutputAlternatives)){return recipe.verifiedOutputAlternatives;}
        }
        return Collections.emptyList();
    }
    private static long sum(List<Long> values){long total=0;for(Long value:values){total=Math.addExact(total,value);}return total;}

    private void checkDirectory()throws IOException {
        Path parent=file.getParent();
        if(Files.exists(parent,LinkOption.NOFOLLOW_LINKS)&&!Files.isDirectory(parent,LinkOption.NOFOLLOW_LINKS)){
            throw new IOException("催化剂记录目录不是普通目录");
        }
    }

    private Snapshot decode(Map<String,Object> envelope) {
        fields(envelope,"payload","checksum");
        Map<String,Object> value=map(envelope.get("payload"));
        if(!digest(value).equals(string(envelope,"checksum"))){throw new IllegalArgumentException("催化剂记录校验失败");}
        if(route.recipes==null){fields(value,"schema","context","revision","nextNode","remaining","rounds","collected","debts","pending","completed");}
        else{fields(value,"schema","context","revision","nextNode","remaining","rounds","collected","debts","pending","completed","batch");}
        if(number(value,"schema")!=(route.recipes==null?1:2)||!(value.get("completed") instanceof Boolean)){
            throw new IllegalArgumentException("催化剂记录版本或终态无效");
        }
        String recordedContext=string(value,"context");
        boolean completed=Boolean.TRUE.equals(value.get("completed"));
        if(!recipeContext.equals(recordedContext)){
            throw new IllegalArgumentException("催化剂记录与本轮玩家、路线或配方不符");
        }
        List<Debt> debts=new ArrayList<>();
        for(Object row:list(value.get("debts"),MAX_DEBTS)){debts.add(Debt.fromData(map(row)));}
        List<Long> collected=new ArrayList<>();
        for(Object count:list(value.get("collected"),32)){collected.add(number(data("count",count),"count"));}
        Object pending=value.get("pending");
        long revision=number(value,"revision");
        Snapshot result=new Snapshot(recordedContext,revision,integer(value,"nextNode"),
                number(value,"remaining"),number(value,"rounds"),collected,debts,pending==null?null:map(pending),null,completed,
                value.get("batch")==null?null:BatchEvidence.fromData(map(value.get("batch"))));
        validate(result);
        return result;
    }

    private void validate(Snapshot snapshot) {
        if(!recipeContext.equals(snapshot.context)||snapshot.revision<0||snapshot.rounds<0
                ||snapshot.nextNode < -1||snapshot.nextNode>route.nodes.size()+1||snapshot.remaining<0){
            throw new IllegalArgumentException("催化剂检查点不属于当前路线或进度无效");
        }
        if(snapshot.completed){requireCompletion(snapshot);}
        if(snapshot.pending!=null&&snapshot.pending.isEmpty()){
            throw new IllegalArgumentException("催化剂在途记录缺少请求");
        }
        if(route.recipes==null&&snapshot.batch!=null){throw new IllegalArgumentException("旧催化剂任务不能夹带新配方批次");}
        if(route.recipes!=null){
            if(snapshot.nextNode>=0&&snapshot.nextNode<=route.nodes.size()){batchNodes(snapshot);}
            else if(snapshot.batch!=null){throw new IllegalArgumentException("目标核对或归还阶段不能保留活动批次");}
        }
        if(snapshot.nextNode<0||snapshot.nextNode>=route.nodes.size()){
            if(snapshot.remaining!=0||!snapshot.collected.isEmpty()){throw new IllegalArgumentException("非执行节点不能有剩余数量");}
        }else{
            SerialRoute.Node node=route.nodes.get(snapshot.nextNode);
            if(route.recipes!=null){
                FrozenBatch frozen=frozenBatch(snapshot);
                node=frozen.nodes.get(node.id);if(node==null){throw new IllegalArgumentException("检查点不属于冻结批次");}
                if(!snapshot.batch.slotInputs.isEmpty()&&snapshot.pending!=null&&TaskSession.Kind.FEED.name().equals(snapshot.pending.get("kind"))){
                    TransferIntent feed=TransferIntent.fromData(snapshot.pending);
                    if(node.kind!=SerialRoute.Kind.ITEM_INPUT||!node.identity.equals(feed.item)||!matchesInputSlot(node.item,feed.target)
                            ||feed.count>snapshot.remaining||feed.source.location!=Location.PLAYER||!route.playerUuid.equals(feed.source.playerUuid)
                            ||!NearbyInventoryAdapter.BACKPACK.equals(feed.source.adapter)||feed.source.adapterVersion!=1||feed.source.slot>=36){
                        throw new IllegalArgumentException("逐槽投料请求与冻结的槽位、身份或剩余数量不符");
                    }
                }
            }
            validateProgress(node,snapshot.remaining,snapshot.collected,route.recipes!=null);
        }
        Set<String> slots=new HashSet<>();
        for(Debt debt:snapshot.debts){
            Debt permit=authorized.get(debt.permitKey());
            if(permit==null||!permit.nodeId.equals(debt.nodeId)||!permit.collectionNodeId.equals(debt.collectionNodeId)
                    ||!permit.identity.equals(debt.identity)||!permit.slot.toData().equals(debt.slot.toData())
                    ||debt.amount>permit.amount||!slots.add(debt.slot.physicalSlotId())){
                throw new IllegalArgumentException("催化剂归还记录超出授权或物理槽重复");
            }
        }
    }

    private static boolean matchesInputSlot(Endpoint configured,Endpoint actual){
        // 通用有面槽可在同一槽位的六面内另选许可面，无面槽和双箱布局仍须精确相同。
        if(configured.inventorySlots>0&&configured.side>=0&&actual.side>=0&&configured.side!=actual.side){
            configured=configured.inventorySlot(configured.inventorySlots,configured.slot,actual.side);
        }
        return configured.toData().equals(actual.toData());
    }

    private static void requireCompletion(Snapshot snapshot){
        if(snapshot.revision<0||snapshot.rounds<0||snapshot.nextNode!=-1||snapshot.pending!=null
                ||snapshot.remaining!=0||!snapshot.debts.isEmpty()||!snapshot.collected.isEmpty()){
            throw new IllegalArgumentException("仍有在途进度或催化剂未归还，不能完成");
        }
    }

    private void validateProgress(SerialRoute.Node node,long remaining,List<Long> collected,boolean collectAll){
        long maximum=node.kind.input()||node.kind.craft()?node.amount:node.kind.collection()||node.kind.circuit()
                ?0:Integer.MAX_VALUE;
        if(remaining>maximum){throw new IllegalArgumentException("剩余量超出路线节点");}
        if(collected.isEmpty()){return;}
        if(singleOutput(node)){
            long limit=collectAll?Long.MAX_VALUE:node.pickupThreshold();
            List<String> candidates=candidateOutputPool(node);
            if(candidates.size()>1){
                if(collected.size()!=candidates.size()||collected.stream().anyMatch(count->count<0)||sum(collected)>limit){
                    throw new IllegalArgumentException("候选产物合计超出冻结收取上限");
                }
            }else if(collected.size()!=1||collected.get(0)<0||collected.get(0)>limit){throw new IllegalArgumentException("单端口收取超出冻结上限");}
            return;
        }
        if(node.collection==null||collected.size()!=node.collection.resources.size()){
            throw new IllegalArgumentException("收取检查点和配置资源不匹配");
        }
        List<String> candidates=candidateOutputPool(node);long candidateTotal=0,candidateGoal=0;
        for(int i=0;i<collected.size();i++){
            long count=collected.get(i);
            if(count<0||!collectAll&&count>node.collection.resources.get(i).amount){throw new IllegalArgumentException("已收数量超出配置");}
            SerialRoute.Resource resource=node.collection.resources.get(i);
            if(!resource.fluid&&candidates.size()>1&&candidates.contains(resource.identity)){
                candidateTotal=Math.addExact(candidateTotal,count);candidateGoal=Math.max(candidateGoal,resource.amount);
            }
        }
        if(candidates.size()>1&&!collectAll&&candidateTotal>candidateGoal){
            throw new IllegalArgumentException("候选产物合计超出同一目标数量");
        }
    }

    private static Map<String,Object> nodeData(SerialRoute.Node node){
        List<Object> resources=new ArrayList<>(),slots=new ArrayList<>(),ports=new ArrayList<>();
        if(node.collection!=null){
            node.collection.resources.forEach(resource->resources.add(data("fluid",resource.fluid,"item",resource.identity,"amount",resource.amount)));
            node.collection.itemSlots.forEach(slot->slots.add(slot.toData()));
            node.collection.fluidPorts.forEach(port->ports.add(port.toData()));
        }
        return data("id",node.id,"kind",node.kind.name(),"identity",node.identity,"amount",node.amount,
                "item",node.item==null?null:node.item.toData(),"fluid",node.fluid==null?null:node.fluid.toData(),
                "resources",resources,"slots",slots,"ports",ports);
    }

    public static final class Debt {
        public final String nodeId,collectionNodeId,identity;
        public final Endpoint slot;
        public final long amount;

        public Debt(String nodeId,String collectionNodeId,Endpoint slot,String identity,long amount){
            text(nodeId);text(collectionNodeId);text(identity);
            if(slot==null||slot.location!=Location.BLOCK||slot.inventorySlots<1||slot.doubleChestAxis!=0
                    ||slot.y<0||slot.y>255||Math.abs((long)slot.x)>29999984||Math.abs((long)slot.z)>29999984
                    ||amount<1||amount>64){throw new IllegalArgumentException("实体催化剂槽或归还件数无效");}
            this.nodeId=nodeId;this.collectionNodeId=collectionNodeId;
            this.slot=slot;this.identity=identity;this.amount=amount;
        }
        private String permitKey(){return nodeId.length()+":"+nodeId+":"+collectionNodeId.length()+":"+collectionNodeId
                +":"+slot.physicalSlotId()+":"+identity;}
        private Map<String,Object> toData(){
            return data("feed",nodeId,"collection",collectionNodeId,"slot",slot.toData(),"item",identity,"amount",amount);
        }
        private static Debt fromData(Map<String,Object> value){
            fields(value,"feed","collection","slot","item","amount");
            return new Debt(string(value,"feed"),string(value,"collection"),Endpoint.fromData(map(value.get("slot"))),
                    string(value,"item"),number(value,"amount"));
        }
        @Override public boolean equals(Object other){return other instanceof Debt&&toData().equals(((Debt)other).toData());}
        @Override public int hashCode(){return toData().hashCode();}
    }

    public static final class BatchEvidence {
        public final int recipeNodeId;
        public final long runs,chanceCollectLimit;
        public final List<String> nodeIds;
        public final Map<String,Map<String,Long>> machineItemUse,machineFluidUse;
        public final Map<String,String> slotInputs;
        private final Map<String,Map<String,Long>> inputFluidLayout;
        private BatchEvidence(int recipeNodeId,long runs,List<String> nodeIds,long chanceCollectLimit,
                Map<String,Map<String,Long>> machineItemUse,Map<String,Map<String,Long>> machineFluidUse,Map<String,String> slotInputs,
                Map<String,Map<String,Long>> inputFluidLayout){
            if(recipeNodeId<0||recipeNodeId>=512||runs<1||nodeIds==null||nodeIds.isEmpty()||nodeIds.size()>512
                    ||new HashSet<>(nodeIds).size()!=nodeIds.size()||chanceCollectLimit<0||chanceCollectLimit>Integer.MAX_VALUE){
                throw new IllegalArgumentException("冻结配方批次数据无效");
            }
            for(String id:nodeIds){text(id);}
            this.recipeNodeId=recipeNodeId;this.runs=runs;this.chanceCollectLimit=chanceCollectLimit;
            this.nodeIds=Collections.unmodifiableList(new ArrayList<>(nodeIds));
            this.machineItemUse=freezeUsage(machineItemUse);
            this.machineFluidUse=freezeUsage(machineFluidUse);
            if(!nodeIds.containsAll(inputFluidLayout.keySet())){throw new IllegalArgumentException("输入罐分摊不属于冻结批次");}
            this.inputFluidLayout=freezeUsage(inputFluidLayout);
            if(!nodeIds.containsAll(slotInputs.keySet())){throw new IllegalArgumentException("逐槽投入不属于冻结批次");}
            slotInputs.values().forEach(TaskConfiguration::text);
            this.slotInputs=Collections.unmodifiableMap(new LinkedHashMap<>(slotInputs));
        }
        private static Map<String,Map<String,Long>> freezeUsage(Map<String,Map<String,Long>> usage){
            if(usage.size()>512){throw new IllegalArgumentException("冻结批次投入超限");}
            Map<String,Map<String,Long>> frozen=new LinkedHashMap<>();
            usage.forEach((bound,used)->{
                text(bound);
                if(used.size()!=1){throw new IllegalArgumentException("冻结投入须具有唯一实际材料");}
                Map.Entry<String,Long> actual=used.entrySet().iterator().next();text(actual.getKey());
                if(actual.getValue()==null||actual.getValue()<1){throw new IllegalArgumentException("冻结投入量无效");}
                frozen.put(bound,Collections.singletonMap(actual.getKey(),actual.getValue()));
            });
            return Collections.unmodifiableMap(frozen);
        }
        private Map<String,Object> toData(){
            Map<String,Object> value=new LinkedHashMap<>(data("recipeNodeId",recipeNodeId,"runs",runs,"nodes",nodeIds));
            if(chanceCollectLimit!=0){value.put("chanceCollectLimit",chanceCollectLimit);}
            if(!machineItemUse.isEmpty()){value.put("machineItemUse",machineItemUse);}
            if(!machineFluidUse.isEmpty()){value.put("machineFluidUse",machineFluidUse);}
            if(!slotInputs.isEmpty()){value.put("slotInputs",slotInputs);}
            if(!inputFluidLayout.isEmpty()){value.put("inputFluidLayout",inputFluidLayout);}
            return value;
        }
        private static Map<String,Map<String,Long>> readUsage(Map<String,Object> base,String key){
            Map<String,Map<String,Long>> usage=new LinkedHashMap<>();
            if(base.containsKey(key)){
                Map<String,Object> raw=map(base.remove(key));
                if(raw.isEmpty()||raw.size()>512){throw new IllegalArgumentException("冻结批次投入规模无效");}
                raw.forEach((bound,amounts)->{
                    Map<String,Object> actual=map(amounts);
                    if(actual.size()!=1){throw new IllegalArgumentException("冻结投入须具有唯一实际材料");}
                    String identity=actual.keySet().iterator().next();
                    usage.put(bound,Collections.singletonMap(identity,number(actual,identity)));
                });
            }
            return usage;
        }
        private static BatchEvidence fromData(Map<String,Object> value){
            long limit=0;
            Map<String,Object> base=new LinkedHashMap<>(value);
            Map<String,Map<String,Long>> items=readUsage(base,"machineItemUse"),fluids=readUsage(base,"machineFluidUse");
            Map<String,Map<String,Long>> layout=readUsage(base,"inputFluidLayout");
            Map<String,String> slots=new LinkedHashMap<>();
            if(base.containsKey("slotInputs")){
                Map<String,Object> raw=map(base.remove("slotInputs"));
                if(raw.isEmpty()||raw.size()>512){throw new IllegalArgumentException("冻结逐槽投入规模无效");}
                for(String id:raw.keySet()){slots.put(id,string(raw,id));}
            }
            if(value.containsKey("chanceCollectLimit")){
                fields(base,"recipeNodeId","runs","nodes","chanceCollectLimit");limit=number(value,"chanceCollectLimit");
                if(limit<1){throw new IllegalArgumentException("冻结保底产物收取上限无效");}
            }else{fields(base,"recipeNodeId","runs","nodes");}
            List<String> ids=new ArrayList<>();for(Object id:list(value.get("nodes"),512)){ids.add(string(data("id",id),"id"));}
            return new BatchEvidence(integer(value,"recipeNodeId"),number(value,"runs"),ids,limit,items,fluids,slots,layout);
        }
    }
    public static final class Snapshot {
        private final String context;
        public final long revision,remaining,rounds;
        /** -1 核对目标，节点数确认本轮，节点数加一收尾归还。 */
        public final int nextNode;
        public final List<Long> collected;
        public final List<Debt> debts;
        public final Map<String,Object> pending;
        public final BatchEvidence batch;
        public final Integer batchRecipeNodeId;
        public final long batchRuns;
        public final List<String> batchNodeIds;
        private final Map<String,Object> settledRequest;
        // 仅随本次已核实的请求送审，不写入存档，也不能用于下一次确认。
        private final int outputIndex;
        private final long countedOutput;
        private final java.util.concurrent.atomic.AtomicReference<Window> window=
                new java.util.concurrent.atomic.AtomicReference<>(Window.NONE);
        private final boolean completed;

        private Snapshot(String context,long revision,int nextNode,long remaining,long rounds,List<Long> collected,
                List<Debt> debts,Map<String,Object> pending){
            this(context,revision,nextNode,remaining,rounds,collected,debts,pending,null,false);
        }
        private Snapshot(String context,long revision,int nextNode,long remaining,long rounds,List<Long> collected,
                List<Debt> debts,Map<String,Object> pending,Map<String,Object> settledRequest,boolean completed){
            this(context,revision,nextNode,remaining,rounds,collected,debts,pending,settledRequest,completed,null);
        }
        private Snapshot(String context,long revision,int nextNode,long remaining,long rounds,List<Long> collected,
                List<Debt> debts,Map<String,Object> pending,Map<String,Object> settledRequest,boolean completed,BatchEvidence batch){
            this(context,revision,nextNode,remaining,rounds,collected,debts,pending,settledRequest,completed,batch,-1,0);
        }
        private Snapshot(String context,long revision,int nextNode,long remaining,long rounds,List<Long> collected,
                List<Debt> debts,Map<String,Object> pending,Map<String,Object> settledRequest,boolean completed,BatchEvidence batch,
                int outputIndex,long countedOutput){
            this.context=context;this.revision=revision;this.nextNode=nextNode;this.remaining=remaining;this.rounds=rounds;
            this.collected=Collections.unmodifiableList(new ArrayList<>(collected));
            this.debts=Collections.unmodifiableList(new ArrayList<>(debts));
            this.pending=pending==null?null:Collections.unmodifiableMap(map(canonical(pending,0)));
            this.settledRequest=settledRequest;
            this.outputIndex=outputIndex;this.countedOutput=countedOutput;
            this.completed=completed;
            this.batch=batch;batchRecipeNodeId=batch==null?null:batch.recipeNodeId;batchRuns=batch==null?0:batch.runs;
            batchNodeIds=batch==null?Collections.emptyList():batch.nodeIds;
        }
        public Snapshot withProgress(int index,long count,long completedRounds){
            Snapshot result=update(index,count,completedRounds,index==nextNode?collected:Collections.emptyList(),debts,pending);
            return index<0?result.clearBatch():result;
        }
        public Snapshot withBatch(int recipeNodeId,long runs,List<String> nodeIds){
            return withBatch(recipeNodeId,runs,nodeIds,0);
        }
        public Snapshot withBatch(int recipeNodeId,long runs,List<String> nodeIds,long chanceCollectLimit){
            return withBatch(recipeNodeId,runs,nodeIds,chanceCollectLimit,Collections.emptyMap());
        }
        public Snapshot withBatch(int recipeNodeId,long runs,List<String> nodeIds,long chanceCollectLimit,Map<String,Map<String,Long>> machineItemUse){
            return withBatch(recipeNodeId,runs,nodeIds,chanceCollectLimit,machineItemUse,Collections.emptyMap());
        }
        public Snapshot withBatch(int recipeNodeId,long runs,List<String> nodeIds,long chanceCollectLimit,
                Map<String,Map<String,Long>> machineItemUse,Map<String,Map<String,Long>> machineFluidUse){
            return withBatch(new BatchEvidence(recipeNodeId,runs,nodeIds,chanceCollectLimit,machineItemUse,machineFluidUse,
                    Collections.emptyMap(),Collections.emptyMap()));
        }
        public Snapshot withBatch(SerialRecipePlan.Batch frozen){
            List<String> ids=new ArrayList<>();for(SerialRoute.Node node:frozen.nodes){ids.add(node.id);}
            return withBatch(new BatchEvidence(frozen.recipeNodeId,frozen.runs,ids,frozen.maximumPrimaryItems,
                    frozen.machineItemUse,frozen.machineFluidUse,frozen.slotInputs,frozen.inputFluidLayout));
        }
        private Snapshot withBatch(BatchEvidence evidence){
            if(nextNode!=-1||pending!=null||completed){throw new IllegalStateException("只有本轮目标核对结束才能冻结新配方批次");}
            return new Snapshot(context,revision,nextNode,remaining,rounds,collected,debts,pending,settledRequest,false,evidence);
        }
        public Snapshot clearBatch(){
            if(nextNode!=-1){throw new IllegalStateException("只有批次边界才能清除冻结配方");}
            return new Snapshot(context,revision,nextNode,remaining,rounds,collected,debts,pending,settledRequest,completed,null);
        }
        public Snapshot withCollectionProgress(List<Long> counts){
            return update(nextNode,remaining,rounds,counts,debts,pending);
        }
        /** 同一笔收货只推进一个资源，账本再按原请求复核实搬总量、身份与位置。 */
        public Snapshot withOutputReceipt(int index,int size,long moved,long counted){
            if(settledRequest==null||outputIndex>=0||size<1||size>32||index<0||index>=size
                    ||moved<=0||counted<0||counted>moved||!collected.isEmpty()&&collected.size()!=size){
                throw new IllegalArgumentException("收货回执缺失或抵扣数量与资源范围无效");
            }
            List<Long> counts=new ArrayList<>(collected.isEmpty()?Collections.nCopies(size,0L):collected);
            counts.set(index,Math.addExact(counts.get(index),moved-counted));
            return new Snapshot(context,revision,nextNode,remaining,rounds,counts,debts,null,settledRequest,false,batch,index,counted);
        }
        public Snapshot withDebt(Debt debt){
            List<Debt> next=new ArrayList<>(debts);
            Objects.requireNonNull(debt);
            Debt same=next.stream().filter(current->current.slot.sameInventorySlot(debt.slot)
                    &&current.identity.equals(debt.identity)).findFirst().orElse(null);
            if(same==null){next.add(debt);}
            else if(debt.amount>same.amount){next.set(next.indexOf(same),debt);}
            return update(nextNode,remaining,rounds,collected,next,pending);
        }
        public Snapshot withoutDebt(Debt debt){
            List<Debt> next=new ArrayList<>(debts);
            if(!next.remove(debt)){throw new IllegalArgumentException("催化剂归还记录不存在");}
            return update(nextNode,remaining,rounds,collected,next,pending);
        }
        public Snapshot withPending(Map<String,Object> request){
            if(pending!=null||settledRequest!=null){throw new IllegalStateException("已有催化剂动作等待持久确认");}
            Map<String,Object> frozen=map(canonical(Objects.requireNonNull(request),0));
            if(frozen.isEmpty()){throw new IllegalArgumentException("催化剂动作缺少请求");}
            return update(nextNode,remaining,rounds,collected,debts,Collections.unmodifiableMap(frozen));
        }
        public Snapshot rebindUnsentWindow(Map<String,Object> request){
            Snapshot next=update(nextNode,remaining,rounds,collected,debts,request);
            if(!sameWindowAction(pending,next.pending)||!window.compareAndSet(Window.UNSENT,Window.NONE)){
                throw new IllegalArgumentException("原生动作已派发、结果未知或新窗口请求不一致");
            }
            next.window.set(Window.REBOUND);
            return next;
        }
        /** 仅本轮内存持有的未派发许可可取消。草稿保留完整原请求，持久核对后才释放，不生成搬运回执。 */
        public Snapshot cancelUnsentWindow(Map<String,Object> request){
            if(!sameRequest(pending,request)||!window.compareAndSet(Window.UNSENT,Window.NONE)){
                throw new IllegalArgumentException("原生动作已经派发或无法证明未执行，禁止撤销");
            }
            Snapshot draft=update(nextNode,remaining,rounds,collected,debts,pending);
            draft.window.set(Window.CANCELLED);
            return draft;
        }
        public void claimNativeDispatch(Map<String,Object> request){
            if(!sameRequest(pending,request)||!window.compareAndSet(Window.UNSENT,Window.NONE)){
                throw new IllegalArgumentException("原生动作没有本轮写前派发许可");
            }
        }
        /** 只在真实同一动作已核对结果后调用，不能从读出的 pending 自动重发。 */
        public Snapshot confirmed(Map<String,Object> confirmedRequest){
            if(!sameRequest(pending,confirmedRequest)||nativeInputMove(pending)){
                throw new IllegalArgumentException("实物确认不属于在途催化剂动作");
            }
            return settle();
        }
        /** 原生槽搬运还需两端实物数量证据，只有原请求不能结算。 */
        public Snapshot confirmedCatalyst(Map<String,Object> receipt){
            fields(receipt,"request","sourceAfter","targetAfter");
            if(!sameRequest(pending,map(receipt.get("request")))||!nativeInputMove(pending)
                    ||"GT_INPUT_CLEANUP".equals(pending.get("kind"))&&!Boolean.FALSE.equals(pending.get("install"))){
                throw new IllegalArgumentException("原生搬运回执不属于在途催化剂操作");
            }
            Stack from=Stack.fromData(map(pending.get("source"))),to=Stack.fromData(map(pending.get("target")));
            Stack sourceAfter=Stack.fromData(map(receipt.get("sourceAfter")));
            Stack targetAfter=Stack.fromData(map(receipt.get("targetAfter")));
            int moved=integer(pending,"count");
            String identity=string(pending,"item");
            if(moved<=0||from.count<moved||!identity.equals(from.item)||to.count>0&&!identity.equals(to.item)
                    ||sourceAfter.count!=from.count-moved||sourceAfter.count>0&&!identity.equals(sourceAfter.item)
                    ||targetAfter.count!=to.count+moved||!identity.equals(targetAfter.item)){
                throw new IllegalArgumentException("原生搬运回执中的催化剂身份或数量不守恒");
            }
            return settle();
        }
        private Snapshot settle(){
            return new Snapshot(context,revision,nextNode,remaining,rounds,collected,debts,null,pending,false,batch);
        }
        /** 在真实目标和归还都已确认后关闭本轮，允许之后编辑同树路线。 */
        public Snapshot complete(){
            requireCompletion(this);
            return new Snapshot(context,revision,nextNode,0,rounds,collected,debts,null,settledRequest,true,batch);
        }
        Snapshot completeReturn(int returning){
            if(nextNode!=returning){throw new IllegalStateException("催化剂归还阶段未确认");}
            return withProgress(-1,0,rounds).complete();
        }
        boolean completed(){return completed;}
        private boolean sameProgress(Snapshot other){
            return nextNode==other.nextNode&&remaining==other.remaining&&rounds==other.rounds
                    &&collected.equals(other.collected)&&debts.equals(other.debts)&&completed==other.completed&&sameBatch(this,other);
        }
        private Snapshot update(int index,long count,long completedRounds,List<Long> counts,List<Debt> nextDebts,Map<String,Object> nextPending){
            return new Snapshot(context,revision,index,count,completedRounds,counts,nextDebts,nextPending,settledRequest,false,batch);
        }
        private Map<String,Object> toData(boolean recipeMode){
            List<Object> entries=new ArrayList<>();
            debts.forEach(debt->entries.add(debt.toData()));
            Map<String,Object> value=data("schema",recipeMode?2:1,"context",context,"revision",revision,"nextNode",nextNode,"remaining",remaining,
                    "rounds",rounds,"collected",collected,"debts",entries,"pending",pending,"completed",completed);
            if(recipeMode){value=new LinkedHashMap<>(value);value.put("batch",batch==null?null:batch.toData());}
            return value;
        }
    }

    private static List<?> list(Object value,int limit){
        if(!(value instanceof List<?>)||((List<?>)value).size()>limit){throw new IllegalArgumentException("催化剂记录列表无效");}
        return (List<?>)value;
    }

    private static String digest(Object data) {
        byte[] bytes=JSON.toJson(canonical(data,0)).getBytes(StandardCharsets.UTF_8);
        try{
            StringBuilder result=new StringBuilder(64);
            for(byte part:MessageDigest.getInstance("SHA-256").digest(bytes)){
                result.append(Character.forDigit((part&255)>>>4,16)).append(Character.forDigit(part&15,16));
            }
            return result.toString();
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException("无法计算催化剂记录身份",impossible);}
    }

    private static Object canonical(Object value,int depth){
        if(depth>32){throw new IllegalArgumentException("催化剂记录嵌套超限");}
        if(value instanceof Map<?,?>){
            Map<String,Object> result=new TreeMap<>();
            map(value).forEach((name,entry)->result.put(name,canonical(entry,depth+1)));
            return Collections.unmodifiableMap(result);
        }
        if(value instanceof List<?>){
            List<Object> result=new ArrayList<>();
            ((List<?>)value).forEach(entry->result.add(canonical(entry,depth+1)));
            return Collections.unmodifiableList(result);
        }
        if(value instanceof Byte||value instanceof Short||value instanceof Integer||value instanceof Long){return ((Number)value).longValue();}
        if(value==null||value instanceof String||value instanceof Boolean){return value;}
        throw new IllegalArgumentException("催化剂记录需要纯数据及精确整数");
    }
}
