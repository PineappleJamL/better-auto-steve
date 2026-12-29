package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 图形路线的真实回执协议测试；端口为假实现，不证明机器加工或实机兼容。 */
public final class FluidGraphRuntimeTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private FluidGraphRuntimeTest() { }
    public static void main(String[] args)throws Exception {
        chainRecovery();sourceGraph();join();fork();unknown();refreshConfiguration();stackedMaterials();partialDependentProduct();
        System.out.println("FluidGraphRuntimeTest: "+checks+" checks passed");
    }
    private static void chainRecovery(){
        Fixture f=new Fixture(Arrays.asList(node(0,WATER,1000,Collections.emptyMap()),node(1,STEAM,1000,Collections.singletonMap(WATER,1000L),0),node(2,"item",1,Collections.singletonMap(STEAM,1000L),1)),Collections.singletonList(2),true,false);
        Port p=new Port(f);TaskRuntime r=start(f,p);
        check(r.canReplanAtBoundary(),"没有投入或载体的空白流体批允许归档后重开");
        move(r,f.port(0,Role.OUTPUT,WATER),0);
        check(!new TaskRuntime(p).restoreBoundaryForReplan(p.last,"world","boundary",ExecutionPlan.Mode.ONE_RECIPE),"持久流体批禁止物品边界归档");
        finish(r);move(r,f.port(1,Role.INPUT,WATER),0);
        TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","restored",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);
        check(p.moves==2&&"empty".equals(p.read(bag(0)).item),"confirmed恢复不重复收液或投液");
        move(restored,f.port(1,Role.OUTPUT,STEAM),0);finish(restored);move(restored,f.port(2,Role.INPUT,STEAM),0);collectItem(restored,p,f,2,4);finish(restored);
        check(restored.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==4&&p.items==1,"scoped三节点water到steam到item依原计划完成");
        check(p.last.restore("world").plan.sameTreeAndScope(f.plan)&&p.last.restore("world").productCarriers().isEmpty(),"完整树范围及流体消耗恢复一致");
    }
    private static void sourceGraph(){
        Fixture f=new Fixture(Arrays.asList(node(0,WATER,1000,Collections.singletonMap(STEAM,1000L)),node(1,"item",1,Collections.singletonMap(WATER,1000L),0)),Collections.singletonList(1),false,true);
        Port p=new Port(f);TaskRuntime r=start(f,p);
        move(r,f.port(0,Role.SOURCE,STEAM),0);
        TaskRuntime restored=new TaskRuntime(p);restored.restore(p.last,"world","source-recovery",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);
        move(restored,f.port(0,Role.INPUT,STEAM),0);move(restored,f.port(0,Role.OUTPUT,WATER),0);finish(restored);
        move(restored,f.port(1,Role.INPUT,WATER),0);collectItem(restored,p,f,1,4);finish(restored);
        check(restored.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==4,"SOURCE取液与两节点产物耗用可联合恢复");
    }
    private static void join(){
        Map<String,Long> inputs=new LinkedHashMap<String,Long>();inputs.put(WATER,1000L);inputs.put(STEAM,1000L);
        Fixture f=new Fixture(Arrays.asList(node(0,WATER,1000,Collections.emptyMap()),node(1,STEAM,1000,Collections.emptyMap()),node(2,"item",1,inputs,0,1)),Collections.singletonList(2),false,false);
        Port p=new Port(f);TaskRuntime r=start(f,p);move(r,f.port(0,Role.OUTPUT,WATER),0);finish(r);move(r,f.port(1,Role.OUTPUT,STEAM),1);finish(r);
        move(r,f.port(2,Role.INPUT,WATER),0);move(r,f.port(2,Role.INPUT,STEAM),1);collectItem(r,p,f,2,4);finish(r);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==4&&p.last.restore("world").productCarriers().isEmpty(),"join仅消费两个真实依赖产物并分别释放容器");
    }
    private static void fork(){
        Fixture f=new Fixture(Arrays.asList(node(0,WATER,2000,Collections.emptyMap()),node(1,"item1",1,Collections.singletonMap(WATER,1000L),0),node(2,"item2",1,Collections.singletonMap(WATER,1000L),0)),Arrays.asList(1,2),false,false);
        Port p=new Port(f);TaskRuntime r=start(f,p);move(r,f.port(0,Role.OUTPUT,WATER),0);finish(r);move(r,f.port(0,Role.OUTPUT,WATER),1);finish(r);
        move(r,f.port(1,Role.INPUT,WATER),0);collectItem(r,p,f,1,4);finish(r);
        check(p.last.restore("world").productCarriers().containsKey(1),"fork第一分支不会释放另一分支尚未消费产物");
        move(r,f.port(2,Role.INPUT,WATER),1);collectItem(r,p,f,2,5);finish(r);
        check(r.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==4&&p.items==2,"fork两分支分别使用已确认满桶，不重复收液");
    }
    private static void unknown(){
        Fixture f=new Fixture(Arrays.asList(node(0,WATER,1000,Collections.emptyMap()),node(1,STEAM,1000,Collections.singletonMap(WATER,1000L),0),node(2,"item",1,Collections.singletonMap(STEAM,1000L),1)),Collections.singletonList(2),true,false);
        Port p=new Port(f);TaskRuntime r=start(f,p);move(r,f.port(0,Role.OUTPUT,WATER),0);finish(r);
        p.unknown=true;r.transferFluid(f.port(1,Role.INPUT,WATER),0,1000);tick(r,35);
        check(p.last.pendingFluid!=null&&p.last.pendingFluidResult!=null,"unknown保留原联合pending与部分效果证据");
        TaskRuntime restored=new TaskRuntime(p);restored.restore(p.last,"world","unknown",ExecutionPlan.Mode.ONE_RECIPE);tick(restored,70);
        check(p.moves==2&&restored.phase()==TaskRuntime.Phase.BLOCKED,"unknown跨重启不重发或补足流体");
    }
    private static void refreshConfiguration(){
        Fixture f=new Fixture(Collections.singletonList(node(0,"item",1,Collections.singletonMap(STEAM,1000L))),Collections.singletonList(0),true,false);
        Port p=new Port(f);TaskRuntime original=start(f,p);original.enableAutomaticLogistics();settle(original);
        TaskRuntimeStore.Envelope saved=p.last;
        List<FluidBinding> bindings=new ArrayList<FluidBinding>(f.config.fluidBindings);
        FluidBinding source=Fixture.binding(0,Role.SOURCE,STEAM,20);bindings.add(source);p.amounts.put(20,1000);
        TaskConfiguration next=new TaskConfiguration("world",2,f.config.bindings,bindings).withBackpackOutput();
        TaskRuntimeStore.Envelope refreshed=TaskRuntimeStore.refreshUnstartedFluidConfiguration(saved,f.plan,next,Collections.emptyList());
        check(refreshed.restore("world").backpackFluidSources(),"零动作旧图可接入新SOURCE");
        check(refreshed.session.get("taskId").equals(saved.session.get("taskId"))
                &&refreshed.session.get("generation").equals(saved.session.get("generation"))
                &&refreshed.session.get("batches").equals(saved.session.get("batches"))
                &&refreshed.initialBackpack.equals(saved.initialBackpack)&&refreshed.privateReserved.equals(saved.privateReserved),"刷新保原任务批次代次和私人基线");
        rejectRefresh(()->TaskRuntimeStore.refreshUnstartedFluidConfiguration(saved,f.plan,f.config,Collections.emptyList()),"同修订不得替换");
        TaskRuntime restored=new TaskRuntime(p);restored.restore(refreshed,"world","refresh",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);
        restored.verifyLogisticsContinuation(f.plan,next,Collections.emptyList());
        // 新配置须先落完整检查点，尚未完成写入时不能开始取液。
        restored.enableAutomaticLogistics();check(restored.phase()==TaskRuntime.Phase.WRITE_CHECKPOINT,"刷新后仍先持久完整配置");settle(restored);
        check(p.last.configuration.bindingRevision==2&&Boolean.TRUE.equals(p.last.session.get("graphSources")),"新SOURCE权限与会话联合落盘");
        p.put(bag(0),"steam-cell",1);restored.recheckUnstartedFluidBackpack();scanAfterBackpackChange(restored);
        move(restored,f.port(0,Role.INPUT,STEAM),0);
        rejectRefresh(()->TaskRuntimeStore.refreshUnstartedFluidConfiguration(p.last,f.plan,
                new TaskConfiguration("world",3,next.bindings,next.fluidBindings).withBackpackOutput(),Collections.emptyList()),"已取液不可刷新");
        check(p.moves==1&&!p.last.restore("world").records().isEmpty(),"拒刷新保真实已投流体记录");
        Fixture unknownFixture=new Fixture(Collections.singletonList(node(0,WATER,1000,Collections.emptyMap())),Collections.singletonList(0),true,false);
        Port unknownPort=new Port(unknownFixture);TaskRuntime unknown=start(unknownFixture,unknownPort);unknownPort.unknown=true;
        unknown.transferFluid(unknownFixture.port(0,Role.OUTPUT,WATER),0,1000);tick(unknown,35);
        rejectRefresh(()->TaskRuntimeStore.refreshUnstartedFluidConfiguration(unknownPort.last,unknownFixture.plan,
                new TaskConfiguration("world",2,unknownFixture.config.bindings,unknownFixture.config.fluidBindings).withBackpackOutput(),Collections.emptyList()),"UNKNOWN禁止刷新");
    }
    private static void scanAfterBackpackChange(TaskRuntime runtime){runtime.recheckConfiguredTask("world");scan(runtime);}
    private static void stackedMaterials(){
        for(String result:new String[]{"empty","water-half",null}){
            int amount="water-half".equals(result)?500:1000;
            Fixture f=new Fixture(Collections.singletonList(node(0,"item",1,Collections.singletonMap(WATER,(long)amount))),Collections.singletonList(0),true,false);
            Port p=new Port(f);p.schemaTwo=true;p.transformed=result;p.put(bag(0),"water-cell",3);
            TaskRuntime r=start(f,p);r.transferFluid(f.port(0,Role.INPUT,WATER),0,amount);
            check(r.phase()==TaskRuntime.Phase.WRITE_PENDING&&p.moves==0,"堆叠投入先建立联合pending，未先拆栈或注液");
            settle(r);
            check(p.last.fluidReceipts.size()==1&&p.last.fluidReceipts.get(0).request.schemaVersion==2
                    &&p.last.fluidReceipts.get(0).request.sourceSlot==0&&p.last.fluidReceipts.get(0).request.carrierSlot==4,
                    "原堆与结果槽由同一第二版联合回执记录");
            check(p.read(bag(0)).count==2&&"water-cell".equals(p.read(bag(0)).item)
                    &&java.util.Objects.equals(result,p.read(bag(4)).item)&&p.read(bag(4)).count==(result==null?0:1),
                    "取用一件保留剩余堆，余液、空容器或真实消耗按原结果保存");
            check(p.amounts.get(f.port(0,Role.INPUT,WATER).address.x)==amount,"机器只得到本配方需要的精确mB");
            TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","stacked-recovery",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);
            check(p.moves==1&&p.read(bag(0)).count==2,"重启后不重复拆栈、返还或投液");
            collectItem(restored,p,f,0,result==null?4:5);finish(restored);
            check(restored.phase()==TaskRuntime.Phase.COMPLETED&&p.moves==1,"堆叠、部分和消耗型材料均按原目标完成");
        }
        Fixture f=new Fixture(Collections.singletonList(node(0,"item",1,Collections.singletonMap(WATER,1000L))),Collections.singletonList(0),true,false);
        Port p=new Port(f);p.schemaTwo=true;p.put(bag(0),"water-cell",3);p.unknown=true;
        TaskRuntime r=start(f,p);r.transferFluid(f.port(0,Role.INPUT,WATER),0,1000);tick(r,35);
        check(p.last.pendingFluid!=null&&p.last.pendingFluidResult!=null&&p.last.pendingFluid.sourceSlot==0
                &&p.last.pendingFluid.carrierSlot==4,"堆叠半写UNKNOWN保留两槽及罐体的原在途证据");
        TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","stacked-unknown",ExecutionPlan.Mode.ONE_RECIPE);tick(restored,60);
        check(restored.phase()==TaskRuntime.Phase.BLOCKED&&p.moves==1,"堆叠UNKNOWN重启不重发或猜测空容器");
        Fixture automaticFixture=new Fixture(Collections.singletonList(node(0,"item",1,Collections.singletonMap(WATER,500L))),Collections.singletonList(0),true,false);
        Port automaticPort=new Port(automaticFixture);automaticPort.schemaTwo=true;automaticPort.transformed="water-half";automaticPort.put(bag(0),"water-cell",32);
        TaskRuntime automatic=start(automaticFixture,automaticPort);automatic.enableAutomaticLogistics();tick(automatic,90);
        check(automaticPort.moves==1&&automaticPort.read(bag(0)).count==31&&"water-half".equals(automaticPort.read(bag(4)).item),
                "自动调度识别整叠32件并只投入500mB，余31件与半满容器保留");
        check(automaticPort.items==0&&automaticPort.last.pendingFluid==null,"投料后等待实际产物，不重复投入或虚构收货");
    }
    private static void partialDependentProduct(){
        Fixture f=new Fixture(Arrays.asList(node(0,WATER,1000,Collections.emptyMap()),
                node(1,"first",1,Collections.singletonMap(WATER,500L),0),node(2,"second",1,Collections.singletonMap(WATER,500L),0)),Arrays.asList(1,2),true,false);
        Port p=new Port(f);p.schemaTwo=true;p.partialProducts=true;TaskRuntime r=start(f,p);
        move(r,f.port(0,Role.OUTPUT,WATER),0);finish(r);r.enableAutomaticLogistics();tick(r,90);
        check(p.moves==2&&"water-half".equals(p.read(bag(0)).item),"自动选择1000mB依赖产物，只投首消费者所需500并保余液");
        check(p.last.restore("world").productCarriers().get(0).amountMb==500&&number(p.last.toData(),"runtimeSchema")==20,
                "剩余500与新17/20协议联合落盘");
        TaskRuntime restored=new TaskRuntime(p);restored.restore(TaskRuntimeStore.Envelope.fromData(p.last.toData()),"world","partial-product-restart",ExecutionPlan.Mode.ONE_RECIPE);scan(restored);
        restored.enableAutomaticLogistics();tick(restored,60);
        check(p.moves==2&&"water-half".equals(p.read(bag(0)).item),"首消费者重启后沿已投500等待，不重复耗用余液");
        p.put(f.outputs.get(1),"first",1);tick(restored,200);
        check(p.items==1&&p.moves==3&&"empty".equals(p.read(bag(0)).item),"后继消费者自动使用另500并正常留下空容器");
        check(!p.last.restore("world").productCarriers().containsKey(0),"原产物耗尽才释放依赖容器保护");
        p.put(f.outputs.get(2),"second",1);tick(restored,200);
        check(restored.phase()==TaskRuntime.Phase.COMPLETED&&p.items==2&&p.moves==3,"两个500消费者完成且不多取原1000产物");
    }
    private static void rejectRefresh(Runnable operation,String message){try{operation.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(message);}
    private static ExecutionPlan.Node node(int id,String output,long target,Map<String,Long> inputs,Integer... dependencies){return new ExecutionPlan.Node(id,"recipe"+id,output,target,output.equals(WATER)||output.equals(STEAM)?1000:1,Collections.emptyMap(),Collections.emptyMap(),inputs,Arrays.asList(dependencies),true,output.equals(WATER)||output.equals(STEAM)?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);}
    private static void move(TaskRuntime r,FluidBinding binding,int slot){r.transferFluid(binding,slot,1000);settle(r);}
    private static void collectItem(TaskRuntime r,Port p,Fixture f,int node,int slot){String item=f.plan.steps.stream().filter(step->step.node.id==node).findFirst().get().node.output;Endpoint output=f.outputs.get(node);p.put(output,item,1);r.transfer(TaskSession.Kind.COLLECT,item,1,output,bag(slot));settle(r);}
    private static void finish(TaskRuntime r){r.finishBatch();settle(r);if(r.phase()==TaskRuntime.Phase.SCANNING){scan(r);}}
    private static TaskRuntime start(Fixture f,Port p){TaskRuntime r=new TaskRuntime(p);r.startLogistics(f.plan,f.config,"graph","episode",ExecutionPlan.Mode.ONE_RECIPE,Collections.emptyList());scan(r);return r;}
    private static void scan(TaskRuntime r){for(int i=0;i<400&&r.phase()==TaskRuntime.Phase.SCANNING;i++){r.tick();}check(r.phase()==TaskRuntime.Phase.READY,"图预检READY："+r.reason());}
    private static void settle(TaskRuntime r){for(int i=0;i<400;i++){r.tick();if(r.phase()==TaskRuntime.Phase.READY||r.phase()==TaskRuntime.Phase.COMPLETED||r.phase()==TaskRuntime.Phase.SCANNING){return;}if(r.phase()==TaskRuntime.Phase.BLOCKED){throw new AssertionError(r.reason());}}throw new AssertionError("图动作未结束："+r.reason());}
    private static void tick(TaskRuntime r,int count){for(int i=0;i<count;i++){r.tick();}}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,PLAYER,"player-main",1,slot);}
    private static WorkbenchTransaction.Stack stack(String item,int count){return new WorkbenchTransaction.Stack(item,count,64,64);}
    private static String cell(String identity){return identity.equals(WATER)?"water-cell":"steam-cell";}
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static final class Fixture {
        final ExecutionPlan plan;final TaskConfiguration config;final Map<Integer,Endpoint> outputs=new LinkedHashMap<Integer,Endpoint>();
        Fixture(List<ExecutionPlan.Node> nodes,List<Integer> roots,boolean scoped,boolean sources){
            ExecutionPlan full=ExecutionPlan.compile("graph",nodes,roots);List<Integer> ids=new ArrayList<Integer>();for(ExecutionPlan.Node node:nodes){ids.add(node.id);}plan=scoped?full.selectConfiguredNodes(ids):full;
            List<Binding> bindings=new ArrayList<Binding>();List<FluidBinding> fluids=new ArrayList<FluidBinding>();int location=1;
            for(ExecutionPlan.Step step:plan.steps){int id=step.node.id;for(int i=0;i<36;i++){bindings.add(new Binding(id,Role.BACKPACK,bag(i)));}
                for(String input:step.node.fluidInputsMbPerRun.keySet()){fluids.add(binding(id,Role.INPUT,input,location++));}
                if(sources&&id==0){fluids.add(binding(id,Role.SOURCE,STEAM,location++));}
                if(step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){fluids.add(binding(id,Role.OUTPUT,step.node.output,location++));}
                else{Endpoint output=Endpoint.block("world",0,location++,4,2,"machine-inventory",1,0,0);outputs.put(id,output);bindings.add(new Binding(id,Role.OUTPUT,output));}
            }
            config=new TaskConfiguration("world",1,bindings,fluids).withBackpackOutput();
        }
        private static FluidBinding binding(int id,Role role,String identity,int x){return new FluidBinding(id,role,identity,new GenericFluidPort.Address("world",0,x,4,2,1));}
        FluidBinding port(int id,Role role,String identity){for(FluidBinding binding:config.fluidBindings){if(binding.stepNodeId==id&&binding.role==role&&binding.fluidIdentity.equals(identity)){return binding;}}throw new AssertionError("缺少图角色");}
    }
    private static final class Port implements TaskRuntime.Ports {
        final Fixture fixture;final Map<String,TaskRuntime.Slot> slots=new LinkedHashMap<String,TaskRuntime.Slot>();final Map<Integer,Integer> amounts=new LinkedHashMap<Integer,Integer>();
        TaskRuntimeStore.Envelope last;int moves,items,currentX;boolean unknown,schemaTwo,partialProducts;String transformed="empty";
        Port(Fixture f){fixture=f;for(int i=0;i<36;i++){put(bag(i),i<4?"empty":i==8?"book":null,i<4||i==8?1:0);}for(Endpoint output:f.outputs.values()){put(output,null,0);}for(FluidBinding binding:f.config.fluidBindings){amounts.put(binding.address.x,binding.role==Role.INPUT?0:binding.role==Role.SOURCE?1000:(int)f.plan.steps.stream().filter(step->step.node.id==binding.stepNodeId).findFirst().get().node.target);}}
        void put(Endpoint endpoint,String item,int count){slots.put(endpoint.physicalSlotId(),new TaskRuntime.Slot(endpoint,item,count,64,64));}
        public TaskRuntime.Slot read(Endpoint endpoint){TaskRuntime.Slot value=slots.get(endpoint.physicalSlotId());return new TaskRuntime.Slot(endpoint,value.item,value.count,value.slotLimit,value.stackLimit);}
        public boolean prepareWorkspace(List<Endpoint> endpoints,String episode){for(Endpoint endpoint:endpoints){if(endpoint.location==Location.BLOCK){currentX=endpoint.x;}}return true;}
        public Future<Void> write(TaskRuntimeStore.Envelope envelope){last=TaskRuntimeStore.Envelope.fromData(envelope.toData());return CompletableFuture.completedFuture(null);}
        public TransferReceipt execute(TransferIntent intent,String episode,long sequence){throw new AssertionError("不能用旧物品端口");}
        public TransferReceipt executeLogistics(TransferIntent intent,TaskConfiguration configuration,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,String episode,long sequence){check(last.pendingIntent!=null&&last.pendingIntent.toData().equals(intent.toData()),"物品收货先持久pending");TaskRuntime.Slot from=read(intent.source),to=read(intent.target);put(intent.source,null,0);put(intent.target,intent.item,(int)(to.count+intent.count));items++;return new TransferReceipt(intent,episode,sequence,null,from.count-intent.count,intent.item,to.count+intent.count);}
        public TaskRuntime.FluidCarrierSelection inspectFluidCarrierAmount(Endpoint endpoint,String identity,int maximum,String episode){TaskRuntime.Slot slot=read(endpoint);return maximum>=1000&&slot.count==1&&"empty".equals(slot.item)?new TaskRuntime.FluidCarrierSelection(stack("empty",1),1000):null;}
        public TaskRuntime.FluidCarrierSelection inspectFilledFluidCarrierAmount(Endpoint endpoint,String identity,int maximum,String episode){TaskRuntime.Slot slot=read(endpoint);boolean half=partialProducts&&WATER.equals(identity)&&"water-half".equals(slot.item);int actual=half?500:1000;return (cell(identity).equals(slot.item)||half)&&slot.count>0&&(schemaTwo||slot.count==1&&maximum>=actual)?new TaskRuntime.FluidCarrierSelection(stack(slot.item,1),schemaTwo?Math.min(actual,maximum):actual):null;}
        public GenericFluidPort.Observation readFluid(FluidBinding binding,String episode)throws Exception {check(currentX==binding.address.x,"到相应节点流体端口才观察");int amount=amounts.get(binding.address.x);java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(String.class,String.class,int.class,int.class);tank.setAccessible(true);java.lang.reflect.Constructor<GenericFluidPort.Observation> observation=GenericFluidPort.Observation.class.getDeclaredConstructor(GenericFluidPort.Address.class,List.class);observation.setAccessible(true);return observation.newInstance(binding.address,Collections.singletonList(tank.newInstance(amount==0?null:binding.fluidIdentity.equals(WATER)?"water":"steam",amount==0?null:"null",amount,4000)));}
        public GenericFluidTransfer.Request prepareFluid(String task,String snapshot,String action,String episode,long generation,long revision,long sequence,FluidBinding binding,GenericFluidTransfer.Direction direction,int slot,int mb,List<Integer> reserved){
            boolean feed=binding.role==Role.INPUT;
            check(currentX==binding.address.x&&reserved.get(slot)==0,"到实际节点接口并核非private容器");
            int result=slot;
            if(schemaTwo&&read(bag(slot)).count>1){
                result=-1;for(int i=0;i<36;i++){if(read(bag(i)).count==0&&reserved.get(i)==0){result=i;break;}}
                if(result<0){throw new IllegalStateException("没有容器结果空槽");}
            }
            String after=feed?transformed:cell(binding.fluidIdentity);
            if(partialProducts&&feed){after=cell(binding.fluidIdentity).equals(read(bag(slot)).item)&&mb<1000?"water-half":"empty";}
            Map<String,Object> request=data("schemaVersion",schemaTwo?2L:1L,"kind","fluid-carrier-joint-request","taskId",task,"snapshotId",snapshot,"actionId",action,"episode",episode,"generation",generation,"bindingRevision",revision,"sequence",sequence,"node",binding.stepNodeId,"address",binding.address.toData(),"direction",direction.name(),"carrierSlot",result,"fluidIdentity",binding.fluidIdentity,"amountMb",mb,"backpackBefore",bagData(),"privateReserved",reserved,"tanksBefore",Collections.singletonList(tank(binding,amounts.get(binding.address.x))),"carrierAfter",stack(after,after==null?0:1).toData());
            if(schemaTwo){request=new LinkedHashMap<String,Object>(request);request.put("sourceSlot",slot);}
            return GenericFluidTransfer.Request.fromData(request);
        }
        public GenericFluidTransfer.Result executeFluid(GenericFluidTransfer.Request request,GenericFluidTransfer.PendingScope scope)throws Exception {
            check(last.pendingFluid!=null&&last.pendingFluid.toData().equals(request.toData()),"图流体搬运只使用原持久pending");
            scope.requireDurablePending(request.toData());
            boolean feed=request.direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK;int actual=unknown?500:request.amountMb;
            moves++;amounts.put(request.address.x,amounts.get(request.address.x)+(feed?actual:-actual));
            if(!unknown){
                List<WorkbenchTransaction.Stack> after=request.expectedBackpack();
                for(int i=0;i<36;i++){WorkbenchTransaction.Stack value=after.get(i);put(bag(i),value.item,value.count);}
            }
            FluidBinding binding=fixture.port(request.node,feed?Role.INPUT:fixture.config.fluidBindings.stream().filter(value->value.address.x==request.address.x).findFirst().get().role,request.fluidIdentity);
            return GenericFluidTransfer.Result.fromData(data("kind","fluid-carrier-joint-result","schemaVersion",1,"request",request.toData(),"status",unknown?"UNKNOWN":"CONFIRMED","actualMb",actual,"reason",unknown?"partial":"","backpackAfter",bagData(),"tanksAfter",Collections.singletonList(tank(binding,amounts.get(request.address.x)))));
        }
        private Map<String,Object> tank(FluidBinding binding,int amount){return data("registryName",amount==0?null:binding.fluidIdentity.equals(WATER)?"water":"steam","nbt",amount==0?null:"null","identity",amount==0?null:binding.fluidIdentity,"amountMb",amount,"capacityMb",4000);}
        private List<Object> bagData(){List<Object> values=new ArrayList<Object>();for(int i=0;i<36;i++){TaskRuntime.Slot value=read(bag(i));values.add(stack(value.item,value.count).toData());}return values;}
    }
}
