package org.betterautosteve.client;

import java.util.Collections;
import org.betterautosteve.client.BindingScan.Finding;
import org.betterautosteve.client.BindingScan.Target;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.network.RemoteProtocol.Query;
import org.betterautosteve.network.RemoteProtocol.Snapshot;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 复用单人的静态检查与问题归并。一次仅查询一个端口，不授予远读库存或写入许可。 */
public final class RemoteBinding {
    private RemoteProtocolClient.Query pending;
    private Target current;

    BindingReview poll(BindingReview.Check check)throws Exception{
        return check.poll(target->{
            if(pending==null){
                current=target;
                pending=RemoteProtocolClient.binding(request(target));
                return Finding.PENDING;
            }
            if(current!=target){throw new IllegalStateException("复核目标已改变");}
            Snapshot reply=pending.poll();
            if(reply==null){return Finding.PENDING;}
            current=null;pending=null;
            return finding(reply);
        });
    }

    static Query request(Target target){
        Port p=target.fluid==null?Port.item(target.item):Port.fluid(target.fluid);
        Query q=new Query(0,0,p,Collections.emptyList(),target.kind.name());
        q.kind=3;
        return q;
    }

    static Finding finding(Snapshot reply){
        if(!reply.rows.isEmpty()||!reply.fluids.isEmpty()){throw new IllegalStateException("端口复核回执混入库存");}
        if(reply.status==1&&reply.reason.isEmpty()){return null;}
        if(!reply.reason.isEmpty()){
            if(reply.status==3){return Finding.unknown(reply.reason);}
            if(reply.status==4){return Finding.invalid(reply.reason);}
        }
        throw new IllegalStateException("服务端未确认端口复核结果");
    }

    public static boolean valid(Query q){
        if(q.kind!=3||q.onSite||q.automaticItemSide||q.survey!=0||q.requestId<=0||q.port==null
                ||q.input==null||q.input.length()>32||!q.slots.isEmpty()||!q.catalysts.isEmpty()){return false;}
        Port p=q.port;
        if(p.worldKey==null||p.worldKey.isEmpty()||p.worldKey.length()>1024||p.adapterVersion!=1
                ||p.y<0||p.y>255||Math.abs((long)p.x)>29999984||Math.abs((long)p.z)>29999984
                ||p.side< -1||p.side>5){return false;}
        Kind kind;
        try{kind=Kind.valueOf(q.input);}catch(IllegalArgumentException invalid){return false;}
        if(kind.collection()){return false;}
        if(kind.fluid()){return "fluid-api".equals(p.adapter)&&p.side>=0&&p.axis==0&&p.slot==0&&p.inventorySlots==0;}
        if(kind.circuit()||kind.craft()){
            return (kind.circuit()?"gt-virtual-circuit":"minecraft-workbench").equals(p.adapter)
                    &&p.side==-1&&p.axis==0&&p.slot==0&&p.inventorySlots==0;
        }
        return "inventory-api".equals(p.adapter)&&p.inventorySlots>0&&p.inventorySlots<=4096
                &&p.slot>=0&&p.slot<p.inventorySlots&&(p.axis==0||!kind.catalyst()&&(p.axis==1||p.axis==2)
                &&p.side==-1&&p.inventorySlots==54);
    }

    static Target target(Query q){
        Port p=q.port;
        Kind kind=Kind.valueOf(q.input);
        if(kind.fluid()){return new Target(kind,null,new Address(p.worldKey,p.dimension,p.x,p.y,p.z,p.side),false);}
        Endpoint e;
        if(kind.circuit()||kind.craft()){e=Endpoint.block(p.worldKey,p.dimension,p.x,p.y,p.z,p.adapter,1,0,-1);}
        else if(p.axis!=0){e=Endpoint.doubleChest(p.worldKey,p.dimension,p.x,p.y,p.z,p.axis,p.slot);}
        else{e=Endpoint.inventory(p.worldKey,p.dimension,p.x,p.y,p.z,p.inventorySlots,p.slot,p.side);}
        return new Target(kind,e,null,kind.catalyst());
    }

    public static int inspect(Object player,Object world,Query q,Snapshot reply){
        if(!valid(q)){reply.reason="端口复核请求无效";return 0;}
        Finding result=new BindingProbe(player,world,q.port.worldKey).inspect(target(q));
        reply.reason=result==null?"":result.reason;
        return result==null?1:result.unknown?3:4;
    }
}
