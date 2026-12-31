package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.network.RemoteProtocol.Moved;
import org.betterautosteve.network.RemoteProtocol.Row;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 写前记录由 RemoteDispatch 负责。服务端逐次核验近距权限，绝不点击搬运或重发提交。 */
final class RemoteMove {
    private final RemoteOp op;
    private RemoteProtocolClient.Query pending;
    private boolean committed,denied;
    RemoteMove(RemoteOp op){
        if(!op.serverMove()||op.identity==null||op.identity.isEmpty()||op.amount<=0){
            throw new IllegalArgumentException("缺少明确的联机搬运目标");
        }
        this.op=op;
    }
    boolean dispatched(){return committed&&!denied;}
    RemoteOp.Result poll()throws Exception {
        if(pending==null){
            if(committed){throw new IllegalStateException("搬运请求已经发出");}
            pending=RemoteProtocolClient.move(op,0);return null;
        }
        Moved reply=pending.pollMove();
        if(reply==null){return null;}
        long permit=pending.id;pending=null;
        if(!committed){
            if(reply.state.status!=2){throw new IllegalStateException(reply.state.reason);}
            committed=true;
            pending=RemoteProtocolClient.move(op,permit);
            return null;
        }
        denied=reply.state.status==4;
        return receipt(op,reply);
    }
    static List<Stack> bag(List<Row> rows,Map<String,Contents> contents){
        if(rows.size()!=36){throw new IllegalStateException("主背包布局未确认");}
        List<Stack> bag=new ArrayList<>(36);
        for(Row row:rows){
            if(row.slot!=bag.size()){throw new IllegalStateException("服务端背包槽号未确认");}
            Stack stack=new Stack(row.item,row.count,row.stackLimit,row.slotLimit);
            if(row.contents!=null){
                if(stack.item==null){throw new IllegalStateException("空槽不能携液");}
                row.contents.record(contents,row.item);
            }
            bag.add(stack);
        }
        return bag;
    }
    static RemoteOp.Result noSpace(RemoteProtocol.Snapshot state,List<Row> rows){
        return noSpace(state,rows,-1);
    }
    private static RemoteOp.Result noSpace(RemoteProtocol.Snapshot state,List<Row> rows,int keepSlot){
        if(state.status!=RemoteProtocol.NO_SPACE||state.nativeCleanup||!state.fluids.isEmpty()||state.reason.isEmpty()){
            throw new IllegalStateException("缺空间回执含其它动作或缺少原因");
        }
        Map<String,Contents> fresh=new LinkedHashMap<>();
        return RemoteOp.Result.noSpace(bag(rows,fresh),fresh,keepSlot);
    }
    private static List<Stack> exchangeBefore(Moved reply,List<Stack> after,String identity){
        List<Row> rows=new ArrayList<>(reply.bag);
        int last=-1;
        for(Row row:reply.changedBefore){
            if(row.slot<=last||row.slot>=36){throw new IllegalStateException("换装前态槽号重复或越界");}
            rows.set(row.slot,row);last=row.slot;
        }
        Map<String,Contents> liquids=new LinkedHashMap<>();
        List<Stack> before=bag(rows,liquids);
        bag(reply.bag,liquids);
        Map<String,Integer> changes=new LinkedHashMap<>();
        int count=0,removed=0;long volume=0;
        boolean drained=false,filled=false;
        for(Row row:reply.changedBefore){
            Stack old=before.get(row.slot),now=after.get(row.slot);
            if(old.sameValue(now)||old.slotLimit!=now.slotLimit){throw new IllegalStateException("换装槽不符");}
            count+=old.count-now.count;
            Contents from=liquids.get(old.item),to=liquids.get(now.item);
            if(from!=null&&!identity.equals(from.identity)||to!=null&&!identity.equals(to.identity)){
                throw new IllegalStateException("换装改变其它液种");
            }
            if(old.count>0){changes.merge(old.item,old.count,Math::addExact);}
            if(now.count>0){changes.merge(now.item,-now.count,Math::addExact);}
        }
        // 空壳可能并入另一组，新的装液件也可能落回原槽。按身份差额核验，不能要求每格液量都变。
        for(Map.Entry<String,Integer> change:changes.entrySet()){
            if(change.getValue()>0){removed+=change.getValue();}
            Contents liquid=liquids.get(change.getKey());
            if(liquid==null){continue;}
            long delta=(long)change.getValue()*liquid.amountMb;
            volume+=delta;drained|=delta>0;filled|=delta<0;
        }
        if(reply.changedBefore.size()>4||removed>2||count!=0||volume!=0||!drained||!filled){
            throw new IllegalStateException("换装件数或液量不守恒");
        }
        return Collections.unmodifiableList(before);
    }
    static RemoteOp.Result receipt(RemoteOp op,Moved reply){
        int status=reply.state.status;
        boolean exchange=status==RemoteProtocol.EXCHANGED,need=status==RemoteProtocol.NEED_CARRIER,
                rejected=status==RemoteProtocol.BORROW_REJECTED;
        if(need!=(reply.need!=null)||exchange==reply.changedBefore.isEmpty()){
            throw new IllegalStateException("恢复凭据与本次动作不符");
        }
        if(exchange||need||rejected){
            if(reply.moved!=0||reply.keepSlot!=-1||reply.carrierFrom!=null||reply.carrierTo!=null
                    ||reply.state.nativeCleanup||!reply.state.rows.isEmpty()||!reply.state.fluids.isEmpty()
                    ||(rejected?op.kind!=RemoteOp.Kind.TAKE||op.borrow==null:op.fluid==null||!op.write()||op.kind==RemoteOp.Kind.MERGE)
                    ||exchange&&op.kind!=RemoteOp.Kind.FLUID_FEED
                    ||need&&(reply.need.ticket!=reply.state.requestId||!op.identity.equals(reply.need.identity)||op.deposit()!=(reply.need.tail>0)
                            ||(op.deposit()?reply.need.tail:reply.need.maximum)>op.amount)){
                throw new IllegalStateException("换装或借用回执混入普通搬运");
            }
            Map<String,Contents> actual=new LinkedHashMap<>();
            List<Stack> after=bag(reply.bag,actual);
            RemoteOp.Result result=new RemoteOp.Result(after,Collections.emptyMap(),Collections.emptyMap(),actual,0,null);
            result.need=reply.need;result.borrowRejected=rejected;
            if(exchange){result.exchangeBefore=exchangeBefore(reply,after,op.identity);}
            return result;
        }
        boolean converted=op.fluid!=null&&op.kind!=RemoteOp.Kind.MERGE&&reply.state.status==1&&reply.moved>0;
        if(converted?(reply.carrierFrom==null||reply.carrierFrom.isEmpty()||"".equals(reply.carrierTo))
                :(reply.carrierFrom!=null||reply.carrierTo!=null)){
            throw new IllegalStateException("载体变形回执与搬运动作不符");
        }
        boolean keep=reply.state.status==RemoteProtocol.NO_SPACE&&(op.kind==RemoteOp.Kind.FLUID_TAKE
                ||op.kind==RemoteOp.Kind.FLUID_COLLECT||op.kind==RemoteOp.Kind.FLUID_CLEAR);
        if(keep!=(reply.keepSlot!=-1)){
            throw new IllegalStateException("载体保留槽与本次请求不符");
        }
        if(reply.state.status==RemoteProtocol.NO_SPACE){
            if(reply.moved!=0||!reply.state.rows.isEmpty()){throw new IllegalStateException("缺空间回执不是零写入");}
            switch(op.kind){
                case FLUID_FEED:case FLUID_TAKE:case FLUID_COLLECT:case FLUID_CLEAR:
                case TAKE:case COLLECT:case ITEM_CLEAR:return noSpace(reply.state,reply.bag,reply.keepSlot);
                default:throw new IllegalStateException("此操作不能按背包缺位重试");
            }
        }
        // 仅专用拒绝回执证明暂存尚未进入物品写前记录，必须同时带回完整、最新的背包。
        if(op.kind==RemoteOp.Kind.STOW&&reply.state.status==5&&reply.moved==0&&!reply.state.nativeCleanup
                &&reply.state.rows.isEmpty()&&reply.state.fluids.isEmpty()&&!reply.state.reason.isEmpty()){
            Map<String,Contents> fresh=new LinkedHashMap<>();
            return new RemoteOp.Result(bag(reply.bag,fresh),Collections.emptyMap(),Collections.emptyMap(),fresh,0,null);
        }
        if(reply.state.status!=1){throw new IllegalStateException(reply.state.reason);}
        if(op.kind==RemoteOp.Kind.STOW&&reply.moved!=op.amount){throw new IllegalStateException("暂存数量未确认");}
        if(!op.serverMove()||reply.moved<0||reply.moved>op.amount||reply.bag.size()!=36){
            throw new IllegalStateException("服务端搬运数量或背包布局未确认");
        }
        Map<String,Contents> contents=new LinkedHashMap<>();
        List<Stack> bag=bag(reply.bag,contents);
        Map<Integer,Stack> slots=Collections.emptyMap();
        Map<String,Long> fluids=Collections.emptyMap();
        if(op.kind==RemoteOp.Kind.MERGE){
            if(reply.state.nativeCleanup||!reply.state.reason.isEmpty()||!reply.state.rows.isEmpty()||!reply.state.fluids.isEmpty()){
                throw new IllegalStateException("空载体合并回执混入其它动作");
            }
        }else if(op.kind==RemoteOp.Kind.FLUID_CLEAR||op.expectedInputAmount>0||op.deposit()&&op.kind!=RemoteOp.Kind.STOW){
            if(!reply.state.rows.isEmpty()||!reply.state.fluids.isEmpty()){
                throw new IllegalStateException("投入回执含额外库存");
            }
        }else{
            RemoteOp read=new RemoteOp(RemoteOp.Kind.READ,op.item,op.fluid,null,0,null);
            RemoteOp.Result stock=RemoteRun.serverRead(reply.state,read);
            if(op.kind==RemoteOp.Kind.ITEM_CLEAR){
                // 清槽请求绑定写前整栈。只确认原槽实物余量，不从输入槽导入载液来源。
                Stack left=stock.slots.get(op.item.slot);
                if(reply.moved==0||left.count!=op.amount-reply.moved||left.count>0&&!op.identity.equals(left.item)
                        ||!stock.contents.isEmpty()){
                    throw new IllegalStateException("清理后原输入槽的实物与回执不符");
                }
            }
            stock.contents.forEach((item,liquid)->liquid.record(contents,item));
            slots=stock.slots;fluids=stock.fluids;
        }
        if(op.kind==RemoteOp.Kind.STOW){
            Stack left=bag.get(op.bagSlot);
            long remaining=op.bagCount-reply.moved,total=0;
            for(Stack held:bag){if(op.identity.equals(held.item)){total=Math.addExact(total,held.count);}}
            Stack stored=slots.get(op.item.slot);
            if(remaining<0||left.count!=remaining||remaining>0&&!op.identity.equals(left.item)
                    ||total!=op.bagTotal-reply.moved||stored==null||!op.identity.equals(stored.item)
                    ||stored.count<reply.moved){
                throw new IllegalStateException("暂存后原槽余量、总量或仓位未确认");
            }
        }
        if(converted){
            if(reply.carrierTo!=null&&bag.stream().noneMatch(stack->reply.carrierTo.equals(stack.item))){
                throw new IllegalStateException("载体返还物与实际背包不符");
            }
            op.carrierFrom=reply.carrierFrom;op.carrierTo=reply.carrierTo;
        }
        return new RemoteOp.Result(bag,slots,fluids,contents,reply.moved,null);
    }
}
