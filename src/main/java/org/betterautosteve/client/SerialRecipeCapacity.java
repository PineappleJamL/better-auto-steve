package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 绑定认证逐次读取结构；没有容量证据时不能发布可执行配置。 */
final class SerialRecipeCapacity {
    interface Access {
        Capacity item(Endpoint endpoint,String identity)throws Exception;
        Capacity fluid(GenericFluidPort.Address address,String identity,boolean input)throws Exception;
        default Capacity collectionItem(Endpoint endpoint,String identity)throws Exception{return item(endpoint,identity);}
        default Capacity collectionFluid(GenericFluidPort.Address address,String identity)throws Exception{return fluid(address,identity,false);}
        default Capacity alternativeFluid(GenericFluidPort.Address address,String identity)throws Exception{return fluid(address,identity,true);}
        default boolean capacityPending(){return false;}
        default boolean hasItemSample(String identity)throws Exception{return false;}
    }
    /** 仅在本次服务端配置租约内保留逐站核验的结构容量，不缓存库存、权限或世界对象。 */
    static final class CollectionReceipts {
        private final Map<Endpoint,Integer> slots=new LinkedHashMap<>();
        private String slotSnapshot;
        int slotLimit(String snapshot,Endpoint endpoint){
            return snapshot.equals(slotSnapshot)?slots.getOrDefault(endpoint,0):0;
        }
        interface SlotLimit {int read(Endpoint point)throws ReflectiveOperationException;}
        void rememberSlots(NativeConfigurationWindow.Ticket ticket,List<Endpoint> added,SlotLimit read)throws ReflectiveOperationException{
            ConfigurationRead.Request request=ticket.request;
            if(ticket.state!=NativeConfigurationWindow.State.CLOSED||!ticket.error.isEmpty()||!request.nativeSlotWindow
                    ||added.isEmpty()||added.size()>64){throw new IllegalArgumentException("共用收货槽位关闭未确认");}
            for(Endpoint slot:added){
                boolean machine=request.expectedDoubleChest==null
                        ?slot.doubleChestAxis==0&&slot.x==request.x&&slot.y==request.y&&slot.z==request.z
                        :slot.physicalInventoryId().equals(request.expectedDoubleChest.physicalInventoryId());
                boolean allowed=ticket.kind==ConfigurationRead.Kind.INVENTORY
                        ?ticket.accessibleSides.getOrDefault(slot.side,Collections.emptyList()).contains(slot.slot)
                        :ticket.kind==ConfigurationRead.Kind.CHEST||ticket.kind==ConfigurationRead.Kind.FURNACE&&slot.slot==2;
                if(!machine||!allowed||slot.inventorySlots!=ticket.machineSlotCount||!request.worldKey.equals(slot.worldKey)
                        ||request.dimension!=slot.dimension||ticket.slots.stream().noneMatch(value->!value.playerInventory&&value.physicalSlot==slot.slot)){
                    throw new IllegalArgumentException("收货槽不属于本次确认的机器或访问面");
                }
            }
            // 确认整批都来自当前物理窗口后，才读取这一个库存的结构上限。
            int limit=read.read(added.get(0));
            if(limit<1){throw new IllegalArgumentException("无法确认收货槽容量");}
            if(!request.snapshotId.equals(slotSnapshot)){slots.clear();slotSnapshot=request.snapshotId;}
            for(Endpoint slot:added){
                if(slots.size()>=128){slots.remove(slots.keySet().iterator().next());}
                slots.put(slot,limit);
            }
        }
        private static final class Receipt {
            final String snapshot;
            final Set<String> identities;
            final Capacity capacity;
            Receipt(ConfigurationRead.Request request,GenericFluidPort.Observation observed){
                snapshot=request.snapshotId;identities=request.requiredFluids;capacity=Capacity.fluid(tankCapacity(observed));
            }
        }
        // Address 是服务端交回草稿的不可变对象。相同坐标重新构造的地址不能复用这次证明。
        private final Map<GenericFluidPort.Address,Receipt> receipts=new LinkedHashMap<>();
        void remember(ConfigurationRead.Request request,GenericFluidPort.Observation observed){
            if(request.kind!=ConfigurationRead.Kind.FLUID||request.requiredFluids.isEmpty()||observed==null){return;}
            GenericFluidPort.Address point=observed.address;
            if(!Boolean.TRUE.equals(observed.directionAllowed)||!Boolean.FALSE.equals(observed.fillDirection)
                    ||!request.requiredFluids.contains(observed.checkedFluidIdentity)||!request.worldKey.equals(point.worldKey)
                    ||request.dimension!=point.dimension||request.x!=point.x||request.y!=point.y||request.z!=point.z){return;}
            Receipt proof=new Receipt(request,observed);
            if(receipts.size()>=128){receipts.remove(receipts.keySet().iterator().next());}
            receipts.put(point,proof);
        }
        Capacity find(String snapshot,GenericFluidPort.Address address,String identity){
            Receipt proof=receipts.get(address);
            return proof!=null&&proof.snapshot.equals(snapshot)&&proof.identities.contains(identity)?proof.capacity:null;
        }
    }
    private interface Read { Capacity capture(Access access)throws Exception; }
    private static final class Binding {
        final int group;final String key;final Read read;final boolean optional;
        Binding(int group,String key,Read read,boolean optional){this.group=group;this.key=key;this.read=read;this.optional=optional;}
    }
    private final SerialRoute route;
    private final ExecutionPlan editPlan;
    private final int editedRecipe;
    private SerialRoute repairBase;
    private boolean implicitRepair;
    boolean implicitRepair(){return implicitRepair;}
    void repairImplicit(SerialRoute prior){repairOnly(prior);implicitRepair=true;}
    // 从失效列表进入时只提交玩家编辑的配方，不能把新机器复制到其它同配方节点。
    void repairOnly(SerialRoute prior){repairBase=prior;}
    boolean repairing(){return repairBase!=null;}
    void verifyRepairBase(SerialRoute disk){
        if(repairing()&&!org.betterautosteve.task.SerialRouteStore.sameRoute(repairBase,disk)){
            throw new IllegalStateException("原节点配置已变化，请重新检查失效列表");
        }
    }
    private final List<WorkbenchSelection> workbenches;
    private final Access defaultAccess;
    private final Map<String,Boolean> samples=new LinkedHashMap<>();
    private final List<Map<String,Capacity>> capacities=new ArrayList<>();
    private final List<Binding> bindings=new ArrayList<>();
    private int index;
    SerialRecipeCapacity(SerialRoute route,Access access){
        this(null,route,access);
    }
    SerialRecipeCapacity(ExecutionPlan plan,SerialRoute route,Access access){
        this(plan,route,access,-1);
    }
    SerialRecipeCapacity(ExecutionPlan plan,SerialRoute route,Access access,int editedRecipe){
        this(plan,null,route,editedRecipe,access,null,Collections.emptyList());
    }

    /** 在客户端只生成一次新绑定清单。取样和服务端逐刻核验共同使用此清单。 */
    static SerialRecipeCapacity forEdit(ExecutionPlan plan,SerialRoute prior,SerialRoute next,int editedRecipe){
        return forEdit(plan,prior,next,editedRecipe,null);
    }
    static SerialRecipeCapacity forEdit(ExecutionPlan plan,SerialRoute prior,SerialRoute next,int editedRecipe,SerialRoute.Node rebound){
        return forEdit(plan,prior,next,editedRecipe,rebound,Collections.emptyList());
    }
    static SerialRecipeCapacity forEdit(ExecutionPlan plan,SerialRoute prior,SerialRoute next,int editedRecipe,
            SerialRoute.Node rebound,List<WorkbenchSelection> workbenches){
        if(!prior.worldKey.equals(next.worldKey)||!prior.playerUuid.equals(next.playerUuid)||prior.dimension!=next.dimension){
            throw new IllegalArgumentException("配置的玩家或世界已改变");
        }
        return new SerialRecipeCapacity(plan,prior,next,editedRecipe,null,rebound,workbenches);
    }
    Map<String,Boolean> sampleRequirements(){return Collections.unmodifiableMap(samples);}
    SerialRoute submittedRoute(){return route;}

    private SerialRecipeCapacity(ExecutionPlan plan,SerialRoute prior,SerialRoute route,int editedRecipe,Access defaultAccess,
            SerialRoute.Node rebound,List<WorkbenchSelection> workbenches){
        this.workbenches=workbenches;
        this.route=route;
        this.editPlan=prior==null?null:plan;
        this.editedRecipe=editedRecipe;
        this.defaultAccess=defaultAccess;
        if(route.recipes==null){return;}
        Map<String,SerialRoute.Node> saved=new LinkedHashMap<>();
        if(prior!=null){for(SerialRoute.Node node:prior.nodes){saved.put(node.id,node);}}
        for(int i=0;i<route.recipes.groups.size();i++){
            Group group=route.recipes.groups.get(i);
            Group old=prior==null||prior.recipes==null?null:prior.recipes.group(group.recipeNodeId);
            Set<String> changed=new java.util.HashSet<>();
            if(prior!=null){
                if(group.recipeNodeId==editedRecipe&&capacityNode(rebound)){
                    for(SerialRoute.Node member:SerialItemInputDraft.members(route,rebound)){changed.add(member.id);}
                }
                for(SerialRoute.Node node:route.nodes){
                    if(!group.nodeIds.contains(node.id)||!capacityNode(node)){continue;}
                    SerialRoute.Node before=saved.get(node.id);
                    if(old==null||!old.nodeIds.contains(node.id)||before==null
                            ||SerialEditorDraft.dirty(before,node,SerialEditorDraft.quantity(before))){
                        changed.add(node.id);
                    }
                }
                // 删除需要移除失效凭据，原位重新选槽会由编辑器主动撤销旧凭据。
                boolean removed=old!=null&&old.nodeIds.stream().anyMatch(id->!group.nodeIds.contains(id)&&capacityNode(saved.get(id)));
                if(changed.isEmpty()&&!removed&&(old==null||group.capacities.keySet().containsAll(old.capacities.keySet()))){
                    capacities.add(group.capacities);
                    continue;
                }
            }
            capacities.add(new LinkedHashMap<>());
            ExecutionPlan.Node recipe=plan==null?null:SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            boolean alternatives=recipe!=null&&!recipe.verifiedItemAlternatives.isEmpty()
                    &&SerialRecipePlan.singleMachine(group,route.nodes);
            for(SerialRoute.Node node:route.nodes){
                if(!group.nodeIds.contains(node.id)||!capacityNode(node)){continue;}
                boolean check=prior==null||changed.contains(node.id);
                // 未变更的同组端点仅沿用已有凭据。显式撤销的旧键须重新认证。
                Map<String,Capacity> previous=check?null:old.capacities;
                if(node.collection!=null){
                    for(SerialRoute.Resource resource:node.collection.resources){
                        if(resource.fluid){
                            for(GenericFluidPort.Address address:node.collection.fluidPorts){
                                add(i,group,SerialRecipeConfiguration.fluidKey(address,resource.identity),
                                        access->access.collectionFluid(address,resource.identity),false,null,previous);
                            }
                        }else{
                            List<String> outputs=recipe!=null&&recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT
                                    &&recipe.verifiedOutputAlternatives.size()>1
                                    &&recipe.verifiedOutputAlternatives.contains(resource.identity)
                                    ?recipe.verifiedOutputAlternatives:Collections.singletonList(resource.identity);
                            for(Endpoint endpoint:node.collection.itemSlots){
                                for(String identity:outputs){
                                    add(i,group,SerialRecipeConfiguration.itemKey(endpoint,identity),
                                            access->access.collectionItem(endpoint,identity),false,identity,previous);
                                }
                            }
                        }
                    }
                }else if(node.kind.fluid()&&node.fluid!=null&&node.identity!=null){
                    if(node.kind==SerialRoute.Kind.FLUID_INPUT&&recipe!=null&&group.recipeNodeId!=editedRecipe
                            &&deferSwitchedInput(i,group,node,recipe)){continue;}
                    addFluid(i,group,node.fluid,node.identity,node.kind.input(),previous);
                    if(node.kind==SerialRoute.Kind.FLUID_INPUT&&recipe!=null){
                        for(String actual:recipe.verifiedFluidAlternatives.getOrDefault(node.identity,Collections.emptyList())){
                            if(actual.equals(node.identity)){continue;}
                            String key=SerialRecipeConfiguration.alternativeFluidKey(node.fluid,node.identity,actual);
                            if(group.capacities.containsKey(key)||check&&group.recipeNodeId==editedRecipe){
                                add(i,group,key,access->access.alternativeFluid(node.fluid,actual),true,null,null);
                            }
                        }
                    }
                }else if((node.kind.input()||node.kind==SerialRoute.Kind.ITEM_OUTPUT)&&node.item!=null&&node.identity!=null){
                    String primary=SerialRecipeConfiguration.itemKey(node.item,node.identity);
                    boolean rebind=previous!=null&&previous.containsKey(primary)&&!group.capacities.containsKey(primary);
                    addItem(i,group,node.item,node.identity,previous);
                    if(node.kind==SerialRoute.Kind.ITEM_OUTPUT&&recipe!=null
                            &&recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT
                            &&recipe.verifiedOutputAlternatives.size()>1){
                        for(String candidate:recipe.verifiedOutputAlternatives){
                            if(!candidate.equals(node.identity)){addItem(i,group,node.item,candidate,previous);}
                        }
                    }
                    if(node.kind==SerialRoute.Kind.ITEM_INPUT&&alternatives){
                        for(String variant:recipe.verifiedItemAlternatives.getOrDefault(node.identity,Collections.emptyList())){
                            if(variant.equals(node.identity)){continue;}
                            String key=SerialRecipeConfiguration.alternativeItemKey(node.item,node.identity,variant);
                            if(group.capacities.containsKey(key)||(check||rebind)&&group.recipeNodeId==editedRecipe){
                                add(i,group,key,access->access.hasItemSample(variant)?access.item(node.item,variant):null,true,variant,null);
                            }
                        }
                    }
                }
            }
            if(recipe!=null&&!recipe.verifiedCatalystAlternatives.isEmpty()){
                for(org.betterautosteve.task.CatalystRouteBindings.Binding binding:route.catalystBindings){
                    if(binding.recipeNodeId!=group.recipeNodeId){continue;}
                    for(Map.Entry<String,Endpoint> catalyst:binding.catalystSlots.entrySet()){
                        for(String actual:recipe.verifiedCatalystAlternatives.getOrDefault(catalyst.getKey(),Collections.singletonList(catalyst.getKey()))){
                            if(!actual.equals(catalyst.getKey())&&(prior==null||group.capacities.containsKey(
                                    SerialRecipeConfiguration.itemKey(catalyst.getValue(),actual)))){
                                addItem(i,group,catalyst.getValue(),actual,null);
                            }
                        }
                    }
                }
            }
        }
    }
    private static boolean capacityNode(SerialRoute.Node node){
        return node!=null&&(node.kind.input()||node.kind.collection()||node.kind==SerialRoute.Kind.ITEM_OUTPUT
                ||node.kind==SerialRoute.Kind.FLUID_OUTPUT);
    }
    /** 另存其它配置时玩家可能已远离该端口。只保留原身份的证据，新主选等本轮到站再核。 */
    private boolean deferSwitchedInput(int index,Group group,SerialRoute.Node node,ExecutionPlan.Node recipe){
        if(group.capacities.containsKey(SerialRecipeConfiguration.fluidKey(node.fluid,node.identity))){return false;}
        boolean prior=false;
        for(String identity:recipe.verifiedFluidAlternatives.getOrDefault(node.identity,Collections.emptyList())){
            String key=SerialRecipeConfiguration.fluidKey(node.fluid,identity);
            Capacity saved=group.capacities.get(key);
            if(saved!=null&&saved.fluid){capacities.get(index).put(key,saved);prior=true;}
        }
        return prior;
    }
    private void addItem(int index,Group group,Endpoint point,String identity,Map<String,Capacity> previous){
        add(index,group,SerialRecipeConfiguration.itemKey(point,identity),access->access.item(point,identity),false,identity,previous);
    }
    private void addFluid(int index,Group group,GenericFluidPort.Address point,String identity,boolean input,Map<String,Capacity> previous){
        add(index,group,SerialRecipeConfiguration.fluidKey(point,identity),access->access.fluid(point,identity,input),false,null,previous);
    }
    private void add(int groupIndex,Group group,String key,Read read,boolean optional,String sample,Map<String,Capacity> retained){
        if(capacities.get(groupIndex).containsKey(key)||bindings.stream().anyMatch(value->value.group==groupIndex&&value.key.equals(key))){return;}
        Capacity previous=group.capacities.get(key);
        if(previous!=null){capacities.get(groupIndex).put(key,previous);}
        else if(retained==null||retained.containsKey(key)){
            bindings.add(new Binding(groupIndex,key,read,optional));
            if(sample!=null){samples.merge(sample,!optional,Boolean::logicalOr);}
        }
    }
    SerialRoute poll()throws Exception {return poll(defaultAccess);}
    SerialRoute poll(Access access)throws Exception {
        if(index<bindings.size()){
            Binding binding=bindings.get(index);Capacity capacity=binding.read.capture(access);
            if(capacity==null&&binding.optional&&!access.capacityPending()){index++;return null;}
            if(capacity==null){return null;}
            capacities.get(binding.group).put(binding.key,capacity);index++;return null;
        }
        if(route.recipes==null){return route;}
        List<Group> groups=new ArrayList<>();
        boolean changed=false;
        for(int i=0;i<route.recipes.groups.size();i++){
            Group original=route.recipes.groups.get(i);
            if(capacities.get(i)==original.capacities){groups.add(original);}
            else{groups.add(original.withCapacities(capacities.get(i)));changed=true;}
        }
        SerialRoute certified=changed?route.withRecipes(new SerialRecipeConfiguration(groups,route.recipes.slotCandidates)):route;
        // 核验源组后再生成副本，副本 UUID 变化不会引起额外取样。
        return synchronizeIdenticalRecipes(certified);
    }
    SerialRoute synchronizeIdenticalRecipes(SerialRoute certified){
        return !repairing()&&editPlan!=null&&editedRecipe>=0
                ?SerialRecipeEditor.synchronizeIdenticalRecipes(editPlan,certified,editedRecipe,workbenches):certified;
    }

    /** 一次到站只能证明同一实际端口、同一面和同一完整流体身份。多个绑定共享该次观察。 */
    static final class FluidCheck {
        final GenericFluidPort.Address endpoint;
        final String identity,key;
        final int recipeId;
        boolean required;
        private final Map<Integer,Map<String,SerialRoute.Node>> bindings=new LinkedHashMap<>();

        FluidCheck(int recipeId,GenericFluidPort.Address endpoint,String identity,String key){
            this.recipeId=recipeId;this.endpoint=endpoint;this.identity=identity;this.key=key;
        }

        boolean usedBy(Set<Integer> active){return !Collections.disjoint(active,bindings.keySet());}

        boolean coversShortfall(ExecutionPlan plan,Set<Integer> active,Set<String> missing){
            for(Map.Entry<Integer,Map<String,SerialRoute.Node>> entry:bindings.entrySet()){
                if(!active.contains(entry.getKey())){continue;}
                ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,entry.getKey());
                for(SerialRoute.Node input:entry.getValue().values()){
                    if(missing.contains(input.identity)||!Collections.disjoint(missing,
                            recipe.verifiedFluidAlternatives.getOrDefault(input.identity,Collections.emptyList()))){return true;}
                }
            }
            return false;
        }

        SerialRoute apply(SerialRoute route,GenericFluidPort.Observation observed){
            if(!endpoint.toData().equals(observed.address.toData())||!identity.equals(observed.checkedFluidIdentity)
                    ||!Boolean.TRUE.equals(observed.fillDirection)){
                throw new IllegalStateException("流体容量核验的端口、身份或输入方向已变化");
            }
            if(!Boolean.TRUE.equals(observed.directionAllowed)||observed.directedTank<0
                    ||observed.directedTank>=observed.tanks.size()||observed.tanks.get(observed.directedTank).capacityMb<1){
                return route;
            }
            Capacity measured=Capacity.fluid(tankCapacity(observed));
            SerialRecipeConfiguration refreshed=route.recipes;
            for(Map.Entry<Integer,Map<String,SerialRoute.Node>> entry:bindings.entrySet()){
                Group group=refreshed.group(entry.getKey());
                Map<String,Capacity> capacities=new LinkedHashMap<>(group.capacities);
                entry.getValue().forEach((capacityKey,input)->{
                    if(!route.nodes.contains(input)||!group.nodeIds.contains(input.id)){
                        throw new IllegalStateException("流体容量核验期间输入节点已变化");
                    }
                    capacities.put(capacityKey,measured);
                });
                refreshed=refreshed.withGroup(group.withCapacities(capacities));
            }
            return route.withRecipes(refreshed);
        }
    }

    static List<FluidCheck> missingFluids(ExecutionPlan plan,SerialRoute route){
        return missingFluids(plan,route,null);
    }

    /** 只为当前树已配置的入口补证。没有足够一份的替代库存时不为该替代品走到机器。 */
    static List<FluidCheck> missingFluids(ExecutionPlan plan,SerialRoute route,Map<String,Long> stock){
        if(route.recipes==null){return Collections.emptyList();}
        Map<String,FluidCheck> checks=new LinkedHashMap<>();
        Map<String,SerialRecipeConfiguration.SlotCandidates> explicit=new LinkedHashMap<>();
        for(SerialRecipeConfiguration.SlotCandidates slot:route.recipes.slotCandidates){
            if(slot.input&&slot.fluid){explicit.put(slot.routeNodeId,slot);}
        }
        for(SerialRoute.Node node:route.nodes){
            if(node.kind!=SerialRoute.Kind.FLUID_INPUT||node.fluid==null||node.identity==null){continue;}
            Group group=route.recipes.groupFor(node.id);
            if(group==null||plan.unavailableRecipes.containsKey(group.recipeNodeId)
                    ||plan.scoped()&&!plan.configuredNodeIds.contains(group.recipeNodeId)){continue;}
            ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,group.recipeNodeId);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)||!recipe.fluidInputsMbPerRun.containsKey(node.identity)){continue;}
            SerialRecipeConfiguration.SlotCandidates slot=explicit.get(node.id);
            for(String actual:recipe.verifiedFluidAlternatives.getOrDefault(node.identity,Collections.singletonList(node.identity))){
                boolean selected=actual.equals(node.identity);
                long perRun=recipe.alternativeFluidAmount(node.identity,actual);
                if(!selected&&stock!=null&&stock.getOrDefault(actual,0L)<perRun){continue;}
                if(slot!=null&&slot.candidates.stream().noneMatch(value->value.consumed&&value.identity.equals(actual)
                        &&value.amount==perRun)){continue;}
                String key=SerialRecipeConfiguration.alternativeFluidKey(node.fluid,node.identity,actual);
                Capacity saved=group.capacities.get(key);
                if(saved!=null&&saved.fluid){continue;}
                String physical=SerialRecipeConfiguration.fluidKey(node.fluid,actual);
                FluidCheck check=checks.computeIfAbsent(physical,ignored->new FluidCheck(recipe.id,node.fluid,actual,key));
                check.required|=selected;
                check.bindings.computeIfAbsent(recipe.id,ignored->new LinkedHashMap<>()).putIfAbsent(key,node);
                if(checks.size()>4096){throw new IllegalArgumentException("待核流体输入候选超过 4096 项");}
            }
        }
        return new ArrayList<>(checks.values());
    }

    static List<String> unverifiedInputs(ExecutionPlan.Node recipe,Group group,SerialRoute.Node node){
        List<String> result=new ArrayList<>();
        for(String variant:recipe.verifiedItemAlternatives.getOrDefault(node.identity,Collections.emptyList())){
            if(!variant.equals(node.identity)&&!group.capacities.containsKey(
                    SerialRecipeConfiguration.alternativeItemKey(node.item,node.identity,variant))){result.add(variant);}
        }
        return result;
    }

    static String unverifiedAlternative(ExecutionPlan plan,SerialRoute route,int recipeId){
        if(route.recipes==null){return "";}
        Group group=route.recipes.group(recipeId);
        ExecutionPlan.Node recipe=SerialRecipeConfiguration.recipe(plan,recipeId);
        if(group==null||recipe==null||recipe.verifiedItemAlternatives.isEmpty()){return "";}
        for(SerialRoute.Node node:route.nodes){
            if(!group.nodeIds.contains(node.id)||node.kind!=SerialRoute.Kind.ITEM_INPUT||node.item==null||node.identity==null){continue;}
            for(String variant:unverifiedInputs(recipe,group,node)){
                return "配方 #"+recipeId+" 槽 "+node.item.slot+" 未核实替代物 "+TreeCaptureDiagnostics.identity(variant)
                        +" 的完整样本或槽位容量";
            }
        }
        return "";
    }

    /** 用已证明的无标签候选身份生成单件容量样本，冷启动或服务端无需打开 NEI。 */
    static Object alternativeSample(String identity)throws ReflectiveOperationException {
        TreeConfigurationRenderer.VisualIdentity parsed=TreeConfigurationRenderer.parseIdentity(identity);
        if(parsed==null||parsed.hasNbt||parsed.damage==32767){return null;}
        int separator=parsed.registry.indexOf(':');
        Class<?> registry=Class.forName("cpw.mods.fml.common.registry.GameRegistry");
        Object item=registry.getMethod("findItem",String.class,String.class).invoke(null,
                parsed.registry.substring(0,separator),parsed.registry.substring(separator+1));
        if(item==null){return null;}
        Object stack=Class.forName("net.minecraft.item.ItemStack")
                .getConstructor(Class.forName("net.minecraft.item.Item"),int.class,int.class).newInstance(item,1,parsed.damage);
        Map<String,Object> sample=new PlayerInventoryReader().captureStack(stack);
        return identity.equals(sample.get("identity"))&&Integer.valueOf(1).equals(sample.get("count"))
                &&!NeiPlanAdapter.configurationSampleHasContainer(stack)?stack:null;
    }

    static void requireItem(Capacity saved,Endpoint point,String identity,int slotLimit,int stackLimit){
        if(saved==null||saved.fluid||saved.slotLimit!=slotLimit||saved.stackLimit!=stackLimit){
            throw new IllegalStateException("绑定容量已改变：("+point.x+","+point.y+","+point.z+") 槽 "+point.slot+" · "+identity
                    +"；保存上限 "+(saved==null?"未知":saved.slotLimit+"/"+saved.stackLimit)+"，实际 "+slotLimit+"/"+stackLimit);
        }
    }
    static long tankCapacity(GenericFluidPort.Observation observed){
        int tank=observed.directedTank;
        if(tank<0||tank>=observed.tanks.size()||observed.tanks.get(tank).capacityMb<1){
            throw new IllegalStateException("不能确认绑定流体端口的具体物理罐容量");
        }
        return observed.tanks.get(tank).capacityMb;
    }
    static void requireFluid(Capacity saved,GenericFluidPort.Observation observed){
        long actual=tankCapacity(observed);
        if(saved==null||!saved.fluid||saved.tankCapacity!=actual){
            GenericFluidPort.Address point=observed.address;
            throw new IllegalStateException("绑定容量已改变：("+point.x+","+point.y+","+point.z+") 流体面 "+point.side
                    +"；保存 "+(saved==null?"未知":saved.tankCapacity)+" mB，实际 "+actual+" mB");
        }
    }
}
