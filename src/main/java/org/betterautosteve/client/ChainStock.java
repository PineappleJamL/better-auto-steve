package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.Slot;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** 一次只读盘点。备选分支共用现场样本，分配结果独立；未选方案不消耗其它分支的库存。 */
final class ChainStock {
    static class Changed extends IllegalStateException {
        private static final long serialVersionUID=1L;
        Changed(String reason){super(reason);}
    }
    static final class BagChanged extends Changed {
        private static final long serialVersionUID=1L;
        final int slot;
        final String before,after;
        BagChanged(int slot,Stack old,Stack current){
            super("盘点期间物品栏发生变化，请重新核对");
            this.slot=slot;
            before=TreeCaptureDiagnostics.identity(old.item)+"*"+old.count;
            after=TreeCaptureDiagnostics.identity(current.item)+"*"+current.count;
        }
    }
    private final Samples samples;
    final Bag carried=new Bag();
    private final Map<String,Long> whole,liquid,opened,borrowed;
    ChainStock(){
        samples=new Samples();whole=new HashMap<>();liquid=new HashMap<>();opened=new HashMap<>();borrowed=new HashMap<>();
    }
    private ChainStock(ChainStock origin){
        carried.copyFrom(origin.carried);
        samples=origin.samples;whole=new HashMap<>(origin.whole);
        liquid=new HashMap<>(origin.liquid);opened=new HashMap<>(origin.opened);
        borrowed=new HashMap<>(origin.borrowed);
    }
    ChainStock copy(){return new ChainStock(this);}
    boolean unclaimed(){return whole.isEmpty()&&liquid.isEmpty();}
    // 单罐的输入、输出和已授权共享来源共用余额。仅实证独立双罐时给输入单列余额。
    static String inputKey(Address at,String identity,boolean separate){
        return at.physicalOwnerId()+(separate?"|input|":"|fluid|")+identity;
    }
    long availableTank(String physical,long observed){
        return Math.max(0L,observed-liquid.getOrDefault(physical,0L));
    }

    /** 只限制可取数量，不能从预检样本取得操作许可。背包按身份，仓储按实际槽位和身份。 */
    static final class Bag {
        final Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
        private final Map<String,Long> stored=new HashMap<>(),tanks=new HashMap<>();
        // 仅分配过的预留需要份额标识。副本沿用同一个标识，同槽不同任务各自分配。
        private final Map<String,Map<Object,Long>> shares=new HashMap<>();
        // 同槽按预检时的起始 mB 标识每份。差量和副本保留该标识，不能把各层单独向上取整后再相加。
        private final Map<String,TreeMap<Long,Long>> contained=new HashMap<>();
        private final Map<String,Contents> carriers=new HashMap<>();
        // 同一父节点的所有分支共用此预留来源。父树重盘后，这部分背包用量已由 claim 保护。
        private Bag parentStorage;
        Bag parentStorage(){return parentStorage;}
        void includeParent(Bag parent){
            include(parent);
            parentStorage=parent;
        }
        void includeBranch(Bag later,Map<String,Long> counted){
            includeBranch(later,counted,null);
        }
        void includeBranch(Bag later,Map<String,Long> counted,Bag ancestors){
            includeBranch(later,counted,Collections.emptyMap(),ancestors);
        }
        void includeBranch(Bag later,Map<String,Long> counted,Map<String,Long> countedItems,Bag ancestors){
            // 父树实盘和预检可能指向同一份原位液。只合并父树本层的重叠，保留更早祖先和后续兄弟的独立份额。
            if(ancestors!=null&&later.parentStorage!=null){
                later.parentStorage.tanks.forEach((key,amount)->{
                    long own=heldFluid(key)-ancestors.heldFluid(key);
                    if(own>0){tanks.put(key,heldFluid(key)-Math.min(own,amount));}
                });
            }
            include(later);
            if(later.parentStorage==null){return;}
            later.parentStorage.items.forEach((id,amount)->{
                long overlap=Math.min(countedItems.getOrDefault(id,0L),Math.min(amount,later.items.getOrDefault(id,0L)));
                if(overlap>0){items.computeIfPresent(id,(key,value)->value-overlap);}
            });
            later.parentStorage.fluids.forEach((id,amount)->{
                long overlap=Math.min(counted.getOrDefault(id,0L),Math.min(amount,later.fluids.getOrDefault(id,0L)));
                if(overlap>0){fluids.computeIfPresent(id,(key,value)->value-overlap);}
            });
        }
        boolean empty(){return items.isEmpty()&&fluids.isEmpty()&&stored.isEmpty()&&tanks.isEmpty()&&contained.isEmpty();}
        private static String key(String slot,String identity){return slot.length()+":"+slot+identity;}
        private long heldMb(String id){
            Map<Long,Long> parts=contained.get(id);
            if(parts==null){return 0;}
            long total=0;
            for(long part:parts.values()){total=Math.addExact(total,part);}
            return total;
        }
        long heldItem(String slot,String identity){
            String id=key(slot,identity);
            long mb=heldMb(id);
            return Math.addExact(stored.getOrDefault(id,0L),mb==0?0:1+(mb-1)/carriers.get(identity).amountMb);
        }
        // 物品用途始终向上扣整件。只有现场同一部分排液载体允许共用最后一件的余量。
        int shareable(Slot slot,Contents actual){
            if(actual==null||!actual.partial||slot.count<heldItems(slot)){return 0;}
            long mb=heldMb(key(slot.endpoint.stockSlotId(),slot.item));
            if(mb==0||mb%actual.amountMb==0){return 0;}
            Contents saved=carriers.get(slot.item);
            if(saved.amountMb!=actual.amountMb||!actual.identity.equals(saved.identity)){return 0;}
            return actual.amountMb-(int)(mb%actual.amountMb);
        }
        void holdContents(String slot,String item,Contents contents,long offset,long amount){
            carriers.put(item,contents);
            contained.computeIfAbsent(key(slot,item),k->new TreeMap<>()).put(offset,amount);
        }
        // 以实际取料端的合并预留为准，从最后分配的份额向前迁移。回传各份额在仓中的新余额。
        Map<Long,Long> confirmedTake(String slot,String item,long remaining){
            String id=key(slot,item);
            long mb=heldMb(id);
            if(mb==0||heldItem(slot,item)<=remaining){return Collections.emptyMap();}
            Contents liquid=carriers.get(item);
            long moved=mb%liquid.amountMb;
            if(moved==0||heldItem(slot,item)!=remaining+1){
                throw new Changed("装液容器的实际余量与跨任务预留不一致，请重新核对");
            }
            Map<Long,Long> balances=new LinkedHashMap<>();
            for(Map.Entry<Long,Long> part:contained.get(id).descendingMap().entrySet()){
                long take=Math.min(moved,part.getValue());
                balances.put(part.getKey(),part.getValue()-take);
                moved-=take;
                if(moved==0){break;}
            }
            syncTake(slot,item,balances);
            return balances;
        }
        // 分支可能只含尾件中的一部分。按共同份额的余额差迁移，重复同步或无关分支都不会多扣。
        void syncTake(String slot,String item,Map<Long,Long> balances){
            String id=key(slot,item);
            Map<Long,Long> parts=contained.get(id);
            if(parts==null){return;}
            balances.forEach((offset,left)->{
                long held=parts.getOrDefault(offset,0L);
                if(held<=left){return;}
                if(left==0){parts.remove(offset);}else{parts.put(offset,left);}
                fluids.merge(carriers.get(item).identity,held-left,Math::addExact);
            });
            if(parts.isEmpty()){contained.remove(id);}
        }
        long heldItems(Slot slot){return slot.count==0?0:heldItem(slot.endpoint.stockSlotId(),slot.item);}
        boolean hasLiquidClaim(String slot,String item){return heldMb(key(slot,item))>0;}
        // 实盘观察仅随现场余量下调，不直接生成背包预留。
        void removeObserved(String slot,String item,long remaining){
            String id=key(slot,item);
            long held=stored.getOrDefault(id,0L);
            if(held<=remaining){return;}
            if(remaining==0){stored.remove(id);}else{stored.put(id,remaining);}
        }
        // 各视图可能同时引用父任务的一份预留。先按份额去重，再将同一笔搬运同步到每个视图。
        static void relocateItems(Set<Bag> views,String slot,String item,long remaining,long moved){
            String id=key(slot,item);
            Map<Object,Long> parts=new LinkedHashMap<>();
            for(Bag view:views){parts.putAll(view.shares.getOrDefault(id,Collections.emptyMap()));}
            long held=0;
            for(long amount:parts.values()){held=Math.addExact(held,amount);}
            long left=Math.min(moved,held-remaining);
            if(left<=0){return;}
            for(Map.Entry<Object,Long> part:parts.entrySet()){
                long take=Math.min(left,part.getValue());
                for(Bag view:views){
                    Map<Object,Long> claims=view.shares.get(id);
                    if(claims==null||!claims.containsKey(part.getKey())){continue;}
                    long balance=claims.get(part.getKey())-take;
                    if(balance==0){claims.remove(part.getKey());}else{claims.put(part.getKey(),balance);}
                    if(claims.isEmpty()){view.shares.remove(id);}
                    view.stored.computeIfPresent(id,(k,count)->count==take?null:count-take);
                    view.items.merge(item,take,Math::addExact);
                }
                left-=take;
                if(left==0){break;}
            }
        }
        void observeItem(String slot,String identity,long count){
            if(count>0){stored.merge(key(slot,identity),count,Math::addExact);}
        }
        void holdItem(String slot,String identity,long count){
            if(count<=0){return;}
            observeItem(slot,identity,count);
            shares.computeIfAbsent(key(slot,identity),k->new LinkedHashMap<>()).put(new Object(),count);
        }
        long heldFluid(String physical){return tanks.getOrDefault(physical,0L);}
        void holdFluid(String physical,long amount){if(amount>0){tanks.merge(physical,amount,Math::addExact);}}
        void include(Bag additional){
            additional.stored.forEach((key,value)->stored.merge(key,value,Math::addExact));
            additional.shares.forEach((id,parts)->shares.computeIfAbsent(id,k->new LinkedHashMap<>()).putAll(parts));
            additional.contained.forEach((key,parts)->contained.computeIfAbsent(key,k->new TreeMap<>()).putAll(parts));
            additional.tanks.forEach((key,value)->tanks.merge(key,value,Math::addExact));
            additional.items.forEach((key,value)->items.merge(key,value,Math::addExact));
            additional.fluids.forEach((key,value)->fluids.merge(key,value,Math::addExact));
            carriers.putAll(additional.carriers);
        }
        private static void difference(Map<String,Long> current,Map<String,Long> earlier,Map<String,Long> target){
            current.forEach((id,count)->{
                long extra=count-earlier.getOrDefault(id,0L);
                if(extra>0){target.put(id,extra);}
            });
        }
        Bag storageAfter(Bag earlier){
            Bag delta=new Bag();
            difference(stored,earlier.stored,delta.stored);
            shares.forEach((id,parts)->{
                if(!delta.stored.containsKey(id)){return;}
                Map<Object,Long> extra=new LinkedHashMap<>(parts);
                extra.keySet().removeAll(earlier.shares.getOrDefault(id,Collections.emptyMap()).keySet());
                if(!extra.isEmpty()){delta.shares.put(id,extra);}
            });
            contained.forEach((id,parts)->{
                TreeMap<Long,Long> extra=new TreeMap<>(parts);
                if(earlier.contained.containsKey(id)){extra.keySet().removeAll(earlier.contained.get(id).keySet());}
                if(!extra.isEmpty()){delta.contained.put(id,extra);}
            });
            if(!delta.contained.isEmpty()){delta.carriers.putAll(carriers);}
            difference(tanks,earlier.tanks,delta.tanks);
            return delta;
        }
        Bag after(Bag earlier){
            Bag delta=storageAfter(earlier);
            difference(items,earlier.items,delta.items);
            difference(fluids,earlier.fluids,delta.fluids);
            if(!delta.empty()){delta.carriers.putAll(carriers);}
            return delta;
        }
        void copyFrom(Bag parent){
            stored.clear();stored.putAll(parent.stored);
            shares.clear();parent.shares.forEach((id,parts)->shares.put(id,new LinkedHashMap<>(parts)));
            contained.clear();parent.contained.forEach((id,parts)->contained.put(id,new TreeMap<>(parts)));
            tanks.clear();tanks.putAll(parent.tanks);
            items.clear();items.putAll(parent.items);
            fluids.clear();fluids.putAll(parent.fluids);
            carriers.clear();carriers.putAll(parent.carriers);
        }
        void claim(SerialRecipePlan.Result used,Map<String,Long> storage,Map<String,Long> tanks,
                Map<String,Long> storedCarriers,Map<String,Contents> contents,String target,boolean fluidTarget){
            Map<String,Long> available=new LinkedHashMap<>(tanks);
            used.committedItems.forEach((item,count)->{
                if(!fluidTarget&&item.equals(target)){return;}
                long needed=count-storage.getOrDefault(item,0L);
                if(needed>0){retain(items,item,needed,used.retained(item,false));}
                Contents held=contents.get(item);
                if(held!=null){
                    long whole=Math.min(count,storedCarriers.getOrDefault(item,0L));
                    available.computeIfPresent(held.identity,(key,amount)->Math.max(0,amount-Math.multiplyExact(whole,held.amountMb)));
                }
            });
            used.committedFluids.forEach((fluid,count)->{
                if(fluidTarget&&fluid.equals(target)){return;}
                long needed=count-available.getOrDefault(fluid,0L);
                if(needed>0){retain(fluids,fluid,needed,used.retained(fluid,true));}
            });
            contents.forEach((item,value)->{if(fluids.containsKey(value.identity)){carriers.put(item,value);}});
        }
        private static void retain(Map<String,Long> held,String identity,long needed,long reusable){
            long shared=Math.min(needed,Math.min(reusable,held.getOrDefault(identity,0L)));
            held.merge(identity,needed-shared,Math::addExact);
        }
        /** 保留整件时不再使用其中的液体；保留液体时也不能把载体整件吃掉。 */
        Bag limits(List<Stack> bag,Map<String,Contents> contents){
            Bag limits=new Bag();limits.copyFrom(this);
            if(empty()){return limits;}
            Map<String,Long> remaining=new HashMap<>(fluids),whole=new HashMap<>(items);
            for(Stack stack:bag){
                Contents liquid=contents.getOrDefault(stack.item,carriers.get(stack.item));
                if(liquid==null){continue;}
                long reserved=Math.min(stack.count,whole.getOrDefault(stack.item,0L));
                if(reserved>0){
                    whole.merge(stack.item,-reserved,Math::addExact);
                    limits.fluids.merge(liquid.identity,Math.multiplyExact(reserved,liquid.amountMb),Math::addExact);
                }
                long need=remaining.getOrDefault(liquid.identity,0L);
                if(need>0&&stack.count>reserved){
                    long opened=Math.min(stack.count-reserved,1+(need-1)/liquid.amountMb);
                    limits.items.merge(stack.item,opened,Math::addExact);
                    remaining.put(liquid.identity,need-Math.multiplyExact(opened,liquid.amountMb));
                }
            }
            return limits;
        }
        void exclude(Map<String,Long> stock,boolean fluid,SerialRecipePlan.Result use,String target){
            (fluid?fluids:items).forEach((identity,held)->{
                if(identity.equals(target)){return;}
                long blocked=held-Math.min(held,use.retained(identity,fluid));
                stock.computeIfPresent(identity,(key,count)->count<=blocked?null:count-blocked);
            });
        }
    }

    /** 仅相同角色、世界、维度和同一预检周期内的读证可复用，不能充当正式取料许可。 */
    private static final class Samples {
        String context;
        List<Stack> bag;
        final Set<String> materials=new HashSet<>();
        final Map<String,Contents> bagLiquids=new HashMap<>();
        boolean inspectedBagLiquids;
        final Map<String,Reading> items=new HashMap<>();
        final Map<String,Slot> seen=new HashMap<>(),catalysts=new HashMap<>();
        final Map<String,Observation> fluids=new HashMap<>();
        final Map<String,InputTank> inputs=new HashMap<>();
        final Map<String,Observation> inputReadings=new HashMap<>();
        int slots;
    }
    private static final class InputTank {
        final String physical,identity;
        final long amount;
        InputTank(Address at,String identity,long amount,boolean separate){
            this.physical=inputKey(at,identity,separate);this.identity=identity;this.amount=amount;
        }
    }
    private static final class Reading {
        final List<Slot> rows;
        final Map<String,Contents> carriers=new HashMap<>();
        Reading(List<Slot> allowed,Map<String,Contents> contents){
            rows=new ArrayList<>(allowed);
            for(Slot row:rows){
                Contents held=contents.get(row.item);
                if(held!=null){carriers.put(row.item,held);}
            }
        }
    }
    void requireContext(String episode,Endpoint player){
        String key=episode+"|"+player.physicalInventoryId();
        if(samples.context==null){samples.context=key;}
        if(!samples.context.equals(key)){throw new Changed("预检范围已变化，请重新核对");}
    }
    // 只读试算的比较范围须包含父任务和已访问的兄弟分支，不能只看当前缺口。
    void includeMaterials(ExecutionPlan plan,Iterable<WorkbenchSelection> benches){
        Set<String> materials=samples.materials;
        materials.addAll(plan.stockOnlyNodes.values());
        for(ExecutionPlan.Step step:plan.treeSteps){
            ExecutionPlan.Node node=step.node;
            materials.add(node.output);
            materials.addAll(node.verifiedOutputAlternatives);
            materials.addAll(node.inputsPerRun.keySet());
            materials.addAll(node.catalysts.keySet());
            materials.addAll(node.returnsPerRun.keySet());
            materials.addAll(node.outputItemsPerRun.keySet());
            materials.addAll(node.optionalItemsPerRun.keySet());
            node.verifiedItemAlternatives.values().forEach(materials::addAll);
            node.verifiedCatalystAlternatives.values().forEach(materials::addAll);
        }
        for(WorkbenchSelection bench:benches){bench.candidates.forEach(materials::addAll);}
    }
    private boolean material(String item){
        return WorkbenchTransaction.matchesIngredient(samples.materials,item)||SerialRouteWorldPort.plainGlove(item);
    }
    private static boolean sameLiquid(Contents a,Contents b){
        return a==b||a!=null&&b!=null&&a.identity.equals(b.identity)&&a.amountMb==b.amountMb&&a.partial==b.partial;
    }
    int verifyBag(List<Stack> observed,Map<String,Contents> liquids){
        int unrelated=-1;
        if(samples.bag!=null){
            if(observed.size()!=samples.bag.size()){throw new Changed("盘点期间物品栏布局发生变化");}
            for(int i=0;i<observed.size();i++){
                Stack old=samples.bag.get(i),now=observed.get(i);
                Contents prior=samples.bagLiquids.get(old.item),current=liquids==null?null:liquids.get(now.item);
                if(old.sameValue(now)&&(!samples.inspectedBagLiquids||liquids==null||sameLiquid(prior,current))){continue;}
                // 两次都是完整的新读数。只容忍未参与任何分配且不改变可用空间的非装液物品变化。
                if(old.count>0&&old.count==now.count&&old.stackLimit==now.stackLimit&&old.slotLimit==now.slotLimit
                        &&prior==null&&current==null&&!material(old.item)&&!material(now.item)){
                    if(unrelated<0){unrelated=i;}
                    continue;
                }
                throw new BagChanged(i,old,now);
            }
        }
        samples.bag=new ArrayList<>(observed);
        if(liquids==null){return unrelated;}
        samples.inspectedBagLiquids=true;
        samples.bagLiquids.clear();
        for(Stack stack:observed){
            if(stack.count>0&&liquids.containsKey(stack.item)){samples.bagLiquids.put(stack.item,liquids.get(stack.item));}
        }
        return unrelated;
    }
    void verifySlot(Slot row){
        String id=row.endpoint.stockSlotId();
        if(samples.catalysts.containsKey(id)){throw new Changed("仓储或输出槽与已盘点的催化剂槽重叠");}
        Slot prior=samples.seen.get(id);
        if(prior==null){
            if(samples.seen.size()>=65536){throw new Changed("单次盘点的物品槽超过 65536 个");}
            samples.seen.put(id,row);
        }else if(!prior.item.equals(row.item)||prior.count!=row.count){
            throw new Changed("盘点期间同一库存槽的实物发生变化，请重新核对");
        }
    }

    static String storageKey(List<Endpoint> slots,boolean inspectCarriers){
        Endpoint first=slots.get(0);
        StringBuilder key=new StringBuilder(first.physicalInventoryId()).append('|').append(first.adapter)
                .append('|').append(first.adapterVersion).append('|').append(first.inventorySlots).append('|')
                .append(first.side);
        for(Endpoint slot:slots){key.append(',').append(slot.slot);}
        if(inspectCarriers){key.append("|carriers");}
        return key.toString();
    }
    // 预装记录独立于普通库存，不能为其它分支提供额外的可取物品。
    void verifyCatalyst(Slot row){
        String key=row.endpoint.stockSlotId();
        Slot prior=samples.catalysts.putIfAbsent(key,row);
        if(samples.catalysts.size()>65536){throw new Changed("预检催化剂槽数量超过上限");}
        if(prior!=null&&(prior.count!=row.count||!java.util.Objects.equals(prior.item,row.item))){
            throw new Changed("盘点期间同一催化剂槽的实物发生变化，请重新核对");
        }
        if(row.count>0&&samples.seen.containsKey(key)){throw new Changed("催化剂槽与已盘点的仓储或输出槽重叠");}
    }
    // 先核实未过滤的槽，空槽或不同物品也能推翻其它分支已占用的旧读数。
    void checkOutput(Slot row){
        checkReading(samples.seen.get(row.endpoint.stockSlotId()),row);
    }
    static void checkReading(Slot prior,Slot row){
        if(prior!=null&&(prior.count!=row.count||!java.util.Objects.equals(prior.item,row.item))){
            throw new Changed("盘点期间同一库存槽的实物发生变化，请重新核对");
        }
    }
    // 只在本轮两棵树的授权槽、面和身份完全一致时复用输出读数，包括确认的空槽。
    static String outputKey(List<Endpoint> slots,Set<String> accepted){
        StringBuilder key=new StringBuilder("output|").append(storageKey(slots,false));
        for(String id:new java.util.TreeSet<>(accepted)){key.append('|').append(id.length()).append(':').append(id);}
        return key.toString();
    }
    boolean inspected(String key){return samples.items.containsKey(key);}
    List<Slot> storage(String key,Map<String,Contents> contents){
        Reading reading=samples.items.get(key);
        if(reading==null){
            // 载体盘点已核验同一批槽的物品取出许可。只复用物品行，反向仍须到站核实载体。
            if(key.endsWith("|carriers")){return null;}
            Reading inspected=samples.items.get(key+"|carriers");
            return inspected==null?null:inspected.rows;
        }
        contents.putAll(reading.carriers);return reading.rows;
    }
    void remember(String key,List<Slot> rows,Map<String,Contents> contents){
        if(samples.slots+rows.size()>65536||samples.items.size()>=4096){return;}
        samples.items.put(key,new Reading(rows,contents));samples.slots+=rows.size();
    }
    Observation inputReading(String key){return samples.inputReadings.get(key);}
    void rememberInput(String key,Observation seen){
        if(samples.inputReadings.size()<16384){samples.inputReadings.putIfAbsent(key,seen);}
    }
    Observation tank(String key){return samples.fluids.get(key);}
    void rememberTank(String key,Observation observed){
        if(samples.fluids.size()<16384){samples.fluids.put(key,observed);}
    }

    /** 每棵树只看自己授权过的物理位置。整件和内部流体按同一栈互斥，允许其它分支使用剩余液量。 */
    static final class View {
        final Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>(),carrierCounts=new HashMap<>();
        private final Map<String,Long> tools=new HashMap<>(),fluidTools=new HashMap<>();
        private final Map<String,List<Source>> itemSources=new HashMap<>(),fluidSources=new HashMap<>();
        private final Set<String> bagSlots=new HashSet<>();
        private final Map<String,InputTank> inputTanks=new HashMap<>();
        private final Map<String,String> carrierItems=new HashMap<>();
        private final Samples samples;
        View(ChainStock ledger){this.samples=ledger.samples;}
        void backpack(ChainStock ledger,String slot,String identity,long count,Contents held){
            bagSlots.add(slot);
            if(held!=null){ledger.carried.carriers.put(identity,held);}
            item(ledger,slot,identity,count,held);
        }
        void item(ChainStock ledger,String slot,String identity,long count,Contents held){
            if(held!=null){carrierItems.put(slot,identity);}
            Source source=new Source(slot,count,held);
            long reusable=ledger.borrowed.getOrDefault("i:"+slot,0L);
            if(reusable>0){
                tools.merge(identity,reusable,Math::addExact);
                items.merge(identity,reusable,Math::addExact);
            }
            long left=source.available(ledger,false);
            if(left>0){
                items.merge(identity,left,Math::addExact);
                itemSources.computeIfAbsent(identity,key->new ArrayList<>()).add(source);
                if(held!=null){carrierCounts.merge(identity,left,Math::addExact);}
            }
            if(held!=null){fluid(ledger,held.identity,source);}
        }
        void tank(ChainStock ledger,String physical,String identity,long amount){
            fluid(ledger,identity,new Source(physical,amount,null));
        }
        // 原位液只对本节点可用，不混入可抽取的共享仓储或背包液量。
        void inputTank(String nodeId,Address at,String identity,long raw,boolean separate){
            InputTank tank=samples.inputs.computeIfAbsent(at.physicalOwnerId(),key->new InputTank(at,identity,raw,separate));
            if(samples.inputs.size()>16384){throw new Changed("单次盘点的流体输入罐超过核验上限");}
            InputTank previous=inputTanks.putIfAbsent(nodeId,tank);
            if(previous!=null&&previous!=tank||raw!=tank.amount||!inputKey(at,identity,separate).equals(tank.physical)){
                throw new Changed("盘点期间同一输入罐的实物发生变化，请重新核对");
            }
        }
        private void fluid(ChainStock ledger,String identity,Source source){
            long reusable=ledger.borrowed.getOrDefault("f:"+source.key,0L);
            if(reusable>0){
                fluidTools.merge(identity,reusable,Math::addExact);
                fluids.merge(identity,reusable,Math::addExact);
            }
            long left=source.available(ledger,true);
            if(left>0){
                fluids.merge(identity,left,Math::addExact);
                fluidSources.computeIfAbsent(identity,key->new ArrayList<>()).add(source);
            }
        }
        long reserve(ChainStock ledger,String identity,boolean fluid,long needed){
            return reserve(ledger,identity,fluid,needed,false);
        }
        // 顺序分配会多占固定件时，先按实盘可用量试算精确组合。这里只分配库存，执行时仍须核实排液和返还位。
        private static Map<Source,Long> exactReservation(ChainStock ledger,List<Source> sources,long needed){
            if(needed<=0||needed>Integer.MAX_VALUE||sources.size()<2){return null;}
            long left=needed;
            for(Source source:sources){
                long available=source.available(ledger,true);
                if(available>=left){
                    if(!source.fixed()||left%source.mb==0){return null;}
                    left=0;
                    break;
                }
                left-=available;
            }
            if(left>0){return null;}
            List<SerialFluidCombination.Carrier> options=new ArrayList<>();
            for(int i=0;i<sources.size();i++){
                Source source=sources.get(i);
                int available=(int)Math.min(needed,source.available(ledger,true));
                if(available==0){continue;}
                // 可分量的槽合并为其未预留的余额，不能把已被其它分支占用的尾件按满件计算。
                int amount=source.fixed()?source.mb:available;
                if(available>=amount){
                    if(options.size()>=256){return null;}
                    options.add(new SerialFluidCombination.Carrier(i,available/amount,amount,amount,!source.fixed(),false));
                }
            }
            List<SerialFluidCombination.Use> uses;
            try{uses=SerialFluidCombination.plan(options,needed,0);}
            catch(SerialFluidCombination.SearchLimit limit){return null;}
            if(uses==null){return null;}
            Map<Source,Long> exact=new HashMap<>();
            for(SerialFluidCombination.Use use:uses){exact.put(sources.get(use.carrier.slot),use.total);}
            return exact;
        }
        private long reserve(ChainStock ledger,String identity,boolean fluid,long needed,boolean reusable){
            if(samples!=ledger.samples){throw new Changed("不能跨盘点周期占用库存");}
            List<Source> sources=(fluid?fluidSources:itemSources).getOrDefault(identity,Collections.emptyList());
            Map<Source,Long> exact=fluid?exactReservation(ledger,sources,needed):null;
            for(Source source:sources){
                if(needed<=0){break;}
                long taken=Math.min(exact==null?needed:exact.getOrDefault(source,0L),source.available(ledger,fluid));
                if(taken==0){continue;}
                // 固定载体不能跨任务分液。把无法排出的零头一并封存，不向下一棵树虚报现货。
                long occupied=fluid&&source.fixed()?Math.multiplyExact(1+(taken-1)/source.mb,source.mb):taken;
                long used=(fluid?ledger.liquid:ledger.whole).merge(source.key,occupied,Math::addExact);
                if(bagSlots.contains(source.key)){
                    (fluid?ledger.carried.fluids:ledger.carried.items).merge(identity,occupied,Math::addExact);
                }else if(!reusable){
                    if(!fluid){ledger.carried.holdItem(source.key,identity,taken);}
                    else if(source.mb==0){ledger.carried.holdFluid(source.key,taken);}
                    else if(source.fixed()){ledger.carried.holdItem(source.key,carrierItems.get(source.key),occupied/source.mb);}
                    else{ledger.carried.holdContents(source.key,carrierItems.get(source.key),source.contents,used-taken,taken);}
                }
                if(reusable){ledger.borrowed.merge((fluid?"f:":"i:")+source.key,taken,Math::addExact);}
                if(fluid&&source.mb>0){ledger.opened.put(source.key,1+(used-1)/source.mb);}
                needed-=taken;
            }
            return needed;
        }
        void commitInputs(ChainStock ledger,Map<String,Long> credits,Map<String,String> identities){
            if(samples!=ledger.samples){throw new Changed("不能跨盘点周期占用输入罐");}
            Map<String,Long> claimed=new HashMap<>();
            for(Map.Entry<String,Long> entry:credits.entrySet()){
                InputTank tank=inputTanks.get(entry.getKey());
                long amount=entry.getValue();
                if(tank==null||amount<=0||tank.identity==null||!tank.identity.equals(identities.get(entry.getKey()))
                        ||claimed.merge(tank.physical,amount,Math::addExact)>ledger.availableTank(tank.physical,tank.amount)){
                    throw new Changed("跨任务预检的输入罐占用不一致，请重新核对");
                }
            }
            claimed.forEach((physical,amount)->{
                ledger.liquid.merge(physical,amount,Math::addExact);
                ledger.carried.holdFluid(physical,amount);
            });
        }
        void commit(ChainStock ledger,SerialRecipePlan.Result result){
            commitInputs(ledger,result.inputFluidCredits,result.inputFluidIdentities);
            commitSources(ledger,result);
        }
        SerialRecipePlan.Result preflight(ExecutionPlan plan,org.betterautosteve.task.SerialRoute route,
                Map<String,Long> items,Map<String,Long> fluids,SerialRecipePlan.StockRules rules,Map<Integer,Long> roots){
            for(int pass=0;pass<8;pass++){
                SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,items,fluids,rules,roots);
                boolean changed=restrictTools(result,items,false);
                if(!restrictTools(result,fluids,true)&&!changed){return result;}
            }
            throw new ChainStock.Changed("本次无法确定跨任务的工具占用，请重新核对");
        }
        void commitSources(ChainStock ledger,SerialRecipePlan.Result result){
            claim(ledger,result,result.committedItems,false);
            claim(ledger,result,result.committedFluids,true);
        }
        /** 已借用的工具只允许下一棵树再次借用。其它用途和候选零头必须排除这部分实物。 */
        boolean restrictTools(SerialRecipePlan.Result result,Map<String,Long> available,boolean fluid){
            boolean changed=false;
            for(Map.Entry<String,Long> entry:(fluid?fluidTools:tools).entrySet()){
                String id=entry.getKey();
                long limit=(fluid?fluids:items).get(id)-entry.getValue()+reused(result,id,fluid);
                if(available.getOrDefault(id,0L)>limit){
                    if(limit==0){available.remove(id);}else{available.put(id,limit);}
                    changed=true;
                }
            }
            return changed;
        }
        long reused(SerialRecipePlan.Result result,String id,boolean fluid){
            return Math.min(result.retained(id,fluid),(fluid?fluidTools:tools).getOrDefault(id,0L));
        }
        private void claim(ChainStock ledger,SerialRecipePlan.Result result,Map<String,Long> assigned,boolean fluid){
            for(Map.Entry<String,Long> entry:assigned.entrySet()){
                String id=entry.getKey();
                long held=result.retained(id,fluid);
                if(held>entry.getValue()||reserve(ledger,id,fluid,entry.getValue()-held)!=0
                        ||reserve(ledger,id,fluid,held-reused(result,id,fluid),true)!=0){
                    throw new Changed("跨任务预检的库存占用不一致，请重新核对");
                }
            }
        }
    }
    private static final class Source {
        final String key;
        final long count;
        final int mb;
        final Contents contents;
        Source(String key,long count,Contents contents){
            this.key=key;this.count=count;this.contents=contents;mb=contents==null?0:contents.amountMb;
        }
        boolean fixed(){return contents!=null&&!contents.partial;}
        long available(ChainStock ledger,boolean fluid){
            long left=count-ledger.whole.getOrDefault(key,0L);
            if(!fluid){return Math.max(0L,left-ledger.opened.getOrDefault(key,0L));}
            long observed=mb==0?count:Math.multiplyExact(left,mb);
            return Math.max(0L,observed-ledger.liquid.getOrDefault(key,0L));
        }
    }
}
