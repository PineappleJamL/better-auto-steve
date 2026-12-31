package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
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
    static RemoteOp.Result receipt(RemoteOp op,Moved reply){
        // 仅专用拒绝回执证明暂存尚未进入物品写前记录，必须同时带回完整、最新的背包。
        if(op.kind==RemoteOp.Kind.STOW&&reply.state.status==5&&reply.moved==0&&!reply.state.nativeCleanup
                &&reply.state.rows.isEmpty()&&reply.state.fluids.isEmpty()&&!reply.state.reason.isEmpty()){
            Map<String,Contents> fresh=new LinkedHashMap<>();
            return new RemoteOp.Result(bag(reply.bag,fresh),Collections.emptyMap(),Collections.emptyMap(),fresh,0,null);
        }
        if(reply.state.status!=1){throw new IllegalStateException(reply.state.reason);}
        if(op.kind==RemoteOp.Kind.STOW&&reply.moved!=op.amount){throw new IllegalStateException("暂存整栈数量未确认");}
        if(!op.serverMove()||reply.moved<0||reply.moved>op.amount||reply.bag.size()!=36){
            throw new IllegalStateException("服务端搬运数量或背包布局未确认");
        }
        Map<String,Contents> contents=new LinkedHashMap<>();
        List<Stack> bag=bag(reply.bag,contents);
        Map<Integer,Stack> slots=Collections.emptyMap();
        Map<String,Long> fluids=Collections.emptyMap();
        if(op.kind==RemoteOp.Kind.FLUID_CLEAR||op.expectedInputAmount>0||op.deposit()&&op.kind!=RemoteOp.Kind.STOW){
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
        return new RemoteOp.Result(bag,slots,fluids,contents,reply.moved,null);
    }
}
