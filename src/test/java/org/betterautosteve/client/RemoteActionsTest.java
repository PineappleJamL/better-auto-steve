package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 联机窗口离线检查，只验证分配和回执规则，不伪造服务器应答。 */
public final class RemoteActionsTest {
    private RemoteActionsTest(){ }
    private static Stack stack(String id,int count){return new Stack(id,count,64,64);}
    private static void check(boolean condition){if(!condition){throw new AssertionError();}}
    public static void main(String[] args)throws Exception {
        Stack empty=stack(null,0),ore=stack("ore",20),tin=stack("tin",1);
        check(RemoteActions.room(ore,stack("ore",60))==4);
        check(RemoteActions.room(ore,tin)==0);
        check(RemoteActions.room(ore,new Stack(null,0,64,1))==1);
        check(RemoteActions.room(ore,new Stack("ore",1,1,64))==0);
        List<Stack> bag=new ArrayList<>(Arrays.asList(stack("ore",60),empty,tin));
        check(RemoteActions.reserve(bag,ore));
        check(bag.get(0).count==64&&bag.get(1).count==16&&bag.get(2)==tin);
        check(!RemoteActions.reserve(bag,stack("gold",1)));
        check(!RemoteActions.returnSpace(Arrays.asList(empty,tin),0,1,java.util.Collections.emptyMap()));
        check(RemoteActions.returnSpace(Arrays.asList(empty,empty),0,1,java.util.Collections.emptyMap()));
        check(!RemoteActions.returnSpace(Arrays.asList(empty,empty),0,1,java.util.Collections.singletonMap("bucket",1L)));
        check(RemoteActions.returnSpace(Arrays.asList(empty,stack("bucket",62)),0,0,java.util.Collections.singletonMap("bucket",2L)));
        check(!RemoteActions.returnSpace(Arrays.asList(empty,stack("bucket",62)),0,0,java.util.Collections.singletonMap("bucket",3L)));
        check(RemoteActions.matches(empty,"ore",0));
        check(!RemoteActions.matches(tin,"ore",1));
        check(!RemoteActions.matches(ore,"ore",19));
        check(RemoteActions.matches(ore,"ore",20));
        check(RemoteGt.nextCircuit(-1,0)==1&&RemoteGt.nextCircuit(-1,1)==24);
        check(RemoteGt.nextCircuit(1,1)==-1&&RemoteGt.nextCircuit(24,0)==-1);
        for(int i=-1;i<=24;i++){
            if(i==0){continue;}
            for(int target=0;target<=24;target++){
                int current=i,steps=0;
                while(current!=(target==0?-1:target)){
                    current=RemoteGt.nextCircuit(current,RemoteGt.direction(current,target));
                    check(++steps<=12);
                }
            }
        }
        for(RemoteOp.Kind kind:RemoteOp.Kind.values()){
            if(kind==RemoteOp.Kind.CIRCUIT||kind==RemoteOp.Kind.CRAFT||kind==RemoteOp.Kind.INSTALL||kind==RemoteOp.Kind.RETURN){continue;}
            boolean fluid=kind.name().startsWith("FLUID");
            RemoteOp op=new RemoteOp(kind,fluid||kind==RemoteOp.Kind.BAG?null:
                    org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("w",0,0,64,0,27,0,-1),
                    fluid?new org.betterautosteve.inventory.GenericFluidPort.Address("w",0,0,64,0,1):null,"ore",1,null);
            try{new RemoteActions(null).poll(op);throw new AssertionError("普通物流不得降级到窗口");}
            catch(IllegalStateException blocked){check(blocked.getMessage().contains("服务器"));}
        }
        System.out.println("RemoteActionsTest OK");
    }
}
