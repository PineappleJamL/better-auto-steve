package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRecipePlan.Batch;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.SerialRoute;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import org.apache.logging.log4j.LogManager;

/** 仅当前运行器持有。归属读证不赋予搬运权限，也不能作为上一批已经完成的凭据。 */
final class MachineGuard {
    interface Probe {
        MachineIsolation.Result read(SerialRoute route,List<SerialRoute.Node> nodes,boolean ownershipOnly,ExecutionPlan.Node recipe);
    }
    private final Probe probe;
    private final String run;
    private SerialRoute route;
    private Batch batch;
    private ExecutionPlan.Node batchRecipe;
    private Set<String> owners=Collections.emptySet();
    private Set<MachineGuard> active;
    private final Map<Integer,Batch> catalystBatches=new HashMap<>();
    private MachineIsolation.Result proof;
    private final Map<Integer,MachineIsolation.Result> catalystOwners=new HashMap<>();
    private final Map<SerialRoute.Node,Integer> retainedInputs=new HashMap<>();
    private boolean fed,exclusive;
    private CircuitRequirement requirement;
    private int cleared;
    private String conflict="";
    private long retry,structureDeadline;
    private final Map<String,String> serialRecipes;
    MachineGuard(String run,Probe probe){this(run,new java.util.LinkedHashSet<>(),probe);}
    MachineGuard(String run,Set<MachineGuard> active,Probe probe){this(run,active,new HashMap<>(),probe);}
    MachineGuard(String run,Set<MachineGuard> active,Map<String,String> serialRecipes,Probe probe){
        this.run=run;this.active=active;this.serialRecipes=serialRecipes;this.probe=probe;
    }

    MachineIsolation.Result currentProof(){
        if(proof==null||!proof.known){throw changed();}
        return proof;
    }
    boolean waiting(){return !conflict.isEmpty();}
    String reason(){return conflict;}
    boolean verified(){return !exclusive&&!owners.isEmpty();}
    boolean cleanupFirst(){return proof!=null&&proof.residue&&!fed;}
    boolean separateRoute(SerialRoute candidate){
        // 整树仅核对结构。不同配方的电路顺序、残料和繁忙状态在实际选中的批次上核对。
        if(candidate.nodes.size()>64||candidate.nodes.stream().anyMatch(node->node.kind.craft())){return false;}
        return available(candidate,candidate.nodes,true,null);
    }
    private static boolean switchable(MachineIsolation.Result result,ExecutionPlan.Node recipe){
        return result.safeToSwitch||result.clearable&&!result.residue&&CircuitRequirement.of(recipe)==CircuitRequirement.NONE;
    }
    boolean safeFirst(SerialRoute candidate,List<SerialRoute.Node> nodes,ExecutionPlan.Node recipe){
        return active.isEmpty()&&switchable(probe.read(candidate,nodes,false,recipe),recipe);
    }
    boolean available(SerialRoute candidate,List<SerialRoute.Node> nodes){
        return available(candidate,nodes,false,null);
    }
    boolean available(SerialRoute candidate,List<SerialRoute.Node> nodes,ExecutionPlan.Node recipe){
        return available(candidate,nodes,false,recipe);
    }
    private boolean available(SerialRoute candidate,List<SerialRoute.Node> nodes,boolean structureOnly,ExecutionPlan.Node recipe){
        if(!verified()){return false;}
        MachineIsolation.Result result=probe.read(candidate,nodes,structureOnly,recipe);
        if(!result.known||result.nonGt||!structureOnly&&!switchable(result,recipe)){return false;}
        for(MachineGuard other:active){
            if(!other.verified()||other.proof.conflicts(result)){return false;}
        }
        return true;
    }
    void join(MachineGuard other){
        if(!other.verified()||batch!=null){throw changed();}
        active=other.active;
    }
    void remember(int recipe){
        if(batch==null){return;}
        if(proof==null){throw changed();}
        MachineIsolation.Result original=catalystOwners.putIfAbsent(recipe,proof);
        if(original!=null&&!original.sameStructure(proof)){throw changed();}
        catalystBatches.put(recipe,batch);
    }
    boolean returnable(SerialRoute current,ExecutionPlan.Node recipe){
        Batch prior=catalystBatches.get(recipe.id);
        if(prior==null){throw changed();}
        MachineIsolation.Result now=probe.read(current,prior.nodes,false,recipe);
        if(!now.known||!now.sameStructure(catalystOwners.get(recipe.id))){throw changed();}
        checkOther(now);
        return !now.busy;
    }
    void clear(){
        retainedInputs.clear();
        cleared=0;requirement=null;batchRecipe=null;
        active.remove(this);proof=null;owners=Collections.emptySet();batch=null;route=null;conflict="";fed=false;exclusive=false;retry=0;structureDeadline=0;
    }
    boolean enter(SerialRoute current,Batch next,long tick,ExecutionPlan.Node selected){
        if(next==null||next.nodes.stream().anyMatch(n->n.kind.craft())){return true;}
        if(selected!=null&&selected.id!=next.recipeNodeId){throw changed();}
        if(next!=batch){clear();route=current;batch=next;batchRecipe=selected;}
        if(waiting()&&tick<retry){return false;}
        MachineIsolation.Result result=probe.read(route,batch.nodes,false,batchRecipe);
        if(!verified()&&!result.known&&(MachineIsolation.UNSTABLE.equals(result.reason)||MachineIsolation.UNBOUND.equals(result.reason))){
            if(structureDeadline==0){structureDeadline=tick+120;}
            if(tick<structureDeadline){conflict=result.reason;retry=tick+10;return false;}
        }
        if(result.nonGt){
            // 普通库存允许按原路线独占操作。同轮同一端点无法证明能切方时，拒绝给另一配方使用。
            if(!result.known||verified()||!active.isEmpty()){throw changed();}
            String recipe=route.recipes.group(next.recipeNodeId).recipeKey;
            for(String key:result.owners){
                if(!recipe.equals(serialRecipes.getOrDefault(key,recipe))){throw new IllegalStateException("普通机器无法确认可安全切换配方");}
            }
            for(String key:result.owners){serialRecipes.put(key,recipe);}
            proof=result;exclusive=true;conflict="";active.add(this);return true;
        }
        if(!result.known){throw new IllegalStateException(result.reason);}
        if(verified()&&!proof.sameStructure(result)){throw changed();}
        proof=result;owners=result.owners;
        checkOther(result);active.add(this);
        if(requirement==null){requirement=CircuitRequirement.of(selected);}
        if(requirement==CircuitRequirement.UNKNOWN&&result.circuitCapable){
            throw new IllegalStateException("无法确认本配方是否需要编程电路，已保留原设置并停止投料");
        }
        if(requirement==CircuitRequirement.REQUIRED&&next.nodes.stream().noneMatch(n->n.kind.circuit())){
            throw new IllegalStateException("本配方需要编程电路，请在首次投入前配置“设置编程电路”及编号");
        }
        if(result.clearable&&requirement!=CircuitRequirement.NONE){
            throw new IllegalStateException("本配方需要编程电路，另有输入仓残留电路，请核对各仓设置");
        }
        if(!result.safeToSwitch&&!result.residue&&!result.clearable){
            if(!conflict.equals(result.reason)){
                conflict=result.reason;
                LogManager.getLogger(MachineGuard.class).info("event=machine_wait run="+run+" recipe="+batch.recipeNodeId+" reason="+conflict);
            }
            retry=tick+10;return false;
        }
        conflict="";
        return true;
    }
    private void checkOther(MachineIsolation.Result targets){
        for(MachineGuard other:active){
            if(other==this){continue;}
            other.verifyOwners();
            if(targets!=null&&targets.conflicts(other.proof)){throw changed();}
        }
    }
    void verifyAll(){verifyOwners();checkOther(proof);}
    boolean storageAllowed(int dimension,int x,int y,int z){
        String id=dimension+":"+x+","+y+","+z;
        for(MachineGuard other:active){
            if(other.proof==null||other.proof.owners.contains(id)){return false;}
        }
        return true;
    }
    void checkItemPort(Endpoint point){
        checkSource(point.dimension,point.x,point.y,point.z,MachineIsolation.itemPort(point));
    }
    void checkFluidPort(Address point){
        checkSource(point.dimension,point.x,point.y,point.z,MachineIsolation.fluidPort(point));
    }
    private void checkSource(int dimension,int x,int y,int z,String port){
        if(active.isEmpty()){return;}
        String source=dimension+":"+x+","+y+","+z;
        for(MachineGuard other:active){
            if(other==this){continue;}
            // 已分别保留的收货槽可以同箱执行。外部取料和未保留的槽仍沿用原保护。
            if(!other.verified()||other.owners.contains(source)
                    &&(proof==null||!proof.claimsPort(port)||other.proof.claimsPort(port))){throw changed();}
        }
    }
    void verifyOwners(){
        if(!verified()||!proof.sameStructure(probe.read(route,batch.nodes,true,null))){throw changed();}
    }
    /** 只有已到站复核的本批输入节点可登记预装量，仍须在首次投入之前逐次复核。 */
    void retainInputFluid(SerialRoute.Node node,int amountMb){
        if(batch==null||node==null||node.kind!=SerialRoute.Kind.FLUID_INPUT||!batch.nodes.contains(node)||amountMb<=0){
            throw new IllegalStateException("预装流体不属于当前机器输入批次");
        }
        Integer prior=retainedInputs.putIfAbsent(node,amountMb);
        if(prior!=null&&prior!=amountMb){throw new IllegalStateException("输入罐预装液量已改变，请重新核对");}
    }
    /** 派发前再次核实。清理只能移出旧输入；首次真实投入后本批自己的材料不算外来残留。 */
    void beforeWrite(boolean requireClean){beforeWrite(requireClean,false);}
    void resumeCleanup(){beforeWrite(false,true);}
    private void beforeWrite(boolean requireClean,boolean resumingCleanup){
        if(batch==null){checkOther(null);return;}
        if(exclusive){
            if(active.size()!=1||!proof.sameStructure(probe.read(route,batch.nodes,true,null))){throw changed();}
            return;
        }
        checkOther(proof);
        if(fed){verifyOwners();return;}
        MachineIsolation.Result now=probe.read(route,batch.nodes,false,batchRecipe);
        if(!verified()||!proof.sameStructure(now)){throw changed();}
        if(now.onlyRetainedInputs(retainedInputs)&&now.circuits.isEmpty()){return;}
        // 原生清槽已移走最后一件旧料时，仍需确认窗口回执。只允许收尾，不给投料放行。
        if(resumingCleanup&&nextCircuit()!=null&&now.clearable){checkRemaining(now);return;}
        if(!now.safeToSwitch&&(requireClean||!now.residue)){throw new IllegalStateException(now.reason);}
    }
    // 授权只对进入本批时确认的那组接口有效。读回阶段当前仓可以已经清空。
    Endpoint nextCircuit(){
        return !fed&&proof!=null&&proof.clearable&&requirement==CircuitRequirement.NONE&&cleared<proof.circuits.size()
                ?proof.circuits.get(cleared):null;
    }
    void beforeClear(Endpoint endpoint){
        if(endpoint!=nextCircuit()||!verified()){throw changed();}
        checkOther(proof);
        MachineIsolation.Result now=probe.read(route,batch.nodes,false,batchRecipe);
        if(!proof.sameStructure(now)){throw changed();}
        if(!now.onlyRetainedInputs(retainedInputs)&&(now.residue||!now.safeToSwitch&&!now.clearable)){throw changed();}
        checkRemaining(now);
    }
    private void checkRemaining(MachineIsolation.Result now){
        for(Endpoint current:now.circuits){
            if(proof.circuits.subList(cleared,proof.circuits.size()).stream().noneMatch(current::sameInventorySlot)){
                throw new IllegalStateException("清空期间发现新增或重新设置的编程电路，已停止投料");
            }
        }
    }
    void confirmedClear(Endpoint endpoint){
        if(endpoint!=nextCircuit()){throw changed();}
        cleared++;
        if(nextCircuit()==null){beforeWrite(true);}
    }
    void confirmedFeed(){fed=true;}
    private IllegalStateException changed(){
        LogManager.getLogger(MachineGuard.class).warn("event=machine_isolation_lost run="+run+" recipe="+(batch==null?-1:batch.recipeNodeId));
        return new IllegalStateException("机器归属发生变化或与在途配方冲突，已停止操作");
    }
}
