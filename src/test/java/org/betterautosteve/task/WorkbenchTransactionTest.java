package org.betterautosteve.task;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class WorkbenchTransactionTest {
    private static int checks;
    private WorkbenchTransactionTest() {}
    public static void main(String[] args) {
        List<WorkbenchTransaction.Stack> before = empty(36);
        before.set(0, stack("slab", 11)); before.set(1, stack("chest", 1));
        before.set(8, stack("private", 64));
        List<Integer> reserve = new ArrayList<Integer>(Collections.nCopies(36, 0)); reserve.set(0, 3); reserve.set(8, 64);
        List<Integer> grid = new ArrayList<Integer>(Arrays.asList(0,0,0,0,1,0,0,0,0));
        WorkbenchTransaction.Intent intent = intent(grid, before, reserve);
        serialBaseline(intent);
        check(intent.inputs().get("slab") == 8 && intent.inputs().get("chest") == 1, "九格使用真实选料并聚合每格一件");
        check(WorkbenchTransaction.Intent.fromData(intent.toData()).toData().equals(intent.toData()), "严格意图往返");
        before.clear(); reserve.clear(); grid.clear();
        check(intent.before.size() == 36 && intent.privateReserved.get(0) == 3 && intent.grid.size() == 9, "输入集合不共享");
        List<WorkbenchTransaction.Stack> after = after(intent);
        WorkbenchTransaction.Receipt receipt = receipt(intent, after, empty(9), stack("drawer", 1));
        check(WorkbenchTransaction.Receipt.fromData(receipt.toData()).toData().equals(receipt.toData()), "真实多槽回执往返");
        after.clear(); check(receipt.after.size() == 36, "回执不共享集合");
        invalid(() -> intent.before.clear()); invalid(() -> intent.grid.clear()); invalid(() -> intent.privateReserved.clear());
        invalid(() -> receipt.after.clear()); invalid(() -> intent.toData().put("x", true));
        invalid(() -> new WorkbenchTransaction.Stack("slab", 0, 64, 64));
        invalid(() -> new WorkbenchTransaction.Stack(null, 1, 64, 64));
        invalid(() -> new WorkbenchTransaction.Stack("slab", -1, 64, 64));
        invalid(() -> new WorkbenchTransaction.Stack("slab", 65, 64, 64));
        invalid(() -> new WorkbenchTransaction.Stack("slab", 2, 1, 64));
        invalid(() -> new WorkbenchTransaction.Stack("slab", 2, 64, 1));
        invalid(() -> new WorkbenchTransaction.Stack(null, 0, 0, 64));
        invalid(() -> new WorkbenchTransaction.Stack(null, 0, 64, 65));
        List<Integer> badGrid = new ArrayList<Integer>(intent.grid); badGrid.set(0, 36);
        invalid(() -> intent(badGrid, intent.before, intent.privateReserved));
        badGrid.set(0, -2); invalid(() -> intent(badGrid, intent.before, intent.privateReserved));
        invalid(() -> intent(Collections.nCopies(9, -1), intent.before, intent.privateReserved));
        invalid(() -> intent(intent.grid.subList(0, 8), intent.before, intent.privateReserved));
        invalid(() -> intent(intent.grid, intent.before.subList(0, 35), intent.privateReserved));
        invalid(() -> intent(intent.grid, intent.before, intent.privateReserved.subList(0, 35)));
        List<Integer> badReserve = new ArrayList<Integer>(intent.privateReserved); badReserve.set(0, 4);
        invalid(() -> intent(intent.grid, intent.before, badReserve));
        badReserve.set(0, -1); invalid(() -> intent(intent.grid, intent.before, badReserve));
        badReserve.set(0, 12); invalid(() -> intent(intent.grid, intent.before, badReserve));
        List<WorkbenchTransaction.Stack> badBefore = new ArrayList<WorkbenchTransaction.Stack>(intent.before); badBefore.set(0, stack("slab", 7));
        invalid(() -> intent(intent.grid, badBefore, Collections.nCopies(36, 0)));
        invalid(() -> receipt(intent, after(intent), empty(8), stack("drawer", 1)));
        invalid(() -> receipt(intent, after(intent).subList(0, 35), empty(9), stack("drawer", 1)));
        List<WorkbenchTransaction.Stack> returned = empty(9); returned.set(0, stack("bucket", 1));
        invalid(() -> receipt(intent, after(intent), returned, stack("drawer", 1)));
        invalid(() -> receipt(intent, after(intent), empty(9), stack("wrong-NBT", 1)));
        invalid(() -> receipt(intent, after(intent), empty(9), stack("drawer", 2)));
        List<WorkbenchTransaction.Stack> changed = after(intent); changed.set(8, stack("private", 63));
        invalid(() -> receipt(intent, changed, empty(9), stack("drawer", 1)));
        changed.set(8, stack("other", 64)); invalid(() -> receipt(intent, changed, empty(9), stack("drawer", 1)));
        changed.set(8, stack("private", 64)); changed.set(0, stack("slab", 2));
        invalid(() -> receipt(intent, changed, empty(9), stack("drawer", 1)));
        changed.set(0, stack("slab", 4)); invalid(() -> receipt(intent, changed, empty(9), stack("drawer", 1)));
        changed.set(0, stack("slab", 3)); changed.set(2, stack("drawer", 1));
        invalid(() -> receipt(intent, changed, empty(9), stack("drawer", 1)));
        List<WorkbenchTransaction.Stack> changedLimit = after(intent); changedLimit.set(0, new WorkbenchTransaction.Stack("slab", 3, 64, 63));
        invalid(() -> receipt(intent, changedLimit, empty(9), stack("drawer", 1)));
        invalid(() -> new WorkbenchTransaction.Receipt(intent, "other", 8, after(intent), empty(9), stack("drawer", 1), "net.minecraft.inventory.SlotCrafting"));
        invalid(() -> new WorkbenchTransaction.Receipt(intent, "episode", 7, after(intent), empty(9), stack("drawer", 1), "net.minecraft.inventory.SlotCrafting"));
        Map<String,Object> extra = new LinkedHashMap<String,Object>(intent.toData()); extra.put("guess", true);
        invalid(() -> WorkbenchTransaction.Intent.fromData(extra));
        Map<String,Object> floatCount = new LinkedHashMap<String,Object>(intent.toData()); floatCount.put("outputCount", 1.0);
        invalid(() -> WorkbenchTransaction.Intent.fromData(floatCount));
        Map<String,Object> floatGrid = new LinkedHashMap<String,Object>(intent.toData());
        List<Object> nonInteger = new ArrayList<Object>(intent.grid); nonInteger.set(0, 0.0); floatGrid.put("grid", nonInteger);
        invalid(() -> WorkbenchTransaction.Intent.fromData(floatGrid));
        Map<String,Object> noGrid = new LinkedHashMap<String,Object>(intent.toData()); noGrid.remove("grid");
        invalid(() -> WorkbenchTransaction.Intent.fromData(noGrid));
        Map<String,Object> badStation = new LinkedHashMap<String,Object>(intent.toData());
        badStation.put("station", TaskConfiguration.Endpoint.block("world", 0, 1, 4, 2, "minecraft-chest", 1, 0, -1).toData());
        invalid(() -> WorkbenchTransaction.Intent.fromData(badStation));
        Map<String,Object> receiptExtra = new LinkedHashMap<String,Object>(receipt.toData()); receiptExtra.put("predicted", true);
        invalid(() -> WorkbenchTransaction.Receipt.fromData(receiptExtra));
        List<WorkbenchTransaction.Stack> mergeBefore = empty(36); mergeBefore.set(0, stack("ore", 1)); mergeBefore.set(1, stack("drawer", 63));
        WorkbenchTransaction.Intent merge = intent(Arrays.asList(0,-1,-1,-1,-1,-1,-1,-1,-1), mergeBefore, Collections.nCopies(36, 0));
        List<WorkbenchTransaction.Stack> mergeAfter = empty(36); mergeAfter.set(1, stack("drawer", 64));
        check(receipt(merge, mergeAfter, empty(9), stack("drawer", 1)).after.get(1).count == 64, "真实结果可合堆");
        mergeAfter.set(1, stack("drawer", 63)); mergeAfter.set(0, stack("drawer", 1));
        check(receipt(merge, mergeAfter, empty(9), stack("drawer", 1)).after.get(0).item.equals("drawer"), "真实结果可占刚耗空原料槽");
        List<WorkbenchTransaction.Stack> sameBefore = empty(36); sameBefore.set(0, stack("drawer", 5));
        List<Integer> sameReserve = new ArrayList<Integer>(Collections.nCopies(36, 0)); sameReserve.set(0, 4);
        WorkbenchTransaction.Intent same = intent(Arrays.asList(0,-1,-1,-1,-1,-1,-1,-1,-1), sameBefore, sameReserve);
        check(receipt(same, sameBefore, empty(9), stack("drawer", 1)).after.get(0).count == 5, "同身份输入输出按真实消耗与产量分开核算");
        Map<String,Object> splitData = new LinkedHashMap<String,Object>(merge.toData()); splitData.put("outputCount", 2L);
        WorkbenchTransaction.Intent split = WorkbenchTransaction.Intent.fromData(splitData);
        mergeAfter.set(1, stack("drawer", 64));
        check(receipt(split, mergeAfter, empty(9), stack("drawer", 2)).after.get(1).count == 64, "产物可分散填满旧堆并放入空槽");
        Map<String,Object> wrongGeneration = new LinkedHashMap<String,Object>(intent.toData()); wrongGeneration.put("generation", 0L);
        invalid(() -> WorkbenchTransaction.Intent.fromData(wrongGeneration));
        Map<String,Object> wrongSequence = new LinkedHashMap<String,Object>(intent.toData()); wrongSequence.put("serverSequence", Long.MAX_VALUE);
        invalid(() -> WorkbenchTransaction.Intent.fromData(wrongSequence));
        Map<String,Object> wrongOutput = new LinkedHashMap<String,Object>(intent.toData()); wrongOutput.put("outputCount", 65L);
        invalid(() -> WorkbenchTransaction.Intent.fromData(wrongOutput));
        Map<String,Object> wrongStack = new LinkedHashMap<String,Object>(stack("drawer",1).toData()); wrongStack.put("count",1.0);
        invalid(() -> WorkbenchTransaction.Stack.fromData(wrongStack));
        invalid(() -> new WorkbenchTransaction.Receipt(intent, "episode", 8, after(intent), empty(9), stack("drawer", 1), "unverified.ResultSlot"));
        List<WorkbenchTransaction.Stack> toolBefore = empty(36);
        toolBefore.set(0, new WorkbenchTransaction.Stack("used-tool", 1, 1, 64));
        toolBefore.set(1, stack("ore", 1));
        List<Integer> toolGrid = Arrays.asList(0, 1, -1, -1, -1, -1, -1, -1, -1);
        List<String> nominal = Arrays.asList("new-tool", "ore", null, null, null, null, null, null, null);
        WorkbenchTransaction.Stack returnStack = new WorkbenchTransaction.Stack("worn-tool", 1, 1, 64);
        WorkbenchTransaction.Intent toolBase = intent(toolGrid, toolBefore, Collections.nCopies(36, 0));
        WorkbenchTransaction.Intent tool = new WorkbenchTransaction.Intent(toolBase.taskId, toolBase.snapshotId, toolBase.generation,
                toolBase.actionId, toolBase.bindingRevision, toolBase.episode, toolBase.serverSequence, toolBase.stepIndex,
                toolBase.station, toolBase.recipeKey, toolGrid, toolBefore, toolBase.privateReserved, toolBase.output,
                toolBase.outputCount, nominal, Collections.singletonList(returnStack));
        toolBefore.set(33,stack("clock",1));
        WorkbenchTransaction.Intent withClock=new WorkbenchTransaction.Intent(tool.taskId,tool.snapshotId,tool.generation,
                tool.actionId,tool.bindingRevision,tool.episode,tool.serverSequence,tool.stepIndex,tool.station,tool.recipeKey,
                tool.grid,toolBefore,tool.privateReserved,tool.output,tool.outputCount,nominal,tool.expectedReturns);
        for(String identity:Arrays.asList("used-tool","new-tool","worn-tool")){
            toolBefore.set(33,stack(identity,1));
            check(!withClock.compatibleBackpack(toolBefore),"新增实际材料、标称材料或返还物须重查 "+identity);
        }
        toolBefore.set(33,stack(null,0));
        List<WorkbenchTransaction.Stack> toolAfter = empty(36);
        toolAfter.set(0, returnStack);
        toolAfter.set(1, stack("drawer", 1));
        WorkbenchTransaction.Receipt reloaded = WorkbenchTransaction.Receipt.fromData(receipt(tool, toolAfter, empty(9),
                stack("drawer", 1)).toData());
        check(reloaded.intent.inputs().containsKey("used-tool") && reloaded.intent.nominalInputs().containsKey("new-tool"),
                "回执完整保留工具的实际损耗与配方格身份");
        toolAfter.set(0, toolBefore.get(0));
        invalid(() -> receipt(tool, toolAfter, empty(9), stack("drawer", 1)));
        List<java.util.Set<String>> choices = new ArrayList<java.util.Set<String>>(Collections.nCopies(9, Collections.emptySet()));
        choices.set(0, new java.util.HashSet<String>(Arrays.asList("used-tool", "ore")));
        choices.set(1, Collections.singleton("used-tool"));
        List<String> variableGrid=Arrays.asList("example", "only-tool", null, null, null, null, null, null, null);
        check(WorkbenchTransaction.selectGrid(variableGrid, choices, toolBefore, toolBase.privateReserved)
                .equals(Arrays.asList(1, 0, -1, -1, -1, -1, -1, -1, -1)), "重叠候选按完整配方配料");
        System.out.println("WorkbenchTransactionTest: " + checks + " checks passed");
    }
    private static void serialBaseline(WorkbenchTransaction.Intent base) {
        List<WorkbenchTransaction.Stack> slots=new ArrayList<>(base.before);
        slots.set(33,stack("clock#1",1));
        WorkbenchTransaction.Intent frozen=intent(base.grid,slots,base.privateReserved);
        slots.set(33,stack("clock#2",1));
        List<WorkbenchTransaction.Stack> actual=after(frozen);
        actual.set(33,slots.get(33));
        WorkbenchTransaction.Receipt result=new WorkbenchTransaction.Receipt(frozen,"episode",8,actual,empty(9),
                stack("drawer",1),"net.minecraft.inventory.SlotCrafting",slots);
        Map<String,Object> data=result.toData();
        Map<String,Object> entry=TaskConfiguration.data("task","task","worldKey","world","dimension",0,
                "node","craft","action",null,"receipt",data);
        check(SerialRuntimeJournal.confirmedWorkbench(entry).toData().equals(data),"串行证据保留真实扣料基线与原始意图");
        invalid(()->WorkbenchTransaction.Receipt.fromData(data));
        invalid(()->result.operationBefore.clear());
        invalid(()->receipt(frozen,actual,empty(9),stack("drawer",1)));
        Map<String,Object> redundant=new LinkedHashMap<>(receipt(frozen,after(frozen),empty(9),stack("drawer",1)).toData());
        redundant.put("operationBefore",frozen.toData().get("before"));
        invalid(()->WorkbenchTransaction.Receipt.fromSerialData(redundant));
        for(int changed:Arrays.asList(0,1,2,8)){
            List<WorkbenchTransaction.Stack> candidate=new ArrayList<>(slots);
            candidate.set(changed,stack("other",64));
            check(!frozen.compatibleBackpack(candidate),"真实用料、空位或私人槽变化不得直接通过 "+changed);
        }
        for(WorkbenchTransaction.Stack updated:Arrays.asList(stack("slab",1),stack("drawer",1),stack(null,0),
                new WorkbenchTransaction.Stack("clock#2",1,1,32))){
            slots.set(33,updated);
            actual.set(33,updated);
            invalid(()->new WorkbenchTransaction.Receipt(frozen,"episode",8,actual,empty(9),
                    stack("drawer",1),"net.minecraft.inventory.SlotCrafting",slots));
        }
        check("clock#2".equals(result.operationBefore.get(33).item),"外部改动不能修改实际扣料基线");
    }
    private static WorkbenchTransaction.Intent intent(List<Integer> grid, List<WorkbenchTransaction.Stack> before, List<Integer> reserve) {
        return new WorkbenchTransaction.Intent("task", "snapshot", 1, "action", 1, "episode", 7, 0,
                TaskConfiguration.Endpoint.block("world", 0, 1, 4, 2, "minecraft-workbench", 1, 0, -1),
                "selected-recipe", grid, before, reserve, "drawer", 1);
    }
    private static WorkbenchTransaction.Receipt receipt(WorkbenchTransaction.Intent intent, List<WorkbenchTransaction.Stack> after,
            List<WorkbenchTransaction.Stack> gridAfter, WorkbenchTransaction.Stack output) {
        return new WorkbenchTransaction.Receipt(intent, "episode", 8, after, gridAfter, output, "net.minecraft.inventory.SlotCrafting");
    }
    private static List<WorkbenchTransaction.Stack> after(WorkbenchTransaction.Intent intent) {
        List<WorkbenchTransaction.Stack> result = new ArrayList<WorkbenchTransaction.Stack>(intent.before);
        result.set(0, stack("slab", 3)); result.set(1, stack("drawer", 1)); return result;
    }
    private static List<WorkbenchTransaction.Stack> empty(int size) {
        return new ArrayList<WorkbenchTransaction.Stack>(Collections.nCopies(size, new WorkbenchTransaction.Stack(null, 0, 64, 64)));
    }
    private static WorkbenchTransaction.Stack stack(String item, int count) { return new WorkbenchTransaction.Stack(item, count, 64, 64); }
    private static void invalid(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException | UnsupportedOperationException expected) { checks++; return; }
        throw new AssertionError("非法加工事实必须拒绝");
    }
    private static void check(boolean value, String reason) { checks++; if (!value) { throw new AssertionError(reason); } }
}
