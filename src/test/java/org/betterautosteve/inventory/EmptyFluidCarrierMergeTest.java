package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;

/** 合堆只整理允许移动的同身份空载体，双槽真实写入逐次核验。 */
public final class EmptyFluidCarrierMergeTest {
    private static final Endpoint BAG=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001",NearbyInventoryAdapter.BACKPACK,1,0);
    private static int checks;
    private EmptyFluidCarrierMergeTest() { }
    public static void main(String[] args)throws Exception {
        ordinary();exclusions();capacity();callbacks();cancelAndPending();boundedInspection();previewFullBackpack();serialPendingIntegration();fullBackpackCleanup();
        System.out.println("EmptyFluidCarrierMergeTest: "+checks+" checks passed");
    }
    private static void previewFullBackpack()throws Exception {
        Fake fake=new Fake();
        for(int i=0;i<36;i++){fake.put(i,"other-"+i,1);}
        fake.put(1,"empty-a",62);fake.put(3,"empty-a",6);fake.put(5,"empty-a",15);
        fake.put(8,"empty-b",3);fake.put(11,"empty-b",13);
        fake.slots[8].limit=16;fake.slots[11].limit=16;
        fake.put(12,"empty-a",7);fake.put(13,"empty-a:other",2);
        fake.put(14,"filled",4);fake.put(15,"filled",6);
        List<Integer> reserved=reserved();reserved.set(12,1);
        EmptyFluidCarrierMerge merge=fake.merge();
        List<Stack> before=new ArrayList<>();
        for(NativeStack raw:fake.slots){before.add(new Stack(raw.identity,raw.count,raw.limit,64));}
        List<Stack> stale=new ArrayList<>(before);stale.set(9,new Stack("changed",1,64,64));
        check(merge.preview(BAG,reserved,stale)==null&&fake.writes==0,"任一槽已变化均拒绝旧快照试排");
        fake.failure=6;
        reject(()->merge.preview(BAG,reserved,before),"原生背包拒绝插入时不能预借合堆空间");
        fake.failure=5;
        reject(()->merge.preview(BAG,reserved,before),"原生权限回调改变其他槽时不能发布旧空间");
        fake.slots[9].count=1;fake.failure=0;
        check(fake.writes==0&&!merge.needsRescan(),"只读权限失败没有真实合堆动作或未知写入");
        List<Stack> projected=merge.preview(BAG,reserved,before);
        check(projected.get(1).count==64&&projected.get(3).count==19&&projected.get(5).count==0,
                "满背包试排按原顺序先部分合堆，再继续合到无动作");
        check(projected.get(8).count==16&&projected.get(11).count==0,"不同空载体独立合堆并遵守原生上限");
        check(fake.writes==0&&fake.slots[1].count==62&&fake.slots[5].count==15&&before.get(5).count==15,
                "只读试排不写原生背包或传入快照");
        for(int i:new int[]{12,13,14,15}){check(before.get(i).sameValue(projected.get(i)),"保留私人物、异NBT及液体："+i);}
        EmptyFluidCarrierMerge.Request request=merge.prepare(BAG,reserved);
        check(request.sourceSlot==3&&request.targetSlot==1&&request.count==2,"正式写入仍从第一对单独准备");
        check(merge.preview(BAG,reserved,before).get(5).count==0&&fake.writes==0,"预览不覆盖已准备的请求");
        check(merge.execute(request,data->{fake.persisted=true;}).confirmed&&fake.writes==2&&fake.slots[3].count==4,
                "预览后原请求仍能按真实写前和回执执行且仅一对");
        EmptyFluidCarrierMerge.Request next=merge.prepare(BAG,reserved);
        check(!merge.execute(next,data->{throw new IllegalStateException("未确认");}).confirmed,"构造真实未确认合堆");
        reject(()->merge.preview(BAG,reserved,before),"UNKNOWN 不允许试排下一轮");
        check(fake.writes==2&&merge.needsRescan(),"拒绝试排未清 UNKNOWN 或补写");
    }
    private static void ordinary()throws Exception {
        Fake fake=new Fake();fake.put(2,"empty-a",4);fake.put(7,"empty-a",5);fake.put(9,"private",1);
        EmptyFluidCarrierMerge merge=fake.merge();EmptyFluidCarrierMerge.Request request=merge.prepare(BAG,reserved());
        check(request.sourceSlot==7&&request.targetSlot==2&&request.count==5,"低槽同身份空载体优先接收后槽，规划一对");
        check(fake.writes==0,"规划零真实写入");
        EmptyFluidCarrierMerge.Result result=merge.execute(request,data->{check(data.equals(request.toData()),"每次持久核验完整请求");fake.persisted=true;});
        check(result.confirmed&&fake.slots[7]==null&&fake.slots[2].count==9&&fake.slots[9].count==1,"两槽守恒，其它物品不动");
        check(result.evidence.get("before") instanceof List<?> &&result.evidence.get("after") instanceof List<?>,"结果保存完整前后背包证据");
        reject(()->merge.execute(request,data->{}),"同请求确认后禁止重发");
        check(fake.writes==2&&merge.prepare(BAG,reserved())==null,"仅两次setter，合并完无新动作");
    }
    private static void exclusions()throws Exception {
        for(int scenario=0;scenario<6;scenario++){
            Fake fake=new Fake();fake.put(2,"empty-a",1);fake.put(7,"empty-a",1);List<Integer> reserved=reserved();
            if(scenario==0){reserved.set(2,1);}
            if(scenario==1){fake.put(7,"empty-a:other-nbt",1);}
            if(scenario==2){fake.put(7,"empty-b",1);}
            if(scenario==3){fake.slots[2].empty=false;fake.slots[7].empty=false;}
            if(scenario==4){fake.slots[2].stackable=false;}
            if(scenario==5){fake.slots[2].limit=1;fake.slots[7].limit=1;}
            check(fake.merge().prepare(BAG,reserved)==null&&fake.writes==0,"私人物、NBT不同、不同类型、余液、原生不可堆叠及上限1不动："+scenario);
        }
    }
    private static void capacity()throws Exception {
        Fake fake=new Fake();fake.put(2,"empty-a",15);fake.put(7,"empty-a",10);fake.slots[2].limit=16;fake.slots[7].limit=16;
        EmptyFluidCarrierMerge merge=fake.merge();EmptyFluidCarrierMerge.Request request=merge.prepare(BAG,reserved());
        check(request.count==1,"按原生堆叠上限只合一件");
        check(merge.execute(request,data->{fake.persisted=true;}).confirmed&&fake.slots[2].count==16&&fake.slots[7].count==9,"部分合堆不溢出");
    }
    private static void callbacks()throws Exception {
        for(int failure=1;failure<=6;failure++){
            Fake fake=new Fake();fake.put(2,"empty-a",2);fake.put(7,"empty-a",3);fake.put(9,"private",1);
            EmptyFluidCarrierMerge merge=fake.merge();EmptyFluidCarrierMerge.Request request=merge.prepare(BAG,reserved());fake.failure=failure;
            EmptyFluidCarrierMerge.Result result=merge.execute(request,data->{fake.persisted=true;});
            check(!result.confirmed&&merge.needsRescan(),"setter或末权限回调异常进入UNKNOWN："+failure);
            check(fake.writes<=1,"首setter异常后不继续写第二槽："+failure);
            int writes=fake.writes;reject(()->merge.execute(request,data->{}),"UNKNOWN同动作不重发");
            check(fake.writes==writes,"UNKNOWN重发零写："+failure);
        }
        Fake stale=new Fake();stale.put(2,"empty-a",2);stale.put(7,"empty-a",3);EmptyFluidCarrierMerge merge=stale.merge();
        EmptyFluidCarrierMerge.Request request=merge.prepare(BAG,reserved());stale.put(8,"unrelated",1);
        EmptyFluidCarrierMerge.Result refreshed=merge.execute(request,data->{stale.persisted=true;});
        check(refreshed.confirmed&&stale.writes==2&&stale.slots[2].count==5&&stale.slots[7]==null
                &&"unrelated".equals(stale.slots[8].identity),"合堆等待中新增的无关物品保持原样");
        check(request.toData().equals(refreshed.evidence.get("request"))&&refreshed.evidence.get("operationBefore") instanceof List<?>
                &&((List<?>)refreshed.evidence.get("operationBefore")).get(8).equals(((List<?>)refreshed.evidence.get("after")).get(8)),
                "落盘请求不改，以真实写入前后背包核实未移动槽");
        for(int changed:new int[]{2,7,9}){
            Fake f=new Fake();f.put(2,"empty-a",2);f.put(7,"empty-a",3);f.put(9,"private",1);
            List<Integer> counts=reserved();counts.set(9,1);
            EmptyFluidCarrierMerge unit=f.merge();EmptyFluidCarrierMerge.Request before=unit.prepare(BAG,counts);
            f.slots[changed].count++;
            try{unit.execute(before,data->f.persisted=true);throw new AssertionError("相关槽变化不得使用旧合堆请求");}
            catch(GenericInventoryPort.BackpackChangedException expected){check(f.writes==0&&!unit.needsRescan(),"确认未写的合堆允许重查");}
            reject(()->unit.execute(before,data->{}),"未执行的旧合堆也不能重放");
            check(unit.prepare(BAG,counts)!=null,"允许重新按实物计划");
        }
        Fake callback=new Fake();callback.put(2,"empty-a",2);callback.put(7,"empty-a",3);
        EmptyFluidCarrierMerge guarded=callback.merge();EmptyFluidCarrierMerge.Request prepared=guarded.prepare(BAG,reserved());
        check(!guarded.execute(prepared,data->{callback.persisted=true;callback.put(10,"in-callback",1);}).confirmed
                &&callback.writes==0&&guarded.needsRescan(),"首次持久许可回调也不能改变任何槽");
        Fake partial=new Fake();partial.put(2,"empty-a",2);partial.put(7,"empty-a",3);
        EmptyFluidCarrierMerge interrupted=partial.merge();EmptyFluidCarrierMerge.Request attempt=interrupted.prepare(BAG,reserved());
        partial.put(8,"new",1);
        check(!interrupted.execute(attempt,data->{partial.persisted=true;if(partial.writes>0){throw new GenericInventoryPort.BackpackChangedException();}}).confirmed
                &&partial.writes==1&&interrupted.needsRescan(),"刷新后首写异常仍为未知且不得重试");
    }
    private static void cancelAndPending()throws Exception {
        Fake fake=new Fake();fake.put(2,"empty-a",1);fake.put(7,"empty-a",1);EmptyFluidCarrierMerge merge=fake.merge();
        EmptyFluidCarrierMerge.Request request=merge.prepare(BAG,reserved());merge.discard();
        reject(()->merge.execute(request,data->{}),"取消后旧请求不可派发");check(fake.writes==0,"取消无真实写入");
        Fake missing=new Fake();missing.put(2,"empty-a",1);missing.put(7,"empty-a",1);EmptyFluidCarrierMerge pending=missing.merge();
        EmptyFluidCarrierMerge.Request next=pending.prepare(BAG,reserved());
        check(!pending.execute(next,data->{throw new IllegalStateException("未落盘");}).confirmed&&missing.writes==0,"未确认完整pending时零写");
    }
    private static void boundedInspection()throws Exception {
        Fake single=new Fake();single.put(2,"empty-a",1);single.put(9,"private",1);
        check(single.merge().prepare(BAG,reserved())==null&&single.inspections==0,"无同身份配对时零载体接口查询");
        Fake many=new Fake();many.put(2,"empty-a",1);many.put(7,"empty-a",2);many.put(8,"empty-b",3);many.put(10,"empty-b",4);
        EmptyFluidCarrierMerge merge=many.merge();EmptyFluidCarrierMerge.Request request=merge.prepare(BAG,reserved());
        check(many.inspections==2,"每次只检查当前可合堆的一对，未遍历其它载体注册能力");
        reject(()->merge.prepare(BAG,reserved()),"未完成动作不得覆盖当前请求");
        check(merge.execute(request,data->{many.persisted=true;}).confirmed&&many.slots[8].count==3&&many.slots[10].count==4,
                "一份动作只整理一对，其它类型留下一次处理");
        EmptyFluidCarrierMerge.Request next=merge.prepare(BAG,reserved());
        check(next!=null&&next.targetSlot==8&&next.sourceSlot==10&&next.count==4,"再次扫描可独立整理另一种空载体");
        check(merge.execute(next,data->{many.persisted=true;}).confirmed&&many.slots[8].count==7,"所有类型空载体都可分动作整理");
    }
    private static void serialPendingIntegration()throws Exception {
        SerialFixture fixture=new SerialFixture();
        check("BUSY".equals(fixture.step())&&fixture.fake.writes==0,"串行合堆先写请求，尚未确认时零setter");
        for(int tick=0;tick<5;tick++){check("BUSY".equals(fixture.step()),"请求落盘等待期间不得确认注液节点");}
        check(fixture.fake.writes==0,"写前Future未完成期间全部空载体留原槽");
        fixture.file.complete(null);
        check("BUSY".equals(fixture.step())&&fixture.fake.writes==2,"首对请求确认后执行真实双槽合堆，仍等待结果持久确认");
        for(int tick=0;tick<5;tick++){check("BUSY".equals(fixture.step()),"结果Future未完成时不得推进下一对或下游输入");}
        check(fixture.fake.slots[8].count==3&&fixture.fake.slots[10].count==4&&fixture.fake.writes==2,
                "首对回执未确认，第二类型空载体保持原槽");
        fixture.file.complete(null);
        check("BUSY".equals(fixture.step()),"首对确认先结束当前动作，不提前确认注液量");
        check("BUSY".equals(fixture.step())&&fixture.fake.writes==2,"下一对独立写前记录，不能在同tick循环整理全部背包");
        fixture.file.complete(null);
        check("BUSY".equals(fixture.step())&&fixture.fake.writes==4,"第二对也经过真实merger执行");
        fixture.file.complete(null);
        check("BUSY".equals(fixture.step()),"第二对回执完成后先结束动作");
        check("VERIFIED".equals(fixture.step())&&fixture.progressCount==1000L,
                "所有空载体合堆确认且再扫无配对后，才确认原注液1000mB允许Run推进");
        check(fixture.journals==4&&fixture.fake.slots[2].count==3&&fixture.fake.slots[8].count==7,
                "两对各一份写前和回执，物品真实合堆守恒");

        SerialFixture changed=new SerialFixture();changed.step();
        Object first=changed.durable.get("action");
        changed.fake.put(2,"picked-up",1);
        changed.file.complete(null);changed.step();
        Map<?,?> receipt=(Map<?,?>)changed.durable.get("receipt");
        check("NOT_APPLIED".equals(receipt.get("status"))&&first.equals(receipt.get("request"))&&changed.fake.writes==0,
                "合堆目标占用须给原请求记录未执行");
        for(int tick=0;tick<4;tick++){changed.step();}
        check(changed.journals==2&&changed.fake.writes==0,"未执行回执等待中不提前重选");
        changed.file.complete(null);changed.step();changed.step();
        check(changed.journals==3&&changed.fake.writes==0,"落盘后才为另一对空容器单独记账");
        changed.file.complete(null);changed.step();changed.file.complete(null);changed.step();
        check("VERIFIED".equals(changed.step())&&changed.progressCount==1000L&&changed.fake.writes==2
                &&changed.fake.slots[8].count==7&&changed.fake.slots[7].count==2
                &&"picked-up".equals(changed.fake.slots[2].identity),"重选不覆盖新物，原注液仅记一次");
        SerialFixture cancelled=new SerialFixture();cancelled.step();cancelled.discard();cancelled.file.complete(null);
        java.lang.reflect.Method service=cancelled.port.getClass().getDeclaredMethod("servicePending",boolean.class);service.setAccessible(true);
        check(Boolean.TRUE.equals(service.invoke(cancelled.port,false))&&cancelled.fake.writes==0,"停止丢弃串行pending，迟到文件确认不派发旧合堆");
        reject(()->cancelled.step(),"停止后串行端口不能再次处理旧注液合堆");

        SerialFixture unknown=new SerialFixture();unknown.step();unknown.file.complete(null);unknown.fake.failure=1;
        reject(()->unknown.step(),"真实合堆首setter回调异常由串行端口保留UNKNOWN");
        int writes=unknown.fake.writes;reject(()->unknown.step(),"UNKNOWN串行pending禁止重发");
        check(writes==1&&unknown.fake.writes==writes&&unknown.journals==1,"UNKNOWN不补写下一槽、不伪造确认回执、不重发");
    }
    private static final class SerialFixture {
        final Fake fake=new Fake();final SerialRouteRun.Ports port;final SerialRoute.Node node;
        final Path journal;
        CompletableFuture<Void> file;
        Map<String,Object> durable;
        int journals;long progressCount;
        @SuppressWarnings("unchecked")
        SerialFixture()throws Exception {
            fake.put(2,"empty-a",1);fake.put(7,"empty-a",2);fake.put(8,"empty-b",3);fake.put(10,"empty-b",4);
            fake.put(9,"private",1);EmptyFluidCarrierMerge merger=fake.merge();
            journal=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/empty-carrier-merge")),"wal-").resolve("serial.json");
            Class<?> accessType=Class.forName("org.betterautosteve.client.SerialRouteWorldPort$Access");
            Object access=Proxy.newProxyInstance(accessType.getClassLoader(),new Class<?>[]{accessType},(proxy,method,args)->{
                if("requireBackpackCurrent".equals(method.getName())){return null;}
                if("discardReads".equals(method.getName())||"discardGoalRead".equals(method.getName())){return null;}
                if("emptyCarrierMerge".equals(method.getName())){return merger;}
                // 满包预整理用例从注液前进入，先按当前协议核对已到站的空输入罐。
                if("reach".equals(method.getName())){return true;}
                if("pollInputCleanupTank".equals(method.getName())){return new GenericFluidPort.Tank(null,null,0,4000);}
                if("backpack".equals(method.getName())||"pollBackpack".equals(method.getName())){
                    List<org.betterautosteve.task.WorkbenchTransaction.Stack> bag=new ArrayList<>();
                    for(NativeStack stack:fake.slots){bag.add(stack==null?new org.betterautosteve.task.WorkbenchTransaction.Stack(null,0,64,64)
                            :new org.betterautosteve.task.WorkbenchTransaction.Stack(stack.identity,stack.count,stack.limit,64));}
                    return bag;
                }
                if("journal".equals(method.getName())){
                    durable=(Map<String,Object>)args[0];SerialRuntimeJournal.write(journal,"world",durable);journals++;
                    file=new CompletableFuture<Void>();return file;
                }
                throw new AssertionError("注液边界后非预期物流调用："+method.getName());
            });
            node=new SerialRoute.Node("fluid-input",SerialRoute.Kind.FLUID_INPUT,"5:water:null",1000,null,
                    new GenericFluidPort.Address("world",0,1,4,0,1));
            SerialRoute route=new SerialRoute("world",BAG.playerUuid,0,Collections.singletonList(node));
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("tree",Collections.singletonList(recipe),Collections.singletonList(0));
            Class<?> portType=Class.forName("org.betterautosteve.client.SerialRouteWorldPort");
            java.lang.reflect.Constructor<?> constructor=portType.getDeclaredConstructor(accessType,LongSupplier.class,SerialRoute.class,
                    ExecutionPlan.class,String.class,Class.forName("org.betterautosteve.client.StationBindings"));
            constructor.setAccessible(true);port=(SerialRouteRun.Ports)constructor.newInstance(access,(LongSupplier)()->1L,route,plan,"episode",null);
            // 从真实注液已确认、待返还空容器整理的边界切入，后续合堆完全经过产品端口和真实merger。
            set("nodeId",node.id);set("mergeNeeded",true);set("inputAfterMerge",1000L);
            fake.beforeWrite=()->{
                check(file.isDone()&&durable.get("action") instanceof Map<?,?>,"串行setter前对应写前Future已完成");
                Map<?,?> action=(Map<?,?>)durable.get("action");
                Field prepared=EmptyFluidCarrierMerge.class.getDeclaredField("prepared");prepared.setAccessible(true);
                EmptyFluidCarrierMerge.Request active=(EmptyFluidCarrierMerge.Request)prepared.get(merger);
                check(action.equals(active.toData())&&SerialRuntimeJournal.needsReview(journal,"world"),
                        "真实文件保留当前合堆完整写前记录");
            };
        }
        private void set(String name,Object value)throws Exception {Field field=port.getClass().getDeclaredField(name);field.setAccessible(true);field.set(port,value);}
        String step()throws Exception {
            SerialRouteRun.Progress progress=port.step(node,1000);
            Field kind=progress.getClass().getDeclaredField("kind"),count=progress.getClass().getDeclaredField("count");
            kind.setAccessible(true);count.setAccessible(true);progressCount=count.getLong(progress);return String.valueOf(kind.get(progress));
        }
        void discard()throws Exception {java.lang.reflect.Method method=port.getClass().getDeclaredMethod("discard");method.setAccessible(true);method.invoke(port);}
    }
    private static void fullBackpackCleanup()throws Exception {
        SerialFixture fixture=new SerialFixture();
        for(int slot=0;slot<36;slot++){fixture.fake.put(slot,"ordinary-"+slot,1);}
        fixture.fake.put(2,"empty-a",4);fixture.fake.put(7,"empty-a",5);fixture.fake.put(12,"filled-water",32);
        fixture.set("mergeNeeded",false);fixture.set("inputAfterMerge",0L);
        check("BUSY".equals(fixture.step())&&fixture.journals==0&&fixture.fake.writes==0,
                "满包注液入口先触发空载体整理，尚未注液或派发合堆");
        check("BUSY".equals(fixture.step())&&fixture.journals==1,"满包先给真实合堆请求写前记录");
        fixture.file.complete(null);
        check("BUSY".equals(fixture.step())&&fixture.fake.writes==2&&fixture.fake.slots[7]==null,
                "满包同种空容器合并腾出一格，满载容器仍未使用");
        fixture.file.complete(null);check("BUSY".equals(fixture.step()),"整理回执确认前不假称注液完成");
        check("BUSY".equals(fixture.step())&&fixture.progressCount==0,"预整理完成返回BUSY，不能VERIFIED零mB推进输入节点");
        Field amount=fixture.port.getClass().getDeclaredField("inputAfterMerge");amount.setAccessible(true);
        Field remembered=fixture.port.getClass().getDeclaredField("inputMergedBag");remembered.setAccessible(true);
        check(amount.getLong(fixture.port)==0&&remembered.get(fixture.port) instanceof List<?>
                &&fixture.fake.slots[2].count==9&&fixture.fake.slots[12].count==32&&fixture.journals==2,
                "只保存整理后背包基线，原32件满载物和全部普通物品保持，不虚构注液或其它物流");
    }
    private interface Action { void run()throws Exception; }
    private static void reject(Action action,String message)throws Exception {try{action.run();throw new AssertionError(message);}catch(IllegalStateException expected){checks++;}}
    private static List<Integer> reserved(){return new ArrayList<Integer>(Collections.nCopies(36,0));}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
    public static EmptyFluidCarrierMerge forBag(List<Stack> before){
        Fake fake=new Fake();
        for(int i=0;i<36;i++){
            Stack stack=before.get(i);
            if(stack.count>0){fake.put(i,stack.item,stack.count);fake.slots[i].limit=stack.stackLimit;}
        }
        return fake.merge();
    }
    private static final class NativeStack {
        final String identity;int count,limit=64;boolean empty,stackable=true;
        NativeStack(String identity,int count){this.identity=identity;this.count=count;empty=identity.startsWith("empty-");}
        NativeStack copy(int amount){NativeStack result=new NativeStack(identity,amount);result.limit=limit;result.empty=empty;result.stackable=stackable;return result;}
    }
    private static final class Fake implements GenericInventoryPort.Access,EmptyFluidCarrierMerge.Context {
        NativeStack[] slots=new NativeStack[36];final Object inventory=new Object();int writes,failure,inspections;boolean persisted;
        Action beforeWrite;
        EmptyFluidCarrierMerge merge(){return new EmptyFluidCarrierMerge(new GenericInventoryPort(this,"world"),this,"world");}
        void put(int slot,String identity,int count){slots[slot]=new NativeStack(identity,count);}
        @Override public long nanoTime(){return 0;}
        @Override public Object resolve(Endpoint endpoint){return inventory;}
        @Override public int size(Object ignored){return 36;}
        @Override public int limit(Object ignored){return 64;}
        @Override public int[] accessible(Object ignored,int side,int size){int[] result=new int[36];for(int i=0;i<36;i++){result[i]=i;}return result;}
        @Override public Object stack(Object ignored,int slot){return slots[slot];}
        @Override public GenericInventoryPort.Value describe(Object raw,int limit){NativeStack stack=(NativeStack)raw;return stack==null?new GenericInventoryPort.Value(null,0,64,limit):new GenericInventoryPort.Value(stack.identity,stack.count,stack.limit,limit);}
        @Override public Object freeze(Object raw){return raw==null?null:new Object[]{raw,describe(raw,64)};}
        @Override public boolean stable(Object guard){if(guard==null){return true;}Object[] state=(Object[])guard;return state[1].equals(describe(state[0],64));}
        @Override public Object copy(Object raw,int count){return ((NativeStack)raw).copy(count);}
        @Override public boolean extractAllowed(Object ignored,Endpoint endpoint,Object stack){return true;}
        @Override public boolean insertAllowed(Object ignored,Endpoint endpoint,Object stack){if(failure==5){slots[9].count++;}return failure!=6;}
        @Override public Object decr(Object ignored,int slot,int count){throw new AssertionError("合堆必须复制后setter，不使用原栈递减");}
        @Override public void put(Object ignored,int slot,Object raw)throws ReflectiveOperationException {
            if(beforeWrite!=null){try{beforeWrite.run();}catch(ReflectiveOperationException error){throw error;}catch(Exception error){throw new ReflectiveOperationException(error);}}
            else{check(persisted,"setter前完整请求已落盘");}
            writes++;NativeStack removed=slots[slot];slots[slot]=(NativeStack)raw;
            if(failure==1){put(9,"callback-private",1);}
            if(failure==2){put(2,"callback-target",1);}
            if(failure==3){slots=slots.clone();}
            if(failure==4){removed.count++;}
        }
        @Override public void dirty(Object ignored){ }
        @Override public Object[] contents(Object ignored){return slots;}
        @Override public boolean empty(Object unit){inspections++;return ((NativeStack)unit).empty;}
        @Override public boolean stackable(Object unit){return ((NativeStack)unit).stackable;}
    }
}
