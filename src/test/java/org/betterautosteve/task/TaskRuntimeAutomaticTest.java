package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 自动驱动只选择动作，真实事实与持久化仍走唯一Runtime事务。 */
public final class TaskRuntimeAutomaticTest {
    private static int checks;
    private TaskRuntimeAutomaticTest() {}
    public static void main(String[] arguments) {
        Fixture value = new Fixture(1, 0, 64, 64); value.process();
        value.runtime.enableAutomaticCompletion();
        check(Boolean.TRUE.equals(value.runtime.status().get("automaticCompletion")), "已加工单份显式启用自动完成");
        value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.WRITE_PENDING && value.port.writes.size() == 5
                && value.port.count(value.deposit(5)) == 0, "自动存放先写pending不直接修改现场");
        value.runtime.tick();
        check(value.port.writes.size() == 5, "写等待期间只保留一个自动动作");
        value.port.complete(); value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED && value.port.count(value.deposit(5)) == 1,
                "pending落盘才真实存放且等待确认");
        value.runtime.tick(); check(value.port.writes.size() == 6, "存放确认等待不提前finish");
        value.port.complete(); value.runtime.tick(); value.scan();
        check(value.runtime.phase() == TaskRuntime.Phase.WRITE_CONFIRMED && value.port.writes.size() == 7
                && !Boolean.TRUE.equals(value.runtime.status().get("automaticCompletion")), "存放后自动finish并关闭当前批驱动");
        value.runtime.tick(); check(value.port.writes.size() == 7, "完成写等待不开始下一批");
        value.port.complete(); value.runtime.tick(); value.scan();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED
                && ((Number)value.port.writes.get(6).session.get("confirmedRuns")).longValue() == 1,
                "目标五份只完成一份后因缺料停止");

        value = new Fixture(3, 2, 64, 64); value.port.put(value.deposit(5), "plate", 63); value.process();
        value.runtime.enableAutomaticCompletion(); value.drive();
        check(value.port.count(TaskRuntimeWorkbenchTest.bag(0)) == 2 && value.port.count(value.deposit(5)) == 64
                && value.port.count(value.deposit(6)) == 2, "自动合堆后转下一物理槽且私人同身份产物保留");
        check(value.port.writes.size() == 9, "两个存放动作各自写pending和确认后才finish");

        value = new Fixture(3, 0, 1, 1); value.process(); value.runtime.enableAutomaticCompletion(); value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.writes.size() == 4
                && value.port.count(value.deposit(5)) == 0 && value.port.count(value.deposit(6)) == 0,
                "全部剩余产物存放容量不足时整批不先放一部分");
        check(!Boolean.TRUE.equals(value.runtime.status().get("automaticCompletion")), "阻断关闭驱动");

        value = new Fixture(1, 0, 64, 64); value.process(); value.runtime.enableAutomaticCompletion(); value.runtime.pause(); value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.PAUSED && value.port.writes.size() == 4
                && !Boolean.TRUE.equals(value.runtime.status().get("automaticCompletion")), "暂停立即关闭自动驱动");
        value.runtime.resume("world"); value.scan(); check(value.port.writes.size() == 4, "恢复扫描不隐式重新启用自动驱动");
        value = new Fixture(1, 0, 64, 64); value.process(); value.runtime.enableAutomaticCompletion(); value.runtime.worldChanged("other");
        check(!Boolean.TRUE.equals(value.runtime.status().get("automaticCompletion")), "世界改变关闭驱动");
        value = new Fixture(1, 0, 64, 64); value.load(); value.runtime.enableAutomaticCompletion();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.writes.size() == 2, "未加工不能自动把材料当产物");
        value = new Fixture(1, 0, 64, 64); value.process(); value.runtime.enableAutomaticCompletion();
        value.port.put(TaskRuntimeWorkbenchTest.bag(4), "changed", 1); value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.writes.size() == 4, "自动派发前现场变化停止且不写pending");
        value = new Fixture(1, 0, 64, 64); value.playerDeposit = true; value.process();
        value.runtime.enableAutomaticCompletion(); value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.writes.size() == 4
                && value.port.count(TaskRuntimeWorkbenchTest.bag(0)) == 1,
                "背包角色不能冒充合法外部存放以完成批次");
        value = new Fixture(1, 0, 64, 64); value.playerDeposit = true; value.process();
        value.runtime.transfer(TaskSession.Kind.DEPOSIT, "plate", 1, TaskRuntimeWorkbenchTest.bag(0), TaskRuntimeWorkbenchTest.bag(5));
        value.port.complete(); value.runtime.tick(); value.port.complete(); value.runtime.tick(); value.scan();
        value.runtime.enableAutomaticCompletion(); value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.writes.size() == 6
                && value.port.count(TaskRuntimeWorkbenchTest.bag(5)) == 1,
                "即使手动背包内移动已清空待存放量也不能自动完成");
        value = new Fixture(1, 0, 64, 64); value.process(); value.port.failWrite = 6;
        value.runtime.enableAutomaticCompletion(); value.runtime.tick(); value.port.complete(); value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.count(value.deposit(5)) == 1
                && !Boolean.TRUE.equals(value.runtime.status().get("automaticCompletion")), "自动存放确认写失败关闭驱动但不重发真实动作");
        value.runtime.pause(); value.runtime.resume("world"); value.scan();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.writes.size() == 6,
                "自动确认写失败的通用屏障不能暂停恢复绕过");
        value = new Fixture(1, 0, 64, 64); value.process();
        TaskSession savedSession = value.port.writes.get(3).restore("world");
        check(savedSession.remainingDeposits().get("plate").longValue() == 1, "尚待存放数量来自当前批确认账本");
        boolean immutable = false;
        try { savedSession.remainingDeposits().put("plate", 0L); } catch (UnsupportedOperationException expected) { immutable = true; }
        check(immutable, "待存放视图不可修改会话状态");
        TaskRuntime restored = new TaskRuntime(value.port);
        restored.restore(value.port.writes.get(3), "world", "auto-restart", ExecutionPlan.Mode.ONE_RECIPE);
        for (int i = 0; i < 10; i++) { restored.tick(); }
        check(restored.phase() == TaskRuntime.Phase.READY && !Boolean.TRUE.equals(restored.status().get("automaticCompletion"))
                && value.port.writes.size() == 4, "已加工恢复只核对现场不继承自动动作许可");
        System.out.println("TaskRuntimeAutomaticTest: " + checks + " checks passed");
    }
    private static final class Fixture {
        final TaskRuntimeWorkbenchTest.Fake port = new TaskRuntimeWorkbenchTest.Fake();
        final TaskRuntime runtime = new TaskRuntime(port);
        final int output; final int privateCount; boolean playerDeposit;
        Fixture(int output, int privateCount, int firstLimit, int secondLimit) {
            this.output = output; this.privateCount = privateCount;
            if (privateCount > 0) { port.put(TaskRuntimeWorkbenchTest.bag(0), "plate", privateCount); }
            port.slots.put(deposit(5).physicalSlotId(), new TaskRuntime.Slot(deposit(5), null, 0, firstLimit, 64));
            port.slots.put(deposit(6).physicalSlotId(), new TaskRuntime.Slot(deposit(6), null, 0, secondLimit, 64));
        }
        TaskConfiguration.Endpoint deposit(int slot) { return TaskConfiguration.Endpoint.block("world",0,0,4,0,"minecraft-chest",1,slot,-1); }
        TaskConfiguration.Endpoint station() { return TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1); }
        void load() {
            ExecutionPlan plan = ExecutionPlan.compile("auto-snap", Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",5,output,
                    Collections.singletonMap("ore",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            List<TaskConfiguration.Binding> bindings = new ArrayList<TaskConfiguration.Binding>();
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,TaskRuntimeWorkbenchTest.source()));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,station()));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.OUTPUT,station()));
            if (playerDeposit) { bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,TaskRuntimeWorkbenchTest.bag(5))); }
            else {
                bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,deposit(5)));
                bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,deposit(6)));
            }
            for(int i=0;i<36;i++){bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,TaskRuntimeWorkbenchTest.bag(i)));}
            runtime.start(plan,new TaskConfiguration("world",1,bindings),"auto-task","episode",ExecutionPlan.Mode.ONE_RECIPE); scan();
            runtime.transfer(TaskSession.Kind.TAKE,"ore",2,TaskRuntimeWorkbenchTest.source(),TaskRuntimeWorkbenchTest.bag(privateCount>0?1:0));
            port.complete();runtime.tick();port.complete();runtime.tick();scan();
        }
        void process() {
            load(); List<String> grid = new ArrayList<String>(Collections.nCopies(9,(String)null));grid.set(0,"ore");grid.set(1,"ore");
            runtime.craft("recipe","plate",5,output,Collections.singletonMap("ore",2L),grid,station());
            port.complete();runtime.tick();port.complete();runtime.tick();scan();
            check(runtime.phase()==TaskRuntime.Phase.READY,"单份真实加工事实就绪");
        }
        void scan(){for(int i=0;i<10;i++){runtime.tick();}}
        void drive(){for(int i=0;i<100 && runtime.phase()!=TaskRuntime.Phase.BLOCKED && runtime.phase()!=TaskRuntime.Phase.COMPLETED;i++){
            if((runtime.phase()==TaskRuntime.Phase.WRITE_PENDING || runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED)&&port.writing!=null){port.complete();}
            runtime.tick();
        }}
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
