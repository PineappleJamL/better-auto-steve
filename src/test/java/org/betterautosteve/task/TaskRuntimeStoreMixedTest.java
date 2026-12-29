package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

public final class TaskRuntimeStoreMixedTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fixture fixture=new Fixture();fixture.startBatch();fixture.transfer(TaskSession.Kind.TAKE,"ore",fixture.source(0),bag(0),1,0);
        List<WorkbenchTransaction.Stack> before=fixture.bag();before.set(0,stack("ore",1));
        TaskSession.Pending craft=fixture.session.begin(TaskSession.Kind.CRAFT,"plate",1,0);
        List<Integer> grid=new ArrayList<Integer>(Collections.nCopies(9,-1));grid.set(0,0);
        WorkbenchTransaction.Intent intent=new WorkbenchTransaction.Intent("task","snapshot",craft.generation,craft.actionId,1,"episode",fixture.sequence++,0,fixture.bench,"bench-recipe",grid,before,fixture.reserved,"plate",1);
        TaskRuntimeStore.Envelope pending=fixture.envelope(intent);check(((Number)pending.toData().get("runtimeSchema")).intValue()==7,"混合会话使用runtime7");
        Path file=Files.createTempDirectory("mixed-store-").resolve("task-runtime.json");TaskRuntimeStore.write(file,pending);TaskRuntimeStore.Envelope restored=TaskRuntimeStore.read(file);
        check(restored.pendingWorkbench!=null&&restored.pendingIntent==null&&restored.restore("world").state()==TaskSession.State.NEEDS_CONFIRMATION,"工作台pending与物流基线同文件保存，恢复不重发");
        List<Integer> lowered=new ArrayList<Integer>(fixture.reserved);lowered.set(8,0);
        WorkbenchTransaction.Intent badPrivate=new WorkbenchTransaction.Intent("task","snapshot",craft.generation,craft.actionId,1,"episode",intent.serverSequence,0,fixture.bench,"bench-recipe",grid,before,lowered,"plate",1);
        reject(()->fixture.envelope(badPrivate),"工作台pending不能降低全计划private保护");
        List<WorkbenchTransaction.Stack> changed=new ArrayList<WorkbenchTransaction.Stack>(before);changed.set(9,stack("external",1));
        WorkbenchTransaction.Intent disconnected=new WorkbenchTransaction.Intent("task","snapshot",craft.generation,craft.actionId,1,"episode",intent.serverSequence,0,fixture.bench,"bench-recipe",grid,changed,fixture.reserved,"plate",1);
        reject(()->fixture.envelope(disconnected),"工作台before必须接完整36槽物品历史");
        List<WorkbenchTransaction.Stack> after=fixture.bag();after.set(0,stack("plate",1));WorkbenchTransaction.Receipt receipt=new WorkbenchTransaction.Receipt(intent,"episode",fixture.sequence++,after,emptyGrid(),stack("plate",1),"net.minecraft.inventory.SlotCrafting");
        fixture.crafts.add(receipt);check(fixture.session.confirm(craft.actionId,craft.generation,1),"正规产率确认一次");
        fixture.transfer(TaskSession.Kind.DEPOSIT,"plate",bag(0),fixture.source(1),1,0);fixture.session.finishBatch();fixture.startBatch();
        fixture.transfer(TaskSession.Kind.TAKE,"plate",fixture.source(1),bag(0),1,0);
        fixture.transfer(TaskSession.Kind.FEED,"plate",bag(0),fixture.machine(0,1),1,0);
        fixture.transfer(TaskSession.Kind.COLLECT,"ingot",fixture.machine(1,0),bag(0),1,0);
        fixture.transfer(TaskSession.Kind.DEPOSIT,"ingot",bag(0),fixture.source(2),1,0);fixture.session.finishBatch();
        TaskRuntimeStore.Envelope complete=fixture.envelope(null);TaskRuntimeStore.write(file,complete);restored=TaskRuntimeStore.read(file);
        check(fixture.session.state()==TaskSession.State.COMPLETED&&restored.receipts.size()==6&&restored.workbenchReceipts.size()==1,"工作台TAKE/CRAFT/DEPOSIT与机器TAKE/FEED/COLLECT/DEPOSIT统一7记录完成");
        check(restored.initialBackpack.get(8).item.equals("book")&&restored.privateReserved.get(8)==1,"初始私人书与预留保持");
        Map<String,Object> downgrade=new LinkedHashMap<String,Object>(complete.toData());downgrade.put("runtimeSchema",5L);reject(()->TaskRuntimeStore.Envelope.fromData(downgrade),"混合schema不能降级机器库存模式");
        reject(()->new TaskRuntimeStore.Envelope(fixture.session.checkpoint(),fixture.config,null,fixture.receipts,null,Collections.<WorkbenchTransaction.Receipt>emptyList(),null,fixture.initial,fixture.reserved),"每条CRAFT必须有唯一真实原生收据");
        List<Binding> badRoles=new ArrayList<Binding>(fixture.bindings);for(int i=0;i<badRoles.size();i++){Binding binding=badRoles.get(i);if(binding.stepNodeId==0&&binding.role==Role.OUTPUT){badRoles.set(i,new Binding(0,Role.OUTPUT,fixture.machine(1,0)));}}
        TaskConfiguration badConfig=new TaskConfiguration("world",1,badRoles);
        reject(()->new TaskRuntimeStore.Envelope(fixture.session.checkpoint(),badConfig,null,fixture.receipts,null,fixture.crafts,null,fixture.initial,fixture.reserved),"工作台输入输出不得指向不同机器或站点");
        List<Binding> extraInputs=new ArrayList<Binding>(fixture.bindings);extraInputs.add(new Binding(0,Role.INPUT,Endpoint.block("world",0,2,4,2,"minecraft-workbench",1,1,-1)));
        TaskConfiguration phantomGrid=new TaskConfiguration("world",1,extraInputs);
        reject(()->new TaskRuntimeStore.Envelope(fixture.session.checkpoint(),phantomGrid,null,fixture.receipts,null,fixture.crafts,null,fixture.initial,fixture.reserved),"真实9grid不能伪装成额外持久工作台槽授权");
        List<Binding> shortBag=new ArrayList<Binding>(fixture.bindings);shortBag.removeIf(binding->binding.stepNodeId==0&&binding.role==Role.BACKPACK&&binding.endpoint.slot==35);
        TaskConfiguration missingBag=new TaskConfiguration("world",1,shortBag);
        reject(()->new TaskRuntimeStore.Envelope(fixture.session.checkpoint(),missingBag,null,fixture.receipts,null,fixture.crafts,null,fixture.initial,fixture.reserved),"工作台必须保全36背包，不能只核网格输入槽");
        System.out.println("TaskRuntimeStoreMixedTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable operation,String reason){checks++;try{operation.run();throw new AssertionError(reason);}catch(IllegalArgumentException expected){/* 完整拒绝。 */}}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static List<WorkbenchTransaction.Stack> emptyGrid(){return new ArrayList<WorkbenchTransaction.Stack>(Collections.nCopies(9,stack(null,0)));}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskSession session;final List<Binding> bindings=new ArrayList<Binding>();final TaskConfiguration config;
        final Endpoint bench=Endpoint.block("world",0,2,4,2,"minecraft-workbench",1,0,-1);
        final List<WorkbenchTransaction.Stack> initial=new ArrayList<WorkbenchTransaction.Stack>();final List<Integer> reserved=new ArrayList<Integer>();
        final List<TransferReceipt> receipts=new ArrayList<TransferReceipt>();final List<WorkbenchTransaction.Receipt> crafts=new ArrayList<WorkbenchTransaction.Receipt>();long sequence=1;
        Fixture(){
            ExecutionPlan.Node workbench=new ExecutionPlan.Node(0,"bench-recipe","plate",1,1,Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
            ExecutionPlan.Node machine=new ExecutionPlan.Node(7,"machine-recipe","ingot",1,1,Collections.singletonMap("plate",1L),Collections.<String,Long>emptyMap(),Collections.singletonList(0),true);
            plan=ExecutionPlan.compile("snapshot",Arrays.asList(workbench,machine),Collections.singletonList(7));
            MachineInputConfiguration edit=MachineInputConfiguration.empty(plan,7).assign(0,"plate").quantity(0,1);
            session=TaskSession.mixedLogistics(plan,"task","world",Collections.singletonList(edit),Collections.singleton(0));session.start();
            bindings.add(new Binding(0,Role.SOURCE,source(0)));bindings.add(new Binding(0,Role.INPUT,bench));bindings.add(new Binding(0,Role.OUTPUT,bench));bindings.add(new Binding(0,Role.DEPOSIT,source(1)));
            bindings.add(new Binding(7,Role.SOURCE,source(1)));bindings.add(new Binding(7,Role.INPUT,machine(0,1)));bindings.add(new Binding(7,Role.OUTPUT,machine(1,0)));bindings.add(new Binding(7,Role.DEPOSIT,source(2)));
            for(int i=0;i<36;i++){bindings.add(new Binding(0,Role.BACKPACK,TaskRuntimeStoreMixedTest.bag(i)));bindings.add(new Binding(7,Role.BACKPACK,TaskRuntimeStoreMixedTest.bag(i)));initial.add(stack(i==8?"book":null,i==8?1:0));reserved.add(i==8?1:0);}config=new TaskConfiguration("world",1,bindings);
        }
        Endpoint source(int slot){return Endpoint.inventory("world",0,1,4,2,27,slot,-1);}
        Endpoint machine(int slot,int side){return Endpoint.inventory("world",0,3,4,2,2,slot,side);}
        List<WorkbenchTransaction.Stack> bag(){return new ArrayList<WorkbenchTransaction.Stack>(initial);}
        void startBatch(){session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);}
        void transfer(TaskSession.Kind kind,String item,Endpoint from,Endpoint to,long sourceBefore,long targetBefore){
            long baseline=kind==TaskSession.Kind.FEED||kind==TaskSession.Kind.DEPOSIT?sourceBefore:targetBefore;
            TaskSession.Pending pending=kind==TaskSession.Kind.FEED?session.beginFeed(to.slot,item,1,baseline):session.begin(kind,item,1,baseline);
            TransferIntent intent=new TransferIntent("task","snapshot",pending.generation,pending.actionId,1,"episode",sequence++,kind,item,1,from,to,sourceBefore,targetBefore,64,64,0,0);
            receipts.add(new TransferReceipt(intent,"episode",sequence++,sourceBefore==1?null:item,sourceBefore-1,item,targetBefore+1));
            if(!session.confirm(pending.actionId,pending.generation,kind==TaskSession.Kind.FEED||kind==TaskSession.Kind.DEPOSIT?sourceBefore-1:targetBefore+1)){throw new AssertionError("测试真实双端确认失败");}
        }
        TaskRuntimeStore.Envelope envelope(WorkbenchTransaction.Intent pending){return new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,receipts,pending,crafts,null,initial,reserved);}
    }
}
