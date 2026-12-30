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
    public static void main(String[] args){
        Stack empty=stack(null,0),ore=stack("ore",20),tin=stack("tin",1);
        check(RemoteActions.room(ore,stack("ore",60))==4);
        check(RemoteActions.room(ore,tin)==0);
        check(RemoteActions.room(ore,new Stack(null,0,64,1))==1);
        List<Stack> bag=new ArrayList<>(Arrays.asList(stack("ore",60),empty,tin));
        check(RemoteActions.reserve(bag,ore));
        check(bag.get(0).count==64&&bag.get(1).count==16&&bag.get(2)==tin);
        check(!RemoteActions.reserve(bag,stack("gold",1)));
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
        check(RemoteActions.fluidAmount(1000,1000,500)==false);
        check(RemoteActions.fluidAmount(1000,1000,1000));
        check(!RemoteActions.fluidAmount(1000,500,1000));
        check(!RemoteActions.fluidAmount(0,500,1000));
        System.out.println("RemoteActionsTest OK");
    }
}
