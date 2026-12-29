package org.betterautosteve.client;

import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystLedger.Debt;
import org.betterautosteve.task.CatalystLedger.Snapshot;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Callable;

/** 世界线程只轮询，持久读写交给宿主文件线程。 */
final class CatalystRunFile {
    /** 只在本轮世界线程使用。按物理槽索引原账本，写入许可仍由原账本与原生窗口核验。 */
    static final class Slots {
        private final Map<String,CatalystRunFile> owners=new HashMap<>();
        private final Map<String,CatalystRunFile> users=new HashMap<>();
        CatalystRunFile recorded(Endpoint slot){return owners.get(slot.physicalSlotId());}
        boolean occupied(Endpoint slot,CatalystRunFile requester){
            CatalystRunFile user=users.get(slot.physicalSlotId());
            return user!=null&&user!=requester;
        }
    }
    private Slots slots=new Slots();

    void join(Slots shared){
        if(slots==shared){return;}
        if(pending!=null||confirmed.revision!=0||slots.users.containsValue(this)){
            throw new IllegalStateException("催化剂任务开始后不能切换本轮登记");
        }
        slots=Objects.requireNonNull(shared);
    }

    CatalystRunFile owner(Endpoint slot){
        return slots.owners.getOrDefault(slot.physicalSlotId(),this);
    }

    boolean occupied(Endpoint slot){
        return slots.occupied(slot,this);
    }

    void use(Endpoint slot){
        if(occupied(slot)){throw new IllegalStateException("催化剂槽仍由另一批次使用");}
        slots.users.put(slot.physicalSlotId(),this);
    }

    void finishBatch(){
        slots.users.values().removeIf(file->file==this);
    }

    private CatalystLedger ledger;
    private final Executor files;
    private final Callable<Void> validatePath;
    private Snapshot confirmed;
    private FutureTask<Snapshot> pending;

    CatalystRunFile(CatalystLedger ledger,Executor files){
        this(ledger,files,()->null);
    }

    CatalystRunFile(CatalystLedger ledger,Executor files,Callable<Void> validatePath){
        this.ledger=Objects.requireNonNull(ledger);
        this.files=Objects.requireNonNull(files);
        this.validatePath=Objects.requireNonNull(validatePath);
        confirmed=ledger.empty();
    }

    void freezeCapacities(SerialRecipeConfiguration verified){
        if(pending!=null||confirmed.revision!=0||confirmed.pending!=null||confirmed.batch!=null){
            throw new IllegalStateException("开始写前记录后不能更换批次容量");
        }
        ledger=ledger.withInputCapacities(verified);
        confirmed=ledger.empty();
    }

    Snapshot poll()throws Exception {
        if(pending!=null){
            if(!pending.isDone()){return null;}
            Snapshot saved=pending.get();
            // 只有原账本校验回执且写入成功，才允许别的批次重新登记该槽。
            if(!confirmed.debts.equals(saved.debts)){
                for(Debt old:confirmed.debts){slots.owners.remove(old.slot.physicalSlotId(),this);}
                for(Debt debt:saved.debts){slots.owners.put(debt.slot.physicalSlotId(),this);}
            }
            confirmed=saved;
            pending=null;
        }
        return confirmed;
    }

    void save(Snapshot draft){
        if(pending!=null||confirmed==null||draft.revision!=confirmed.revision){
            throw new IllegalStateException("催化剂记录正在保存或已被更新");
        }
        if(!draft.debts.equals(confirmed.debts)){
            for(Debt debt:draft.debts){
                if(owner(debt.slot)!=this){throw new IllegalStateException("同一催化剂槽已有本轮归还记录");}
            }
            // 写前先占位。保存失败或结果未知也不能由另一分支接手重发。
            for(Debt debt:draft.debts){slots.owners.put(debt.slot.physicalSlotId(),this);}
        }
        submit(new FutureTask<>(()->{validatePath.call();return ledger.write(draft);}));
    }

    private void submit(FutureTask<Snapshot> work){
        files.execute(work);
        pending=work;
    }
}
