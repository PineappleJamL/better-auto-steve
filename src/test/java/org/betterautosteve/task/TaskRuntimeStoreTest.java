package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;

public final class TaskRuntimeStoreTest {
    private static int checks;
    private TaskRuntimeStoreTest() {}
    public static void main(String[] args) throws Exception {
        TaskSession session = session(); session.start();
        TaskConfiguration.Endpoint chest = TaskConfiguration.Endpoint.block("world",0,1,4,2,"vanilla-chest",1,0,-1);
        TaskConfiguration.Endpoint bag = TaskConfiguration.Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","vanilla-player",1,0);
        TaskConfiguration config = new TaskConfiguration("world",1,Arrays.asList(
                new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,chest),
                new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,bag)));
        TaskRuntimeStore.Envelope initial = new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.<TransferReceipt>emptyList());
        Path file = Files.createTempDirectory("runtime-store").resolve("runtime.json");
        TaskRuntimeStore.write(file,initial);
        check(TaskRuntimeStore.read(file).restore("world").state()==TaskSession.State.PRECHECK,"初始恢复重新预检");
        session.approvePrecheck(session.generation(),"task","snapshot","world",true,true,true,ExecutionPlan.Mode.ONE_RECIPE,1,TaskSession.Processing.CLEAR);
        session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        TaskSession.Pending pending=session.begin(TaskSession.Kind.TAKE,"ore",2,0);
        TransferIntent intent=new TransferIntent("task","snapshot",session.generation(),pending.actionId,1,"episode",1,TaskSession.Kind.TAKE,"ore",2,chest,bag,2,0,64,64,0,0);
        TaskRuntimeStore.Envelope before=new TaskRuntimeStore.Envelope(session.checkpoint(),config,intent,Collections.<TransferReceipt>emptyList());
        TaskRuntimeStore.write(file,before);
        TaskSession restored=TaskRuntimeStore.read(file).restore("world");
        check(restored.state()==TaskSession.State.NEEDS_CONFIRMATION && restored.pending().actionId.equals(pending.actionId),"崩溃窗口保留原pending不重发");
        check(!restored.confirm(pending.actionId,pending.generation,2),"旧代次不能确认恢复pending");
        invalid(new Runnable(){@Override public void run(){before.restore("other");}});
        invalid(new Runnable(){@Override public void run(){new TaskRuntimeStore.Envelope(before.session,config,null,Collections.<TransferReceipt>emptyList());}});
        Map<String,Object> wrongIntent=new LinkedHashMap<String,Object>(intent.toData()); wrongIntent.put("taskId","other");
        TransferIntent wrongTask=TransferIntent.fromData(wrongIntent);
        invalid(new Runnable(){@Override public void run(){new TaskRuntimeStore.Envelope(before.session,config,wrongTask,Collections.<TransferReceipt>emptyList());}});
        try { before.session.clear(); throw new AssertionError("session可变"); } catch(UnsupportedOperationException expected){checks++;}
        TransferReceipt receipt=new TransferReceipt(intent,"episode",2,null,0,"ore",2);
        session.confirm(pending.actionId,session.generation(),2);
        TaskRuntimeStore.write(file,new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.singletonList(receipt)));
        check(TaskRuntimeStore.read(file).receipts.size()==1,"确认与双端凭据共同落盘");
        invalid(new Runnable(){@Override public void run(){new TaskRuntimeStore.Envelope(session.checkpoint(),config,null,Collections.<TransferReceipt>emptyList());}});
        invalid(new Runnable(){@Override public void run(){new TaskRuntimeStore.Envelope(session.checkpoint(),config,intent,Collections.singletonList(receipt));}});
        Map<String,Object> extra=new LinkedHashMap<String,Object>(initial.toData()); extra.put("unexpected",1L);
        invalid(new Runnable(){@Override public void run(){TaskRuntimeStore.Envelope.fromData(extra);}});
        Map<String,Object> version=new LinkedHashMap<String,Object>(initial.toData()); version.put("runtimeSchema",2L);
        invalid(new Runnable(){@Override public void run(){TaskRuntimeStore.Envelope.fromData(version);}});
        invalid(new Runnable(){@Override public void run(){TaskRuntimeStore.Envelope.fromData(initial.session);}});
        Map<String,Object> wrongReceipt=new LinkedHashMap<String,Object>(receipt.toData()); wrongReceipt.put("targetAfter",1L);
        invalid(new Runnable(){@Override public void run(){TransferReceipt.fromData(wrongReceipt);}});
        crafting(file);
        System.out.println("TaskRuntimeStoreTest: "+checks+" checks passed");
    }
    private static void crafting(Path file) throws Exception {
        TaskSession session = session(); session.start();
        session.approvePrecheck(session.generation(), "task", "snapshot", "world", true, true, true,
                ExecutionPlan.Mode.ONE_RECIPE, 1, TaskSession.Processing.CLEAR);
        session.beginBatch(ExecutionPlan.Mode.ONE_RECIPE);
        TaskConfiguration.Endpoint source = TaskConfiguration.Endpoint.block("world", 0, 1, 4, 2, "minecraft-chest", 1, 0, -1);
        TaskConfiguration.Endpoint station = TaskConfiguration.Endpoint.block("world", 0, 2, 4, 2, "minecraft-workbench", 1, 0, -1);
        List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>();
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.SOURCE, source));
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.INPUT, station));
        bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.OUTPUT, station));
        for (int i = 0; i < 36; i++) { bindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.BACKPACK, bag(i))); }
        TaskConfiguration config = new TaskConfiguration("world", 1, bindings);
        TaskSession.Pending take = session.begin(TaskSession.Kind.TAKE, "ore", 2, 0);
        TransferIntent transfer = new TransferIntent("task", "snapshot", session.generation(), take.actionId, 1, "episode", 1,
                TaskSession.Kind.TAKE, "ore", 2, source, bag(0), 2, 0, 64, 64, 0, 0);
        TransferReceipt receipt = new TransferReceipt(transfer, "episode", 2, null, 0, "ore", 2);
        session.confirm(take.actionId, session.generation(), 2);
        List<WorkbenchTransaction.Stack> before = emptyBag(36); before.set(0, stack("ore", 2));
        List<Integer> grid = new ArrayList<Integer>(Collections.nCopies(9, -1)); grid.set(0, 0); grid.set(1, 0);
        TaskSession.Pending craft = session.begin(TaskSession.Kind.CRAFT, "plate", 1, 0);
        WorkbenchTransaction.Intent intent = new WorkbenchTransaction.Intent("task", "snapshot", session.generation(), craft.actionId,
                1, "episode", 3, 0, station, "recipe", grid, before, Collections.nCopies(36, 0), "plate", 1);
        final TaskRuntimeStore.Envelope pending = new TaskRuntimeStore.Envelope(session.checkpoint(), config, null,
                Collections.singletonList(receipt), intent, Collections.<WorkbenchTransaction.Receipt>emptyList());
        check(pending.toData().get("runtimeSchema").equals(2L), "加工pending使用独立schema2");
        TaskRuntimeStore.write(file, pending);
        TaskRuntimeStore.Envelope saved = TaskRuntimeStore.read(file);
        check(saved.pendingWorkbench != null && saved.pendingIntent == null
                && saved.restore("world").state() == TaskSession.State.NEEDS_CONFIRMATION, "加工pending持久恢复禁止重发");
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(pending.session, config, null,
                Collections.singletonList(receipt)); } });
        List<WorkbenchTransaction.Stack> extraInput = new ArrayList<WorkbenchTransaction.Stack>(before);
        extraInput.set(0, stack("ore", 3));
        final WorkbenchTransaction.Intent disconnected = new WorkbenchTransaction.Intent("task", "snapshot", session.generation(), craft.actionId,
                1, "episode", 3, 0, station, "recipe", grid, extraInput, Collections.nCopies(36, 0), "plate", 1);
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(pending.session, config, null,
                Collections.singletonList(receipt), disconnected, Collections.<WorkbenchTransaction.Receipt>emptyList()); } });
        List<WorkbenchTransaction.Stack> after = emptyBag(36); after.set(0, stack("plate", 1));
        final WorkbenchTransaction.Receipt crafted = new WorkbenchTransaction.Receipt(intent, "episode", 4, after,
                emptyBag(9), stack("plate", 1), "net.minecraft.inventory.SlotCrafting");
        session.confirm(craft.actionId, session.generation(), 1);
        final TaskRuntimeStore.Envelope confirmed = new TaskRuntimeStore.Envelope(session.checkpoint(), config, null,
                Collections.singletonList(receipt), null, Collections.singletonList(crafted));
        TaskRuntimeStore.write(file, confirmed);
        check(TaskRuntimeStore.read(file).workbenchReceipts.size() == 1
                && TaskRuntimeStore.read(file).receipts.size() == 1, "加工事实与搬运事实分别保存共同核对日志");
        List<WorkbenchTransaction.Stack> extraAfter = new ArrayList<WorkbenchTransaction.Stack>(after);
        extraAfter.set(0, stack("ore", 1)); extraAfter.set(1, stack("plate", 1));
        final WorkbenchTransaction.Receipt disconnectedReceipt = new WorkbenchTransaction.Receipt(disconnected, "episode", 4,
                extraAfter, emptyBag(9), stack("plate", 1), "net.minecraft.inventory.SlotCrafting");
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(confirmed.session, config, null,
                Collections.singletonList(receipt), null, Collections.singletonList(disconnectedReceipt)); } });
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(confirmed.session, config, null,
                Collections.singletonList(receipt), null, Collections.<WorkbenchTransaction.Receipt>emptyList()); } });
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(confirmed.session, config, null,
                Collections.singletonList(receipt), intent, Collections.singletonList(crafted)); } });
        List<TaskConfiguration.Binding> noOutput = new ArrayList<TaskConfiguration.Binding>(bindings);
        noOutput.remove(2); final TaskConfiguration badConfig = new TaskConfiguration("world", 1, noOutput);
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(confirmed.session, badConfig, null,
                Collections.singletonList(receipt), null, Collections.singletonList(crafted)); } });
        Map<String,Object> wrong = new LinkedHashMap<String,Object>(intent.toData()); wrong.put("recipeKey", "other");
        final WorkbenchTransaction.Intent wrongIntent = WorkbenchTransaction.Intent.fromData(wrong);
        final WorkbenchTransaction.Receipt wrongRecipe = new WorkbenchTransaction.Receipt(wrongIntent, "episode", 4, after,
                emptyBag(9), stack("plate", 1), "net.minecraft.inventory.SlotCrafting");
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(confirmed.session, config, null,
                Collections.singletonList(receipt), null, Collections.singletonList(wrongRecipe)); } });
        Map<String,Object> unknown = new LinkedHashMap<String,Object>(confirmed.toData()); unknown.put("unknown", 1L);
        invalid(new Runnable() { @Override public void run() { TaskRuntimeStore.Envelope.fromData(unknown); } });
        Map<String,Object> changedSession = new LinkedHashMap<String,Object>(confirmed.session);
        List<Object> changedRecords = new ArrayList<Object>();
        changedRecords.add(((List<?>) confirmed.session.get("records")).get(0));
        Map<String,Object> changedCraft = TaskConfiguration.map(((List<?>) confirmed.session.get("records")).get(1));
        changedCraft.put("beforeCount", 1L); changedCraft.put("afterCount", 2L); changedRecords.add(changedCraft);
        changedSession.put("records", changedRecords);
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(changedSession, config, null,
                Collections.singletonList(receipt), null, Collections.singletonList(crafted)); } });
        List<TaskConfiguration.Binding> depositBindings = new ArrayList<TaskConfiguration.Binding>(bindings);
        depositBindings.add(new TaskConfiguration.Binding(0, TaskConfiguration.Role.DEPOSIT, source));
        final TaskConfiguration depositConfig = new TaskConfiguration("world", 1, depositBindings);
        TaskSession.Pending deposit = session.begin(TaskSession.Kind.DEPOSIT, "plate", 1, 2);
        TransferIntent disconnectedDeposit = new TransferIntent("task", "snapshot", session.generation(), deposit.actionId,
                1, "episode", 5, TaskSession.Kind.DEPOSIT, "plate", 1, bag(0), source, 2, 0, 64, 64, 0, 0);
        final TransferReceipt deposited = new TransferReceipt(disconnectedDeposit, "episode", 6, "plate", 1, "plate", 1);
        final List<TransferReceipt> transferHistory = Arrays.asList(receipt, deposited);
        session.confirm(deposit.actionId, session.generation(), 1);
        invalid(new Runnable() { @Override public void run() { new TaskRuntimeStore.Envelope(session.checkpoint(), depositConfig, null,
                transferHistory, null, Collections.singletonList(crafted)); } });
        TransferIntent validDeposit = new TransferIntent("task", "snapshot", session.generation(), deposit.actionId,
                1, "episode", 5, TaskSession.Kind.DEPOSIT, "plate", 1, bag(0), source, 1, 0, 64, 64, 0, 0);
        TransferReceipt validDeposited = new TransferReceipt(validDeposit, "episode", 6, null, 0, "plate", 1);
        Map<String,Object> validSession = new LinkedHashMap<String,Object>(session.checkpoint());
        List<Object> validRecords = new ArrayList<Object>((List<?>) validSession.get("records"));
        Map<String,Object> validDepositRecord = TaskConfiguration.map(validRecords.get(2));
        validDepositRecord.put("beforeCount", 1L); validDepositRecord.put("afterCount", 0L);
        validRecords.set(2, validDepositRecord); validSession.put("records", validRecords);
        TaskRuntimeStore.Envelope completeChain = new TaskRuntimeStore.Envelope(validSession, depositConfig, null,
                Arrays.asList(receipt, validDeposited), null, Collections.singletonList(crafted));
        TaskRuntimeStore.write(file, completeChain);
        check(TaskRuntimeStore.read(file).restore("world").records().size() == 3, "连续取料加工存放混合事实可持久往返");
    }
    private static TaskConfiguration.Endpoint bag(int slot) { return TaskConfiguration.Endpoint.player("world", 0,
            "00000000-0000-0000-0000-000000000001", "player-main", 1, slot); }
    private static WorkbenchTransaction.Stack stack(String item, int count) { return new WorkbenchTransaction.Stack(item, count, 64, 64); }
    private static List<WorkbenchTransaction.Stack> emptyBag(int size) {
        return new ArrayList<WorkbenchTransaction.Stack>(Collections.nCopies(size, stack(null, 0)));
    }
    private static TaskSession session(){return new TaskSession(ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",1,1,Collections.singletonMap("ore",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0)),"task","world");}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    private static void invalid(Runnable action){try{action.run();throw new AssertionError("应拒绝损坏事务");}catch(IllegalArgumentException|IllegalStateException expected){checks++;}}
}
