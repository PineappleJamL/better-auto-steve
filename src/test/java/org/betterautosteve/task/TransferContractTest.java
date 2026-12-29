package org.betterautosteve.task;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class TransferContractTest {
    private static int checks;
    private TransferContractTest() {}
    public static void main(String[] args) {
        TaskConfiguration.Endpoint chest = chest(0);
        TaskConfiguration.Endpoint player = TaskConfiguration.Endpoint.player("world", 0,
                "00000000-0000-0000-0000-000000000001", "vanilla-player", 1, 0);
        List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>(Arrays.asList(
                new TaskConfiguration.Binding(0, TaskConfiguration.Role.SOURCE, chest),
                new TaskConfiguration.Binding(0, TaskConfiguration.Role.INPUT, chest),
                new TaskConfiguration.Binding(0, TaskConfiguration.Role.BACKPACK, player)));
        TaskConfiguration config = new TaskConfiguration("world", 1, bindings);
        bindings.clear();
        check(config.bindings.size() == 3 && config.endpoints().size() == 2, "角色别名不重复计数物理槽");
        check(config.bindingsFor(0, TaskConfiguration.Role.SOURCE).get(0) == chest, "节点角色精确绑定");
        check(TaskConfiguration.fromData(config.toData()).endpoints().get(0).physicalSlotId().equals(chest.physicalSlotId()), "配置持久化往返");
        invalid(new Runnable() { @Override public void run() { config.bindings.clear(); } });
        invalid(new Runnable() { @Override public void run() { new TaskConfiguration("other", 1, config.bindings); } });
        invalid(new Runnable() { @Override public void run() { TaskConfiguration.Endpoint.player("world", 0, "1-1-1-1-1", "player", 1, 0); } });
        invalid(new Runnable() { @Override public void run() { TaskConfiguration.Endpoint.block("world", 0, 0, 4, 0, "chest", 1, -1, -1); } });
        invalid(new Runnable() { @Override public void run() { TaskConfiguration.Endpoint.block("world", 0, 0, 4, 0, "chest", 1, 0, 6); } });
        List<TaskConfiguration.Binding> conflicting = Arrays.asList(config.bindings.get(0),
                new TaskConfiguration.Binding(0, TaskConfiguration.Role.OUTPUT,
                        TaskConfiguration.Endpoint.block("world", 0, 1, 4, 2, "different", 1, 0, -1)));
        invalid(new Runnable() { @Override public void run() { new TaskConfiguration("world", 1, conflicting); } });
        final TransferIntent intent = intent(chest, player, 12, 12, 0, 0, 0);
        invalid(new Runnable(){@Override public void run(){new TransferIntent("task","snapshot",1,"craft",1,"episode",1,
                TaskSession.Kind.CRAFT,"stone",1,chest,player,1,0,64,64,0,0);}});
        check(intent.sourceExpectedAfter == 0 && intent.targetExpectedAfter == 12, "双端预期变化守恒");
        check(TransferIntent.fromData(intent.toData()).actionId.equals("action"), "意图完整往返");
        TransferReceipt receipt = new TransferReceipt(intent, "episode", 8, null, 0, intent.item, 12);
        check(TransferReceipt.fromData(receipt.toData()).targetAfter == 12, "回执完整往返");
        invalid(new Runnable() { @Override public void run() { new TransferReceipt(intent, "episode", 7, null, 0, intent.item, 12); } });
        invalid(new Runnable() { @Override public void run() { new TransferReceipt(intent, "other", 8, null, 0, intent.item, 12); } });
        invalid(new Runnable() { @Override public void run() { new TransferReceipt(intent, "episode", 8, intent.item, 1, intent.item, 12); } });
        invalid(new Runnable() { @Override public void run() { new TransferReceipt(intent, "episode", 8, null, 0, intent.item, 11); } });
        invalid(new Runnable() { @Override public void run() { new TransferReceipt(intent, "episode", 8, null, 0, "wrong-NBT", 12); } });
        final TransferIntent feed=new TransferIntent("task","snapshot",1,"feed",1,"episode",7,TaskSession.Kind.FEED,
                "selected",4,player,chest,4,0,64,64,0,0,Arrays.asList("selected","authorized-alias"));
        check(TransferIntent.fromData(feed.toData()).acceptedTargetItems.equals(Arrays.asList("selected","authorized-alias")),
                "投料归一化候选精确持久化往返");
        check("authorized-alias".equals(new TransferReceipt(feed,"episode",8,null,0,"authorized-alias",4).targetItemAfter),
                "投料回执只接受保存的目标候选身份");
        invalid(new Runnable(){@Override public void run(){new TransferReceipt(feed,"episode",8,null,0,"unauthorized",4);}});
        invalid(new Runnable(){@Override public void run(){new TransferIntent("task","snapshot",1,"take",1,"episode",7,TaskSession.Kind.TAKE,
                "selected",1,chest,player,1,0,64,64,0,0,Arrays.asList("selected","unauthorized"));}});
        invalid(new Runnable() { @Override public void run() { new TransferReceipt(intent, "episode", 8, intent.item, 0, intent.item, 12); } });
        invalid(new Runnable() { @Override public void run() { intent(chest, player, 13, 12, 0, 0, 0); } });
        invalid(new Runnable() { @Override public void run() { intent(chest, player, 12, 12, 60, 0, 0); } });
        invalid(new Runnable() { @Override public void run() { intent(chest, player, 12, 12, 0, 1, 0); } });
        invalid(new Runnable() { @Override public void run() { intent(chest, player, 12, 12, 52, 0, 1); } });
        invalid(new Runnable() { @Override public void run() { intent(chest, chest, 1, 12, 0, 0, 0); } });
        TaskConfiguration.Endpoint otherWorld = TaskConfiguration.Endpoint.block("other", 0, 0, 0, 0, "chest", 1, 0, -1);
        invalid(new Runnable() { @Override public void run() { intent(chest, otherWorld, 1, 12, 0, 0, 0); } });
        final Map<String, Object> extra = new LinkedHashMap<String, Object>(intent.toData()); extra.put("guess", true);
        invalid(new Runnable() { @Override public void run() { TransferIntent.fromData(extra); } });
        final Map<String, Object> wrong = new LinkedHashMap<String, Object>(intent.toData()); wrong.put("generation", 1.0);
        invalid(new Runnable() { @Override public void run() { TransferIntent.fromData(wrong); } });
        final Map<String, Object> missing = new LinkedHashMap<String, Object>(intent.toData()); missing.remove("sourceReserved");
        invalid(new Runnable() { @Override public void run() { TransferIntent.fromData(missing); } });
        final Map<String, Object> corrupt = new LinkedHashMap<String, Object>(receipt.toData()); corrupt.put("targetAfter", 13L);
        invalid(new Runnable() { @Override public void run() { TransferReceipt.fromData(corrupt); } });
        check(!chest.physicalSlotId().equals(chest(1).physicalSlotId()), "真实槽位区分");
        System.out.println("TransferContractTest: " + checks + " checks passed");
    }
    private static TaskConfiguration.Endpoint chest(int slot) {
        return TaskConfiguration.Endpoint.block("world", 0, 1, 4, 2, "vanilla-chest", 1, slot, -1);
    }
    private static TransferIntent intent(TaskConfiguration.Endpoint source, TaskConfiguration.Endpoint target,
            long count, long sourceBefore, long targetBefore, long sourceReserved, long targetReserved) {
        return new TransferIntent("task", "snapshot", 1, "action", 1, "episode", 7, TaskSession.Kind.TAKE,
                "21:minecraft:cobblestone:0:null", count, source, target, sourceBefore, targetBefore, 64, 64, sourceReserved, targetReserved);
    }
    private static void invalid(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException | UnsupportedOperationException expected) { checks++; return; }
        throw new AssertionError("非法契约必须拒绝");
    }
    private static void check(boolean value, String reason) { checks++; if (!value) { throw new AssertionError(reason); } }
}
