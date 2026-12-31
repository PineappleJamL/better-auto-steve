package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Stage;
import org.betterautosteve.task.SerialRecipeConfiguration.Candidate;
import org.betterautosteve.task.SerialRecipeConfiguration.SlotCandidates;
import org.betterautosteve.task.SlotCandidateAllocator;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.Slot;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** 只盘点本轮需要生产的配方。机器内预装只抵扣绑定槽本身，不能当作仓储向其它机器供货。 */
final class CatalystPreflight {
    private final ArrayDeque<Stage> remaining=new ArrayDeque<>();
    private final ArrayDeque<Endpoint> visits=new ArrayDeque<>();
    private final Map<String,Slot> observed=new LinkedHashMap<>();
    private final Map<Integer,Map<String,Long>> borrowed=new LinkedHashMap<>();
    private final Map<Integer,Set<String>> problems=new LinkedHashMap<>();
    private final Map<String,String> failed=new LinkedHashMap<>();
    private final Map<String,List<Stage>> stagesBySlot=new LinkedHashMap<>();
    private java.util.concurrent.Future<Map<String,Endpoint>> lookup;
    private Slot checking;
    private final List<SupplyMaterial> missing=new ArrayList<>();
    private final Map<String,Long> available=new LinkedHashMap<>();
    final Map<String,String> preferences=new LinkedHashMap<>();
    private Endpoint current;

    CatalystPreflight(Map<String,Stage> stages,SerialRecipePlan.Result result,Map<String,Long> inventory){
        for(Stage stage:new LinkedHashSet<>(stages.values())){
            for(Endpoint slot:stage.binding.catalystSlots.values()){
                stagesBySlot.computeIfAbsent(slot.physicalSlotId(),ignored->new ArrayList<>()).add(stage);
            }
            if(result.runs.getOrDefault(stage.recipe.id,0L)>0){remaining.add(stage);}
        }
        available.putAll(availableAfterInputs(result,inventory));
    }
    static Map<String,Long> availableAfterInputs(SerialRecipePlan.Result result,Map<String,Long> inventory){
        Map<String,Long> free=new LinkedHashMap<>();
        inventory.forEach((id,count)->{
            long spent=result.committedItems.getOrDefault(id,0L)-result.retained(id,false);
            free.put(id,Math.max(0,count-spent));
        });
        return free;
    }
    // 每组的槽位已绑定同一台机器。仅重排现场读取，候选分配和缺料清单仍按原配方顺序。
    void orderFrom(Endpoint origin){
        if(origin==null||remaining.size()<2||remaining.size()>256){return;}
        List<Stage> stages=new ArrayList<>(remaining);
        int[] order=SerialRunStock.order(stages.size(),-1);
        SerialRunStock route=new SerialRunStock();
        route.last=origin;
        route.nearby(order,0,order.length,i->stages.get(i).machine,false);
        for(int i:order){visits.addAll(stages.get(i).binding.catalystSlots.values());}
    }
    Map<String,Long> held(ExecutionPlan.Node recipe){
        return borrowed.getOrDefault(recipe.id,Collections.emptyMap());
    }
    private static String key(Endpoint slot){
        return slot.physicalSlotId()+"|"+slot.side+"|"+slot.adapter+"|"+slot.adapterVersion+"|"+slot.inventorySlots;
    }
    private static String position(Endpoint slot){
        return "催化剂槽 ("+slot.x+","+slot.y+","+slot.z+") 槽 "+slot.slot+" · ";
    }
    private void problem(int recipe,String reason){
        problems.computeIfAbsent(recipe,k->new LinkedHashSet<>()).add(reason);
    }
    boolean waiting()throws Exception{
        if(lookup==null){return false;}
        if(!lookup.isDone()){return true;}
        checkReturn(lookup.get().get(checking.item));
        lookup=null;
        return false;
    }
    private void checkReturn(Endpoint bound){
        if(!checking.endpoint.sameInventorySlot(bound)){
            failed.put(key(checking.endpoint),position(checking.endpoint)+"有未授权取出的物品");
        }else if(checking.endpoint.side!=bound.side&&!observed.containsKey(key(bound))){
            // 旧件只能从原面退回。由正常的远读/到站路径复核该面，同一实槽仅计一次。
            current=bound;
            return;
        }
        checking=null;
    }
    static Endpoint boundReturn(Iterable<Stage> stages,Endpoint slot,String item){
        Endpoint other=null;
        for(Stage stage:stages){
            for(Map.Entry<String,Endpoint> entry:stage.binding.catalystSlots.entrySet()){
                Endpoint bound=entry.getValue();
                if(!slot.sameInventorySlot(bound)||!stage.candidates(entry.getKey()).contains(item)){continue;}
                if(slot.side==bound.side){return bound;}
                if(other==null||bound.side<other.side){other=bound;}
            }
        }
        return other;
    }
    Endpoint next(Predicate<String> uncertain){
        if(current!=null){return current;}
        while(!remaining.isEmpty()){
            Stage stage=remaining.getFirst();
            for(Endpoint slot:stage.binding.catalystSlots.values()){
                if(checked(slot)){continue;}
                while(!visits.isEmpty()&&checked(visits.getFirst())){visits.removeFirst();}
                current=visits.isEmpty()?slot:visits.removeFirst();
                return current;
            }
            allocate(stage,uncertain);
            remaining.removeFirst();
        }
        return null;
    }
    private boolean checked(Endpoint slot){
        String key=key(slot);
        return observed.containsKey(key)||failed.containsKey(key);
    }
    void read(Slot row,ChainStock stock,SerialRouteWorldPort.Access access)throws Exception{
        if(!row.endpoint.toData().equals(current.toData())){throw new ChainStock.Changed("催化剂槽位地址已变化，请重新核对");}
        stock.verifyCatalyst(row);
        current=null;
        observed.put(key(row.endpoint),row);
        if(checking!=null){
            // verifyCatalyst 已校验原、新两面的身份与数量完全一致。
            checking=null;
            return;
        }
        if(row.count>0){
            Endpoint bound=boundReturn(stagesBySlot.get(row.endpoint.physicalSlotId()),row.endpoint,row.item);
            checking=row;
            if(bound!=null){checkReturn(bound);}
            else{lookup=access.readSavedCatalysts(row.endpoint);}
        }
    }
    boolean skip(Exception failure){
        if(current==null){return false;}
        failed.put(key(checking==null?current:checking.endpoint),position(current)+failure.getMessage());
        current=null;checking=null;
        return true;
    }
    static final class Options {
        final Map<String,Long> stock=new LinkedHashMap<>(),runs=new LinkedHashMap<>();
        final List<SlotCandidates> slots=new ArrayList<>();
        int choices;
        void add(int recipe,Endpoint endpoint,List<String> candidates,String installed,long need,int limit,
                Map<String,Long> available){
            // 同一物理槽不能混装不同身份。半满时只能用相同实物补齐。
            List<Candidate> options=new ArrayList<>();
            for(String id:candidates){
                long have=available.getOrDefault(id,0L);
                if(have<need||installed!=null&&!id.equals(installed)){continue;}
                options.add(new Candidate(false,id,need,"NEI",false));
                stock.put(id,have);
                // 其余 N-1 个槽至多占用 N-1 种身份。保留前 N 种足量现货，必能留下一个可行选择。
                if(options.size()==limit){break;}
            }
            choices+=options.size();
            String name="slot"+slots.size();
            slots.add(new SlotCandidates(recipe,name,true,false,endpoint,null,options));
            // 无现货的槽在下方单独报缺，不让它迫使其它槽穷举所有等价组合。
            runs.put(name,options.isEmpty()?0L:1L);
        }
        SlotCandidateAllocator.Result allocate(){
            if(choices>512){throw new IllegalArgumentException("催化剂候选组合过多");}
            return SlotCandidateAllocator.allocate(slots,runs,stock,Collections.emptyMap(),65536);
        }
    }
    private void allocate(Stage stage,Predicate<String> uncertain){
        int recipe=stage.recipe.id;
        Map<String,Long> needs=new LinkedHashMap<>();
        Options choices=new Options();
        for(Map.Entry<String,Endpoint> binding:stage.binding.catalystSlots.entrySet()){
            String bound=binding.getKey();
            Endpoint endpoint=binding.getValue();
            String point=key(endpoint);
            if(failed.containsKey(point)){problem(recipe,failed.get(point));}
            Slot slot=observed.get(point);
            if(slot==null){continue;}
            long count=stage.recipe.catalysts.get(bound);
            List<String> candidates=stage.candidates(bound);
            boolean installed=slot.count>0&&candidates.contains(slot.item);
            if(installed&&slot.count>=count){continue;}
            long need=count-(installed?slot.count:0);
            choices.add(recipe,endpoint,candidates,installed?slot.item:null,need,stage.binding.catalystSlots.size(),available);
            needs.put(bound,need);
        }
        if(choices.slots.isEmpty()){return;}
        // 每槽只需满足一次存在条件。先为选择少的槽保留库存，避免先到的槽抢走唯一可用件。
        SlotCandidateAllocator.Result allocation;
        try{
            allocation=choices.allocate();
        }catch(IllegalArgumentException failure){
            problem(recipe,failure.getMessage());return;
        }
        Map<String,Long> used=new LinkedHashMap<>(),required=new LinkedHashMap<>(),shortfall=new LinkedHashMap<>();
        int index=0;
        for(Map.Entry<String,Long> demand:needs.entrySet()){
            String bound=demand.getKey();
            long need=demand.getValue();
            SlotCandidates slot=choices.slots.get(index++);
            Map<String,Long> matches=allocation.runsBySlot.get(slot.routeNodeId);
            String selected=matches.isEmpty()?bound:matches.keySet().iterator().next();
            required.merge(selected,stage.recipe.catalysts.get(bound),Math::addExact);
            if(!matches.isEmpty()){
                used.merge(selected,need,Math::addExact);
                preferences.put(CatalystMachineOperations.stageSlot(stage,slot.item),selected);
            }else if(stage.candidates(bound).stream().noneMatch(uncertain)){
                // 堆叠催化剂只有固定身份；候选槽为单件，不可重复计入其它槽已分配的那一件。
                long partial=Math.min(need,available.getOrDefault(selected,0L)
                        -allocation.reservedItems.getOrDefault("i:"+selected,0L));
                if(partial>0){used.merge(selected,partial,Math::addExact);}
                shortfall.merge(selected,need-partial,Math::addExact);
            }
        }
        // 同组槽位同时占用，跨组或跨批收回后复用。借用量按真实候选身份进入共享库存账。
        Map<String,Long> held=borrowed.computeIfAbsent(recipe,id->new LinkedHashMap<>());
        used.forEach((id,n)->held.merge(id,n,Math::max));
        shortfall.forEach((id,n)->missing.add(new SupplyMaterial(id,false,recipe,n,Collections.emptyMap(),true,required.get(id),true)));
    }
    boolean missingStock(){return !missing.isEmpty();}
    void report(ChainPreflight.Job job,List<ChainPreflight.Need> needs,List<ChainReport.Problem> issues){
        for(SupplyMaterial row:missing){
            needs.add(new ChainPreflight.Need(SerialRouteRun.Missing.preflight(row.identity,false,row.amount,row.required),row));
        }
        problems.forEach((id,reasons)->reasons.forEach(reason->issues.add(job.problem(id,reason,true,Collections.emptyList()))));
    }
}
