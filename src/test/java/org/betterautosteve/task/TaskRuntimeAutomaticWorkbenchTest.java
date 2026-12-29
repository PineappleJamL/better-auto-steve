package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 全链自动化必须保留原事务的每道落盘屏障。 */
public final class TaskRuntimeAutomaticWorkbenchTest {
    private static int checks;
    private TaskRuntimeAutomaticWorkbenchTest() {}
    public static void main(String[] arguments) throws Exception {
        TaskRuntime.class.getMethod("enableAutomaticWorkbench", String.class, String.class, long.class, long.class,
                java.util.Map.class, List.class, TaskConfiguration.Endpoint.class);
        Fixture value = new Fixture(5, 4); value.enable();
        check(Boolean.TRUE.equals(value.runtime.status().get("automaticWorkbench")), "显式授权完整工作台链");
        value.runtime.tick();
        check(value.runtime.phase() == TaskRuntime.Phase.WRITE_PENDING && value.port.count(TaskRuntimeWorkbenchTest.source()) == 4,
                "自动取料先落盘意图");
        value.runtime.tick(); check(value.port.writes.size() == 1, "等待写入不重复选择动作");
        value.drive();
        check(value.port.crafts == 2 && value.port.count(value.deposit()) == 2 && value.runtime.phase() == TaskRuntime.Phase.BLOCKED,
                "原目标五份自动执行两份后缺料停止");
        check(!Boolean.TRUE.equals(value.runtime.status().get("automaticWorkbench")), "缺料关闭许可");
        check(((Number)value.port.writes.get(value.port.writes.size()-1).session.get("confirmedRuns")).longValue() == 2,
                "第二份完成事实持久化后才预检第三份");
        value = new Fixture(2, 4); value.enable(); value.drive();
        check(value.runtime.phase() == TaskRuntime.Phase.COMPLETED && value.port.crafts == 2 && value.port.count(value.deposit()) == 2,
                "合法材料足够时完成原目标多批");
        check(!Boolean.TRUE.equals(value.runtime.status().get("automaticWorkbench")), "任务完成关闭许可");
        value = new Fixture(5, 4); value.enable(); value.runtime.pause(); value.runtime.resume("world"); value.scan();
        check(value.port.writes.isEmpty() && !Boolean.TRUE.equals(value.runtime.status().get("automaticWorkbench")), "暂停恢复不重启自动链");
        value = new Fixture(5, 4); value.enable(); value.runtime.worldChanged("other"); value.runtime.tick();
        check(value.port.writes.isEmpty() && !Boolean.TRUE.equals(value.runtime.status().get("automaticWorkbench")), "世界切换关闭自动链");
        value = new Fixture(5, 4);
        List<String> wrong = grid(); wrong.set(1,"other");
        value.authorize(wrong);
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.writes.isEmpty(), "错误实际摆格在取料前拒绝");
        value = new Fixture(5, 4); value.enable(); value.port.failWrite=2; value.drive();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.crafts == 0, "取料确认写失败不继续加工");
        value.runtime.pause(); value.runtime.resume("world"); value.scan();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.crafts == 0, "自动链不能绕过确认写屏障");
        value = new Fixture(5, 4); List<String> captured = grid(); value.authorize(captured); captured.set(0,"changed");
        value.runtime.tick(); value.port.complete(); value.runtime.tick(); value.port.complete(); value.runtime.tick();
        TaskRuntime restored = new TaskRuntime(value.port);
        restored.restore(value.port.writes.get(1),"world","restart",ExecutionPlan.Mode.ONE_RECIPE);
        for(int i=0;i<10;i++){restored.tick();}
        check(restored.phase() == TaskRuntime.Phase.READY && !Boolean.TRUE.equals(restored.status().get("automaticWorkbench"))
                && value.port.crafts == 0, "真实取料恢复不继承自动许可");
        value.drive();
        check(value.port.crafts == 2, "捕获摆格独立复制不受调用方后续修改影响");
        value = new Fixture(5,4); value.enable(); value.port.failWrite=4; value.drive();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.crafts == 1 && value.port.count(value.deposit()) == 0,
                "加工确认写失败不自动存放或重复加工");
        value.runtime.pause();value.runtime.resume("world");value.scan();
        check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.crafts == 1,"加工确认屏障也不能暂停恢复绕过");
        value = new Fixture(2,4,3,2,0); value.enable(); value.drive();
        check(value.runtime.phase() == TaskRuntime.Phase.COMPLETED && value.port.crafts == 2
                && value.port.count(TaskRuntimeWorkbenchTest.bag(0)) == 3
                && "ore".equals(value.port.read(TaskRuntimeWorkbenchTest.bag(0)).item)
                && value.port.count(TaskRuntimeWorkbenchTest.bag(1)) == 2
                && "plate".equals(value.port.read(TaskRuntimeWorkbenchTest.bag(1)).item)
                && value.port.count(value.deposit()) == 2,
                "同输入和同产物私人物品跨两批保持，仅消费取入材料并存放任务产物");
        value = new Fixture(1,1,0,0,1); value.enable(); value.drive();
        check(value.runtime.phase() == TaskRuntime.Phase.COMPLETED && value.port.crafts == 1
                && value.port.count(TaskRuntimeWorkbenchTest.source()) == 0 && value.port.count(value.secondSource()) == 0
                && value.port.count(value.deposit()) == 1,
                "单份材料分布两来源槽时自动完整取齐再加工");
        List<TransferReceipt> splitReceipts = value.port.writes.get(value.port.writes.size()-1).receipts;
        check(splitReceipts.size() == 3 && splitReceipts.get(0).intent.kind == TaskSession.Kind.TAKE
                && splitReceipts.get(1).intent.kind == TaskSession.Kind.TAKE
                && splitReceipts.get(0).intent.count == 1 && splitReceipts.get(1).intent.count == 1
                && splitReceipts.get(0).intent.source.toData().equals(TaskRuntimeWorkbenchTest.source().toData())
                && splitReceipts.get(1).intent.source.toData().equals(value.secondSource().toData()),
                "拆槽取料各有独立真实双端回执，不以总量预测冒充确认");
        for(boolean nullResult:new boolean[]{false,true}) {
            value = new Fixture(2,4); value.enable(); value.port.failWrite=7; value.port.nullWrite=nullResult; value.drive();
            check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.crafts == 1
                    && value.port.count(TaskRuntimeWorkbenchTest.source()) == 2 && value.port.count(value.deposit()) == 1
                    && value.port.writes.size() == 7 && !Boolean.TRUE.equals(value.runtime.status().get("automaticWorkbench")),
                    "finish同步写throw或null均保留确认屏障，不开始下一批");
            value.runtime.pause();value.runtime.resume("world");value.scan();
            check(value.runtime.phase() == TaskRuntime.Phase.BLOCKED && value.port.crafts == 1
                    && value.port.count(TaskRuntimeWorkbenchTest.source()) == 2 && value.port.writes.size() == 7,
                    "finish同步写失败不能经暂停恢复绕过并再次取料");
        }
        System.out.println("TaskRuntimeAutomaticWorkbenchTest: " + checks + " checks passed");
    }
    private static List<String> grid() { List<String> grid = new ArrayList<String>(Collections.nCopies(9,(String)null)); grid.set(0,"ore");grid.set(1,"ore");return grid; }
    private static final class Fixture {
        final TaskRuntimeWorkbenchTest.Fake port = new TaskRuntimeWorkbenchTest.Fake();
        final TaskRuntime runtime = new TaskRuntime(port); final int target;
        Fixture(int target,int material) { this(target,material,0,0,0); }
        Fixture(int target,int material,int privateInput,int privateOutput,int secondMaterial) {
            this.target=target;port.put(TaskRuntimeWorkbenchTest.source(),"ore",material);port.put(deposit(),null,0);
            if(privateInput>0){port.put(TaskRuntimeWorkbenchTest.bag(0),"ore",privateInput);}
            if(privateOutput>0){port.put(TaskRuntimeWorkbenchTest.bag(1),"plate",privateOutput);}
            if(secondMaterial>0){port.put(secondSource(),"ore",secondMaterial);}
            List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>();
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,TaskRuntimeWorkbenchTest.source()));
            if(secondMaterial>0){bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,secondSource()));}
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,station()));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.OUTPUT,station()));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,deposit()));
            for(int i=0;i<36;i++){bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,TaskRuntimeWorkbenchTest.bag(i)));}
            ExecutionPlan plan=ExecutionPlan.compile("auto-workbench",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",target,1,
                    Collections.singletonMap("ore",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            runtime.start(plan,new TaskConfiguration("world",1,bindings),"task","episode",ExecutionPlan.Mode.ONE_RECIPE);scan();
        }
        TaskConfiguration.Endpoint deposit(){return TaskConfiguration.Endpoint.block("world",0,0,4,0,"minecraft-chest",1,5,-1);}
        TaskConfiguration.Endpoint secondSource(){return TaskConfiguration.Endpoint.block("world",0,0,4,0,"minecraft-chest",1,1,-1);}
        TaskConfiguration.Endpoint station(){return TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1);}
        void authorize(List<String> grid)throws Exception { TaskRuntime.class.getMethod("enableAutomaticWorkbench",String.class,String.class,long.class,long.class,
                java.util.Map.class,List.class,TaskConfiguration.Endpoint.class).invoke(runtime,"recipe","plate",(long)target,1L,Collections.singletonMap("ore",2L),grid,station()); }
        void enable()throws Exception {authorize(grid());}
        void scan(){for(int i=0;i<8;i++){runtime.tick();}}
        void drive(){for(int i=0;i<300 && runtime.phase()!=TaskRuntime.Phase.BLOCKED && runtime.phase()!=TaskRuntime.Phase.COMPLETED;i++){
            if((runtime.phase()==TaskRuntime.Phase.WRITE_PENDING || runtime.phase()==TaskRuntime.Phase.WRITE_CONFIRMED)&&port.writing!=null){port.complete();}runtime.tick();}}
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
