package org.betterautosteve.task;

import org.betterautosteve.inventory.ReadBudgetExceededException;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 只读巡回超时跨时刻恢复，不扩大预算、不跳槽、不派发实物动作。 */
public final class TaskRuntimeScanReadBudgetTest {
    private static int checks;
    public static void main(String[] args){
        Port cold=new Port();cold.failures=1;TaskRuntime retry=start(cold);
        untilRead(retry,cold);
        check(cold.inventoryReads==1&&retry.phase()==TaskRuntime.Phase.SCANNING,"首次超时当刻不重复读取");
        settle(retry);check(retry.phase()==TaskRuntime.Phase.READY&&cold.inventoryReads==2,"下一时刻重读全表，原令牌及两槽均完整接受");
        Port exhausted=new Port();exhausted.failures=10;TaskRuntime stopped=start(exhausted);settle(stopped);
        check(stopped.phase()==TaskRuntime.Phase.BLOCKED&&exhausted.inventoryReads==4,"原读取加最多三次重读后停止");
        int reads=exhausted.inventoryReads;settle(stopped);check(exhausted.inventoryReads==reads,"耗尽后不无限轮询");
        Port denied=new Port();denied.permissionFailure=true;TaskRuntime rejected=start(denied);settle(rejected);
        check(rejected.phase()==TaskRuntime.Phase.BLOCKED&&denied.inventoryReads==1,"相同错误文字的普通权限异常不得重试");
        Port paused=new Port();paused.failures=1;TaskRuntime suspended=start(paused);untilRead(suspended,paused);suspended.pause();settle(suspended);
        check(paused.inventoryReads==1&&suspended.phase()==TaskRuntime.Phase.PAUSED,"暂停取消等待重读");
        suspended.resume("world");settle(suspended);check(suspended.phase()==TaskRuntime.Phase.READY,"显式恢复建立新扫描");
        Port backpack=new Port();backpack.failBackpack=true;TaskRuntime atomic=start(backpack);atomic.tick();
        check(atomic.phase()==TaskRuntime.Phase.SCANNING&&backpack.inventoryReads==0,"初始背包读取中断不推进站点");
        backpack.backpackItem="book";settle(atomic);
        check(atomic.phase()==TaskRuntime.Phase.READY,"未完成的背包读取不留下半套私人基线");
        System.out.println("TaskRuntimeScanReadBudgetTest: "+checks+" checks passed");
    }
    private static TaskRuntime start(Port port){
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",1,1,
                Collections.singletonMap("ore",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        List<Binding> bindings=new ArrayList<Binding>();
        bindings.add(new Binding(0,Role.SOURCE,source(0)));bindings.add(new Binding(0,Role.SOURCE,source(1)));
        bindings.add(new Binding(0,Role.INPUT,station()));bindings.add(new Binding(0,Role.OUTPUT,station()));
        bindings.add(new Binding(0,Role.DEPOSIT,source(0)));
        for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,bag(i)));}
        TaskRuntime runtime=new TaskRuntime(port);runtime.start(plan,new TaskConfiguration("world",1,bindings),"task","episode",ExecutionPlan.Mode.ONE_RECIPE);return runtime;
    }
    private static void settle(TaskRuntime runtime){for(int i=0;i<100;i++){runtime.tick();}}
    private static void untilRead(TaskRuntime runtime,Port port){for(int i=0;i<100&&port.inventoryReads==0;i++){runtime.tick();}}
    private static Endpoint source(int slot){return Endpoint.inventory("world",0,2,4,0,2,slot,1);}
    private static Endpoint station(){return Endpoint.block("world",0,3,4,0,"minecraft-chest",1,0,-1);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static final class Port implements TaskRuntime.Ports {
        int failures,inventoryReads;boolean permissionFailure,failBackpack;String backpackItem="paper";
        public TaskRuntime.Slot read(Endpoint endpoint)throws Exception {
            if(endpoint.location==Location.PLAYER&&endpoint.slot==1&&failBackpack){failBackpack=false;throw new ReadBudgetExceededException("背包读取预算");}
            return new TaskRuntime.Slot(endpoint,endpoint.location==Location.PLAYER&&endpoint.slot==0?backpackItem:null,
                    endpoint.location==Location.PLAYER&&endpoint.slot==0?1:0,64,64);
        }
        public List<TaskRuntime.Slot> readInventory(Endpoint endpoint)throws Exception {
            inventoryReads++;
            if(permissionFailure){throw new ReflectiveOperationException("通用库存合作预算超限");}
            if(failures-->0){throw new ReadBudgetExceededException("通用库存合作预算超限");}
            return Arrays.asList(new TaskRuntime.Slot(source(0),"ore",1,64,64),new TaskRuntime.Slot(source(1),"ore",1,64,64));
        }
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){throw new AssertionError("纯巡回不能写动作日志");}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("纯巡回不能搬运");}
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
