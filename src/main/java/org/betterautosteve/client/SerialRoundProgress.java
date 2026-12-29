package org.betterautosteve.client;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.task.TransferIntent;

/** 只根据本轮已确认的物理端点变化判断搬运是否互相抵消。 */
final class SerialRoundProgress {
    private final Map<String,Object> initial=new HashMap<>(),last=new HashMap<>();
    private Map<String,Object> previous;
    private boolean continuous=true;
    private boolean crafted;

    void item(TransferIntent verified){
        boolean pickup=verified.source.playerUuid==null;
        String slot=(pickup?verified.source:verified.target).physicalSlotId();
        long before=pickup?verified.sourceBefore:verified.targetBefore,after=pickup?verified.sourceExpectedAfter:verified.targetExpectedAfter;
        observe("item/"+slot,Arrays.asList(before==0?null:verified.item,before),
                Arrays.asList(after==0?null:verified.item,after));
    }

    void fluid(GenericFluidTransfer.Result result){
        GenericFluidTransfer.Request request=result.request;
        fluid(request.address,request.tanksBefore,result.tanksAfter);
    }

    void fluid(GenericFluidPort.Address address,List<GenericFluidPort.Tank> before,List<GenericFluidPort.Tank> after){
        // 同一面的不同液格可能发生合法调拨，总量相同不能证明回到原状态。
        observe("fluid/"+address.physicalOwnerId()+"/"+address.side,tankState(before),tankState(after));
    }

    private static List<Object> tankState(List<GenericFluidPort.Tank> tanks){
        List<Object> state=new ArrayList<>(3*tanks.size());
        for(GenericFluidPort.Tank tank:tanks){
            state.add(tank.identity);state.add(tank.amountMb);state.add(tank.capacityMb);
        }
        return state;
    }

    void interrupt(){continuous=false;}
    void craft(){crafted=true;}

    private void observe(String key,Object before,Object after){
        if(!continuous){return;}
        Object prior=last.put(key,after);
        if(prior==null){initial.put(key,before);}
        else if(!prior.equals(before)){continuous=false;}
    }

    boolean repeated(boolean sameBackpack){
        boolean cancelled=sameBackpack&&continuous&&(crafted||!initial.isEmpty())&&initial.equals(last);
        boolean repeated=cancelled&&initial.equals(previous);
        previous=cancelled?new HashMap<>(initial):null;
        initial.clear();last.clear();continuous=true;crafted=false;
        return repeated;
    }
}
