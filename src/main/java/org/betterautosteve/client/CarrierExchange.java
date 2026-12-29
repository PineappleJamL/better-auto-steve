package org.betterautosteve.client;

import java.util.List;
import java.util.Map;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 原生背包换装。预演不接触实物，执行入口只交给已确认写前记录的动作。 */
interface CarrierExchange {
    interface Plan {
        Map<String,Object> request();
        List<Stack> after();
        Map<String,Object> execute()throws Exception;
    }
    Plan prepare(Endpoint anchor,List<Integer> reserved,List<Stack> before,String identity,int sourceSlot,int tailMb)throws Exception;
    boolean canSplitFill(Endpoint anchor,List<Integer> reserved,List<Stack> before,String identity,int emptySlot,int wholeMb,int tailMb)throws Exception;
    boolean acceptsExchange(Endpoint stored,String identity,int amountMb,int tailMb)throws Exception;
}
