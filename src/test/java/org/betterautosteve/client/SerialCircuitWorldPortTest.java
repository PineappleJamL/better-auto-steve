package org.betterautosteve.client;

import org.betterautosteve.inventory.CircuitTestFixture;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;

/** 真实串行调度、写前文件和电路协调器交叉验证，不能仅测替身返回DONE。 */
public final class SerialCircuitWorldPortTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint MACHINE=Endpoint.block("world",0,1,4,0,GtVirtualCircuit.ADAPTER,1,0,-1);
    private static int checks;
    private SerialCircuitWorldPortTest() { }
    public static void main(String[] args)throws Exception {
        incrementalCircuit();
        Access access=new Access();Scenario serial=new Scenario(access);
        serial.run.tick();serial.run.tick();
        check(access.fixture.setCalls==0&&SerialRuntimeJournal.needsReview(access.file,"world"),"写前文件未确认时零setter，保留完整在途请求");
        for(int tick=0;tick<10;tick++){serial.run.tick();}
        check(access.fixture.setCalls==0&&Integer.valueOf(0).equals(serial.run.status().get("index")),"异步写前确认不能被tick绕过");
        access.gate.complete(null);serial.run.tick();
        check(access.fixture.setting==2&&access.fixture.setCalls==1,"写前确认后正规协调器设置2号一次");
        for(int tick=0;tick<10;tick++){serial.run.tick();}
        check(access.fixture.setCalls==1&&Integer.valueOf(0).equals(serial.run.status().get("index")),"回执文件未确认时停原节点，不抢跑5号节点");
        access.gate.complete(null);serial.run.tick();serial.run.tick();
        check("five".equals(serial.run.status().get("nodeId"))&&access.fixture.setting==2,"推进下一同机节点仅准备，不立即改实物");
        access.gate.complete(null);serial.run.tick();access.gate.complete(null);serial.run.tick();serial.run.tick();
        check(access.fixture.setting==5&&access.fixture.setCalls==2&&"output".equals(serial.run.status().get("nodeId")),"同机2到5按保存顺序确认，后续物流等待真实产物");
        check(!SerialRuntimeJournal.needsReview(access.file,"world")&&access.reads==1,"电路不读物品槽，只有到输出才读库存，回执已闭合");

        Access rejected=new Access();Scenario noWrite=new Scenario(rejected);
        noWrite.run.tick();noWrite.run.tick();rejected.fixture.reject=true;
        CompletableFuture<Void> original=rejected.gate;original.complete(null);
        for(int tick=0;tick<15;tick++){noWrite.run.tick();}
        check(noWrite.run.running()&&rejected.fixture.setCalls==0&&rejected.gate!=original,
                "明确未写入也须等待未执行回执落盘");
        rejected.gate.complete(null);
        for(int tick=0;tick<20;tick++){noWrite.run.tick();}
        check("BLOCKED".equals(noWrite.run.status().get("phase"))&&rejected.fixture.setCalls==0
                &&String.valueOf(noWrite.run.status().get("reason")).contains("编程电路写入前复核失败，未写入")
                &&!SerialRuntimeJournal.needsReview(rejected.file,"world"),"手动设电路写前拒绝不遗留未知动作、不自动重发");
        Access unknown=new Access();unknown.fixture.throwAfterSet=true;Scenario failed=new Scenario(unknown);
        failed.run.tick();failed.run.tick();unknown.gate.complete(null);failed.run.tick();
        for(int tick=0;tick<20;tick++){failed.run.tick();}
        check("BLOCKED".equals(failed.run.status().get("phase"))&&unknown.fixture.setCalls==1&&unknown.fixture.setting==2,
                "setter后异常保留实物状态并停止，不重发也不设置下一号");
        check(SerialRuntimeJournal.needsReview(unknown.file,"world"),"UNKNOWN保留原写前动作，不发布成功回执");

        Access stopped=new Access();Scenario cancelled=new Scenario(stopped);
        cancelled.run.tick();cancelled.run.tick();cancelled.run.pause();cancelled.port.discard();stopped.gate.complete(null);
        for(int tick=0;tick<10;tick++){cancelled.run.tick();cancelled.port.servicePending(false);}
        check(stopped.fixture.setCalls==0,"Esc丢弃本轮后迟到文件确认不得设置机器");

        Access denied=new Access();Scenario revoked=new Scenario(denied);
        revoked.run.tick();revoked.run.tick();denied.authorized=false;denied.gate.complete(null);revoked.run.tick();
        check("BLOCKED".equals(revoked.run.status().get("phase"))&&denied.fixture.setCalls==0,"写前确认后仍复查本轮遮罩授权，撤销零设置");
        configurationRead();
        System.out.println("SerialCircuitWorldPortTest: "+checks+" checks passed");
    }
    private static void incrementalCircuit()throws Exception {
        Access delayed=new Access();delayed.fixture.pollsPerCapture=2;Scenario serial=new Scenario(delayed);
        serial.run.tick();serial.run.tick();
        check(delayed.gate==null&&delayed.fixture.setCalls==0,"电路分片准备未完成时零WAL零setter");
        for(int tick=0;tick<60&&delayed.gate==null;tick++){serial.run.tick();}
        check(delayed.gate!=null&&SerialRuntimeJournal.needsReview(delayed.file,"world"),"准备两次完整观察后才写前落盘");
        delayed.gate.complete(null);
        for(int tick=0;tick<60&&delayed.fixture.setCalls==0;tick++){serial.run.tick();}
        check(delayed.fixture.setCalls==1&&delayed.fixture.setting==2&&"two".equals(serial.run.status().get("nodeId")),
                "写前完成后逐片核对并只设置一次，未完成回执前不推进节点");
        int writes=delayed.fixture.setCalls;
        int captured=delayed.fixture.pollCalls;
        delayed.away=true;
        for(int tick=0;tick<80;tick++){serial.run.tick();}
        check(serial.run.running()&&delayed.fixture.setCalls==1&&delayed.fixture.pollCalls==captured
                &&SerialRuntimeJournal.needsReview(delayed.file,"world"),"设置后漂离原机器不远读、不重发、不清写前记录");
        delayed.away=false;
        serial.run.tick();
        check(delayed.fixture.setCalls==writes&&SerialRuntimeJournal.needsReview(delayed.file,"world"),"写后读取仍在途，不写空回执也不重复setter");
        for(int tick=0;tick<150&&delayed.reads==0;tick++){
            if(delayed.gate!=null){delayed.gate.complete(null);}serial.run.tick();
        }
        check(delayed.fixture.setCalls==2&&delayed.fixture.setting==5&&delayed.reads==1,
                "两个电路节点分片读回确认，严格按2到5顺序完成后才检查输出");
        Access cancelled=new Access();cancelled.fixture.pollsPerCapture=2;Scenario stop=new Scenario(cancelled);
        for(int tick=0;tick<100&&cancelled.fixture.setCalls==0;tick++){
            if(cancelled.gate!=null){cancelled.gate.complete(null);}stop.run.tick();
        }
        check(!stop.port.servicePending(true)&&SerialRuntimeJournal.needsReview(cancelled.file,"world"),"setter后请求停止不能写空回执清除原在途记录");
        stop.run.pause();stop.port.discard();int polls=cancelled.fixture.pollCalls;
        if(cancelled.gate!=null){cancelled.gate.complete(null);}
        for(int tick=0;tick<20;tick++){stop.run.tick();stop.port.servicePending(false);}
        check(cancelled.fixture.setCalls==1&&cancelled.fixture.pollCalls==polls&&SerialRuntimeJournal.needsReview(cancelled.file,"world"),
                "setter后取消保留未知在途记录，迟到tick不继续读取、不确认或执行后续节点");
    }
    private static void configurationRead()throws Exception {
        CircuitTestFixture fixture=new CircuitTestFixture();
        ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode",PLAYER,"snapshot",0,1,4,0,0,ConfigurationRead.Kind.CIRCUIT);
        Map<String,Object> observation=fixture.adapter().observe(MACHINE);
        ConfigurationRead.Result result=ConfigurationRead.Result.circuit(request,observation);
        check(result.circuitObservation.get("station").equals(MACHINE.toData())&&fixture.setCalls==0,"只读能力结果绑定精确功能方块，零setter");
        try{result.circuitObservation.clear();throw new AssertionError("观察不能可变");}catch(UnsupportedOperationException expected){checks++;}
        ConfigurationRead.Request other=new ConfigurationRead.Request("token","world","episode",PLAYER,"snapshot",0,2,4,0,0,ConfigurationRead.Kind.CIRCUIT);
        try{ConfigurationRead.Result.circuit(other,observation);throw new AssertionError("错位观察须拒绝");}catch(IllegalArgumentException expected){checks++;}
        try{new ConfigurationRead.Result(request,"",Collections.emptyList(),false);throw new AssertionError("缺观察不能成功");}catch(IllegalArgumentException expected){checks++;}
    }
    private static final class Scenario {
        final SerialRouteWorldPort port;final SerialRouteRun run;
        Scenario(Access access){
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                    new SerialRoute.Node("two",SerialRoute.Kind.SET_CIRCUIT,null,2,MACHINE,null),
                    new SerialRoute.Node("five",SerialRoute.Kind.SET_CIRCUIT,null,5,MACHINE,null),
                    new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"product",1,Endpoint.inventory("world",0,1,4,0,1,0,-1),null)));
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("circuit-tree",Collections.singletonList(recipe),Collections.singletonList(0));
            port=new SerialRouteWorldPort(access,()->1,route,plan,"episode",null);run=new SerialRouteRun(route,port);
        }
    }
    private static final class Access implements SerialRouteWorldPort.Access {
        final CircuitTestFixture fixture=new CircuitTestFixture();
        final Path file;CompletableFuture<Void> gate;int reads;boolean authorized=true;
        Access()throws Exception{file=Files.createTempDirectory(Paths.get("build"),"circuit-wal-").resolve("run.json");}
        boolean away;
        public boolean reach(Endpoint endpoint){return !away;}
        public TaskRuntime.Slot read(Endpoint endpoint){reads++;return new TaskRuntime.Slot(endpoint,null,0,64,64);}
        public List<TaskRuntime.Slot> readReceiving(List<Endpoint> endpoints){throw new AssertionError("无需接收容器");}
        public List<Stack> backpack(List<Endpoint> endpoints){List<Stack> empty=new ArrayList<>();for(int i=0;i<36;i++){empty.add(new Stack(null,0,64,64));}return empty;}
        public boolean allowed(TransferIntent intent,TaskConfiguration scope,List<Stack> before,List<Integer> reserved){throw new AssertionError("虚拟电路不搬运物品");}
        public TransferReceipt transfer(TransferIntent intent,TaskConfiguration scope,List<Stack> before,List<Integer> reserved,long sequence){throw new AssertionError("虚拟电路不搬运物品");}
        public GenericFluidPort.Observation fluid(GenericFluidPort.Address address,String identity,boolean fill){throw new AssertionError("虚拟电路不搬流体");}
        public GenericFluidTransfer fluidTransfer(){throw new AssertionError("无需流体载体");}
        public GtVirtualCircuit circuit(){if(!authorized){throw new IllegalStateException("玩家已撤销本轮");}return fixture.adapter();}
        public Future<Void> journal(Map<String,Object> entry)throws Exception{SerialRuntimeJournal.write(file,"world",entry);gate=new CompletableFuture<>();return gate;}
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
