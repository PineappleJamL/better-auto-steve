package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 链式试算仅访问授权库存。每个候选从相同的父分配开始，不能实际取料或投料。 */
public final class ChainStockTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000058";
    private static final String WATER="5:water:null";
    private static final SerialRoute ROUTE=new SerialRoute("world",PLAYER,0,Collections.emptyList())
            .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
    private static int checks;
    private ChainStockTest(){}
    public static void main(String[] args)throws Exception{
        resumeLinks(true,false);resumeLinks(false,false);resumeLinks(true,true);
        drawerAliases();shared();mixedStorage();carriers();alternative();tanks();inputReservation();preloadedInputs();displacedInputs();
        backpackRefresh();backpackSession(false);backpackSession(true);capacity();freshness();tools();catalysts();protectParentBag();protectWorkbench();protectLiquid();protectTank();
        System.out.println("ChainStockTest: "+checks+" checks passed");
    }
    private static void check(boolean correct,String message){
        if(!correct){throw new AssertionError(message);}
        checks++;
    }
    private static void tick(SerialRouteWorldPortTest.FakeAccess a,SerialRouteRun run){
        for(int i=0;i<250&&run.running()&&run.missing()==null;i++){a.sequence++;run.tick();}
    }
    private static void protectParentBag()throws Exception{
        for(int carried:new int[]{1,2,3,4,5,6,7}){
            SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
            a.autoProduce=false;a.recipeProduction=true;
            Endpoint source=Endpoint.inventory("world",0,6,4,0,2,0,1);
            a.values.put(source.physicalSlotId(),new Stack("iron",7,64,64));
            Endpoint shared=Endpoint.inventory("world",0,5,4,0,2,0,1);
            boolean useShared=carried>=5;
            if(useShared){
                a.values.put(shared.physicalSlotId(),new Stack("iron",carried==6?2:1,64,64));
                if(carried==7){a.values.remove(source.physicalSlotId());}
            }else{a.bag.set(2,new Stack("iron",carried,64,64));}
            ExecutionPlan.Node iron=new ExecutionPlan.Node(0,"iron","iron",1,1,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan.Node product=new ExecutionPlan.Node(1,"press","product",2,1,Collections.singletonMap("iron",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan parentPlan=ExecutionPlan.compile("parent",Arrays.asList(iron,product),Arrays.asList(0,1));
            SerialRouteWorldPort parent=make(a,parentPlan,useShared?storage(parentPlan,shared):null);
            SerialRouteRun main=new SerialRouteRun(ROUTE,parent);tick(a,main);
            check(main.missing()!=null&&main.missing().identity.equals("product"),"主树背包铁已抵扣，只缺链接产物");
            ExecutionPlan childPlan=ExecutionPlan.compile("child",Collections.singletonList(product),Collections.singletonList(1));
            Endpoint input=Endpoint.inventory("world",0,8,4,0,2,0,1),out=input.inventorySlot(2,1,1);
            a.recipeOutput=out;
            Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
            limits.put(SerialRecipeConfiguration.itemKey(input,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
            limits.put(SerialRecipeConfiguration.itemKey(out,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
            SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(1,"press",Arrays.asList("in","out"),limits);
            SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                    new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"iron",1,input,null),
                    new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,out,null)))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
            StationBindings saved=useShared?storage(childPlan,shared).putStorageContainer(source,2,Collections.singletonList(0))
                    :storage(childPlan,source);
            SerialRouteWorldPort child=new SerialRouteWorldPort(a,()->a.sequence,route,childPlan,"episode",saved,main.missing());
            ChainStock.Bag later=new ChainStock.Bag();
            if(carried==4){later.items.put("iron",2L);}
            if(useShared){later.holdItem(shared.physicalSlotId(),"iron",1L);}
            child.inheritSupplyStock(parent,later);
            SerialRouteRun run=new SerialRouteRun(route,child);tick(a,run);
            if(carried==7){
                check(run.missing()!=null&&run.missing().amount==2&&a.actions.isEmpty(),"只剩父树预留时应在写前准确报告缺 2");
                continue;
            }
            check("COMPLETED".equals(run.status().get("phase"))&&a.recipeFeeds.stream().mapToInt(value->value).sum()==2,
                    "子树必须正常投料两份 "+run.status()+" "+a.actions);
            int expected=useShared?(carried==6?1:2):3-carried+(carried==4?2:0);
            check(a.values.get(source.physicalSlotId()).count==7-expected,"只取扣除父任务及兄弟预留后的净缺口，现有 "+carried);
            if(useShared){check(a.values.get(shared.physicalSlotId()).count==1,"共享槽只用剩余铁，保留父任务的一件");}
            parent.refreshMissingInput();main.retryMissing();tick(a,main);
            check("COMPLETED".equals(main.status().get("phase")),"子树不得抢用父树背包铁 "+main.status());
        }
    }
    private static ExecutionPlan plan(String output,int amount){
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"root",output,amount,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                WATER.equals(output)?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
        return ExecutionPlan.compile("chain-stock",Collections.singletonList(root),Collections.singletonList(0));
    }
    private static StationBindings storage(ExecutionPlan plan,Endpoint point){
        return StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(point,2,Collections.singletonList(0));
    }
    private static SerialRouteWorldPort make(SerialRouteWorldPortTest.FakeAccess access,ExecutionPlan plan,StationBindings saved){
        return new SerialRouteWorldPort(access,()->access.sequence,ROUTE,plan,"episode",saved);
    }
    private static SerialRecipePlan.Result inspect(SerialRouteWorldPortTest.FakeAccess access,SerialRouteWorldPort port,
            ChainStock ledger,Map<Integer,Long> demand)throws Exception{
        for(int i=0;i<100;i++){
            access.sequence++;
            SerialRecipePlan.Result result=port.pollPreflight(ledger,demand);
            if(result!=null){
                check(access.actions.isEmpty()&&access.fluidWrites==0&&access.transferAttempts==0&&!Files.exists(access.file),
                        "预检不能搬运或写前记录");
                return result;
            }
        }
        throw new AssertionError("预检未在预算内结束");
    }
    private static void drawerAliases()throws Exception{
        ExecutionPlan plan=plan("wire",100);
        Endpoint local=Endpoint.inventory("world",0,6,4,0,2,0,1);
        Endpoint controller=Endpoint.inventory("world",0,9,4,0,2,0,2);
        for(Stack later:Arrays.asList(new Stack("wire",8,64,64),new Stack(null,0,64,64),
                new Stack("other",8,64,64),new Stack("wire",7,64,64))){
            SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
            access.drawerRoutes.put(controller.physicalSlotId(),controller.observedDrawer(6,4,0,0));
            access.values.put(local.physicalSlotId(),new Stack("wire",8,64,64));
            access.values.put(controller.physicalSlotId(),later);
            ChainStock ledger=new ChainStock();
            check(inspect(access,make(access,plan,storage(plan,local)),ledger,Collections.singletonMap(0,6L))
                    .missing.isEmpty(),"直连预留六件");
            boolean conflict=!"wire".equals(later.item)||later.count!=8;
            try{
                SerialRecipePlan.Result rest=inspect(access,make(access,plan,storage(plan,controller)),ledger,
                        Collections.singletonMap(0,5L));
                check(!conflict&&rest.missing.size()==1&&rest.missing.get(0).amount==3,"链接任务不能经控制器重复抵扣直连预留");
            }catch(ChainStock.Changed changed){
                check(conflict,"同一物理抽屉的两次有效读数不应冲突");
            }
        }
    }
    private static void shared()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.delayWalk=true;a.autoProduce=false;
        ExecutionPlan plan=plan("wire",100);
        Endpoint slot=Endpoint.inventory("world",0,6,4,0,2,0,1);
        StationBindings saved=storage(plan,slot);
        a.values.put(slot.physicalSlotId(),new Stack("wire",7,64,64));
        a.bag.set(1,new Stack("wire",2,64,64));
        ChainStock ledger=new ChainStock();
        ChainStock rejected=ledger.copy();
        SerialRouteWorldPort first=make(a,plan,saved);
        check(inspect(a,first,rejected,Collections.singletonMap(0,9L)).missing.isEmpty(),"私仓成品直接抵扣实际子目标");
        check(a.groupReads==1&&a.walk==null,"首次核实库存必须到站");
        SerialRouteWorldPort second=make(a,plan,saved);
        check(inspect(a,second,ledger,Collections.singletonMap(0,8L)).missing.isEmpty(),"落选来源不占用父账");
        SerialRouteWorldPort sibling=make(a,plan,saved);
        SerialRecipePlan.Result shortage=inspect(a,sibling,ledger,Collections.singletonMap(0,4L));
        List<SerialRouteRun.Missing> needs=sibling.preflightNeeds(shortage);
        check(needs.size()==1&&needs.get(0).amount==3&&needs.get(0).preflight,"兄弟树不能再次抵扣先前八件");
        ChainPreflight.Job child=new ChainPreflight.Job("child",plan,ROUTE,null,saved,plan.treeSteps.get(0).node);
        SupplyMaterial row=ChainPreflight.Scan.read(child,sibling,shortage).needs.get(0).row;
        check(row.required==4&&row.amount==3,"子树显示四件需求，当前可用一件，不重复计算父树已用库存");
        check(a.groupReads==1,"同一次核实中的同授权仓只读一次");
        check(inspect(a,make(a,plan,null),ledger.copy(),Collections.singletonMap(0,1L)).missing.size()==1,
                "未绑定仓储的分支不能读取其它分支的私仓");
        StationBindings otherSide=storage(plan,slot.inventorySlot(2,0,2));
        check(inspect(a,make(a,plan,otherSide),ledger,Collections.singletonMap(0,2L)).missing.get(0).amount==2,
                "同实体不同面不能重复计数");
        check(a.groupReads==2,"侧面许可须单独核实");
        check(inspect(a,make(a,plan,saved),new ChainStock(),Collections.singletonMap(0,9L)).missing.isEmpty()
                &&a.groupReads==3,"新一轮重新盘点，不沿用旧占用");
        a.stockSide=1;
        ChainStock privateSide=new ChainStock();
        inspect(a,make(a,plan,saved),privateSide.copy(),Collections.singletonMap(0,9L));
        check(inspect(a,make(a,plan,otherSide),privateSide,Collections.singletonMap(0,9L)).missing.get(0).amount==7,
                "未获抽取许可的另一面不能复用已允许侧面的读数");
        ChainStock restricted=new ChainStock();
        inspect(a,make(a,plan,saved),restricted,Collections.singletonMap(0,7L));
        check(inspect(a,make(a,plan,null),restricted,Collections.singletonMap(0,2L)).missing.isEmpty(),
                "有专仓可用时，先保留背包给无仓授权的兄弟树");
        a.stockSide=-2;a.values.put(slot.physicalSlotId(),new Stack("changed",7,64,64));
        boolean invalid=false;
        try{inspect(a,make(a,plan,otherSide),restricted,Collections.singletonMap(0,2L));}
        catch(ChainStock.Changed changed){invalid=true;}
        check(invalid,"同一实体更换物品后不得套用之前的占用");
    }
    private static void mixedStorage()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.autoProduce=false;a.delayWalk=true;
        Endpoint source=Endpoint.inventory("world",0,6,4,0,2,0,1);
        a.values.put(source.physicalSlotId(),new Stack("filled",2,64,64));
        a.knownCarrierContents.put("filled",new Contents(WATER,1000,true));
        ExecutionPlan fluid=plan(WATER,600),item=plan("filled",1);
        StationBindings wet=storage(fluid,source),dry=storage(item,source);
        ChainStock reverse=new ChainStock();
        inspect(a,make(a,item,dry),reverse,Collections.emptyMap());
        check(inspect(a,make(a,fluid,wet),reverse,Collections.emptyMap()).missing.isEmpty()&&a.groupReads==2,
                "仅检查过物品时，流体树仍要到站读取载体");
        ChainStock mixed=new ChainStock();
        ChainStorage shared=new ChainStorage(Arrays.asList(dry,wet),true);
        SerialRouteWorldPort dryFirst=make(a,item,dry),wetSecond=make(a,fluid,wet);
        dryFirst.useStorage(shared);wetSecond.useStorage(shared);
        int reads=a.groupReads;
        check(inspect(a,dryFirst,mixed,Collections.emptyMap()).missing.isEmpty(),"整件先领用一件");
        check(inspect(a,wetSecond,mixed,Collections.emptyMap()).missing.isEmpty()&&a.groupReads-reads==1,
                "已知下级用液时首次到仓同步核载体，只查一次，两件分别供整件和水");
        int before=a.groupReads;
        ChainStock stock=new ChainStock();
        check(inspect(a,make(a,fluid,wet),stock,Collections.emptyMap()).missing.isEmpty(),"第一棵树占用一件中的水");
        check(inspect(a,make(a,item,dry),stock,Collections.emptyMap()).missing.isEmpty(),"纯物品分支只可取剩余整件");
        check(inspect(a,make(a,item,dry),stock.copy(),Collections.emptyMap()).missing.get(0).amount==1,
                "共享样本不能重复分配整件或已打开的载体");
        System.out.println("ChainStock mixed storage group reads="+(a.groupReads-before));
        check(a.groupReads-before==1,"同面同槽的载体检查已经完成取料许可核对，不应为物品树再次到站");
        Map<String,Contents> contents=new LinkedHashMap<>();
        check(stock.storage(ChainStock.storageKey(Collections.singletonList(source),false),contents)!=null&&contents.isEmpty(),
                "物品视图不能带入流体树的载体信息");
        check(stock.storage(ChainStock.storageKey(Collections.singletonList(source.inventorySlot(2,1,1)),false),contents)==null
                &&stock.storage(ChainStock.storageKey(Collections.singletonList(source.inventorySlot(2,0,2)),false),contents)==null,
                "其它槽位或访问面不能借用流体树的许可");
    }
    private static final class Child {
        final SerialRoute route;
        final SerialRouteWorldPort port;
        Child(SerialRoute route,SerialRouteWorldPort port){this.route=route;this.port=port;}
        SerialRouteRun start(SerialRouteWorldPort parent){
            port.inheritSupplyStock(parent);return new SerialRouteRun(route,port);
        }
    }
    private static SerialRouteWorldPort craft(SerialRouteWorldPortTest.FakeAccess a,boolean reusable)throws Exception{
        return craft(a,reusable,null,null).port;
    }
    private static Child craft(SerialRouteWorldPortTest.FakeAccess a,boolean reusable,
            Endpoint source,SerialRouteRun.Missing supply)throws Exception{
        Map<String,Long> materials=new LinkedHashMap<>();
        List<String> grid=new ArrayList<>(Collections.nCopies(9,null));
        List<WorkbenchSelection.Material> choices=new ArrayList<>();
        for(String item:supply==null?Collections.singletonList("tool"):Arrays.asList("tool","ore")){
            grid.set(choices.size(),item);materials.put(item,1L);
            choices.add(new WorkbenchSelection.Material(item,Collections.singletonList(item),item,Collections.singleton(item),
                    reusable&&item.equals("tool")));
        }
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"craft","made",2,1,materials,Collections.emptyMap(),Collections.emptyList(),true);
        WorkbenchSelection selected=WorkbenchSelection.select(node,grid,choices);
        ExecutionPlan plan=ExecutionPlan.compile("workbench",Collections.singletonList(node),Collections.singletonList(0));
        Endpoint station=Endpoint.block("world",0,8,4,0,"minecraft-workbench",1,0,-1);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"craft",Collections.singletonList("craft"),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,station)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        return new Child(route,new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",source==null?null:storage(plan,source),
                supply,Collections.singletonList(selected)));
    }
    private static SerialRouteWorldPort waiting(SerialRouteWorldPortTest.FakeAccess a,String held,int amount,String missing){
        ExecutionPlan.Node saved=new ExecutionPlan.Node(0,"held",held,amount,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                WATER.equals(held)?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan.Node requested=new ExecutionPlan.Node(1,"other",missing,1,1,Collections.singletonMap("other",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort parent=make(a,ExecutionPlan.compile("waiting",Arrays.asList(saved,requested),Arrays.asList(0,1)),null);
        SerialRouteRun run=new SerialRouteRun(ROUTE,parent);tick(a,run);
        check(run.missing()!=null&&missing.equals(run.missing().identity),"父任务应只缺少链接产物 "+run.status());
        return parent;
    }
    private static void protectWorkbench()throws Exception{
        for(boolean reusable:new boolean[]{true,false}){
            SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
            a.delayWalk=true;a.bag.set(2,new Stack("tool",1,64,64));a.bag.set(3,new Stack("ore",1,64,64));
            if(reusable){a.craftToolReturns.put("tool",new Stack("tool",1,64,64));}
            SerialRouteWorldPort parent=waiting(a,"tool",1,"made");
            Endpoint source=Endpoint.inventory("world",0,6,4,0,2,0,1);
            a.values.put(source.physicalSlotId(),new Stack("tool",5,64,64));
            SerialRouteRun run=craft(a,reusable,source,parent.preflightMissing()).start(parent);tick(a,run);
            check("COMPLETED".equals(run.status().get("phase"))&&a.craftOutputs.size()==1,
                    "工作台子任务执行一次，复用="+reusable+" "+run.status()+" "+a.actions);
            check(a.values.get(source.physicalSlotId()).count==(reusable?5:4),"可归还工具可借用，耗材须另取一件");
        }
    }
    private static void tools()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.bag.set(1,new Stack("tool",1,64,64));
        ChainStock ledger=new ChainStock();
        check(inspect(a,craft(a,true),ledger,Collections.emptyMap()).missing.isEmpty(),"一把工具可用于本树两轮");
        check(inspect(a,craft(a,true),ledger,Collections.singletonMap(0,4L)).missing.isEmpty(),"已归还工具可在另一棵树复用");
        check(inspect(a,craft(a,false),ledger,Collections.singletonMap(0,1L)).missing.size()==1,"其它子树不能把保留工具作为耗材");
    }
    private static void catalysts()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.bag.set(1,new Stack("mold",1,64,64));a.bag.set(2,new Stack("raw",2,64,64));
        Endpoint slot=Endpoint.inventory("world",0,8,4,0,3,0,1),input=slot.inventorySlot(3,1,1),out=slot.inventorySlot(3,2,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"solidifier","made",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("made"),Collections.singletonMap("mold",Arrays.asList("mold","alternate")));
        ExecutionPlan plan=ExecutionPlan.compile("mold",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,"made"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"solidifier",Arrays.asList("setup","in","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"made",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(0,"solidifier",
                        Collections.singletonMap("mold",slot),"setup")));
        ChainPreflight.Job job=new ChainPreflight.Job("test",plan,route,null,null,null);
        SerialRouteWorldPortTest.FakeAccess empty=new SerialRouteWorldPortTest.FakeAccess();
        empty.remoteMachines=true;
        SerialRouteWorldPort missing=new SerialRouteWorldPort(empty,()->empty.sequence,route,plan,"episode",null);
        ChainPreflight.Scan scan=ChainPreflight.Scan.read(job,missing,inspect(empty,missing,new ChainStock(),Collections.singletonMap(0,3L)));
        check(empty.reached.isEmpty()&&empty.remoteOutputs==1&&empty.remoteCatalysts==1,"已配置输出和催化剂远读，不为盘点步行");
        check(scan.needs.size()==2,"首轮缺原料和催化剂必须同时报告");
        check(scan.needs.stream().anyMatch(n->n.row.identity.equals("raw")&&n.row.amount==3),"三次加工缺三份普通原料");
        check(scan.needs.stream().anyMatch(n->n.row.identity.equals("mold")&&n.row.amount==1),"模具跨批归还，只需一件");
        SerialRouteWorldPortTest.FakeAccess storedMold=new SerialRouteWorldPortTest.FakeAccess();
        storedMold.remoteMachines=true;storedMold.remoteUnavailableX=19;
        storedMold.bag.set(0,new Stack("raw",1,64,64));
        Endpoint warehouse=Endpoint.inventory("world",0,19,4,0,2,0,1);
        storedMold.values.put(warehouse.physicalSlotId(),new Stack("mold",1,64,64));
        StationBindings savedMold=StationBindings.empty(plan,"world","episode",PLAYER,0).putStorageContainer(warehouse,2);
        SerialRouteWorldPort withMold=new SerialRouteWorldPort(storedMold,()->storedMold.sequence,route,plan,"episode",savedMold);
        scan=ChainPreflight.Scan.read(job,withMold,inspect(storedMold,withMold,new ChainStock(),Collections.emptyMap()));
        check(scan.needs.isEmpty()&&scan.problems.isEmpty()&&storedMold.nearSourceReads==1,
                "只缺催化剂时也须核对未知物品仓，不能误报缺模具");
        empty.values.put(slot.physicalSlotId(),new Stack("mold",1,64,64));
        SerialRouteWorldPort loaded=new SerialRouteWorldPort(empty,()->empty.sequence,route,plan,"episode",null);
        scan=ChainPreflight.Scan.read(job,loaded,inspect(empty,loaded,new ChainStock(),Collections.singletonMap(0,3L)));
        check(scan.needs.size()==1&&scan.needs.get(0).row.identity.equals("raw")&&scan.problems.isEmpty(),"已装好的模具直接抵扣");
        empty.bag.set(0,new Stack("raw",1,64,64));
        empty.values.put(slot.physicalSlotId(),new Stack("alternate",1,64,64));
        SerialRouteWorldPort alternate=new SerialRouteWorldPort(empty,()->empty.sequence,route,plan,"episode",null);
        ChainStock shared=new ChainStock();
        scan=ChainPreflight.Scan.read(job,alternate,inspect(empty,alternate,shared,Collections.singletonMap(0,1L)));
        check(scan.needs.isEmpty()&&scan.problems.isEmpty(),"同槽合法预装候选不需要额外准备书签模具");
        empty.values.clear();
        boolean changed=false;
        try{
            SerialRouteWorldPort again=new SerialRouteWorldPort(empty,()->empty.sequence,route,plan,"episode",null);
            inspect(empty,again,shared.copy(),Collections.singletonMap(0,1L));
        }catch(ChainStock.Changed drift){changed=drift.getMessage().contains("催化剂");}
        check(changed,"主任务与链接任务期间，同一槽的催化剂变化必须重新盘点");
        empty.bag.set(1,new Stack("alternate",1,64,64));
        SerialRouteWorldPort carried=new SerialRouteWorldPort(empty,()->empty.sequence,route,plan,"episode",null);
        SerialRecipePlan.Result use=inspect(empty,carried,new ChainStock(),Collections.singletonMap(0,1L));
        check(use.retained("alternate",false)==1&&ChainPreflight.Scan.read(job,carried,use).needs.isEmpty(),"按实际候选预留背包模具");
        empty.values.put(slot.physicalSlotId(),new Stack("junk",1,64,64));
        SerialRouteWorldPort foreign=new SerialRouteWorldPort(empty,()->empty.sequence,route,plan,"episode",null);
        scan=ChainPreflight.Scan.read(job,foreign,inspect(empty,foreign,new ChainStock(),Collections.singletonMap(0,1L)));
        check(!scan.problems.isEmpty()&&scan.problems.get(0).reason.contains("未授权")&&scan.needs.isEmpty(),
                "材料齐全也不能放行未授权异物占据的催化剂槽");
        empty.bag.set(2,new Stack("made",1,64,64));
        SerialRouteWorldPort done=new SerialRouteWorldPort(empty,()->empty.sequence,route,plan,"episode",null);
        scan=ChainPreflight.Scan.read(job,done,inspect(empty,done,new ChainStock(),Collections.singletonMap(0,1L)));
        check(scan.problems.isEmpty()&&scan.needs.isEmpty(),"现货满足无需访问机器或查催化剂");
        competingCatalysts("a");
        competingCatalysts("c");
        ChainStock stock=new ChainStock();
        for(int i=0;i<2;i++){
            SerialRouteWorldPort port=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",null);
            SerialRecipePlan.Result result=inspect(a,port,stock,Collections.singletonMap(0,1L));
            check(result.retained("mold",false)==1&&result.missing.isEmpty()&&result.unverified.isEmpty(),
                    "已持有的模具可在另一棵树继续使用");
        }
        check(inspect(a,make(a,plan("raw",1),null),stock,Collections.singletonMap(0,1L)).missing.size()==1,
                "每棵树仍须单独扣除实际原料");
    }
    private static void competingCatalysts(String bound)throws Exception{
        Map<String,Long> amounts=new LinkedHashMap<>();amounts.put(bound,1L);amounts.put("b",1L);
        Map<String,List<String>> candidates=new LinkedHashMap<>();
        List<String> choices=new ArrayList<>(Arrays.asList("a","c"));
        Map<String,Long> many=new LinkedHashMap<>();
        for(int i=0;i<63;i++){choices.add("extra"+i);many.put("extra"+i,1L);}
        many.put("a",1L);many.put("c",1L);
        candidates.put(bound,choices);candidates.put("b",Arrays.asList("b","a"));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"solidifier","made",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,amounts,1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("made"),candidates);
        ExecutionPlan plan=ExecutionPlan.compile("both",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint first=Endpoint.inventory("world",0,8,4,0,4,0,1),second=first.inventorySlot(4,1,1);
        Endpoint input=first.inventorySlot(4,2,1),out=first.inventorySlot(4,3,1);
        Map<String,Endpoint> slots=new LinkedHashMap<>();slots.put(bound,first);slots.put("b",second);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(input,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(out,"made"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"made",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,"solidifier",Arrays.asList("setup","in","out"),caps))))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(0,"solidifier",slots,"setup")));
        ChainPreflight.Job job=new ChainPreflight.Job("test",plan,route,null,null,null);
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.bag.set(0,new Stack("raw",1,64,64));a.bag.set(1,new Stack("a",1,64,64));a.bag.set(2,new Stack("c",1,64,64));
        SerialRouteWorldPort port=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",null);
        SerialRecipePlan.Result result=inspect(a,port,new ChainStock(),Collections.emptyMap());
        ChainPreflight.Scan scan=ChainPreflight.Scan.read(job,port,result);
        check(scan.problems.isEmpty()&&scan.needs.isEmpty()&&result.retained("c",false)==1&&result.retained("a",false)==1,
                "两个催化剂槽分别允许 A/C 和 B/A，必须为后者保留唯一的 A");
        check("c".equals(port.checkedCatalysts().get(CatalystMachineOperations.stageSlot(
                SerialRecipeConfiguration.catalystStages(plan,route).get("setup"),first))),"记录本轮需要优先取出的合法候选");
        CatalystPreflight wide=new CatalystPreflight(SerialRecipeConfiguration.catalystStages(plan,route),result,many);
        ChainStock stock=new ChainStock();
        Endpoint point;
        while((point=wide.next(id->false))!=null){
            wide.read(new org.betterautosteve.task.TaskRuntime.Slot(point,null,0,64,64),stock,a);
        }
        check(wide.held(recipe).getOrDefault("c",0L)==1&&wide.held(recipe).getOrDefault("a",0L)==1,
                "65 个有库存的候选仍保留两个槽的可行分配");
        a.bag.set(2,new Stack(null,0,64,64));
        port=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",null);
        scan=ChainPreflight.Scan.read(job,port,inspect(a,port,new ChainStock(),Collections.emptyMap()));
        check(scan.needs.size()==1&&scan.needs.get(0).row.amount==1,"一件 A 不能同时满足两个催化剂槽");
        a.bag.set(2,new Stack("c",1,64,64));
        a.values.put(first.physicalSlotId(),new Stack("foreign",1,64,64));
        a.values.put(second.physicalSlotId(),new Stack("junk",1,64,64));
        port=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",null);
        scan=ChainPreflight.Scan.read(job,port,inspect(a,port,new ChainStock(),Collections.emptyMap()));
        check(scan.problems.size()==2,"同一配方两个槽都未获换出授权时必须保留两处原因");
    }
    private static void carriers()throws Exception{
        for(boolean fromBag:new boolean[]{true,false}){
            SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
            a.autoProduce=false;
            a.knownCarrierContents.put("filled",new Contents(WATER,1000,true));
            Endpoint source=Endpoint.inventory("world",0,6,4,0,2,0,1);
            Stack carrier=new Stack("filled",2,64,64);
            if(fromBag){a.bag.set(2,carrier);}else{a.values.put(source.physicalSlotId(),carrier);}
            ExecutionPlan item=plan("filled",1),fluid=plan(WATER,600);
            ChainStock ledger=new ChainStock();
            check(inspect(a,make(a,item,storage(item,source)),ledger,Collections.emptyMap()).missing.isEmpty(),"先占用一整件载体");
            check(inspect(a,make(a,fluid,storage(fluid,source)),ledger,Collections.emptyMap()).missing.isEmpty(),"余下一件可供600 mB");
            check(inspect(a,make(a,item,storage(item,source)),ledger.copy(),Collections.emptyMap()).missing.get(0).amount==1,
                    "已用于流体的件数不能再当成整件");
            check(inspect(a,make(a,fluid,storage(fluid,source)),ledger,Collections.emptyMap()).missing.get(0).amount==200,
                    "另一分支只能计入剩余400 mB");
        }
    }
    private static void alternative()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.bag.set(2,new Stack("industrial",1,64,64));
        ChainStock ledger=new ChainStock();
        SerialRouteWorldPort root=make(a,plan("diamond",2),null);
        inspect(a,root,ledger,Collections.emptyMap());
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("identity","diamond");row.put("nodeIndex",0);
        row.put("unassigned",Collections.singletonMap("industrial",1L));
        SerialRouteRun.Missing need=SerialRouteRun.Missing.preflightDetails("diamond",false,2,2,0,Collections.singletonList(row));
        check(root.reserveAlternative(ledger.copy(),need,"industrial")==0,"未选候选只占用试算账本");
        check(root.reserveAlternative(ledger,need,"industrial")==0,"首个采用工业钻石的分支扣一件零头");
        check(root.reserveAlternative(ledger,need,"industrial")==1,"后续分支必须把已抵扣的工业钻石加回缺口");
        check(inspect(a,make(a,plan("industrial",1),null),ledger,Collections.singletonMap(0,1L)).missing.size()==1,
                "已为候选持有的整件不能再次充当子任务成品");
    }
    private static SerialRouteWorldPort fluidMachine(SerialRouteWorldPortTest.FakeAccess a,boolean source,int side){
        return fluidMachine(a,source,side,null,null).port;
    }
    private static Child fluidMachine(SerialRouteWorldPortTest.FakeAccess a,boolean source,int side,
            Endpoint storage,SerialRouteRun.Missing supply){
        return fluidMachine(a,source,side,storage,supply,4000);
    }
    private static Child fluidMachine(SerialRouteWorldPortTest.FakeAccess a,boolean source,int side,
            Endpoint storage,SerialRouteRun.Missing supply,int outputCapacity){
        Endpoint slot=Endpoint.inventory("world",0,4,4,0,2,0,1);
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,4,4,0,side);
        ExecutionPlan.Node recipe=source
                ?new ExecutionPlan.Node(0,"root",WATER,1000,1000,Collections.singletonMap("raw",1L),
                        Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)
                :new ExecutionPlan.Node(0,"root","raw",1,1,Collections.emptyMap(),Collections.emptyMap(),
                        Collections.singletonMap(WATER,1000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("fluid-preflight",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(slot,"raw"),SerialRecipeConfiguration.Capacity.item(64,64));
        if(source){limits.put(SerialRecipeConfiguration.fluidKey(tank,WATER),SerialRecipeConfiguration.Capacity.fluid(outputCapacity));}
        SerialRoute.Node item=new SerialRoute.Node("item",source?SerialRoute.Kind.ITEM_INPUT:SerialRoute.Kind.ITEM_OUTPUT,"raw",1,slot,null);
        SerialRoute.Node fluid=new SerialRoute.Node("fluid",source?SerialRoute.Kind.FLUID_OUTPUT:SerialRoute.Kind.FLUID_INPUT,WATER,1000,null,tank);
        List<SerialRoute.Node> nodes=source?Arrays.asList(item,fluid):Arrays.asList(fluid,item);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"root",Arrays.asList(nodes.get(0).id,nodes.get(1).id),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        return new Child(route,new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",storage==null?null:storage(plan,storage),supply));
    }
    private static void protectLiquid()throws Exception{
        for(String held:Arrays.asList(WATER,"filled")){
            SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
            a.realFluid=true;a.fluidTotals=Collections.emptyMap();a.autoProduce=false;
            a.knownCarrierContents.put("filled",new Contents(WATER,1000,true));
            a.bag.set(2,new Stack("filled",1,64,64));
            SerialRouteWorldPort parent=waiting(a,held,WATER.equals(held)?1000:1,"raw");
            Endpoint storage=Endpoint.inventory("world",0,6,4,0,2,0,1);
            a.values.put(storage.physicalSlotId(),new Stack("filled",5,64,64));
            SerialRouteRun run=fluidMachine(a,false,1,storage,parent.preflightMissing()).start(parent);
            for(int i=0;i<300&&run.running()&&a.fluidWrites==0;i++){
                if(a.fluidGate!=null){a.fluidGate.complete(null);}
                a.sequence++;run.tick();
            }
            check(a.fluidWrites==1&&a.actions.equals(Collections.singletonList("TAKE"))
                    &&a.values.get(storage.physicalSlotId()).count==4,"先取专仓载体，再投液，父任务预留 "+held+" "+run.status());
        }
    }
    private static void tanks()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.realFluid=true;a.autoProduce=false;a.fluidAmount=1000;a.fluidTotals=Collections.emptyMap();
        ChainStock ledger=new ChainStock();
        a.remoteMachines=true;
        check(inspect(a,fluidMachine(a,true,1),ledger,Collections.singletonMap(0,600L)).runs.isEmpty(),"指定的子目标只抵扣 600 mB");
        check(a.reached.isEmpty()&&a.remoteTanks==1,"只读已绑定输出罐不要求行走");
        check(inspect(a,fluidMachine(a,true,2),ledger.copy(),Collections.singletonMap(0,500L)).missing.get(0).amount==1,
                "同罐另一侧不能重复抵扣，余 400 mB 仍需一批原料");
        boolean changed=false;
        try{
            inspect(a,fluidMachine(a,true,1,null,null,8000).port,ledger,
                    Collections.singletonMap(0,400L));
        }catch(IllegalStateException mismatch){
            changed=mismatch.getMessage().contains("保存 8000 mB，实际 4000 mB");
        }
        check(changed,"复用同一面余量也须核对本树保存的输出罐容量，拒绝后不能消耗 400 mB");
        a.fluidReadBusy=1000;
        check(inspect(a,fluidMachine(a,true,1),ledger,Collections.singletonMap(0,400L)).runs.isEmpty(),
                "原端口复用本轮已授权读数的余额");
        a.fluidReadBusy=0;
        GenericFluidPort.Address port=new GenericFluidPort.Address("world",0,4,4,0,1);
        ChainStock surveyed=new ChainStock();
        GenericFluidPort.Address anchor=new GenericFluidPort.Address("world",0,4,4,0,0);
        StationBindings shared=StationBindings.empty(plan(WATER,1000),"world","episode",PLAYER,0).putFluidStore(anchor);
        ChainStorage stores=new ChainStorage(Collections.singletonList(shared),true);
        stores.surveyed(stores.nextTank(),Collections.singletonMap(WATER,a.pollFluid(port,WATER,false)),surveyed);
        int reads=a.remoteTanks;
        check(inspect(a,fluidMachine(a,true,1),surveyed,Collections.singletonMap(0,600L)).runs.isEmpty()
                &&a.remoteTanks==reads+1,"同面同液的共享仓读证不能替代机器输出核实");
        a.fluid=a.pollFluid(port,WATER,true);
        check(inspect(a,fluidMachine(a,true,1),new ChainStock(),Collections.emptyMap()).missing.size()==1,
                "允许注液不是可抽取的库存证明");
    }
    private static void inputReservation(){
        ChainStock stock=new ChainStock();
        ChainStock.View view=new ChainStock.View(stock);
        GenericFluidPort.Address at=new GenericFluidPort.Address("world",0,4,4,0,1);
        String physical=ChainStock.inputKey(at,WATER,false);
        view.inputTank("first",at,WATER,1000,false);
        view.inputTank("second",at,WATER,1000,false);
        check(view.fluids.isEmpty()&&view.reserve(stock,WATER,true,1)==1,
                "原位液不加入其它任务可取用的共享流体库存");
        Map<String,Long> credits=new LinkedHashMap<>();
        credits.put("first",700L);credits.put("second",400L);
        Map<String,String> identities=new LinkedHashMap<>();
        identities.put("first",WATER);identities.put("second",WATER);
        boolean rejected=false;
        try{view.commitInputs(stock,credits,identities);}
        catch(ChainStock.Changed changed){rejected=true;}
        check(rejected&&stock.unclaimed()&&stock.carried.empty(),"同一输入罐重复绑定的重叠抵扣须在占用前拒绝");
        credits.put("second",200L);
        identities.put("second","3:oil:null");
        rejected=false;
        try{view.commitInputs(stock,credits,identities);}
        catch(ChainStock.Changed changed){rejected=true;}
        check(rejected&&stock.unclaimed(),"计划身份与预检实液不一致时不占用");
        identities.put("second",WATER);
        view.commitInputs(stock,credits,identities);
        check(stock.availableTank(physical,1000)==100&&stock.carried.heldFluid(physical)==900,
                "重复绑定共享一个物理余额，原位抵扣只预留实用量");
        rejected=false;
        try{new ChainStock.View(stock.copy()).inputTank("third",at,WATER,999,false);}
        catch(ChainStock.Changed changed){rejected=true;}
        check(rejected,"同一轮另一分支发现输入罐存量改变时拒绝旧分配");
        rejected=false;
        try{new ChainStock.View(stock.copy()).inputTank("third",at,"3:oil:null",1000,false);}
        catch(ChainStock.Changed changed){rejected=true;}
        check(rejected,"同一轮另一分支发现输入罐液种改变时拒绝旧分配");
        ChainStock.View output=new ChainStock.View(stock);
        output.tank(stock,at.physicalOwnerId()+"|fluid|"+WATER,WATER,1000);
        check(output.fluids.get(WATER)==100,"同一物理罐跨树切换输入和输出角色，也只能看到未预留的余额");
        ChainStock other=new ChainStock();
        ChainStock.View dual=new ChainStock.View(other);
        dual.inputTank("first",at,WATER,1000,true);
        dual.commitInputs(other,Collections.singletonMap("first",900L),Collections.singletonMap("first",WATER));
        ChainStock.View separate=new ChainStock.View(other);
        separate.tank(other,at.physicalOwnerId()+"|fluid|"+WATER,WATER,1000);
        check(separate.fluids.get(WATER)==1000,"已核实同机两个不同的实体液罐可独立抵扣同种流体");
        ChainStock.Bag ancestors=new ChainStock.Bag(),parent=new ChainStock.Bag(),future=new ChainStock.Bag();
        ancestors.holdFluid(physical,100);parent.holdFluid(physical,400);future.holdFluid(physical,150);
        future.includeParent(parent);
        for(long live:new long[]{300,400,500}){
            ChainStock.Bag child=new ChainStock.Bag();
            child.copyFrom(ancestors);child.holdFluid(physical,live);
            child.includeBranch(future,Collections.emptyMap(),ancestors);
            check(child.heldFluid(physical)==250+Math.max(400,live),
                    "去除本层预检与实盘重叠量，同时保留祖先 100 和后续分支 150 mB");
        }
    }
    private static void preloadedInputs()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.realFluid=true;a.autoProduce=false;a.fluidTotals=Collections.emptyMap();a.fluidAmount=1400;
        ChainStock stock=new ChainStock();
        ChainStock rejected=stock.copy();
        SerialRecipePlan.Result first=inspect(a,fluidMachine(a,false,1),rejected,Collections.emptyMap());
        check(first.missing.isEmpty()&&first.committedFluids.isEmpty(),
                "原槽 1400 mB 足够 1000 mB 投入，预检不应要求另找水或占用共享源");
        String key=ChainStock.inputKey(new GenericFluidPort.Address("world",0,4,4,0,1),WATER,false);
        check(rejected.carried.heldFluid(key)==1000&&stock.carried.heldFluid(key)==0,
                "试选链接仅在自己的分支预留原槽实用量，不占用被否决方案的液体");
        check(inspect(a,fluidMachine(a,false,1),stock,Collections.emptyMap()).missing.isEmpty(),
                "主树可使用未选方案释放的原槽液体");
        ChainStock sibling=stock.copy();
        SerialRecipePlan.Result second=inspect(a,fluidMachine(a,false,2),sibling,Collections.emptyMap());
        check(second.missing.size()==1&&second.missing.get(0).amount==600&&second.missing.get(0).required==1000,
                "同一输入罐另一个面的兄弟任务需 1000 mB，只能抵扣 400 mB，应报缺 600 mB");
        check(sibling.carried.storageAfter(stock.carried).heldFluid(key)==400,
                "后续任务只预留本次实际抵扣的 400 mB");
        SerialRecipePlan.Result third=inspect(a,fluidMachine(a,false,1),sibling,Collections.emptyMap());
        check(third.missing.size()==1&&third.missing.get(0).amount==1000,
                "初始 1400 mB 已分配完，同一罐不可再次抵扣");
    }
    private static Child displacedMachine(SerialRouteWorldPortTest.FakeAccess a){
        return displacedMachine(a,false);
    }
    private static Child displacedMachine(SerialRouteWorldPortTest.FakeAccess a,boolean sharedMachine){
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(int i=0;i<2;i++){
            boolean liquid=i==1&&sharedMachine;
            String fluid=i==0?WATER:"3:oil:null",product=i==0?"raw":liquid?"5:steam:null":"other";
            GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,4+i,4,0,1);
            Endpoint slot=Endpoint.inventory("world",0,4+i,4,0,2,0,1);
            recipes.add(new ExecutionPlan.Node(i,"recipe"+i,product,1,1,Collections.emptyMap(),Collections.emptyMap(),
                    Collections.singletonMap(fluid,1000L),Collections.emptyList(),true,
                    liquid?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT));
            nodes.add(new SerialRoute.Node("fluid"+i,SerialRoute.Kind.FLUID_INPUT,fluid,1000,null,tank));
            Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
            if(liquid){
                GenericFluidPort.Address out=new GenericFluidPort.Address("world",0,4+i,4,0,2);
                nodes.add(new SerialRoute.Node("item"+i,SerialRoute.Kind.FLUID_OUTPUT,product,1,null,out));
                limits.put(SerialRecipeConfiguration.fluidKey(out,product),SerialRecipeConfiguration.Capacity.fluid(4000));
            }else{
                nodes.add(new SerialRoute.Node("item"+i,SerialRoute.Kind.ITEM_OUTPUT,product,1,slot,null));
                limits.put(SerialRecipeConfiguration.itemKey(slot,product),SerialRecipeConfiguration.Capacity.item(64,64));
            }
            limits.put(SerialRecipeConfiguration.fluidKey(tank,fluid),SerialRecipeConfiguration.Capacity.fluid(4000));
            groups.add(new SerialRecipeConfiguration.Group(i,"recipe"+i,Arrays.asList("fluid"+i,"item"+i),limits));
        }
        ExecutionPlan plan=ExecutionPlan.compile("displaced",recipes,Arrays.asList(0,1));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        return new Child(route,new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",null));
    }
    private static void displacedInputs()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.realFluid=true;a.autoProduce=false;a.fluidTotals=Collections.emptyMap();a.combinationCarriers=true;
        a.remoteMachines=true;
        a.fluidByPort=new LinkedHashMap<>();a.fluidByPort.put(5,1300);
        a.bag.set(2,new Stack("empty",1,64,64));a.carrierCapacities.put(2,1000);
        a.bag.set(3,new Stack("other",1,64,64));
        ChainStock stock=new ChainStock();
        SerialRecipePlan.Result report=inspect(a,displacedMachine(a).port,stock,Collections.emptyMap());
        check(report.missing.isEmpty()&&report.committedFluids.getOrDefault(WATER,0L)==1000&&report.inputFluidCredits.isEmpty(),
                "另一绑定输入中挡路的水应按实物计入可取库存，不冒充原位投入 "+report.missing);
        String key=ChainStock.inputKey(new GenericFluidPort.Address("world",0,5,4,0,1),WATER,false);
        check(stock.carried.heldFluid(key)==1000,"挡路液按实际来源预留，保护父树已分配的量");
        check(a.reached.isEmpty()&&a.fluidWrites==0,"只核实绑定异液可否取回时不搬运、不走动");
        SerialRecipePlan.Result sibling=inspect(a,displacedMachine(a).port,stock.copy(),Collections.emptyMap());
        check(sibling.missing.stream().anyMatch(row->row.identity.equals(WATER)&&row.amount==700),
                "另一棵树只可见挡路液未预留的 300 mB");
        a.independentSideAmount=0;
        boolean refused=false;
        try{inspect(a,displacedMachine(a,true).port,new ChainStock(),Collections.emptyMap());}
        catch(IllegalStateException error){refused=error.getMessage().contains("独立输入罐");}
        check(refused&&a.fluidWrites==0&&a.actions.isEmpty(),"输入输出在同机不同面各只看到一个罐时，不能认定输入罐可独立抽取");
        for(int held:new int[]{300,301,0,299}){
            SerialRouteWorldPortTest.FakeAccess game=new SerialRouteWorldPortTest.FakeAccess();
            game.realFluid=true;game.autoProduce=false;game.fluidTotals=Collections.emptyMap();game.combinationCarriers=true;
            game.fluidByPort=new LinkedHashMap<>();game.fluidByPort.put(5,1300);game.bag.set(3,new Stack("other",1,64,64));
            Child child=displacedMachine(game);
            if(held>0){
                game.bag.set(2,new Stack("empty",1,64,64));game.carrierCapacities.put(2,1000);
                ChainStock.Bag later=new ChainStock.Bag();later.holdFluid(key,held);
                child.port.inheritSupplyStock(make(game,plan("other",1),null),later);
            }else{
                Endpoint store=Endpoint.inventory("world",0,8,4,0,1,0,1);
                game.values.put(store.physicalSlotId(),new Stack("filled-400",1,64,64));
                game.storedFillCapacity.put("filled-400",1600);game.storedInitial.put("filled-400",400);
                StationBindings saved=StationBindings.empty(child.port.recipePlan(),"world","episode",PLAYER,0).putStorageContainer(store,1);
                child.port.useStorage(new ChainStorage(Collections.singletonList(saved)));child.port.manageSpace(new BackpackLedger());
            }
            SerialRouteRun run=new SerialRouteRun(child.route,child.port);
            for(int i=0;i<400&&run.running()&&run.missing()==null&&game.fluidWrites<2;i++){
                if(game.fluidGate!=null){game.fluidGate.complete(null);}
                if(!game.actions.isEmpty()){game.fluidTotals=Collections.singletonMap(WATER,400L);}
                if(held==299&&game.fluidCapturePolls==1){game.fluidByPort.put(5,1200);}
                game.sequence++;run.tick();
            }
            if(held==299){
                check(game.fluidWrites==0&&game.fluidByPort.get(5)==1200&&!Files.exists(game.file),
                        "写前准备期间异液减少到 1200 mB，剩余可取量不足 1000 mB 时不得侵占预留或提交请求 "+run.status());
            }else if(held==301){
                check(game.fluidWrites==0&&run.missing()!=null&&run.missing().amount==1,
                        "预留 301 mB 后只剩 999 mB，缺 1 mB 不得抽走预留量 "+run.status());
            }else{
                int drain=held==0?600:1000;
                check(game.movedFluidAmounts.equals(Arrays.asList(drain,1000))&&game.drainedPorts.equals(Collections.singletonList(5))
                        &&game.fluidByPort.get(4)==1000&&game.fluidByPort.get(5)==1300-drain,
                        "先从另一步已授权的输入罐取差额，再给当前步骤补液 "+held+" "+game.movedFluidAmounts+" "+run.status());
            }
        }
    }
    private static void protectTank()throws Exception{
        for(long held:new long[]{1000,600}){
            SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
            a.realFluid=true;a.autoProduce=false;a.fluidAmount=1000;a.fluidTotals=Collections.emptyMap();
            a.combinationCarriers=true;a.carrierCapacities.put(2,1000);a.bag.set(2,new Stack("empty",1,64,64));
            Child child=fluidMachine(a,true,1,null,SerialRouteRun.Missing.preflight(WATER,true,1000,1000));
            ChainStock.Bag later=new ChainStock.Bag();
            later.holdFluid(new GenericFluidPort.Address("world",0,4,4,0,1).physicalOwnerId()+"|fluid|"+WATER,held);
            child.port.inheritSupplyStock(make(a,plan("other",1),null),later);
            SerialRouteRun run=new SerialRouteRun(child.route,child.port);
            for(int i=0;i<200&&run.running()&&run.missing()==null&&a.fluidWrites==0;i++){
                if(a.fluidGate!=null){a.fluidGate.complete(null);}
                a.sequence++;run.tick();
            }
            check(a.fluidAmount==held&&(held==1000?run.missing()!=null&&a.fluidWrites==0:a.movedFluidAmounts.equals(Collections.singletonList(400))),
                    "流体取料只允许使用扣除在先预留后的余量 "+held+" "+run.status());
        }
    }
    private static void capacity()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.realFluid=true;a.autoProduce=false;a.fluidTotals=Collections.emptyMap();
        a.remoteMachines=true;
        SerialRecipePlan.Result report=inspect(a,fluidMachine(a,false,1),new ChainStock(),Collections.emptyMap());
        check(a.reached.isEmpty()&&a.remoteInputs>0&&a.remoteOutputs==1,"已绑定输入罐、容量与物品输出只读无行走");
        check(report.missing.size()==1&&report.missing.get(0).amount==1000&&report.unverified.isEmpty()
                &&report.capacityIssues.isEmpty(),"缺水时也要到站补核缺失的输入容量，保留实际缺料");
        a.fluidTankCapacity=500;
        report=inspect(a,fluidMachine(a,false,1),new ChainStock(),Collections.emptyMap());
        check(report.missing.size()==1&&report.capacityIssues.size()==1&&report.capacityIssues.get(0).capacity==500,
                "有效容量小于单批用量时，同时提示缺水和容量不足");
        GenericFluidPort.Address port=new GenericFluidPort.Address("world",0,4,4,0,1);
        java.lang.reflect.Constructor<GenericFluidPort.Observation> ctor=GenericFluidPort.Observation.class
                .getDeclaredConstructor(GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);
        ctor.setAccessible(true);
        a.fluid=ctor.newInstance(port,a.pollFluid(port,WATER,true).tanks,WATER,true,false);
        report=inspect(a,fluidMachine(a,false,1),new ChainStock(),Collections.emptyMap());
        check(report.missing.size()==1&&!report.unverified.isEmpty()&&report.capacityIssues.isEmpty(),
                "接口拒绝注液时只能标记待核实，不能虚构容量");
    }
    private static void backpackRefresh()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.autoProduce=false;a.checkBackpackCurrent=true;
        ExecutionPlan plan=plan("wire",2);
        Endpoint source=Endpoint.inventory("world",0,6,4,0,2,0,1);
        a.values.put(source.physicalSlotId(),new Stack("wire",1,64,64));
        a.goalSnapshotChange=()->a.bag.set(2,new Stack("wire",1,64,64));
        SerialRecipePlan.Result result=inspect(a,make(a,plan,storage(plan,source)),new ChainStock(),Collections.emptyMap());
        check(result.missing.isEmpty()&&a.goalDiscarded&&a.groupReads==1,"首次读数失效应重查背包并按新数量计算，不重复跑仓");
        a.bag.set(2,new Stack("wire",2,64,64));
        a.goalSnapshotChange=()->a.bag.set(2,new Stack("wire",1,64,64));
        result=inspect(a,make(a,plan,null),new ChainStock(),Collections.singletonMap(0,2L));
        check(result.missing.size()==1&&result.missing.get(0).amount==1,"补料背包减少不能沿用旧库存");
        // 补料预检之后正式入口会清空快照。普通跨刻读数每次都变时也须能进入正式库存判断。
        SerialRouteWorldPort current=make(a,plan,null);
        inspect(a,current,new ChainStock(),Collections.singletonMap(0,2L));
        current.resetPreflight();
        a.bag.set(2,new Stack("wire",2,64,64));
        a.changingSearch=true;
        Boolean done=null;
        for(int i=0;i<15&&done==null;i++){a.sequence++;done=current.goalMet();}
        check(Boolean.TRUE.equals(done)&&a.freshReads>0&&a.actions.isEmpty(),"正式盘点不能无限重复失效的跨刻读取");
        a.changingSearch=false;
        a.knownCarrierContents.put("filled",new Contents(WATER,1000,true));
        a.bag.set(3,new Stack("filled",1,64,64));
        a.goalSnapshotChange=()->a.bag.set(3,new Stack("filled",2,64,64));
        result=inspect(a,make(a,plan(WATER,1800),null),new ChainStock(),Collections.emptyMap());
        check(result.missing.isEmpty()&&a.fluidWrites==0,"读取中容器数量变化，重新核实背包实际含量");
        ChainStock liquids=new ChainStock();
        liquids.verifyBag(a.bag,a.knownCarrierContents);
        a.knownCarrierContents.put("filled",new Contents(WATER,700,true));
        try{liquids.verifyBag(a.bag,a.knownCarrierContents);throw new AssertionError("同物品液量变化必须重算");}
        catch(ChainStock.BagChanged refreshed){check(refreshed.slot==3,"同身份流体变化定位实际槽位");}
        a.bag.set(3,new Stack(null,0,64,64));
        a.knownCarrierContents.clear();
        a.bag.set(2,new Stack("wire",1,64,64));
        ChainStock ledger=new ChainStock();
        a.bag.set(5,new Stack("9:demo:cell:0:tag1",1,1,64));
        inspect(a,make(a,plan,null),ledger,Collections.emptyMap());
        for(int i=2;i<=6;i++){
            a.bag.set(5,new Stack("9:demo:cell:0:tag"+i,1,1,64));
            result=inspect(a,make(a,plan,null),ledger,Collections.singletonMap(0,2L));
            check(!result.missing.isEmpty(),"无关电池标签持续变化不应中断或释放已占用的线材");
        }
        a.backpackFailure=new org.betterautosteve.inventory.GenericInventoryPort.BackpackChangedException();
        int reads=a.backpackReads;
        try{inspect(a,make(a,plan,null),new ChainStock(),Collections.emptyMap());throw new AssertionError("持续失效需停止");}
        catch(org.betterautosteve.inventory.GenericInventoryPort.BackpackChangedException expected){
            check(a.backpackReads-reads==4&&a.actions.isEmpty(),"初读加三次本地重查，不能无限重试");
        }
    }
    private static Object field(Object target,String name)throws Exception{
        java.lang.reflect.Field f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);return f.get(target);
    }
    private static void set(Object target,String name,Object value)throws Exception{
        java.lang.reflect.Field f=target.getClass().getDeclaredField(name);
        f.setAccessible(true);f.set(target,value);
    }
    private static void resumeLinks(boolean save,boolean conflict)throws Exception{
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        ExecutionPlan plan=plan("wire",2);
        String scope="nei-group:"+PLAYER;
        SupplyLink link=new SupplyLink(false,"raw","raw","nei-group:00000000-0000-0000-0000-000000000059","source");
        java.nio.file.Path instance=Files.createTempDirectory(java.nio.file.Paths.get("build"),"test-instance-chain-");
        Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            java.lang.reflect.Constructor<?> files=Class.forName(TaskRuntimeHost.class.getName()+"$WorldFiles")
                    .getDeclaredConstructor(java.nio.file.Path.class,String.class);
            files.setAccessible(true);
            set(host,"ready",files.newInstance(instance,"world"));
            java.nio.file.Path folder=host.stationDirectory("world");
            SerialRouteStore.write(folder,plan,conflict?ROUTE.withSupplyLinks(Collections.singletonList(link)):ROUTE,scope);
            set(host,"serialMainRoute",ROUTE);set(host,"serialMainPlan",plan);
            SerialRouteWorldPort port=make(access,plan,null);
            set(host,"serialPort",port);set(host,"serialSupplyRunId","current");
            set(host,"serialRun",new SerialRouteRun(ROUTE,port));set(host,"monitor",new TaskMonitor());
            set(host,"episode","episode");
            java.lang.reflect.Method start=TaskRuntimeHost.class.getDeclaredMethod("startChain",String.class,StationBindings.class);
            start.setAccessible(true);start.invoke(host,scope,null);
            Object session=field(host,"chain");
            String token=(String)field(session,"token");
            SupplyMaterial row=new SupplyMaterial("raw",false,-1,2,Collections.singletonMap("raw",2L),false);
            ChainReport.Group group=new ChainReport.Group(scope,"主任务",false,Collections.singletonList(row),
                    Collections.emptyList(),Collections.singletonMap(link,null));
            ChainReport report=new ChainReport(Collections.singletonList(row),Collections.singletonList(group),Collections.emptyList());
            set(session,"report",report);
            Map<String,Object> prompt=new LinkedHashMap<>(),state=new LinkedHashMap<>();
            prompt.put("phase","CHOOSE");prompt.put("token",token);prompt.put("chainReport",report);
            state.put("serialSupply",prompt);state.put("serialSupplyRunId","current");set(host,"published",state);
            Map<String,List<SupplyLink>> selected=Collections.singletonMap(scope,Collections.singletonList(link));
            check(host.respondToChainLinks(token,save,selected)&&!host.respondToChainLinks(token,save,selected),"同轮只接收一次选择");
            java.lang.reflect.Method service=TaskRuntimeHost.class.getDeclaredMethod("serviceSupplyRequest");
            service.setAccessible(true);service.invoke(host);
            if(save){
                java.util.concurrent.Future<?> writing=(java.util.concurrent.Future<?>)field(session,"saving");
                check(writing!=null,"无独立站点配置也必须能启动链接写入");
                try{writing.get(5,java.util.concurrent.TimeUnit.SECONDS);}
                catch(java.util.concurrent.ExecutionException e){if(!conflict){throw e;}}
                service.invoke(host);
            }
            Object next=field(host,"chain");
            if(conflict){
                Map<?,?> failure=(Map<?,?>)field(host,"supplyFailure");
                check(next==null&&"BLOCKED".equals(failure.get("phase"))&&"保存补料链接".equals(failure.get("failureStage"))
                        &&String.valueOf(failure.get("reason")).contains("未全部保存")&&"NONE".equals(failure.get("feedState")),
                        "写入冲突保留原记录并提示，不启动重查");
            }else{
                check(next!=null&&session!=next&&field(next,"report")==null&&field(next,"storageSearch")!=null
                        &&!token.equals(field(next,"token"))&&selected.equals(field(host,"supplySelections")),
                        "按当前选择进入新的预检，清掉旧报告");
                check(SerialRouteStore.read(folder,plan,"world",PLAYER,0,scope).supplyLinks.equals(
                        save?Collections.singletonList(link):Collections.emptyList()),"保存须落盘，仅本次不得改写原配置");
                // 两条路径都从真实库重新读。一次切到现货已够，一次保持缺料，离线目录返回空候选。
                if(save){access.bag.set(1,new Stack("wire",2,64,64));}
                java.lang.reflect.Constructor<?> response=Class.forName(TaskRuntimeHost.class.getName()+"$SupplyDiscovery")
                        .getDeclaredConstructor(String.class,List.class,String.class,boolean.class);
                response.setAccessible(true);
                Object replies=field(host,"supplyDiscovery");
                for(int tick=0;tick<80&&field(host,"chain")==next&&field(next,"report")==null;tick++){
                    Object search=field(next,"search");
                    if(search!=null){
                        Object empty=response.newInstance(field(search,"token"),Collections.emptyList(),"",true);
                        replies.getClass().getMethod("set",Object.class).invoke(replies,empty);
                    }
                    access.sequence++;
                    service.invoke(host);
                }
                check(access.backpackReads>0&&field(host,"serialFailure").equals(""),"新预检读取背包且没有失败");
                if(save){check(field(host,"chain")==null,"现货已足，离开预检交回原任务");}
                else{
                    ChainReport again=(ChainReport)field(next,"report");
                    check(again!=null&&again!=report&&!again.totals.isEmpty(),"仍缺料显示新报告");
                }
            }
            check(access.actions.isEmpty(),"重查前不能投料");
        }
    }
    private static void backpackSession(boolean unstable)throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.autoProduce=false;a.checkBackpackCurrent=true;
        ExecutionPlan plan=plan("wire",2);
        SerialRouteWorldPort port=make(a,plan,null);
        java.nio.file.Path base=Files.createTempDirectory(java.nio.file.Paths.get("build"),"bag-check-");
        java.nio.file.Path instance=Files.createDirectory(base.resolve("test-instance-host"));
        Files.createFile(instance.resolve(".gtnhwalking-test-instance"));
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            set(host,"serialMainRoute",ROUTE);set(host,"serialMainPlan",plan);
            set(host,"monitor",new TaskMonitor());set(host,"serialPort",port);set(host,"episode","episode");set(host,"serialSupplyRunId","same-run");
            java.lang.reflect.Method start=TaskRuntimeHost.class.getDeclaredMethod("startChain",String.class,StationBindings.class);
            start.setAccessible(true);start.invoke(host,"nei-group:"+PLAYER,null);
            java.lang.reflect.Method service=field(host,"chain").getClass().getDeclaredMethod("service",
                    Class.forName(TaskRuntimeHost.class.getName()+"$SupplyInput"));
            service.setAccessible(true);
            Object previous=null;
            int passes=0;
            for(int i=0;i<80;i++){
                Object session=field(host,"chain");
                if(session==null){break;}
                if(session!=previous){
                    passes++;previous=session;
                    if(unstable||passes==1){
                        // 模拟已在父树分配了一件实物。下一棵树看到的数量不同，旧占用必须随旧盘点作废。
                        Object frame=((java.util.Deque<?>)field(field(session,"check"),"stack")).peek();
                        ChainStock stock=(ChainStock)field(field(frame,"result"),"stock");
                        a.bag.set(1,new Stack("wire",1,64,64));
                        stock.verifyBag(a.bag,null);
                        ChainStock.View view=new ChainStock.View(stock);
                        view.backpack(stock,Endpoint.player("world",0,PLAYER,"player-main",1,1).physicalSlotId(),"wire",1,null);
                        check(view.reserve(stock,"wire",false,1)==0,"模拟父任务已经占用一件");
                        a.bag.set(1,new Stack("wire",2,64,64));
                    }
                }
                a.sequence++;service.invoke(session,new Object[]{null});
                if(field(session,"report")!=null){break;}
            }
            check(a.actions.isEmpty()&&a.transferAttempts==0&&!Files.exists(a.file)
                    &&"same-run".equals(field(host,"serialSupplyRunId")),"重查不能重启任务、写前记录或派发搬运");
            if(unstable){
                ChainReport report=(ChainReport)field(field(host,"chain"),"report");
                check(passes==4&&report!=null&&report.problems.size()==1&&report.problems.get(0).reason.contains("持续变化"),
                        "持续影响预留的实物变化必须有界停止，保留具体原因");
            }else{
                check(passes==2&&field(host,"chain")==null&&((Map<?,?>)field(host,"chainReservations")).isEmpty(),
                        "新盘点应重新分配两件实物，不能重复扣除旧预留");
            }
        }
    }
    private static void freshness()throws Exception{
        SerialRouteWorldPortTest.FakeAccess a=new SerialRouteWorldPortTest.FakeAccess();
        a.autoProduce=false;
        ExecutionPlan plan=plan("wire",1);
        Endpoint source=Endpoint.inventory("world",0,6,4,0,2,0,1);
        a.values.put(source.physicalSlotId(),new Stack("wire",1,64,64));
        SerialRouteWorldPort root=make(a,plan,storage(plan,source));
        inspect(a,root,new ChainStock(),Collections.emptyMap());
        boolean blocked=false;
        try{root.step(new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"wire",1,source,null),1);}
        catch(IllegalStateException expected){blocked=expected.getMessage().contains("盘点");}
        check(blocked&&a.actions.isEmpty(),"只读阶段禁止派发节点");
        root.reusePreflight();
        check(Boolean.TRUE.equals(root.goalMet())&&a.groupReads==1,"紧接根预检的正式目标核对复用同一有效样本");
        root.resetPreflight();
        a.values.clear();
        check(inspect(a,root,new ChainStock(),Collections.emptyMap()).missing.get(0).amount==1,"重检丢弃上次库存");
        a.values.put(source.physicalSlotId(),new Stack("wire",1,64,64));
        root=make(a,plan,storage(plan,source));
        inspect(a,root,new ChainStock(),Collections.emptyMap());root.reusePreflight();
        a.values.clear();a.sequence+=2;
        for(int i=0;i<20&&root.preflightMissing()==null;i++){a.sequence++;root.goalMet();}
        check(root.preflightMissing()!=null&&root.preflightMissing().amount==1,"延迟进入正式执行须重新核对现场");
        ChainStock session=new ChainStock();
        inspect(a,make(a,plan,null),session,Collections.emptyMap());
        a.bag.set(3,new Stack("wire",1,64,64));boolean changed=false;
        try{inspect(a,make(a,plan,null),session,Collections.singletonMap(0,1L));}
        catch(IllegalStateException expected){changed=expected.getMessage().contains("物品栏");}
        check(changed,"同轮盘点期间背包改变必须停止试算");
    }
}
