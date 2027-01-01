package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.GenericFluidPort.StorageSurvey;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 单次启动的仓储许可。只接纳已核实的来源，不复制机器用途，也不写回任何一棵树。 */
final class ChainStorage {
    private final StationBindings owner;
    final List<List<Endpoint>> items;
    private final Map<String,FluidBinding> tanks=new LinkedHashMap<>();
    final Map<String,FluidBinding> fluids=Collections.unmodifiableMap(tanks);
    // 只在新一轮的共享仓内建立位置清单。旧的逐槽物品授权不代表整块仓储。
    private final Map<String,Address> pending=new LinkedHashMap<>();
    private final Set<String> deferredSurveys=new LinkedHashSet<>();
    private final Set<String> knownTanks=new LinkedHashSet<>();
    private final Map<String,List<FluidBinding>> legacy=new LinkedHashMap<>();
    private final Set<String> unknownTanks=new LinkedHashSet<>();
    final StorageSurvey survey=new StorageSurvey();
    private int surveyVersion;
    final boolean inspectCarriers;
    private final Set<String> machines=new LinkedHashSet<>();
    // 仓储和机器可能配置在同一方块。取料授权保持不动，临时存放不得成为另一条机器投料路径。
    void excludeMachines(SerialRoute route){
        for(SerialRoute.Node node:route.nodes){
            if(node.item!=null){exclude(node.item);}
            if(node.fluid!=null){machines.add(coordinate(node.fluid.x,node.fluid.y,node.fluid.z));}
            if(node.collection!=null){
                node.collection.itemSlots.forEach(this::exclude);
                node.collection.fluidPorts.forEach(at->machines.add(coordinate(at.x,at.y,at.z)));
            }
        }
        route.catalystBindings.forEach(binding->binding.catalystSlots.values().forEach(this::exclude));
        // 同址机器仅保留原来明确授权的流体来源，不将它的其它液格转成共享仓储。
        if(!pending.isEmpty()){machines.forEach(pending::remove);}
    }
    private void exclude(Endpoint at){machines.add(coordinate(at.x,at.y,at.z));}
    private static String coordinate(int x,int y,int z){return x+","+y+","+z;}
    boolean canStoreAt(Endpoint at){return !machines.contains(coordinate(at.x,at.y,at.z));}
    boolean canStoreAt(Address at){return !machines.contains(coordinate(at.x,at.y,at.z));}
    void retryStorage(Endpoint at){if(!invalid(at)){skipped.remove(view(at));}}
    void confirmedStorage(Endpoint at){
        if(!skipped(at)){failures.remove("物品仓储 ("+at.x+","+at.y+","+at.z+")");}
    }
    private final Set<String> skipped=new LinkedHashSet<>();
    private final Map<String,String> invalidStores=new LinkedHashMap<>();
    boolean invalid(Endpoint point){return invalidStores.containsKey(view(point));}
    boolean invalid(FluidBinding tank){return invalidStores.containsKey(tankKey(tank));}
    Set<String> skippedStores(){return new LinkedHashSet<>(invalidStores.values());}
    private final Map<String,String> failures=new LinkedHashMap<>();

    ChainStorage(List<StationBindings> trees){
        this(trees,false);
    }
    ChainStorage(List<StationBindings> trees,boolean inspectCarriers){
        this.inspectCarriers=inspectCarriers;
        owner=trees.isEmpty()?null:trees.get(0);
        Map<String,List<Endpoint>> groups=new LinkedHashMap<>();
        Set<String> seen=new LinkedHashSet<>();
        for(StationBindings saved:trees){
            requireContext(saved.worldKey,saved.episode,saved.playerUuid,saved.dimension);
            for(Binding binding:saved.bindings){
                if(binding.role==Role.SOURCE){add(groups,seen,binding.endpoint);}
            }
            for(Address at:saved.fluidStores()){register(at,true);}
            for(Endpoint anchor:saved.storageContainers){
                register(new Address(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,0),false);
                for(int slot:saved.storageAccessibleSlots(anchor)){
                    Endpoint endpoint=anchor.inventorySlots>0?anchor.inventorySlot(anchor.inventorySlots,slot,anchor.side)
                            :Endpoint.block(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,anchor.adapter,anchor.adapterVersion,slot,anchor.side);
                    add(groups,seen,endpoint);
                }
            }
            for(FluidBinding binding:saved.fluidBindings){
                if(binding.role==Role.SOURCE){
                    if(tanks.putIfAbsent(tankKey(binding),binding)==null){
                        register(binding.address,true);
                        legacy.computeIfAbsent(binding.address.physicalOwnerId(),k->new ArrayList<>()).add(binding);
                    }
                    if(tanks.size()>16384){throw new IllegalArgumentException("本轮共享储罐访问面超过核验上限");}
                }
            }
        }
        List<List<Endpoint>> result=new ArrayList<>();
        for(List<Endpoint> group:groups.values()){result.add(Collections.unmodifiableList(group));}
        items=Collections.unmodifiableList(result);
    }

    private void register(Address at,boolean tank){
        if(!inspectCarriers){return;}
        pending.putIfAbsent(coordinate(at.x,at.y,at.z),at);
        if(tank){knownTanks.add(at.physicalOwnerId());}
        if(pending.size()>16384){throw new IllegalArgumentException("共享仓储方块超过核验上限");}
    }
    Address pendingAt(Endpoint point){return pending.get(coordinate(point.x,point.y,point.z));}
    Address nextTank(){for(Map.Entry<String,Address> entry:pending.entrySet()){if(!deferredSurveys.contains(entry.getKey())){return entry.getValue();}}return null;}
    Address nextTank(Endpoint origin){
        if(origin==null||pending.size()<2||pending.size()>256){return nextTank();}
        Address nearest=null;
        double best=Double.POSITIVE_INFINITY;
        for(Address at:pending.values()){
            if(deferredSurveys.contains(coordinate(at.x,at.y,at.z))){continue;}
            double dx=(double)at.x-origin.x,dy=(double)at.y-origin.y,dz=(double)at.z-origin.z;
            double distance=dx*dx+dy*dy+dz*dz;
            if(distance<best){nearest=at;best=distance;}
        }
        return nearest;
    }
    int surveyVersion(){return surveyVersion;}
    Set<String> unknownTanks(){return Collections.unmodifiableSet(unknownTanks);}
    boolean hasDeferredSurveys(){return !deferredSurveys.isEmpty();}
    void deferSurvey(Address at){
        String key=coordinate(at.x,at.y,at.z);
        if(pending.containsKey(key)){deferredSurveys.add(key);}
    }
    // 整链共享待复核位置。远端读不到不代表本地失败，也不能让无关分支被它阻断。
    Address resumeDeferredSurvey(){
        while(!deferredSurveys.isEmpty()){
            String key=deferredSurveys.iterator().next();
            deferredSurveys.remove(key);
            Address at=pending.get(key);
            if(at!=null){return at;}
        }
        return null;
    }
    private void skipSurvey(Endpoint point){
        Address at=pendingAt(point);
        if(at!=null){replaceTank(at);}
    }
    void invalidSurvey(Address at,String reason){
        if(knownTanks.contains(at.physicalOwnerId())){
            invalidStores.put("survey|"+at.physicalOwnerId(),"流体仓储 ("+at.x+","+at.y+","+at.z+") · "+reason);
        }
        replaceTank(at);
    }
    void failedSurvey(Address at,String reason){
        unknownTanks.add("流体仓储 ("+at.x+","+at.y+","+at.z+") · "+reason);
        replaceTank(at);
    }
    private void replaceTank(Address at){
        deferredSurveys.remove(coordinate(at.x,at.y,at.z));
        pending.remove(coordinate(at.x,at.y,at.z));
        for(FluidBinding old:legacy.getOrDefault(at.physicalOwnerId(),Collections.emptyList())){
            tanks.remove(tankKey(old));
        }
        if(pending.isEmpty()){survey.clear();}
        surveyVersion++;
    }
    // 普通箱子没有流体接口。已登记的流体接口失效时只排除本轮来源。
    void surveyed(Address at,Map<String,Observation> observed,ChainStock ledger)throws ReflectiveOperationException{
        if(pending.get(coordinate(at.x,at.y,at.z))!=at){throw new IllegalStateException("本轮流体仓储位置已变化");}
        if(observed==null&&knownTanks.contains(at.physicalOwnerId())){
            invalidSurvey(at,"站点没有正规IFluidHandler能力");return;
        }
        String prefix="流体仓储 ("+at.x+","+at.y+","+at.z+") · ";
        unknownTanks.removeIf(problem->problem.startsWith(prefix));
        replaceTank(at);
        if(observed==null){return;}
        for(Map.Entry<String,Observation> entry:observed.entrySet()){
            Observation row=entry.getValue();
            String id=entry.getKey();
            if(!row.address.physicalOwnerId().equals(at.physicalOwnerId())||!id.equals(row.checkedFluidIdentity)
                    ||!Boolean.FALSE.equals(row.fillDirection)||!Boolean.TRUE.equals(row.directionAllowed)
                    ||row.matchingAmount(id)<=0){throw new IllegalStateException("流体仓储地址、实物或抽取许可已变化");}
            // 运行期共享来源无所属配方。沿用 SOURCE 访问路径，节点编号不写回任何配置。
            FluidBinding source=new FluidBinding(0,Role.SOURCE,id,row.address);
            tanks.put(tankKey(source),source);
            if(tanks.size()>16384){throw new IllegalStateException("本轮共享储罐访问面超过核验上限");}
            if(ledger!=null){ledger.rememberTank(SerialRouteWorldPort.tankSampleKey(source),row);}
        }
    }

    void requireContext(String world,String episode,String player,int dimension){
        if(owner!=null&&(!owner.worldKey.equals(world)||!owner.episode.equals(episode)
                ||!owner.playerUuid.equals(player)||owner.dimension!=dimension)){
            throw new IllegalArgumentException("共享仓储与本轮玩家、世界或维度不符");
        }
    }

    // 不同面、不同协议或不同布局不能互借槽位。重叠面上的实物仍由盘点按物理槽去重。
    private static void add(Map<String,List<Endpoint>> groups,Set<String> seen,Endpoint point){
        String key=view(point);
        if(!seen.add(key+"|"+point.slot)){return;}
        if(seen.size()>65536){throw new IllegalArgumentException("本轮共享仓储访问槽超过 65536 个");}
        if(point.inventorySlots==0){key+="|slot|"+point.slot;}
        groups.computeIfAbsent(key,k->new ArrayList<>()).add(point);
    }
    private static String view(Endpoint point){
        return point.physicalInventoryId()+"|"+point.adapter+"|"+point.adapterVersion+"|"+point.inventorySlots+"|"+point.side;
    }
    private static String tankKey(FluidBinding binding){
        return binding.fluidIdentity+"|"+binding.address.physicalOwnerId()+":"+binding.address.side;
    }
    boolean skipped(Endpoint point){return skipped.contains(view(point));}
    boolean skipped(FluidBinding tank){return skipped.contains(tankKey(tank));}
    void unavailable(Endpoint point,Exception failure){
        if(!canStoreAt(point)||!StorageUnavailable.invalid(failure)){unavailable(point,failure.getMessage());return;}
        // 同一位置仍可能有合法的流体来源，单独核实。
        skipped.add(view(point));
        invalidStores.put(view(point),"物品仓储 ("+point.x+","+point.y+","+point.z+") · "+failure.getMessage());
    }
    void unavailable(FluidBinding tank,Exception failure){
        if(!canStoreAt(tank.address)||!StorageUnavailable.invalid(failure)){unavailable(tank,failure.getMessage());return;}
        skipped.add(tankKey(tank));
        invalidStores.put(tankKey(tank),"流体储罐 ("+tank.address.x+","+tank.address.y+","+tank.address.z+") · "+failure.getMessage());
    }
    void unavailable(Endpoint point,String reason){
        skipSurvey(point);
        skipped.add(view(point));
        failures.putIfAbsent("物品仓储 ("+point.x+","+point.y+","+point.z+")",reason);
    }
    void unavailable(FluidBinding tank,String reason){
        skipped.add(tankKey(tank));
        failures.putIfAbsent("流体储罐 ("+tank.address.x+","+tank.address.y+","+tank.address.z+")",reason);
    }
    String problem(Endpoint point){
        return problem("物品仓储 ("+point.x+","+point.y+","+point.z+")");
    }
    String problem(FluidBinding tank){
        return problem("流体储罐 ("+tank.address.x+","+tank.address.y+","+tank.address.z+")");
    }
    private String problem(String station){
        return station+" · "+failures.getOrDefault(station,"未能读取库存");
    }
    String shortage(String reason){
        if(!invalidStores.isEmpty()){
            reason+=(reason.isEmpty()?"":" · ")+"已跳过失效仓储 "+String.join("；",skippedStores());
        }
        if(failures.isEmpty()){return reason;}
        String note="未核实 "+failures.size()+" 处 · "+failures.keySet().iterator().next();
        return reason.isEmpty()?note:note+" · "+reason;
    }
}
