package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.FurnacePermit;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 独立预算展开测试；配置许可不等于真实投料、机器转换或自动启动授权。 */
public final class StationActualFurnaceBudgetTest {
    private static final String PLAYER = "00000000-0000-0000-0000-000000000001";
    private static int checks;
    private StationActualFurnaceBudgetTest() {}

    public static void main(String[] args) throws Exception {
        for (long amount : new long[] {0, 2}) { actualPermit(amount); }
        incompleteRejects();
        System.out.println("StationActualFurnaceBudgetTest: " + checks + " checks passed");
    }

    private static void actualPermit(long amount) throws Exception {
        ExecutionPlan plan = plan("snapshot");
        MachineInputConfiguration edit = MachineInputConfiguration.empty(plan, 0).assign(0, "raw").quantity(0, amount);
        StationBindings selected = machine(plan, edit, true).addStorageContainer(marker(1))
                .replaceSlots(0, Role.DEPOSIT, marker(1), Collections.singletonList(4));
        FurnacePermit permit = actual(selected);
        TaskConfiguration configuration = configuration(permit);
        MachineInputConfiguration frozen = input(permit);
        check(frozen.toData().equals(edit.toData()) && frozen.plan == plan && frozen.actualQuantity(0) == amount,
                "新许可精确保留手动0或2，不重算或配平编辑值");
        check(frozen.manualQuantities.containsKey(0) && frozen.suggestedQuantity(0) == 1,
                "显式手改与树建议分别保存，不将0当自动值");
        check(configuration.bindingRevision == selected.revision && permit.bindingRevision == selected.revision,
                "许可与完整展开配置保持同一最新修订");
        check(configuration.bindingsFor(0, Role.SOURCE).size() == 27
                && configuration.bindingsFor(0, Role.DEPOSIT).size() == 1
                && configuration.bindingsFor(0, Role.DEPOSIT).get(0).slot == 4,
                "新许可展开共享整箱来源并保持明确去向槽4");
        check(configuration.endpoints().size() == 65 && configuration.bindingsFor(0, Role.BACKPACK).size() == 36,
                "完整配置物理去重后仍含27箱槽、36背包及炉0/2");
        check(configuration.bindingsFor(0, Role.INPUT).get(0).slot == 0
                && configuration.bindingsFor(0, Role.INPUT).get(0).side == 1
                && configuration.bindingsFor(0, Role.OUTPUT).get(0).slot == 2
                && configuration.bindingsFor(0, Role.OUTPUT).get(0).side == 0,
                "实际预算不能改变原料顶面0与产物底面2");
        check(permit.target == 3 && permit.outputPerRun == 1 && plan.steps.get(0).node.target == 3,
                "实际量0或2不改变原树目标3及单次产率1");
        check(Integer.valueOf(2).equals(permit.toData().get("schema"))
                && Boolean.FALSE.equals(permit.toData().get("executable"))
                && frozen.toData().equals(permit.toData().get("inputConfiguration")),
                "新许可数据显式schema2携编辑且仍不可执行");
        verify(permit, plan, configuration, "episode", edit); checks++;
        reject(() -> verify(permit, plan, configuration, "different-episode", edit), "旧代次不能复用实际许可");
        reject(() -> verify(permit, plan, new TaskConfiguration("world", selected.revision + 1, configuration.bindings),
                "episode", edit), "配置修订变化撤销实际许可");
        reject(() -> verify(permit, plan, configuration, "episode", edit.quantity(0, amount + 1)),
                "同槽手动量改变不能沿旧许可执行");
        reject(() -> verify(permit, plan, configuration, "episode", edit.automatic(0)),
                "自动与显式手改不同，不能只比数量忽略编辑状态");
        ExecutionPlan foreign = plan("foreign-snapshot");
        reject(() -> verify(permit, foreign, configuration, "episode",
                MachineInputConfiguration.empty(foreign, 0).assign(0, "raw").quantity(0, amount)),
                "外来冻结计划不能借实际许可");
        reject(selected::executionConfiguration, "旧执行展开仍拒绝忽略实际0或2");
        reject(selected::furnacePermits, "旧许可入口仍拒绝忽略实际0或2");
        check(selected.machineInput(0).actualQuantity(0) == amount && selected.sharedStorage,
                "拒绝旧入口不破坏实际配置或共享模式");
        List<Binding> shortened = new ArrayList<Binding>();
        for (Binding binding : configuration.bindings) {
            if (binding.role != Role.BACKPACK || binding.endpoint.slot != 35) { shortened.add(binding); }
        }
        TaskConfiguration incomplete = new TaskConfiguration("world", selected.revision, shortened);
        reject(() -> construct(plan, incomplete, edit), "缺任一真实背包槽不能构造实际许可");
        try { permit.toData().clear(); throw new AssertionError("许可纯数据可被修改"); }
        catch (UnsupportedOperationException expected) { checks++; }
    }

    private static void incompleteRejects() throws Exception {
        ExecutionPlan plan = plan("snapshot");
        MachineInputConfiguration edit = MachineInputConfiguration.empty(plan, 0).assign(0, "raw").quantity(0, 2);
        StationBindings selected = machine(plan, edit, true);
        reject(() -> actual(selected.addStorageContainer(marker(1))), "共享来源完整但无去向不能展开实际许可");
        reject(() -> actual(selected.replaceSlots(0, Role.DEPOSIT, marker(1), Collections.singletonList(4))),
                "仅去向无来源不能展开实际许可");
        StationBindings noInput = machine(plan, edit.remove(0), true).addStorageContainer(marker(1))
                .replaceSlots(0, Role.DEPOSIT, marker(1), Collections.singletonList(4));
        reject(() -> actual(noInput), "清空原料输入选择保留编辑但不授实际许可");
        StationBindings noOutput = machine(plan, edit, false).addStorageContainer(marker(1))
                .replaceSlots(0, Role.DEPOSIT, marker(1), Collections.singletonList(4));
        reject(() -> actual(noOutput), "没有明确产物检测2槽不能展开实际许可");
        ExecutionPlan foreign = plan("foreign-snapshot");
        reject(() -> machine(plan, MachineInputConfiguration.empty(foreign, 0).assign(0, "raw"), true),
                "不能把外计划编辑绑定当前机器");
    }

    private static StationBindings machine(ExecutionPlan plan, MachineInputConfiguration edit, boolean output) {
        return StationBindings.empty(plan, "world", "episode", PLAYER, 0).putFurnaceConfiguration(
                FurnaceSelection.fromCapturedPlan(plan), station(), edit,
                output ? Collections.singleton(2) : Collections.<Integer>emptySet());
    }
    private static FurnacePermit actual(StationBindings value) throws Exception {
        try { return (FurnacePermit)StationBindings.class.getMethod("actualFurnacePermit").invoke(value); }
        catch (NoSuchMethodException missing) { throw new AssertionError("Missing explicit actualFurnacePermit product entry", missing); }
        catch (InvocationTargetException wrapped) { throw cause(wrapped); }
    }
    private static MachineInputConfiguration input(FurnacePermit value) throws Exception {
        return (MachineInputConfiguration)FurnacePermit.class.getField("inputConfiguration").get(value);
    }
    private static TaskConfiguration configuration(FurnacePermit value) throws Exception {
        try { return (TaskConfiguration)FurnacePermit.class.getMethod("configuration").invoke(value); }
        catch (InvocationTargetException wrapped) { throw cause(wrapped); }
    }
    private static void verify(FurnacePermit permit, ExecutionPlan plan, TaskConfiguration configuration,
            String episode, MachineInputConfiguration edit) throws Exception {
        Method method = FurnacePermit.class.getMethod("verify", ExecutionPlan.class, TaskConfiguration.class,
                String.class, MachineInputConfiguration.class);
        try { method.invoke(permit, plan, configuration, episode, edit); }
        catch (InvocationTargetException wrapped) { throw cause(wrapped); }
    }
    private static void construct(ExecutionPlan plan, TaskConfiguration configuration, MachineInputConfiguration edit) throws Exception {
        try { FurnacePermit.class.getConstructor(ExecutionPlan.class, int.class, TaskConfiguration.class, String.class,
                    Endpoint.class, Endpoint.class, Endpoint.class, MachineInputConfiguration.class).newInstance(
                    plan, 0, configuration, "episode", station(), endpoint(0, 1), endpoint(2, 0), edit); }
        catch (InvocationTargetException wrapped) { throw cause(wrapped); }
    }
    private static Exception cause(InvocationTargetException wrapped) throws Error {
        Throwable cause = wrapped.getCause();
        if (cause instanceof Error) { throw (Error)cause; }
        if (cause instanceof Exception) { return (Exception)cause; }
        return wrapped;
    }
    private static Endpoint station() { return endpoint(0, -1); }
    private static Endpoint endpoint(int slot, int side) { return Endpoint.block("world", 0, 2, 4, 2, "minecraft-furnace", 1, slot, side); }
    private static ConfigurationDraft.Marker marker(int x) {
        return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED, -1, 0, x, 4, 2, 5);
    }
    private static ExecutionPlan plan(String snapshot) {
        return ExecutionPlan.compile(snapshot, Collections.singletonList(new ExecutionPlan.Node(0,
                "{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}", "cooked", 3, 1,
                Collections.singletonMap("raw", 1L), Collections.<String, Long>emptyMap(),
                Collections.<Integer>emptyList(), true)), Collections.singletonList(0));
    }
    private interface Action { void run() throws Exception; }
    private static void reject(Action action, String message) throws Exception {
        checks++; try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(message);
    }
    private static void check(boolean value, String message) { checks++; if (!value) { throw new AssertionError(message); } }
}
