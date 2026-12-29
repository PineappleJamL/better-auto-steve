package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SerialCraftChainTest {
    private static int checks;

    private SerialCraftChainTest() { }

    public static void main(String[] args) throws Exception {
        repeatedBranchesShareSurplusAndTools();
        mixedSingleUseAndDurableTools();
        unavailableLeafPreventsAnyCraft();
        useRealInventoryAndCompatibleWarehouseStock();
        preserveHeldMaterialWhenPinningFirstGrid();
        releaseHeldMaterialForAnUpstreamRecipe();
        replenishHeldMaterialUsingParentsSelectedProducer();
        preserveScarceStockForAnotherBranch();
        doNotCraftCompatibleStockAlternatives();
        rejectAmbiguousOrNonWorkbenchProducers();
        useVerifiedStockForAWholeRunProof();
        leaveSharedCandidatesForStrictCells();
        projectUpstreamRunsBeforeSchedulingAPickup();
        summarizeSharedStockAndReturns();
        omitUnneededReplacementFromShortage();
        planFixedContainerReturnBeforeConsumer();
        recheckRemainingMaterialsAfterFirstVariant();
        boundAlternativeGridsByDistinctMaterials();
        System.out.println("SerialCraftChainTest: "+checks+" checks passed");
    }

    private static void mixedSingleUseAndDurableTools() throws Exception {
        String disposable="17:ggfab:gt.ggfab.d1:7:null";
        String pristine="23:gregtech:gt.metatool.01:10:original";
        String worn="23:gregtech:gt.metatool.01:10:worn";
        ExecutionPlan.Node root=node(0,"board",1,Arrays.asList("log",disposable));
        Map<String,Set<String>> alternatives=Collections.singletonMap(disposable,
                new LinkedHashSet<>(Arrays.asList(disposable,pristine)));
        WorkbenchSelection choice=recipe(root,Arrays.asList("log",disposable),null,alternatives);
        SerialCraftChain chain=chain(root,new WorkbenchSelection[]{choice});
        List<Stack> bag=Arrays.asList(stack("log",2));
        SerialCraftChain.Decision take=chain.planWithStock(0,2,bag,Collections.singletonMap(worn,1L));
        requireCraft(take,0,"一次性锯为代表也可从共享仓储取一把磨损锯完成两次");
        check(take.pickups.equals(Collections.singletonMap(worn,1L)),"只取一把耐久锯");
        requireCraft(chain.planWithStock(0,2,Arrays.asList(stack("log",2),stack(worn,1)),Collections.emptyMap()),
                0,"背包中的磨损锯可复用");
        check(chain.planWithStock(0,2,bag,Collections.singletonMap(disposable,1L)).blockage.contains("×1"),
                "仅有一次性锯时仍需按次数扣件");
        ExecutionPlan.Node paired=node(0,"pair",1,Arrays.asList(disposable,disposable));
        WorkbenchSelection two=recipe(paired,Arrays.asList(disposable,disposable),null,alternatives);
        SerialCraftChain twoCells=chain(paired,new WorkbenchSelection[]{two});
        check(twoCells.planWithStock(0,2,Collections.singletonList(stack(worn,1)),Collections.emptyMap()).blockage!=null,
                "单件耐久实物不能同时占两格");
        requireCraft(twoCells.planWithStock(0,2,Arrays.asList(stack(worn,1),stack(disposable,2)),Collections.emptyMap()),
                0,"一个工具格复用时另一个可按件消耗");

        WorkbenchSelection selectedTool=recipe(node(0,"board",1,Arrays.asList("log",pristine)),
                Arrays.asList("log",pristine),pristine,Collections.singletonMap(pristine,alternatives.get(disposable)));
        SerialCraftChain reverse=chain(node(0,"board",1,Arrays.asList("log",pristine)),
                new WorkbenchSelection[]{selectedTool});
        requireCraft(reverse.planWithStock(0,2,bag,Collections.singletonMap(disposable,2L)),0,
                "选耐久锯时可以改用两把一次性锯");
        check(reverse.planWithStock(0,2,bag,Collections.singletonMap(disposable,1L)).blockage!=null,
                "选中耐久锯不能让一次性候选复用");

        SerialCraftChain.Decision carried=chain.planWithStock(0,2,Arrays.asList(stack("log",2),stack(disposable,2)),
                Collections.singletonMap(worn,1L));
        check(carried.craft!=null&&carried.pickups.isEmpty(),"背包数量足够时不去共享仓储取耐久锯");
    }

    private static void repeatedBranchesShareSurplusAndTools() throws Exception {
        WorkbenchSelection[] recipes = new WorkbenchSelection[5];
        ExecutionPlan.Node firstBoards = node(0,"board",2,Arrays.asList("log"));
        ExecutionPlan.Node secondBoards = node(1,"board",2,Arrays.asList("log"));
        ExecutionPlan.Node frame = node(2,"frame",1,Arrays.asList("board","board","board","saw"),0);
        ExecutionPlan.Node handle = node(3,"handle",1,Arrays.asList("board","saw"),1);
        ExecutionPlan.Node faucet = node(4,"faucet",16,Arrays.asList("frame","handle","saw"),2,3);
        recipes[0]=recipe(firstBoards,Collections.singletonList("log"));
        recipes[1]=recipe(secondBoards,Collections.singletonList("log"));
        recipes[2]=recipe(frame,Arrays.asList("board","board","board","saw"),"saw",Collections.emptyMap());
        recipes[3]=recipe(handle,Arrays.asList("board","saw"),"saw",Collections.emptyMap());
        recipes[4]=recipe(faucet,Arrays.asList("frame","handle","saw"),"saw",Collections.emptyMap());
        SerialCraftChain chain=chain(faucet,recipes,firstBoards,secondBoards,frame,handle);
        Set<SerialCraftChain.RequestKey> exhausted=new HashSet<>();
        List<Stack> start=Arrays.asList(stack("log",2),stack("saw",1));
        SerialCraftChain.Decision first=afterSearching(chain,4,1,start,exhausted);
        requireCraft(first,0,"缺成品依赖时，先制作原木分支的木板");
        requireCraft(afterSearching(chain,4,1,Arrays.asList(stack("board",4),stack("saw",1)),exhausted),2,
                "木板余量为两个分支所共用，一把锯保留给上游和成品");
        requireCraft(afterSearching(chain,4,1,Arrays.asList(stack("board",1),stack("frame",1),stack("saw",1)),exhausted),3,
                "按实物重算，另一支使用上次多出的木板");
        requireCraft(afterSearching(chain,4,1,Arrays.asList(stack("frame",1),stack("handle",1),stack("saw",1)),exhausted),4,
                "两个分支实际做完后才返回成品配方");
    }

    private static void unavailableLeafPreventsAnyCraft() throws Exception {
        String ore = "11:minecraft:ore:0:null";
        ExecutionPlan.Node first = node(0,"first",1,Arrays.asList("log"));
        ExecutionPlan.Node second = node(1,"second",1,Arrays.asList(ore));
        ExecutionPlan.Node root = node(2,"root",1,Arrays.asList("first","second"),0,1);
        WorkbenchSelection[] recipes = {
            recipe(first,Arrays.asList("log")),recipe(second,Arrays.asList(ore)),recipe(root,Arrays.asList("first","second"))
        };
        SerialCraftChain.Decision result=afterSearching(chain(root,recipes,first,second),2,1,
                Arrays.asList(stack("log",1)),new HashSet<>());
        check(result.craft==null && result.blockage!=null && result.blockage.contains(TreeCaptureDiagnostics.identity(ore))
                && result.blockage.contains("×1"),
                "前一个上游本可制作，但另一分支的底料不足，返回缺料且不派发首次合成");
    }

    private static void useRealInventoryAndCompatibleWarehouseStock() throws Exception {
        ExecutionPlan.Node board=node(0,"board",2,Arrays.asList("log"));
        ExecutionPlan.Node root=node(1,"root",1,Arrays.asList("board"),0);
        WorkbenchSelection[] recipes = {
            recipe(board,Arrays.asList("log")),recipe(root,Arrays.asList("board"),null,
                    Collections.singletonMap("board",new LinkedHashSet<>(Arrays.asList("board","alt"))))
        };
        SerialCraftChain chain=chain(root,recipes,board);
        SerialCraftChain.Decision request=chain.plan(1,2,Arrays.asList(stack("board",1)),new HashSet<>());
        check(request.stock!=null && "board".equals(request.stock.identity) && request.stock.amount==1
                && request.stock.accepts("alt")==1 && request.stock.accepts("other")==0,
                "原有现货先抵扣，只查剩余缺口与逐格证明的仓储替代");
        SerialCraftChain.Decision ready=chain.plan(1,2,Arrays.asList(stack("board",1),stack("alt",1)),new HashSet<>());
        requireCraft(ready,1,"仓储补足后直接做已绑定配方");
    }

    private static void preserveHeldMaterialWhenPinningFirstGrid() throws Exception {
        ExecutionPlan.Node child=node(0,"child",1,Arrays.asList("a"));
        ExecutionPlan.Node root=node(1,"root",1,Arrays.asList("a","child"),0);
        WorkbenchSelection[] recipes = {
            recipe(child,Arrays.asList("a"),null,Collections.singletonMap("a",new LinkedHashSet<>(Arrays.asList("a","b")))),
            recipe(root,Arrays.asList("a","child"))
        };
        SerialCraftChain.Decision first=afterSearching(chain(root,recipes,child),1,1,Arrays.asList(stack("a",1),stack("b",1)),
                new HashSet<>());
        requireCraft(first,0,"准备上游的同时保留后续需要的材料");
        check(first.grid.get(0)==1,"上游首个实物槽绑定到替代 b，保留成品必须使用的 a");
    }

    private static void releaseHeldMaterialForAnUpstreamRecipe() throws Exception {
        ExecutionPlan.Node child=node(0,"child",1,Arrays.asList("a"));
        ExecutionPlan.Node root=node(1,"root",1,Arrays.asList("a","child"),0);
        WorkbenchSelection[] recipes = {
            recipe(child,Arrays.asList("a")),
            recipe(root,Arrays.asList("a","child"),null,Collections.singletonMap("a",new LinkedHashSet<>(Arrays.asList("a","b"))))
        };
        SerialCraftChain.Decision first=afterSearching(chain(root,recipes,child),1,1,Arrays.asList(stack("a",1),stack("b",1)),
                new HashSet<>());
        requireCraft(first,0,"仅上游必需 a 时，成品对应格保留 b");
        check(first.grid.get(0)==0,"上游使用真实 a");
    }

    private static void doNotCraftCompatibleStockAlternatives() throws Exception {
        ExecutionPlan.Node child=node(0,"alt",1,Arrays.asList("raw"));
        ExecutionPlan.Node parent=node(1,"root",1,Arrays.asList("missing"),0);
        WorkbenchSelection[] recipes = {
            recipe(child,Arrays.asList("raw")),
            recipe(parent,Arrays.asList("missing"),null,
                    Collections.singletonMap("missing",new LinkedHashSet<>(Arrays.asList("missing","alt"))))
        };
        SerialCraftChain chain=chain(parent,recipes,child);
        List<Stack> bag=Arrays.asList(stack("raw",1));
        Set<SerialCraftChain.RequestKey> exhausted=new HashSet<>();
        SerialCraftChain.Decision request=chain.plan(1,1,bag,exhausted);
        check(request.stock!=null && request.stock.accepts("alt")==1,"现有替代材料仍可从仓储取出");
        exhausted.add(request.stock.key);
        SerialCraftChain.Decision result=chain.plan(1,1,bag,exhausted);
        check(result.craft==null && request.stock.key.equals(result.inaccessibleStockKey()),"缺料格不借现货替代扩大可合成的上游范围");
    }

    private static void replenishHeldMaterialUsingParentsSelectedProducer() throws Exception {
        ExecutionPlan.Node sticks=node(0,"stick",4,Arrays.asList("plank"));
        ExecutionPlan.Node handle=node(1,"handle",1,Arrays.asList("stick"));
        ExecutionPlan.Node root=node(2,"tool",1,Arrays.asList("stick","handle"),0,1);
        WorkbenchSelection[] choices={
            recipe(sticks,Arrays.asList("plank")),recipe(handle,Arrays.asList("stick")),
            recipe(root,Arrays.asList("stick","handle"))
        };
        SerialCraftChain chain=chain(root,choices,sticks,handle);
        Set<SerialCraftChain.RequestKey> searched=new HashSet<>();
        SerialCraftChain.Decision first=afterSearching(chain,2,1,Arrays.asList(stack("stick",1),stack("plank",1)),searched);
        requireCraft(first,1,"父格的木棍可由其已选配方补回，现有木棍先制把手");
        requireCraft(afterSearching(chain,2,1,Arrays.asList(stack("handle",1),stack("plank",1)),searched),0,
                "把手已确认后，才按父格绑定配方补木棍");
        SerialCraftChain.Decision shortage=afterSearching(chain,2,1,Arrays.asList(stack("stick",1)),new HashSet<>());
        check(shortage.craft==null && shortage.blockage.contains(TreeCaptureDiagnostics.identity("plank")),
                "补木棍所需木板不足时，在首次合成前指出底料");
        root=node(2,"tool",1,Arrays.asList("stick","handle"),1);
        choices[2]=recipe(root,Arrays.asList("stick","handle"));
        shortage=afterSearching(chain(root,choices,handle),2,1,Arrays.asList(stack("stick",1),stack("plank",1)),new HashSet<>());
        check(shortage.craft==null && shortage.blockage.contains(TreeCaptureDiagnostics.identity("stick")),
                "父格没有选木棍上游时，禁止借用其它配方");
    }

    private static void preserveScarceStockForAnotherBranch() throws Exception {
        ExecutionPlan.Node flexible=node(0,"flexible",1,Arrays.asList("a"));
        ExecutionPlan.Node strict=node(1,"strict",1,Arrays.asList("a"));
        ExecutionPlan.Node root=node(2,"root",1,Arrays.asList("flexible","strict"),0,1);
        WorkbenchSelection[] recipes = {
            recipe(flexible,Arrays.asList("a"),null,Collections.singletonMap("a",new LinkedHashSet<>(Arrays.asList("a","b")))),
            recipe(strict,Arrays.asList("a")),
            recipe(root,Arrays.asList("flexible","strict"))
        };
        SerialCraftChain chain=chain(root,recipes,flexible,strict);
        Set<SerialCraftChain.RequestKey> exhausted=new HashSet<>();
        List<Stack> bag=Arrays.asList(stack("a",1),stack("b",1));
        exhausted.add(chain.plan(2,1,bag,exhausted).stock.key);
        exhausted.add(chain.plan(2,1,bag,exhausted).stock.key);
        SerialCraftChain.Decision first=chain.plan(2,1,bag,exhausted);
        requireCraft(first,1,"两条上游共用原料时，先执行只能用 a 的步骤");
        check(first.grid.get(0)==0,"回退后只派发新的首个实物槽");
        SerialCraftChain.Decision second=chain.plan(2,1,Arrays.asList(stack("strict",1),stack("b",1)),exhausted);
        requireCraft(second,0,"另一个分支用 b 延续合成");
        check(second.grid.get(0)==1,"下一次从新的背包快照取替代材料");
    }

    private static void rejectAmbiguousOrNonWorkbenchProducers() throws Exception {
        ExecutionPlan.Node first=node(0,"component",1,Arrays.asList("a"));
        ExecutionPlan.Node second=node(1,"component",1,Arrays.asList("b"));
        ExecutionPlan.Node ambiguous=node(2,"root",1,Arrays.asList("component"),0,1);
        WorkbenchSelection[] recipes = {
            recipe(first,Arrays.asList("a")),recipe(second,Arrays.asList("b")),recipe(ambiguous,Arrays.asList("component"))
        };
        SerialCraftChain.Decision result=afterSearching(chain(ambiguous,recipes,first,second),2,1,
                Arrays.asList(stack("a",1),stack("b",1)),new HashSet<>());
        check(result.craft==null && result.blockage!=null && result.blockage.contains("未唯一"),
                "同一缺料连到不同上游时，保留 NEI 的边界，不猜测使用哪张配方");
        ExecutionPlan.Node child=node(0,"component",1,Arrays.asList("a"));
        ExecutionPlan.Node root=node(1,"root",1,Arrays.asList("component"),0);
        result=afterSearching(chain(root,new WorkbenchSelection[]{recipe(root,Arrays.asList("component"))},child),1,1,
                Arrays.asList(stack("a",1)),new HashSet<>());
        check(result.craft==null && result.blockage!=null && result.blockage.contains("独立配置"),
                "工作台节点不代跑没有工作台证明的机器依赖");
    }

    private static SerialCraftChain.Decision afterSearching(SerialCraftChain chain,int id,int times,List<Stack> bag,
            Set<SerialCraftChain.RequestKey> exhausted) {
        for (int i=0;i<32;i++) {
            SerialCraftChain.Decision decision=chain.plan(id,times,bag,exhausted);
            if (decision.stock==null) { return decision; }
            check(exhausted.add(decision.stock.key),"本次节点内的已查空请求无需重复查仓");
        }
        throw new AssertionError("未能结束查仓");
    }

    private static void useVerifiedStockForAWholeRunProof() throws Exception {
        String ingot="15:minecraft:ingot:0:null";
        List<String> cells=Collections.nCopies(9,ingot);
        ExecutionPlan.Node block=node(0,"block",1,cells);
        SerialCraftChain chain=chain(block,new WorkbenchSelection[]{recipe(block,cells)});
        SerialCraftChain.Decision first=chain.planWithStock(0,300,Arrays.asList(stack(ingot,8)),
                Collections.singletonMap(ingot,2692L));
        requireCraft(first,0,"已核实的仓储量参与整轮准备，但只返回首次加工");
        check(first.stock==null && first.pickups.equals(Collections.singletonMap(ingot,1L))
                && first.grid.stream().filter(slot->slot==0).count()==8,"只带回第一轮九格缺少的一件，先分配八件背包库存");
        SerialCraftChain.Decision shortfall=chain.planWithStock(0,300,Arrays.asList(stack(ingot,8)),
                Collections.singletonMap(ingot,2691L));
        check(shortfall.craft==null && shortfall.pickups.isEmpty() && shortfall.stock==null
                && shortfall.blockage.contains("×1"),"全部剩余次数仍缺一件时，不返回首次加工或取料");
        SerialCraftChain.Decision huge=chain.planWithStock(0,300,Arrays.asList(stack(ingot,9)),
                Collections.singletonMap(ingot,3000000000L));
        requireCraft(huge,0,"大仓库存保持长整型，无需伪造实物堆");
        check(huge.pickups.isEmpty(),"首次加工的九件已经全在背包里");
    }

    private static void leaveSharedCandidatesForStrictCells() throws Exception {
        ExecutionPlan.Node root=node(0,"result",1,Arrays.asList("material","common"));
        WorkbenchSelection choice=recipe(root,Arrays.asList("material","common"),null,
                Collections.singletonMap("material",new LinkedHashSet<>(Arrays.asList("material","common","alternate"))));
        SerialCraftChain chain=chain(root,new WorkbenchSelection[]{choice});
        Map<String,Long> warehouse=new LinkedHashMap<>();
        warehouse.put("material",10L);
        warehouse.put("common",10L);
        SerialCraftChain.Decision first=chain.planWithStock(0,10,Arrays.asList(stack("common",1),stack("alternate",1)),warehouse);
        requireCraft(first,0,"背包替代材料参与整轮分配");
        check(first.grid.get(0)==1 && first.grid.get(3)==0 && first.pickups.isEmpty(),
                "第一轮先用背包替代材料，唯一共同材料留给严格格");
        SerialCraftChain.Decision next=chain.planWithStock(0,10,Arrays.asList(stack("common",1)),warehouse);
        requireCraft(next,0,"仓储可以补齐无替代库存的那一格");
        check(next.grid.get(0)==-1 && next.grid.get(3)==0 && next.pickups.equals(Collections.singletonMap("material",1L)),
                "第一轮只取原配方材料，已占用的同一背包物品不会重复分配");
    }

    private static void projectUpstreamRunsBeforeSchedulingAPickup() throws Exception {
        String log="13:minecraft:log:0:null";
        ExecutionPlan.Node plank=node(0,"plank",4,Arrays.asList(log));
        ExecutionPlan.Node root=node(1,"result",1,Arrays.asList("plank","plank","plank"),0);
        SerialCraftChain chain=chain(root,new WorkbenchSelection[]{recipe(plank,Arrays.asList(log)),
                recipe(root,Arrays.asList("plank","plank","plank"))},plank);
        SerialCraftChain.Decision first=chain.planWithStock(1,4,Collections.emptyList(),Collections.singletonMap(log,3L));
        requireCraft(first,0,"核实三轮木板所需木料后，先生产一轮上游配方");
        check(first.pickups.equals(Collections.singletonMap(log,1L)),"共享的三次上游只取当前工作台填格所需一件");
        SerialCraftChain.Decision shortage=chain.planWithStock(1,4,Collections.emptyList(),Collections.singletonMap(log,2L));
        check(shortage.craft==null && shortage.pickups.isEmpty() && shortage.blockage.contains("minecraft:log@0 ×1"),
                "上游第三次仍差一个时，在首次填格前报出原料身份和缺口");
    }

    private static void summarizeSharedStockAndReturns()throws Exception {
        String log="13:minecraft:log:0:null", saw="13:minecraft:saw:0:null";
        ExecutionPlan.Node firstBoards=node(0,"board",4,Arrays.asList(log));
        ExecutionPlan.Node secondBoards=node(1,"board",4,Arrays.asList(log));
        ExecutionPlan.Node handle=node(2,"handle",1,Arrays.asList("board",saw),0);
        ExecutionPlan.Node frame=node(3,"frame",1,Arrays.asList("board",saw),1);
        ExecutionPlan.Node root=node(4,"result",1,Arrays.asList("handle","frame",saw),2,3);
        SerialCraftChain chain=chain(root,new WorkbenchSelection[]{
                recipe(firstBoards,Arrays.asList(log)),recipe(secondBoards,Arrays.asList(log)),
                recipe(handle,Arrays.asList("board",saw),saw,Collections.emptyMap()),
                recipe(frame,Arrays.asList("board",saw),saw,Collections.emptyMap()),
                recipe(root,Arrays.asList("handle","frame",saw),saw,Collections.emptyMap())},
                firstBoards,secondBoards,handle,frame);
        List<Stack> bag=Collections.emptyList();
        Map<String,Long> warehouse=Collections.emptyMap();
        SerialCraftChain.Decision blocked=chain.planWithStock(root.id,1,bag,warehouse);
        String message=chain.describeShortage(root.id,1,bag,warehouse,blocked);
        check(message.contains("minecraft:log@0 ×1")&&message.contains("minecraft:saw@0 ×1")&&!message.contains("×2"),
                "两个分支共用一次木板余量，同一把返还工具只统计一次："+message);
        check(chain.planWithStock(root.id,1,bag,warehouse).craft==null&&blocked.pickups.isEmpty(),
                "诊断中假定的补给不会留在实际库存或产生实物动作");
    }

    private static void omitUnneededReplacementFromShortage()throws Exception {
        String sawA="23:gregtech:gt.metatool.01:10:null",sawB="23:gregtech:gt.metatool.01:12:null";
        ExecutionPlan.Node handle=node(0,"handle",1,Arrays.asList(sawA));
        ExecutionPlan.Node root=node(1,"result",1,Arrays.asList("handle",sawB),0);
        SerialCraftChain chain=chain(root,new WorkbenchSelection[]{
                recipe(handle,Arrays.asList(sawA),sawA,
                        Collections.singletonMap(sawA,new LinkedHashSet<>(Arrays.asList(sawA,sawB)))),
                recipe(root,Arrays.asList("handle",sawB),sawB,Collections.emptyMap())},handle);
        List<Stack> bag=Collections.emptyList();
        Map<String,Long> warehouse=Collections.emptyMap();
        SerialCraftChain.Decision blocked=chain.planWithStock(root.id,1,bag,warehouse);
        String message=chain.describeShortage(root.id,1,bag,warehouse,blocked);
        check(message.endsWith("gregtech:gt.metatool.01@12 ×1")&&!message.contains("gregtech:gt.metatool.01@10"),
                "先提出的替代工具在后续复核证实能共用时从缺料扣除："+message);
    }

    private static void planFixedContainerReturnBeforeConsumer()throws Exception {
        String filled="21:minecraft:milk_bucket:0:null", empty="16:minecraft:bucket:0:null";
        ExecutionPlan.Node useEmpty=node(0,"handle",1,Collections.singletonList(empty));
        ExecutionPlan.Node drain=new ExecutionPlan.Node(1,"filled","cake",1,1,
                Collections.singletonMap(filled,1L),Collections.singletonMap(empty,1L),Collections.emptyList(),true);
        ExecutionPlan.Node root=node(2,"result",1,Arrays.asList("handle","cake"),0,1);
        WorkbenchSelection[] recipes={recipe(useEmpty,Collections.singletonList(empty)),
                recipe(drain,Collections.singletonList(filled)),recipe(root,Arrays.asList("handle","cake"))};
        SerialCraftChain chain=chain(root,recipes,useEmpty,drain);
        List<Stack> bag=Collections.emptyList();
        SerialCraftChain.Decision ready=chain.planWithStock(root.id,2,bag,Collections.singletonMap(filled,2L));
        requireCraft(ready,1,"先核对后排分支的确定返还，空桶消费方随后才能制作");
        check(ready.pickups.equals(Collections.singletonMap(filled,1L)),
                "第一次合成只请求已核实仓储里真实存在的一桶牛奶");
        Map<String,Long> oneShort=Collections.singletonMap(filled,1L);
        SerialCraftChain.Decision blocked=chain.planWithStock(root.id,2,bag,oneShort);
        check(blocked.craft==null&&blocked.pickups.isEmpty()
                &&chain.describeShortage(root.id,2,bag,oneShort,blocked).equals("工作台合成缺料：minecraft:milk_bucket@0 ×1"),
                "空桶可由另一个已绑定分支返还，整轮没第二桶牛奶时不能开始");
        SerialCraftChain unavailable=chain(root,new WorkbenchSelection[]{recipes[0],recipes[2]},useEmpty,drain);
        check(unavailable.planWithStock(root.id,2,bag,Collections.singletonMap(filled,2L)).craft==null,
                "未认证的工作台兄弟节点只能使用现货，不能推算它的容器返还");
        SerialCraftChain.Decision cakeReady=chain.planWithStock(root.id,2,Collections.singletonList(stack("cake",2)),
                Collections.singletonMap(filled,2L));
        check(cakeReady.craft==null&&cakeReady.blockage.contains("minecraft:bucket@0 ×2"),
                "同分支主产物已足，不为取得其返还物额外合成");
    }

    private static void recheckRemainingMaterialsAfterFirstVariant()throws Exception {
        ExecutionPlan.Node flexible=node(0,"frame",1,Arrays.asList("oak"));
        ExecutionPlan.Node strict=node(1,"handle",1,Arrays.asList("birch"));
        ExecutionPlan.Node root=node(2,"result",1,Arrays.asList("frame","handle"),0,1);
        WorkbenchSelection frame=recipe(flexible,Arrays.asList("oak"),null,
                Collections.singletonMap("oak",new LinkedHashSet<>(Arrays.asList("oak","birch","spruce"))));
        SerialCraftChain chain=chain(root,new WorkbenchSelection[]{frame,recipe(strict,Arrays.asList("birch")),
                recipe(root,Arrays.asList("frame","handle"))},flexible,strict);
        List<Stack> bag=Arrays.asList(stack("oak",1),stack("birch",1),stack("spruce",1));
        List<Integer> grid=new ArrayList<>(Collections.nCopies(9,-1));
        grid.set(0,1);
        check(!chain.canFinishAfter(2,1,frame,grid,bag,Collections.emptyMap()),"替代摆法不能消耗下游唯一的白桦材料");
        grid.set(0,2);
        check(chain.canFinishAfter(2,1,frame,grid,bag,Collections.emptyMap()),"另一种替代材料可用且余下路线完整");
    }

    private static void boundAlternativeGridsByDistinctMaterials()throws Exception {
        Set<String> alternatives=new LinkedHashSet<>();
        List<Stack> bag=new ArrayList<>();
        for(int item=0;item<35;item++){
            String identity="wood-"+item;
            alternatives.add(identity);
            bag.add(stack(identity,1));
        }
        bag.add(stack("wood-0",1));
        ExecutionPlan.Node node=node(0,"result",1,Arrays.asList("wood-0","wood-0"));
        WorkbenchSelection recipe=recipe(node,Arrays.asList("wood-0","wood-0"),null,
                Collections.singletonMap("wood-0",alternatives));
        List<Integer> original=new ArrayList<>(Collections.nCopies(9,-1));
        original.set(0,0);original.set(3,35);
        SerialCraftIngredients.VariantGrids grids=new SerialCraftIngredients.VariantGrids(recipe,bag,original);
        Set<List<String>> tested=new HashSet<>();
        for(List<Integer> next;(next=grids.next())!=null;){
            int first=next.get(0),second=next.get(3);
            check(first!=second&&tested.add(Arrays.asList(bag.get(first).item,bag.get(second).item)),
                    "不重复探测同物品身份的摆法，也不重复占用同一件实物");
        }
        check(tested.size()==32&&grids.limited(),"即使存在大量变体也有明确核对上限");
    }

    private static SerialCraftChain chain(ExecutionPlan.Node root,WorkbenchSelection[] choices,ExecutionPlan.Node... upstream) {
        List<ExecutionPlan.Node> nodes=new ArrayList<>(Arrays.asList(upstream));
        nodes.add(root);
        Map<Integer,WorkbenchSelection> recipes=new LinkedHashMap<>();
        for (WorkbenchSelection recipe : choices) { recipes.put(recipe.nodeId,recipe); }
        return new SerialCraftChain(ExecutionPlan.compile("fixture",nodes,Collections.singletonList(root.id)),recipes);
    }

    private static WorkbenchSelection recipe(ExecutionPlan.Node node,List<String> slots) throws Exception {
        return recipe(node,slots,null,Collections.emptyMap());
    }

    private static WorkbenchSelection recipe(ExecutionPlan.Node node,List<String> slots,String tool,Map<String,Set<String>> alternatives)
            throws Exception {
        List<String> grid=new ArrayList<>(Collections.nCopies(9,null));
        List<Set<String>> nativeChoices=new ArrayList<>(Collections.nCopies(9,null));
        List<WorkbenchSelection.Material> materials=new ArrayList<>();
        for (int i=0;i<slots.size();i++) {
            String item=slots.get(i);
            Set<String> choices=alternatives.getOrDefault(item,Collections.singleton(item));
            grid.set(i,item);
            nativeChoices.set(i,choices);
        }
        for (String item : new LinkedHashSet<>(slots)) {
            Set<String> choices=alternatives.getOrDefault(item,Collections.singleton(item));
            materials.add(new WorkbenchSelection.Material(item,Collections.singletonList(item),item,choices,item.equals(tool)));
        }
        return WorkbenchSelection.select(node,grid,materials,nativeChoices);
    }

    private static ExecutionPlan.Node node(int id,String output,long yield,List<String> materials,Integer... dependencies) {
        Map<String,Long> inputs=new LinkedHashMap<>();
        for (String item : materials) { inputs.merge(item,1L,Math::addExact); }
        return new ExecutionPlan.Node(id,"fixture-"+id,output,1,yield,inputs,Collections.emptyMap(),Arrays.asList(dependencies),true);
    }

    private static Stack stack(String item,int count) { return new Stack(item,count,64,64); }

    private static void requireCraft(SerialCraftChain.Decision decision,int id,String message) {
        check(decision.craft!=null && decision.craft.nodeId==id,message+("，阻塞="+decision.blockage));
    }

    private static void check(boolean condition,String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }
}
