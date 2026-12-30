package org.betterautosteve.client;

import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystLedger.Debt;
import org.betterautosteve.task.CatalystRouteBindings.Stage;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.SerialRouteRun.Progress;

/** 只对本轮明确绑定的实体催化剂决定复用、取料及原生搬运。 */
final class CatalystMachineOperations implements SerialRouteWorldPort.CatalystOperations {
    interface Machine {
        boolean reach(Endpoint station)throws Exception;
        Stack inspect(Endpoint station)throws Exception;
        /** 包含原生窗口、WAL 和关闭握手。返回完成时两端均已恢复默认容器。 */
        Progress move(Debt permit,boolean install,int backpackSlot,int amount,CatalystRunFile checkpoint)throws Exception;
    }

    private final Machine machine;
    private final List<Debt> permits;
    private final Map<String,Debt> prepared=new HashMap<>();
    private final Map<String,String> selectedByStageSlot=new HashMap<>();
    private Debt sourcing,moving;
    private List<String> sourceChoices;
    private Stack installedAtDeparture;
    private boolean installing;
    private List<Stack> beforeMove;
    private int backpackSlot,moveAmount,backpackChanges;

    CatalystMachineOperations(Machine machine,CatalystLedger ledger){
        this.machine=machine;
        permits=ledger.permittedDebts();
    }

    @Override public Progress prepare(Stage stage,CatalystRunFile checkpoint,SerialRouteWorldPort.CatalystSupply supply)throws Exception {
        if(moving!=null){return finishMove(checkpoint,supply);}
        CatalystLedger.Snapshot state=checkpoint.poll();
        if(state==null){return Progress.busy();}
        if(state.pending!=null){return Progress.blocked("催化剂操作结果未确认");}
        if(sourcing!=null){
            if(!stage.permits(sourcing)){throw new IllegalStateException("催化剂取料节点已变化");}
            // 取料跨多刻，离站快照仅用于估算缺口。到仓储前不得抢占导航或远读机器。
            long installed=sourcing.identity.equals(installedAtDeparture.item)?installedAtDeparture.count:0;
            long missing=sourcing.amount-installed-count(supply.backpack(),sourcing.identity);
            if(missing>0){return take(stage,supply,missing);}
            selectedByStageSlot.put(stageSlot(stage,sourcing.slot),sourcing.identity);
            sourcing=null;
            installedAtDeparture=null;
            sourceChoices=null;
        }
        if(!machine.reach(stage.machine)){return Progress.busy("正在前往催化剂机器");}
        supply.verifyMachine(stage);
        for(Map.Entry<String,Endpoint> entry:stage.binding.catalystSlots.entrySet()){
            Endpoint endpoint=entry.getValue();
            if(checkpoint.occupied(endpoint)){return Progress.blocked("催化剂槽仍由另一批次使用");}
            CatalystRunFile owner=checkpoint.owner(endpoint);
            CatalystLedger.Snapshot source=owner==checkpoint?state:owner.poll();
            if(source==null||owner!=checkpoint.owner(endpoint)){return Progress.busy();}
            if(source.pending!=null){return Progress.blocked("催化剂操作结果未确认");}
            Stack slot=machine.inspect(endpoint);
            Debt prior=atSlot(source.debts,endpoint);
            if(owner!=checkpoint&&prior==null){return Progress.blocked("共用催化剂槽的归还记录已变化");}
            // 预装堆叠只登记配方所需件数，槽中其余同身份物品不属于归还义务。
            if(prior!=null&&(!prior.slot.toData().equals(endpoint.toData())||!prior.identity.equals(slot.item)||slot.count<prior.amount)){
                return Progress.blocked("催化剂槽状态已改变"+evidence(endpoint,slot));
            }
            List<String> choices=stage.candidates(entry.getKey());
            // 只调整当前合法候选的取料顺序。预检结果不能授权新物品，也不能代替现场复核。
            String preferred=supply.preferredCatalyst(stage,endpoint);
            if(preferred!=null&&choices.indexOf(preferred)>0){
                choices=new ArrayList<>(choices);
                choices.remove(preferred);
                choices.add(0,preferred);
            }
            long amount=stage.recipe.catalysts.get(entry.getKey());
            boolean present=slot.count>0&&choices.contains(slot.item);
            // 借用仅允许本配方同槽候选，原账本仍负责最终归还。换模或增量须先完成旧件退回。
            if(owner!=checkpoint&&(!present||prior.amount<amount)){
                return Progress.blocked("共用催化剂尚未按原记录取回"+evidence(endpoint,slot));
            }
            if(present&&prior!=null&&prior.amount<amount&&slot.count!=prior.amount){return Progress.blocked("催化剂槽状态已改变"+evidence(endpoint,slot));}
            // 本组清槽已经完成。离站期间新出现的异物不能借用另一配方的记录取出。
            if(slot.count>0&&!present&&prior==null){return Progress.blocked("催化剂槽状态已改变"+evidence(endpoint,slot));}
            String stageSlot=stageSlot(stage,endpoint);
            // 已足量的合法实物优先于背包和仓储首选。按实际身份登记，只归还配方所需量。
            if(present&&slot.count>=amount){
                selectedByStageSlot.put(stageSlot,slot.item);
                if(prior==null){
                    checkpoint.save(state.withDebt(permit(stage,endpoint,slot.item)));
                    return Progress.busy();
                }
                checkpoint.use(endpoint);
                prepared.put(endpoint.physicalSlotId(),prior);
                continue;
            }
            List<Stack> bag=supply.backpack();
            String selected=choices.get(0);
            String locked=selectedByStageSlot.get(stageSlot);
            int first=locked!=null?choices.indexOf(locked):0;
            if(first<0){throw new IllegalStateException("催化剂取料候选已变化");}
            for(int choice=first;choice<choices.size();choice++){
                String candidate=choices.get(choice);
                long available=count(bag,candidate);
                long installed=candidate.equals(slot.item)?slot.count:0;
                available=Math.addExact(available,installed);
                if(available>=amount){selected=candidate;break;}
                long missing=Math.max(0,amount-installed)-count(bag,candidate);
                if(missing>0){
                    sourcing=permit(stage,endpoint,candidate);
                    sourceChoices=choices;
                    installedAtDeparture=slot;
                    return take(stage,supply,missing);
                }
            }
            selectedByStageSlot.put(stageSlot,selected);
            Debt needed=permit(stage,endpoint,selected);
            int quantity=(int)(needed.amount-(needed.identity.equals(slot.item)?slot.count:0));
            long available=count(bag,needed.identity);
            if(available<quantity){
                return Progress.blocked("催化剂库存核对已变化",Collections.singletonMap(needed.identity,(long)quantity));
            }
            if(slot.count>0&&!needed.identity.equals(slot.item)){
                if(prior==null||prior.amount!=slot.count){
                    return Progress.blocked("催化剂槽里有未授权取出的物品"+evidence(endpoint,slot),Collections.singletonMap(slot.item,(long)slot.count));
                }
                int target=destination(bag,slot);
                if(target<0){return supply.full(bag,slot);}
                return startMove(prior,false,target,slot.count,checkpoint,supply,bag);
            }
            for(int i=0;i<bag.size();i++){
                Stack material=bag.get(i);
                int batch=Math.min(quantity,material.count);
                if(NativeCatalystSlot.canMove(material,slot,needed.identity,batch)){
                    return startMove(needed,true,i,batch,checkpoint,supply,bag);
                }
            }
            return Progress.blocked("催化剂无法放入机器",Collections.singletonMap(needed.identity,(long)quantity));
        }
        return Progress.done();
    }

    static String stageSlot(Stage stage,Endpoint endpoint){
        String input=stage.binding.inputs.get(0);
        return input.length()+":"+input+":"+endpoint.physicalSlotId();
    }

    private Progress take(Stage stage,SerialRouteWorldPort.CatalystSupply supply,long missing)throws Exception {
        Progress result=supply.take(sourcing.identity,missing);
        if(!result.shortage()){return result;}
        int next=sourceChoices.indexOf(sourcing.identity)+1;
        if(next>=sourceChoices.size()){
            return Progress.blocked("缺少催化剂",Collections.singletonMap(sourcing.identity,missing));
        }
        sourcing=permit(stage,sourcing.slot,sourceChoices.get(next));
        return Progress.busy();
    }

    private static String evidence(Endpoint endpoint,Stack slot){
        return TreeCaptureDiagnostics.slotEvidence(true,endpoint.slot,slot.item,slot.count);
    }

    @Override public void requireInPlace(Stage stage)throws Exception {
        for(Map.Entry<String,Endpoint> entry:stage.binding.catalystSlots.entrySet()){
            Stack slot=machine.inspect(entry.getValue());
            Debt expected=prepared.get(entry.getValue().physicalSlotId());
            if(expected==null||!expected.slot.toData().equals(entry.getValue().toData())||!expected.identity.equals(slot.item)
                    ||!stage.candidates(entry.getKey()).contains(slot.item)
                    ||slot.count<Math.max(expected.amount,stage.recipe.catalysts.get(entry.getKey()))){
                throw new IllegalStateException("催化剂已变化，停止投料"+evidence(entry.getValue(),slot));
            }
        }
    }

    @Override public Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile checkpoint,
            SerialRouteWorldPort.CatalystSupply supply)throws Exception {
        if(moving!=null){return finishMove(checkpoint,supply);}
        if(snapshot.pending!=null){return Progress.blocked("催化剂操作结果未确认");}
        if(snapshot.debts.isEmpty()){return Progress.done();}
        Debt debt=snapshot.debts.get(0);
        if(!machine.reach(debt.slot)){return Progress.busy("正在前往取回催化剂");}
        Stack actual=machine.inspect(debt.slot);
        if(!debt.identity.equals(actual.item)||actual.count<debt.amount){
            return Progress.blocked("机器中的催化剂已变化"+evidence(debt.slot,actual),Collections.singletonMap(debt.identity,debt.amount));
        }
        Stack returning=new Stack(actual.item,(int)debt.amount,actual.stackLimit,actual.slotLimit);
        List<Stack> bag=supply.backpack();
        int target=destination(bag,returning);
        return target<0?supply.full(bag,returning):startMove(debt,false,target,(int)debt.amount,checkpoint,supply,bag);
    }

    private Progress startMove(Debt permit,boolean install,int slot,int amount,CatalystRunFile checkpoint,
            SerialRouteWorldPort.CatalystSupply supply,List<Stack> bag)throws Exception {
        moving=permit;installing=install;backpackSlot=slot;moveAmount=amount;
        beforeMove=new ArrayList<>(bag);
        return finishMove(checkpoint,supply);
    }

    private Progress finishMove(CatalystRunFile checkpoint,SerialRouteWorldPort.CatalystSupply supply)throws Exception {
        Progress progress;
        try{progress=machine.move(moving,installing,backpackSlot,moveAmount,checkpoint);}
        catch(CatalystWindowTransfer.BackpackReselect changed){
            moving=null;beforeMove=null;
            if(++backpackChanges>3){
                return Progress.blocked(installing?"写入前背包或候选槽持续变化，复核三次仍未稳定，本次动作未执行"
                        :"取回模具前背包持续变化，复核三次仍未稳定，尚未取回模具");
            }
            return Progress.busy("重新核对模具和背包槽位");
        }
        if(!progress.finished()){return progress;}
        supply.confirmed(beforeMove,moving.slot,moving.identity,moveAmount,installing);
        beforeMove=null;moving=null;backpackChanges=0;
        return Progress.busy();
    }

    private Debt permit(Stage stage,Endpoint endpoint,String identity){
        return permits.stream().filter(debt->debt.nodeId.equals(stage.binding.inputs.get(0))&&debt.identity.equals(identity)
                        &&debt.slot.toData().equals(endpoint.toData()))
                .findFirst().orElseThrow(()->new IllegalStateException("缺少催化剂原生槽授权"));
    }

    private static Debt atSlot(List<Debt> debts,Endpoint slot){
        return debts.stream().filter(debt->debt.slot.sameInventorySlot(slot)).findFirst().orElse(null);
    }
    private static long count(List<Stack> bag,String item){
        return bag.stream().filter(stack->item.equals(stack.item)).mapToLong(stack->stack.count).sum();
    }
    private static int destination(List<Stack> bag,Stack source){
        for(int i=0;i<bag.size();i++){
            if(NativeCatalystSlot.canMove(source,bag.get(i),source.item,source.count)){return i;}
        }
        return -1;
    }
}
