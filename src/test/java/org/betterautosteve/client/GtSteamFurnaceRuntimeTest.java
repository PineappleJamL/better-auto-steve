package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskRuntimeStore;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** GT真实槽图进入唯一Runtime；假端口只验证调度与WAL，不能背书实机加工。 */
public final class GtSteamFurnaceRuntimeTest {
    private static int checks;
    private GtSteamFurnaceRuntimeTest(){ }
    public static void main(String[] args)throws Exception {
        StationBindings saved=StationGtSteamFurnaceTest.configuredForHost(3);
        TaskConfiguration config=saved.logisticsConfiguration();Port port=new Port(config);
        TaskRuntime runtime=new TaskRuntime(port);
        runtime.startLogistics(saved.plan,config,"task-gt","episode",ExecutionPlan.Mode.ONE_RECIPE,saved.logisticsInputs());
        scan(runtime);runtime.enableAutomaticLogistics();advance(runtime,80);
        check(port.takes==1&&port.feeds==1&&port.collects==0,"按GT输入5实际3只取投一次，未造产物");
        check(port.count(port.input)==3&&port.count(port.source)==0&&port.count(port.bag)==1,"整份实际量与私人书守恒");
        check(runtime.reason().contains("等待产物")&&port.last.pendingIntent==null,"已投后仅等待，确认WAL无pending");
        port.put(port.input,null,0);advance(runtime,80);
        check(port.feeds==1&&port.takes==1,"GT输入5变空不清预算，不重取或重投");
        TaskRuntimeStore.Envelope checkpoint=TaskRuntimeStore.Envelope.fromData(port.last.toData());
        TaskRuntime resumed=new TaskRuntime(port);
        resumed.restore(checkpoint,"world","fresh-episode",ExecutionPlan.Mode.ONE_RECIPE);scan(resumed);
        resumed.enableAutomaticLogistics();advance(resumed,60);
        check(port.feeds==1&&port.takes==1&&resumed.reason().contains("等待产物"),"恢复重扫GT5/6仍保留已投预算");
        port.put(port.output,"cooked",1);advance(resumed,100);
        check(resumed.phase()==TaskRuntime.Phase.COMPLETED&&port.collects==1&&port.deposits==1,"GT输出6匹配产物沿同Runtime收存完成");
        check(port.count(port.output)==0&&port.count(port.deposit)==1&&port.count(port.bag)==1,"成品与私人书最终数量正确");
        check(port.last.receipts.size()==4&&port.last.pendingIntent==null,"四条双端回执持久确认，不添加加工事实");
        check(TaskRuntimeStore.Envelope.fromData(port.last.toData()).toData().equals(port.last.toData()),"GT端点完整Store严格重放");
        System.out.println("GtSteamFurnaceRuntimeTest: "+checks+" checks passed");
    }
    private static void scan(TaskRuntime runtime){for(int i=0;i<50&&runtime.phase()==TaskRuntime.Phase.SCANNING;i++){runtime.tick();}check(runtime.phase()==TaskRuntime.Phase.READY,"完整配置扫描到READY");}
    private static void advance(TaskRuntime runtime,int ticks){for(int i=0;i<ticks;i++){runtime.tick();}}
    private static void check(boolean valid,String message){checks++;if(!valid){throw new AssertionError(message);}}
    private static final class Port implements TaskRuntime.Ports {
        final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();
        final Endpoint input,output,source,deposit,bag;
        TaskRuntimeStore.Envelope last;int takes,feeds,collects,deposits;
        Port(TaskConfiguration config) {
            input=config.bindingsFor(0,Role.INPUT).get(0);output=config.bindingsFor(0,Role.OUTPUT).get(0);
            source=config.bindingsFor(0,Role.SOURCE).get(0);deposit=config.bindingsFor(0,Role.DEPOSIT).get(0);
            bag=config.bindingsFor(0,Role.BACKPACK).get(0);
            for(Endpoint endpoint:config.endpoints()){put(endpoint,null,0);}put(source,"raw",3);put(bag,"private-book",1);
        }
        int count(Endpoint endpoint){return slots.get(endpoint.physicalSlotId()).count;}
        void put(Endpoint endpoint,String item,int count){slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,count==0?null:item,count,64,64));}
        @Override public TaskRuntime.Slot read(Endpoint endpoint){TaskRuntime.Slot value=slots.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,value.item,value.count,64,64);}
        @Override public Future<Void> write(TaskRuntimeStore.Envelope value){last=TaskRuntimeStore.Envelope.fromData(value.toData());return CompletableFuture.completedFuture(null);}
        @Override public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("GT任务不得走旧通用口");}
        // 此假端口明确允许只读存放候选；原真实执行断言与故障注入保持。
        public boolean depositAllowed(org.betterautosteve.task.TransferIntent candidate,org.betterautosteve.task.TaskConfiguration configuration,
                java.util.List<org.betterautosteve.task.WorkbenchTransaction.Stack> before,java.util.List<Integer> reserved,String episode){return true;}
        @Override public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration config,List<Stack> before,
                List<Integer> reserved,String episode,long sequence) {
            check(before.size()==36&&reserved.size()==36&&before.get(0).item.equals("private-book")&&reserved.get(0)==1,"每次保留完整36bag/private");
            TaskRuntime.Slot from=read(intent.source),to=read(intent.target);
            check(from.count==intent.sourceBefore&&to.count==intent.targetBefore,"转移必须吻合已落盘双端before");
            if(intent.kind==TaskSession.Kind.FEED){check(intent.target.slot==5&&intent.count==3,"投料使用GT5及实际3");feeds++;}
            else if(intent.kind==TaskSession.Kind.COLLECT){check(intent.source.slot==6,"收货使用GT6");collects++;}
            else if(intent.kind==TaskSession.Kind.TAKE){takes++;}else if(intent.kind==TaskSession.Kind.DEPOSIT){deposits++;}else{throw new AssertionError("未知物流动作");}
            put(intent.source,from.item,from.count-(int)intent.count);put(intent.target,intent.item,to.count+(int)intent.count);
            return new TransferReceipt(intent,episode,sequence,read(intent.source).item,read(intent.source).count,read(intent.target).item,read(intent.target).count);
        }
    }
}
