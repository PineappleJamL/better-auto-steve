package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 每轮只使用已确认的主背包回执。腾位不推进原动作，存回后必须重新选择原料和收货槽。 */
final class RemoteBackpack {
    private final RemoteScheduleStock stock;
    private final List<Endpoint> stores;
    private final BackpackLedger ledger=new BackpackLedger();
    private RemoteOp incoming,emptyOutput;
    private List<Stack> rejectedBag,mergeChecked;
    private boolean merging;
    private boolean checkedOutput,checkedBag,searching,auditNeeded;
    private int nextStore,auditedThrough,choice;
    private boolean rereadSlot;
    private final Map<RemoteScheduleBatch,Sleep> sleeping=new LinkedHashMap<>();

    /** 仅在所有仓位已核完且没有待确认动作时交接。保留缺位证明，不把上次拒绝当成可重发动作。 */
    private final class Sleep {
        final RemoteOp action=incoming;
        final List<Stack> rejected=rejectedBag,merged=mergeChecked,bag=stock.bag;
        final Map<String,Long> carriers=keepCarriers;
        final long until=retry;
        final String status=reason;
    }
    private Map<String,Long> keepCarriers=Collections.emptyMap();
    private RemoteOp auditRead;
    private long retry;
    private String reason;
    RemoteBackpack(RemoteScheduleStock stock,List<Endpoint> stores){
        this.stock=stock;this.stores=stores;
    }
    String status(){return reason;}
    boolean waiting(){return incoming!=null;}

    boolean parked(){return !sleeping.isEmpty();}
    boolean park(RemoteScheduleBatch batch,long tick){
        if(!waiting()||checkedBag||!auditNeeded||tick>=retry
                ||merging||auditRead!=null||emptyOutput!=null||searching){return false;}
        sleeping.put(batch,new Sleep());
        reset();
        return true;
    }
    boolean resume(RemoteScheduleBatch batch,long tick){
        Sleep wait=sleeping.get(batch);
        if(wait==null){return true;}
        reason=wait.status;
        boolean same=BackpackSpace.sameBag(wait.bag,stock.bag);
        if(same&&tick<wait.until){return false;}
        sleeping.remove(batch);
        if(same){
            incoming=wait.action;rejectedBag=wait.rejected;mergeChecked=wait.merged;
            keepCarriers=wait.carriers;auditNeeded=true;
        }
        return true;
    }
    private void reset(){
        incoming=null;rejectedBag=null;mergeChecked=null;merging=false;
        checkedOutput=checkedBag=searching=auditNeeded=false;
        nextStore=auditedThrough=choice=0;rereadSlot=false;retry=0;auditRead=null;keepCarriers=Collections.emptyMap();
    }

    // 收货操作可以拆栈。只为本次最小可搬单位安排空间，不为尚未出现的整批产物预占格子。
    private boolean room(RemoteOp op){
        // 原生归还一次只选一个目标格，分散在多格的空余量不能相加。
        if(op.kind==Kind.RETURN){
            Stack source=stock.at(op.item);
            for(Stack held:stock.bag){
                if(source!=null&&op.identity.equals(source.item)){
                    if(RemoteActions.room(source,held)>=op.amount){return true;}
                }else if(held.count==0?held.slotLimit>=op.amount:op.identity.equals(held.item)
                        &&Math.min(held.stackLimit,held.slotLimit)-held.count>=op.amount){return true;}
            }
            return false;
        }
        return BackpackSpace.missing(stock.bag,Collections.singletonMap(op.identity,1L),Collections.emptyMap())==0;
    }
    private static boolean sameAction(RemoteOp a,RemoteOp b){
        return a!=null&&b!=null&&a.kind==b.kind&&java.util.Objects.equals(a.identity,b.identity)
                &&(a.item!=null?a.item.sameInventorySlot(b.item):b.fluid!=null&&a.fluid.toData().equals(b.fluid.toData()));
    }
    private static boolean receivesItem(Kind kind){
        return kind==Kind.TAKE||kind==Kind.COLLECT||kind==Kind.ITEM_CLEAR||kind==Kind.RETURN;
    }
    RemoteOp prepare(RemoteOp op,long tick,Map<String,Long> held,Map<String,Long> heldFluids){
        if(!sameAction(incoming,op)){reset();}
        if(rejectedBag==null){
            if(op==null||!receivesItem(op.kind)||stock.bag.size()!=36||room(op)){
                reset();return op;
            }
            incoming=op;
        }
        if(tick<retry){return null;}
        if(op.kind==Kind.COLLECT&&!checkedOutput){
            reason="正在核对产物是否需要背包位置";
            return new RemoteOp(Collections.singletonMap(op.item.slot,op.item),Collections.emptySet(),true);
        }
        if(!checkedBag){
            reason="背包空间不足，正在复核可用位置";
            return new RemoteOp(Kind.BAG,null,null,null,0,null);
        }
        if(!BackpackSpace.sameBag(mergeChecked,stock.bag)&&BackpackSpace.mayCompact(stock.bag)){
            reason="背包空间不足，正在核对空流体容器";
            merging=true;
            return RemoteOp.merge(incoming);
        }
        RemoteOp store=storage(held,heldFluids);
        if(store!=null&&store==auditRead){reason="背包空间不足，正在复查共享仓位";return store;}
        if(store!=null){reason="背包空间不足，正在将任务物品存入共享仓储";return store;}
        if(searching){reason="背包空间不足，正在核对共享仓位";return null;}
        reason="背包空间不足，没有可安全存放的任务物品或可取回的仓位，等待腾位";
        retry=Math.max(tick+1,retry+40);checkedBag=false;nextStore=auditedThrough=choice=0;
        rereadSlot=false;auditNeeded=true;
        return null;
    }

    boolean auditing(RemoteOp op){return op!=null&&op==auditRead;}
    // 仅当背包仍满且有可存份额时复查。按授权面分组，找到可用仓位即可结束本次查询。
    private RemoteOp audit(){
        if(auditRead!=null){throw new IllegalStateException("背包腾位复核仍有待确认的仓位");}
        String view=RemoteScheduleStock.view(stores.get(nextStore));
        Map<Integer,Endpoint> group=new LinkedHashMap<>();
        while(auditedThrough<stores.size()&&group.size()<64){
            Endpoint at=stores.get(auditedThrough);
            if(!view.equals(RemoteScheduleStock.view(at))||group.containsKey(at.slot)){break;}
            group.put(at.slot,at);auditedThrough++;
        }
        auditRead=new RemoteOp(group);
        return auditRead;
    }

    private RemoteOp storage(Map<String,Long> held,Map<String,Long> heldFluids){
        if(!keepCarriers.isEmpty()||parked()){
            held=new LinkedHashMap<>(held);
            for(Map.Entry<String,Long> entry:keepCarriers.entrySet()){held.merge(entry.getKey(),entry.getValue(),Math::max);}
            for(Sleep wait:sleeping.values()){
                for(Map.Entry<String,Long> entry:wait.carriers.entrySet()){held.merge(entry.getKey(),entry.getValue(),Math::max);}
            }
        }
        Map<String,Long> total=stock.carried();
        Map<String,Long> movable=BackpackSpace.movable(stock.bag,ledger,held);
        // 带液物品仍按整件暂存。当前取料、投料和其它分支已预留的液种都不可移走。
        movable.keySet().removeIf(id->{
            org.betterautosteve.inventory.GenericFluidTransfer.Contents content=stock.contents.get(id);
            return content!=null&&(heldFluids.containsKey(content.identity)
                    ||(incoming.kind==Kind.FLUID_TAKE||incoming.kind==Kind.FLUID_FEED)&&content.identity.equals(incoming.identity));
        });
        // 同身份产物可暂存，解放背包格后仍按原回执重试收货。取料身份必须留在背包，避免存回刚取材料。
        if(incoming.kind==Kind.TAKE){movable.remove(incoming.identity);}
        if(incoming.craft!=null){movable.keySet().removeAll(incoming.craft.grid);}
        String product=receivesItem(incoming.kind)&&incoming.kind!=Kind.TAKE?incoming.identity:null;
        List<Integer> candidates=BackpackSpace.candidates(stock.bag,movable,held,Collections.emptySet(),keepCarriers,product);
        searching=false;
        if(candidates.isEmpty()){return null;}
        // 只在已配置和已观测的仓位内分片筛选。提交时服务端重新核实存取权限和空间。
        int budget=64;
        while(nextStore<stores.size()){
            if(budget--==0){searching=true;return null;}
            Endpoint store=stores.get(nextStore);
            if(stock.inaccessible(store)){
                advanceStore();
                auditedThrough=Math.max(auditedThrough,nextStore);
                continue;
            }
            if(rereadSlot){
                auditRead=new RemoteOp(Collections.singletonMap(store.slot,store));
                return auditRead;
            }
            if(auditNeeded&&nextStore==auditedThrough){return audit();}
            Stack target=stock.at(store);
            if(target!=null&&!store.sameInventorySlot(incoming.item)){
                while(choice<candidates.size()){
                    int slot=candidates.get(choice++);
                    Stack source=stock.bag.get(slot);
                    int move=BackpackSpace.stowCount(source,target,movable.get(source.item),
                            source.item.equals(product)?incoming.amount:source.count);
                    if(move==0){continue;}
                    // 只有收到零写入回执后才会进入下一次选择，原仓位必须重读。
                    if(choice<candidates.size()){rereadSlot=true;}
                    else{advanceStore();}
                    return RemoteOp.stow(store,source.item,slot,source.count,total.get(source.item),move);
                }
            }
            advanceStore();
        }
        return null;
    }

    private void advanceStore(){nextStore++;choice=0;rereadSlot=false;}
    void skipStore(){
        // 候选耗尽时已前移。原位置无路可达时不再重读换物。
        if(rereadSlot){advanceStore();}
    }

    // 只从实收数倒推本笔取料前的同种总量，期间其它变化均按私人份额记账。
    private void observe(RemoteOp op,RemoteOp.Result result){
        if(result.bag.size()!=36){return;}
        if(result.exchangeBefore!=null){ledger.confirmed(result.exchangeBefore,result.bag);return;}
        if(op.outputCleanup){ledger.observe(result.bag);return;}
        if((op.kind==Kind.TAKE||op.kind==Kind.COLLECT)&&result.moved>0){
            long remaining=result.moved;
            List<Stack> before=new ArrayList<>(result.bag);
            for(int i=0;i<before.size()&&remaining>0;i++){
                Stack stack=before.get(i);
                if(!op.identity.equals(stack.item)){continue;}
                int moved=(int)Math.min(remaining,stack.count);
                before.set(i,new Stack(stack.count==moved?null:stack.item,stack.count-moved,stack.stackLimit,stack.slotLimit));
                remaining-=moved;
            }
            if(remaining>0){throw new IllegalStateException("本轮物品实收数与背包不符");}
            ledger.confirmed(before,result.bag);
        }else if((op.kind==Kind.INSTALL||op.kind==Kind.RETURN)&&result.moved>0&&op.catalystBefore!=null){
            ledger.catalyst(op.catalystBefore,op.item,op.identity,Math.toIntExact(result.moved),op.kind==Kind.INSTALL);
            ledger.observe(result.bag);
        }else if(op.fluid!=null&&op.kind!=Kind.MERGE&&result.moved>0&&op.carrierFrom!=null){
            ledger.carrier(result.bag,op.carrierFrom,op.carrierTo);
        }else if(op.kind==Kind.CRAFT&&result.moved==1&&op.recipe!=null){
            // 只给本次产物记账，返还工具、旧料和外部增量仍属玩家。
            List<Stack> baseline=new ArrayList<>(result.bag);
            long left=op.recipe.outputPerRun;
            for(int i=0;i<baseline.size()&&left>0;i++){
                Stack stack=baseline.get(i);
                if(!op.recipe.output.equals(stack.item)){continue;}
                int n=(int)Math.min(left,stack.count);
                baseline.set(i,new Stack(n==stack.count?null:stack.item,stack.count-n,stack.stackLimit,stack.slotLimit));
                left-=n;
            }
            if(left!=0){throw new IllegalStateException("工作台产物与背包不符");}
            ledger.crafted(baseline,result.bag,op.recipe.output,op.recipe.outputPerRun);
        }else{ledger.observe(result.bag);}
    }

    // 原槽为空时按实物零收货推进候选，避免对同一空槽再派发一次写操作。
    RemoteOp toBatch(RemoteOp pending){
        if(emptyOutput==null){return pending;}
        RemoteOp saved=emptyOutput;emptyOutput=null;
        return saved;
    }

    boolean accept(RemoteOp op,RemoteOp.Result result,long tick){
        if(auditing(op)){
            if(result.unavailable!=null){
                if(rereadSlot){advanceStore();}else{nextStore=auditedThrough;}
            }
            else if(result.slots.size()!=op.readSlots.size()||!result.slots.keySet().containsAll(op.readSlots)){
                throw new IllegalStateException("共享仓位复查未返回全部授权槽");
            }
            rereadSlot=false;auditRead=null;
            return true;
        }
        observe(op,result);
        if(result.noSpace){
            if(incoming!=null||!receivesItem(op.kind)&&op.kind!=Kind.CRAFT&&op.kind!=Kind.FLUID_TAKE
                    &&op.kind!=Kind.FLUID_CLEAR&&op.kind!=Kind.FLUID_FEED&&op.kind!=Kind.FLUID_COLLECT){
                throw new IllegalStateException("缺空间回执与当前动作不符");
            }
            if(result.keepSlot>=0){
                String carrier=result.bag.get(result.keepSlot).item;
                keepCarriers=Collections.singletonMap(carrier,Math.addExact(1L,op.reservedItems.getOrDefault(carrier,0L)));
            }
            incoming=op;rejectedBag=result.bag;checkedOutput=true;
            reason="背包空间不足，正在复核可用位置";
            return true;
        }
        if(op.kind==Kind.MERGE){
            if(!merging||result.bag.size()!=36||result.moved>1||result.unavailable!=null){
                throw new IllegalStateException("空载体合堆未确认");
            }
            merging=false;
            if(result.moved>0||rejectedBag!=null&&!BackpackSpace.sameBag(rejectedBag,result.bag)
                    ||rejectedBag==null&&room(incoming)){reset();}
            else{mergeChecked=result.bag;}
            return true;
        }
        if(incoming==null){return false;}
        if(op.kind==Kind.BAG){
            checkedBag=true;retry=tick;
            if(rejectedBag==null?room(incoming):!BackpackSpace.sameBag(rejectedBag,result.bag)){reset();}
            return true;
        }
        if(op.kind==Kind.READ){
            Stack observed=result.slots.get(incoming.item.slot);
            if(observed==null){throw new IllegalStateException("未核实收货槽");}
            checkedOutput=true;
            if(!incoming.identity.equals(observed.item)){emptyOutput=incoming;reset();return false;}
            return true;
        }
        if(op.kind==Kind.STOW){
            if(result.moved>0){
                Stack stored=result.slots.get(op.item.slot);
                if(result.moved!=op.amount||stored==null||!op.identity.equals(stored.item)||stored.count<result.moved
                        ||result.bag.size()!=36||result.bag.get(op.bagSlot).count!=op.bagCount-result.moved
                        ||op.bagCount>result.moved&&!op.identity.equals(result.bag.get(op.bagSlot).item)
                        ||stock.carried().getOrDefault(op.identity,0L)!=op.bagTotal-result.moved){
                    throw new IllegalStateException("本轮存放回执不完整，禁止重发");
                }
                reset();
            }else if(result.bag.size()!=36||!result.slots.isEmpty()){
                throw new IllegalStateException("未确认暂存被拒绝");
            }else if(rejectedBag!=null&&!BackpackSpace.sameBag(rejectedBag,result.bag)){reset();}
            return true;
        }
        throw new IllegalStateException("腾位等待期间收到无关回执");
    }
}
