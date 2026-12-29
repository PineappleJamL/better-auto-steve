package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;

/** 分离站点的旧观察只能规划；到站的新读才授权动作。 */
public final class TaskRuntimeStationTest {
    private static int checks;
    private TaskRuntimeStationTest() { }
    public static void main(String[] args) {
        displacedDuringJournal();
        displacedBeforeFinish();
        Fixture f = new Fixture(); f.scan();
        check(f.runtime.phase() == TaskRuntime.Phase.READY, "分离站点巡回完整观察就绪，不要求共同触及");
        check(f.port.writes.isEmpty() && f.port.visits >= 3, "巡回只观察不执行");
        f.enable(); f.drive();
        check(f.runtime.phase() == TaskRuntime.Phase.COMPLETED && f.port.crafts == 1 && f.port.count(deposit()) == 1,
                "真实到站后同Runtime自动取料加工存放完成");
        check(f.port.actions.equals(java.util.Arrays.asList("TAKE", "CRAFT", "DEPOSIT")), "一个串行动作链");
        check(f.port.current.equals(deposit().physicalInventoryId()), "finish巡回最后站点不影响已完成事实");

        f = new Fixture(); f.port.hold = true; f.runtime.tick();
        check(f.port.bagReads == 36 && f.port.externalReads == 0 && f.port.writes.isEmpty(), "移动前固定36槽，未知外部库存不读取");
        f.port.put(TaskRuntimeWorkbenchTest.bag(35), "pickup", 1); f.port.hold = false; f.scan();
        check(f.runtime.phase() == TaskRuntime.Phase.BLOCKED && f.port.writes.isEmpty(), "巡回途中拾取也不能覆盖私人基线");

        f = new Fixture(); f.scan(); f.port.put(spare(), "changed", 1);
        f.runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), TaskRuntimeWorkbenchTest.bag(0)); f.scan();
        check(f.runtime.phase() == TaskRuntime.Phase.BLOCKED && f.port.writes.isEmpty(), "当前箱非动作配置槽变化在pending前阻断");

        f = new Fixture(); f.scan(); f.port.changeOnSecondSourceRead = true;
        f.runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), TaskRuntimeWorkbenchTest.bag(0)); f.scan();
        check(f.runtime.phase() == TaskRuntime.Phase.BLOCKED && f.port.writes.isEmpty(), "授权后再读端点变化不能写入新pending");

        f = new Fixture(); f.scan(); f.port.hold = true;
        f.runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), TaskRuntimeWorkbenchTest.bag(0)); f.runtime.tick();
        check(f.port.writes.isEmpty(), "动作在途不先写意图");
        f.runtime.pause(); f.port.hold = false; f.runtime.tick();
        check(f.runtime.phase() == TaskRuntime.Phase.PAUSED && f.port.writes.isEmpty(), "暂停清除未开始提案");

        for (boolean bag : new boolean[] {false, true}) {
            f = new Fixture(); f.scan();
            f.runtime.transfer(TaskSession.Kind.TAKE, "ore", 2, source(), TaskRuntimeWorkbenchTest.bag(0));
            while (f.runtime.phase() != TaskRuntime.Phase.WRITE_PENDING && f.runtime.phase() != TaskRuntime.Phase.BLOCKED) { f.runtime.tick(); }
            check(f.port.writes.size() == 1, "到站后才写一次pending");
            f.port.put(bag ? TaskRuntimeWorkbenchTest.bag(35) : spare(), "changed", 1);
            f.port.complete(); f.runtime.tick();
            check(f.runtime.phase() == TaskRuntime.Phase.BLOCKED && f.port.actions.isEmpty(), "pending等待后全背包及当前箱再次新读");
            f.runtime.pause(); f.runtime.resume("world");
            check(f.runtime.phase() == TaskRuntime.Phase.BLOCKED, "pending差异不能恢复绕过");
        }

        f = new Fixture(); f.scan(); f.enable();
        // 远端变化在重新到达前不可知；到达发现差异则不能执行该站动作。
        f.port.put(deposit(), "foreign", 1); f.drive();
        check(f.runtime.phase() == TaskRuntime.Phase.BLOCKED && f.port.crafts == 1 && f.port.actions.size() == 2,
                "远端旧观察不冒充新鲜，到存放站才发现变化且不执行存放");

        f = new Fixture(); f.port.put(source(),"ore",1); f.port.put(spare(),"ore",1); f.scan(); f.enable(); f.drive();
        check(f.runtime.phase()==TaskRuntime.Phase.COMPLETED && f.port.actions.equals(java.util.Arrays.asList("TAKE","TAKE","CRAFT","DEPOSIT")),
                "当前箱多个来源槽完整取齐");
        check(f.port.actionVisits.get(0).equals(f.port.actionVisits.get(1)),"同站连续取料确认后不巡回离开");

        f = new Fixture(); f.scan(); f.enable();
        for(int i=0;i<300 && f.port.actions.size()<3;i++){
            if(f.port.delegate.writing!=null && !f.port.delegate.writing.isDone()){f.port.complete();}f.runtime.tick();
        }
        f.port.complete(); f.runtime.tick(); f.port.put(source(),"unrecorded",1); f.drive();
        check(f.runtime.phase()==TaskRuntime.Phase.BLOCKED && f.port.writes.size()==6
                && !Boolean.TRUE.equals(((java.util.Map<?,?>)((java.util.List<?>)f.port.writes.get(5).session.get("batches")).get(0)).get("finished")),
                "完成巡回发现远端差异，不能写批次完成");
        f = new Fixture(5,true); f.scan(); f.enable();
        for(int i=0;i<300 && f.port.actions.size()<3;i++){
            if(f.port.delegate.writing!=null && !f.port.delegate.writing.isDone()){f.port.complete();}f.runtime.tick();
        }
        int visitsAfterDeposit=f.port.visits; f.drive();
        check(f.runtime.phase()==TaskRuntime.Phase.BLOCKED && f.runtime.reason().contains("来源材料不足")
                && f.port.writes.size()==7 && f.port.crafts==1,"当前首批仍完整落盘后才因下一批缺料停止");
        check(f.port.visits==visitsAfterDeposit,"来源和去向当前全新读取已确认缺料，不再巡回工作台");
        f = new Fixture(1,true,true); f.scan(); f.enable();
        for(int i=0;i<300 && f.port.actions.size()<3;i++){
            if(f.port.delegate.writing!=null && !f.port.delegate.writing.isDone()){f.port.complete();}f.runtime.tick();
        }
        f.port.complete();f.runtime.tick();f.runtime.pause();f.runtime.resume("world");f.scan();
        check(f.runtime.phase()==TaskRuntime.Phase.READY && f.port.current.equals(station().physicalInventoryId()),"恢复最后停在远处工作台");
        f.runtime.finishBatch();f.drive();
        check(f.runtime.phase()==TaskRuntime.Phase.COMPLETED,"恢复后旧动作scope不能令合法完成误选本地快路径并阻断");
        f = new Fixture();f.port.put(source(),null,0);f.scan();
        check(f.runtime.phase()==TaskRuntime.Phase.BLOCKED && f.port.writes.isEmpty() && f.port.visits==1,
                "新任务已完整读到允许来源缺料，不为重复发现缺料继续访问工作台或去向");
        f = new Fixture();f.port.put(source(),null,0);f.port.hold=true;f.runtime.tick();
        f.runtime.pause();f.runtime.resume("world");f.port.hold=false;f.scan();
        check(f.runtime.phase()==TaskRuntime.Phase.BLOCKED && f.port.visits>=3,"首次扫描中暂停恢复不能借无回执跳过恢复完整核对");
        f=new Fixture();f.port.put(source(),null,0);f.port.put(spare(),"ore",2);f.scan();
        check(f.runtime.phase()==TaskRuntime.Phase.READY,"首个来源为空但后续允许来源足量，不能提前报缺料");
        f=new Fixture(2,true);f.port.put(source(),"ore",4);f.scan();f.enable();f.drive();
        check(f.runtime.phase()==TaskRuntime.Phase.COMPLETED && f.port.crafts==2
                && f.port.actionVisits.get(3)>f.port.actionVisits.get(2),"下一批材料足够仍须新巡回，不能以正向缓存直接再次取料");
        check(((Number)f.runtime.status().get("completedBatches")).longValue()==2
                && ((Number)f.runtime.status().get("targetBatches")).longValue()==2,"最终完成份数不因会话step前进归零");
        System.out.println("TaskRuntimeStationTest: " + checks + " checks passed");
    }
    private static void displacedDuringJournal() {
        Fixture f = new Fixture(); f.scan(); f.enable();
        // 三个动作各覆盖写前落盘及写后回读。外力持续推离时，不读远端、不换动作、不重复写盘。
        for (int i = 0; i < 6; i++) {
            for (int tick = 0; tick < 40 && f.port.writes.size() <= i; tick++) { f.runtime.tick(); }
            check(f.port.writes.size() == i + 1, "到达本次文件屏障");
            int reads = f.port.externalReads;
            String station = f.port.current;
            Object action = f.runtime.status().get("pendingActionId");
            TaskRuntime.Phase phase = i % 2 == 0 ? TaskRuntime.Phase.WRITE_PENDING : TaskRuntime.Phase.APPROACHING;
            f.port.current = null; f.port.hold = true; f.port.complete();
            for (int tick = 0; tick < 40; tick++) { f.runtime.tick(); }
            check(f.runtime.phase() == phase && f.runtime.reason().contains("站点")
                            && java.util.Objects.equals(action, f.runtime.status().get("pendingActionId")),
                    "文件完成时超距应等待返回原站点并保留动作身份 " + i + " " + f.runtime.reason());
            check(f.port.actions.size() == (i + 1) / 2 && f.port.writes.size() == i + 1 && f.port.externalReads == reads,
                    "等待期间禁止提前执行、重复写入及远读");
            f.port.hold = false; f.runtime.tick();
            check(station.equals(f.port.requested), "应走回原动作站点");
            f.runtime.tick();
            check(!f.runtime.reason().contains("等待返回"), "重新到站后不能继续显示外力等待");
        }
        f.drive();
        check(f.runtime.phase() == TaskRuntime.Phase.COMPLETED && f.port.writes.size() == 7 &&
                        f.port.actions.equals(java.util.Arrays.asList("TAKE", "CRAFT", "DEPOSIT")),
                "每次落盘均被推离，仍恰好取料、合成和存放各一次");
        f = new Fixture(); f.scan(); f.enable();
        for (int tick = 0; tick < 40 && f.port.writes.isEmpty(); tick++) { f.runtime.tick(); }
        f.port.current = null; f.port.hold = true; f.port.complete(); f.runtime.tick();
        f.runtime.pause(); f.port.hold = false; f.scan();
        check(f.runtime.phase() == TaskRuntime.Phase.PAUSED && f.port.actions.isEmpty() && f.port.requested == null,
                "写前等待重新到站时暂停，不能继续导航或派发");
        f = new Fixture(); f.scan(); f.enable();
        for (int tick = 0; tick < 40 && f.port.writes.isEmpty(); tick++) { f.runtime.tick(); }
        f.port.complete(); f.runtime.tick(); f.port.current = null; f.port.complete(); f.runtime.tick();
        f.runtime.pause(); f.runtime.resume("world"); f.scan();
        check(f.runtime.phase() == TaskRuntime.Phase.READY && f.port.actions.size() == 1 && f.port.writes.size() == 2,
                "写后回读途中暂停，重扫不能留下已完成的写屏障或重发");
        for (boolean applied : new boolean[] {false, true}) {
            f = new Fixture(); f.scan(); f.enable();
            for (int tick = 0; tick < 40 && f.port.writes.isEmpty(); tick++) { f.runtime.tick(); }
            if (applied) { f.port.complete(); f.runtime.tick(); }
            f.port.current = null; f.port.complete(); f.runtime.tick();
            f.port.put(spare(), "external", 1); f.runtime.tick();
            check(f.runtime.phase() == TaskRuntime.Phase.BLOCKED && f.port.actions.size() == (applied ? 1 : 0)
                            && f.port.writes.size() == (applied ? 2 : 1),
                    "重新到站后真实库存变化仍须阻断，已执行的不再派发");
        }
    }
    private static void displacedBeforeFinish() {
        Fixture f = new Fixture(1, true); f.scan(); f.enable();
        for (int tick = 0; tick < 80 && f.port.actions.size() < 3; tick++) {
            if (f.port.delegate.writing != null) { f.port.complete(); }
            f.runtime.tick();
        }
        f.port.complete(); f.runtime.tick();
        f.port.current = null; f.port.hold = true; f.runtime.tick();
        check(f.runtime.phase() == TaskRuntime.Phase.APPROACHING && f.port.writes.size() == 6,
                "本地收尾前被推离，需重新到站核验");
        f.port.hold = false; f.drive();
        check(f.runtime.phase() == TaskRuntime.Phase.COMPLETED && f.port.writes.size() == 7 && f.port.actions.size() == 3,
                "重新到站后只保存一次收尾");
    }
    private static TaskConfiguration.Endpoint source() { return TaskRuntimeWorkbenchTest.source(); }
    private static TaskConfiguration.Endpoint spare() { return TaskConfiguration.Endpoint.block("world",0,0,4,0,"minecraft-chest",1,3,-1); }
    private static TaskConfiguration.Endpoint station() { return TaskConfiguration.Endpoint.block("world",0,1,4,0,"minecraft-workbench",1,0,-1); }
    private static TaskConfiguration.Endpoint deposit() { return TaskConfiguration.Endpoint.block("world",0,12,4,0,"minecraft-chest",1,5,-1); }
    private static List<String> grid() { List<String> result = new ArrayList<String>(Collections.nCopies(9,(String)null)); result.set(0,"ore");result.set(1,"ore");return result; }
    private static final class Fixture {
        final Port port = new Port(); final TaskRuntime runtime = new TaskRuntime(port);
        final int target;
        Fixture() { this(1,false); }
        Fixture(int target,boolean localDeposit) { this(target,localDeposit,false); }
        Fixture(int target,boolean localDeposit,boolean stationLast) {
            this.target=target;
            List<TaskConfiguration.Binding> b = new ArrayList<TaskConfiguration.Binding>();
            b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,source()));
            b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,spare()));
            if(!stationLast){addStation(b);}
            b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,localDeposit?localDeposit():deposit()));
            for(int i=0;i<36;i++){b.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,TaskRuntimeWorkbenchTest.bag(i)));}
            if(stationLast){addStation(b);}
            ExecutionPlan plan = ExecutionPlan.compile("tour",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",target,1,
                    Collections.singletonMap("ore",2L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            runtime.start(plan,new TaskConfiguration("world",1,b),"task","episode",ExecutionPlan.Mode.ONE_RECIPE);
        }
        void scan() { for(int i=0;i<50 && runtime.phase()!=TaskRuntime.Phase.BLOCKED;i++){runtime.tick();} }
        void enable() { runtime.enableAutomaticWorkbench("recipe","plate",target,1,Collections.singletonMap("ore",2L),grid(),station()); }
        void drive() { for(int i=0;i<400 && runtime.phase()!=TaskRuntime.Phase.BLOCKED && runtime.phase()!=TaskRuntime.Phase.COMPLETED;i++){
            if(port.delegate.writing!=null && !port.delegate.writing.isDone()){port.complete();}runtime.tick();} }
    }
    private static void addStation(List<TaskConfiguration.Binding> bindings){
        bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,station()));
        bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.OUTPUT,station()));
    }
    private static final class Port implements TaskRuntime.Ports {
        final TaskRuntimeWorkbenchTest.Fake delegate = new TaskRuntimeWorkbenchTest.Fake();
        final List<TaskRuntimeStore.Envelope> writes = delegate.writes;
        final List<String> actions = new ArrayList<String>();
        final List<Integer> actionVisits = new ArrayList<Integer>();
        String current, requested; boolean hold,changeOnSecondSourceRead; int sourceRead,visits,bagReads,externalReads,crafts;
        final Set<Integer> bagSeen = new HashSet<Integer>();
        Port(){put(spare(),null,0);put(deposit(),null,0);put(localDeposit(),null,0);}
        void put(TaskConfiguration.Endpoint e,String item,int count){delegate.put(e,item,count);}
        int count(TaskConfiguration.Endpoint e){return delegate.count(e);}
        void complete(){bagSeen.clear();delegate.complete();}
        public boolean prepareWorkspace(List<TaskConfiguration.Endpoint> endpoints,String episode){
            String target = null;
            for(TaskConfiguration.Endpoint e:endpoints){if(e.location==TaskConfiguration.Location.BLOCK){
                if(target!=null && !target.equals(e.physicalInventoryId())){throw new IllegalStateException("分离站点无共同触及点");} target=e.physicalInventoryId();}}
            if(target==null){return true;}
            if(hold){return false;} if(target.equals(current)){return true;}
            if(!target.equals(requested)){requested=target;return false;}
            current=target;requested=null;visits++;return true;
        }
        public void cancelMovement(){requested=null;}
        private void nearby(TaskConfiguration.Endpoint e){if(e.location==TaskConfiguration.Location.BLOCK && !e.physicalInventoryId().equals(current)){throw new AssertionError("远读或远校验 "+e.x);}}
        public TaskRuntime.Slot read(TaskConfiguration.Endpoint e){nearby(e);if(e.location==TaskConfiguration.Location.PLAYER){bagReads++;bagSeen.add(e.slot);}else{externalReads++;}
            if(changeOnSecondSourceRead && e.physicalSlotId().equals(source().physicalSlotId()) && ++sourceRead==2){put(source(),"ore",3);}
            return delegate.read(e);}
        public void validateWorkbench(TaskConfiguration.Endpoint e){nearby(e);delegate.validateWorkbench(e);}
        public Future<Void> write(TaskRuntimeStore.Envelope e){return delegate.write(e);}
        public TransferReceipt execute(TransferIntent i,String e,long s){nearby(i.source);nearby(i.target);check(bagSeen.size()==36,"派发前新读全背包");bagSeen.clear();actions.add(i.kind.name());actionVisits.add(visits);return delegate.execute(i,e,s);}
        public WorkbenchTransaction.Receipt craft(WorkbenchTransaction.Intent i,String e,long s){nearby(i.station);crafts++;check(bagSeen.size()==36,"加工前全背包新读");bagSeen.clear();actions.add("CRAFT");actionVisits.add(visits);return delegate.craft(i,e,s);}
    }
    private static TaskConfiguration.Endpoint localDeposit(){return TaskConfiguration.Endpoint.block("world",0,0,4,0,"minecraft-chest",1,5,-1);}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
