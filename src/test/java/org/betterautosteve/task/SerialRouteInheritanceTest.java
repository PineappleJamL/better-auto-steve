package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 直接通过正式路线存档验证同书签组编辑后的绑定继承。 */
public final class SerialRouteInheritanceTest {
    private static final String WORLD="world";
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String TREE="nei-group:00000000-0000-0000-0000-000000000004";
    private static final String OTHER="nei-group:00000000-0000-0000-0000-000000000008";
    private static final Endpoint INPUT=Endpoint.inventory(WORLD,0,1,64,0,8,5,1);
    private static final Endpoint OUTPUT=INPUT.inventorySlot(8,6,1);
    private static final Endpoint CATALYST=INPUT.inventorySlot(8,7,1);
    private static final Endpoint TABLE=Endpoint.block(WORLD,0,2,64,0,"minecraft-workbench",1,0,-1);
    private static final Endpoint CIRCUIT=Endpoint.block(WORLD,0,1,64,0,"gt-virtual-circuit",1,0,-1);
    private static int checks;

    public static void main(String[] args)throws Exception {
        bookmarkReselectionKeepsVerifiedEndpoints();
        repeatedBranchesDoNotFollowSwappedMaterials();
        switchedItemUsesNewSlotAmount();
        linkedProducerDoesNotOverrideBookmarkPreference();
        configurationProjectionRestoresPerRunAmounts();
        splitProjectedInputsKeepTheirOwnShares();
        incompleteAndLargeCandidateRowsDoNotBlockLoading();
        automaticInputSlotsMustHaveAnExecutableBatch();
        changedTreeKeepsOnlyUniqueBindings();
        savedInputCandidatesMustMatchCurrentRecipeSlot();
        schemaEightIndependentCatalystRouteStillLoads();
        openingConfigurationDoesNotPersistClaimOrInheritance();
        ambiguousOccurrencesStayUnconfigured();
        uniqueBranchesKeepRepeatedRecipes();
        changedInputCandidatesRebindWithoutReusingOldCandidates();
        currentDiamondSlotReplacesHistoricalAlternatives();
        supplyPreviewKeepsCurrentBaseline();
        legacyRouteHasOneOwner();
        additionalRootKeepsConfiguredRecipes();
        oldScopedFileMigratesWithChangedRoots();
        addedIdenticalRecipeInheritsConfiguration();
        System.out.println("SerialRouteInheritanceTest: "+checks+" checks passed");
    }

    private static void addedIdenticalRecipeInheritsConfiguration()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-identical-add-");
        try{
            ExecutionPlan previous=tree(node(0,"root","result",1,Collections.singletonList(1)),
                    node(1,"craft","plate",1,Collections.emptyList()));
            SerialRoute.Node craft=SerialRoute.Node.craft("craft-step",1,1,TABLE);
            SerialRoute saved=new SerialRoute(WORLD,PLAYER,0,Collections.singletonList(craft))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(1,"craft",craft.id))));
            write(folder,previous,saved,TREE);
            ExecutionPlan current=ExecutionPlan.compile("added-identical",Arrays.asList(
                    node(0,"root","result",1,Collections.singletonList(1)),
                    node(1,"craft","plate",1,Collections.emptyList()),
                    node(4,"new-root","new-result",1,Collections.singletonList(5)),
                    node(5,"craft","plate",1,Collections.emptyList())),Arrays.asList(0,4));
            SerialRoute inherited=read(folder,current,TREE);
            check(inherited.recipes.group(1)!=null&&inherited.recipes.group(5)!=null,
                    "新增同配方节点自动继承已配置分组");
            check(inherited.recipes.group(5).nodeIds.size()==1
                    &&inherited.nodes.stream().anyMatch(value->value.kind.craft()&&Integer.valueOf(5).equals(value.craftRecipeNodeId())),
                    "新增节点复制机器步骤并改用自己的配方编号");
            String copied=inherited.recipes.group(5).nodeIds.get(0);
            check(!copied.equals(craft.id)&&inherited.recipes.group(1).nodeIds.equals(Collections.singletonList(craft.id)),
                    "新旧节点保留独立操作 ID");

            Path previewFolder=Files.createTempDirectory(Paths.get("build"),"serial-route-identical-preview-");
            try{
                write(previewFolder,previous,saved,TREE);
                SerialRoute preview1=readForSupply(previewFolder,current);
                SerialRoute preview2=readForSupply(previewFolder,current);
                check(preview1.recipes.group(5).nodeIds.equals(preview2.recipes.group(5).nodeIds)
                        &&preview1.nodes.stream().map(value->value.id).collect(java.util.stream.Collectors.toList())
                        .equals(preview2.nodes.stream().map(value->value.id).collect(java.util.stream.Collectors.toList())),
                        "重复补料预览保持新增节点和操作 ID 稳定");
            }finally{deleteTree(previewFolder);}

            SerialRecipeConfiguration clearedConfig=new SerialRecipeConfiguration(Collections.singletonList(
                    new Group(1,"craft",Collections.emptyList(),Collections.emptyMap())));
            write(folder,previous,saved.withRecipes(clearedConfig),TREE);
            SerialRoute cleared=read(folder,current,TREE);
            check(cleared.recipes.group(1)!=null&&cleared.recipes.group(1).nodeIds.isEmpty()
                    &&cleared.recipes.group(5)==null,"主动清空的同配方不自动恢复");

            SupplyLink link=new SupplyLink(false,"ore","ore","nei-group:00000000-0000-0000-0000-000000000004","craft");
            write(folder,previous,saved.withSupplyLinks(Collections.singletonList(link)),TREE);
            SerialRoute linked=read(folder,current,TREE);
            check(linked.recipes.group(5)==null,"存在链接来源时不自动复制生产配置");

            ExecutionPlan ambiguousPrevious=tree(node(0,"root","result",1,Arrays.asList(1,6)),
                    node(1,"craft","plate",1,Collections.emptyList()),
                    node(6,"craft","plate",1,Collections.emptyList()));
            SerialRoute.Node craft6=SerialRoute.Node.craft("craft-step-6",6,1,TABLE);
            SerialRoute ambiguousSaved=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(craft,craft6))
                    .withRecipes(new SerialRecipeConfiguration(Arrays.asList(group(1,"craft",craft.id),
                            group(6,"craft",craft6.id))));
            ExecutionPlan ambiguousCurrent=ExecutionPlan.compile("ambiguous-identical",Arrays.asList(
                    node(0,"root","result",1,Arrays.asList(1,6)),
                    node(1,"craft","plate",1,Collections.emptyList()),
                    node(6,"craft","plate",1,Collections.emptyList()),
                    node(7,"new-root","new-result",1,Collections.singletonList(5)),
                    node(5,"craft","plate",1,Collections.emptyList())),Arrays.asList(0,7));
            write(folder,ambiguousPrevious,ambiguousSaved,TREE);
            check(read(folder,ambiguousCurrent,TREE).recipes.group(5)==null,
                    "多个同配方来源时不自动选择来源");
        }finally{deleteTree(folder);}
    }

    private static void configurationProjectionRestoresPerRunAmounts()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-projection-");
        try{
            ExecutionPlan projection=tree(
                    new ExecutionPlan.Node(0,"assembly","result",16,1,Collections.singletonMap("plate",16L),
                            Collections.emptyMap(),Collections.singletonMap("water",2304L),Collections.singletonList(1),true),
                    new ExecutionPlan.Node(1,"hammer","plate",2,4,Collections.emptyMap(),
                            Collections.emptyMap(),Collections.emptyList(),true))
                    .asConfigurationOnly(String.join("",Collections.nCopies(64,"a")));
            ExecutionPlan verified=tree(
                    new ExecutionPlan.Node(0,"assembly","result",16,8,Collections.singletonMap("plate",8L),
                            Collections.emptyMap(),Collections.singletonMap("water",1152L),Collections.singletonList(1),true),
                    new ExecutionPlan.Node(1,"hammer","plate",2,4,Collections.singletonMap("ore",1L),
                            Collections.emptyMap(),Collections.emptyList(),true));
            SerialRoute.Node plate=new SerialRoute.Node("plate",SerialRoute.Kind.ITEM_INPUT,"plate",16,INPUT,null);
            SerialRoute.Node liquid=new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,"water",2304,null,
                    new org.betterautosteve.inventory.GenericFluidPort.Address(WORLD,0,3,64,0,2));
            SerialRoute.Node output=new SerialRoute.Node("result",SerialRoute.Kind.ITEM_OUTPUT,"result",1,OUTPUT,null);
            SerialRoute.Node ore=new SerialRoute.Node("ore",SerialRoute.Kind.ITEM_INPUT,"ore",0,INPUT,null);
            Group assembly=new Group(0,"assembly",Arrays.asList(plate.id,liquid.id,output.id),Collections.emptyMap());
            Group hammer=group(1,"hammer",ore.id);
            SerialRoute saved=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(plate,liquid,output,ore))
                    .withRecipes(new SerialRecipeConfiguration(Arrays.asList(assembly,hammer)));
            Path file=SerialRouteStore.write(folder,projection,saved,TREE);
            byte[] before=Files.readAllBytes(file);
            SerialRoute resolved=readForSupply(folder,verified);
            check(resolved.nodes.size()==4&&resolved.nodes.get(0).amount==8&&resolved.nodes.get(1).amount==1152
                    &&resolved.nodes.get(2).amount==8&&resolved.nodes.get(3).amount==1,
                    "同树配置投影总量、占位产率和余量抵扣的零需求回到当前 NEI 每份量");
            check(resolved.nodes.get(3).item.toData().equals(INPUT.toData())&&resolved.recipes.group(1).nodeIds.equals(hammer.nodeIds)
                    &&Arrays.equals(before,Files.readAllBytes(file)),"启动内存重算不改实际槽、步骤归属或保存基线");
            SerialRoute deferred=readForSupply(folder,verified.withUnavailableRecipes(Collections.singletonMap(1,"原生槽无法解析")));
            check(deferred.nodes.size()==4&&deferred.nodes.get(3).amount==0&&deferred.nodes.get(0).amount==8,
                    "未解析分支只保留原有绑定，其余分支仍使用已核验数量");
            SerialRoute.Node manual=new SerialRoute.Node(plate.id,plate.kind,plate.identity,7,plate.item,null);
            write(folder,projection,saved.withNodes(Arrays.asList(manual,liquid,output,ore)),TREE);
            check(readForSupply(folder,verified).nodes.get(0).amount==8,"手填用量按原生配方恢复");
            SerialRoute.Node threshold=new SerialRoute.Node(output.id,output.kind,output.identity,5,output.item,null);
            write(folder,projection,saved.withNodes(Arrays.asList(manual,liquid,threshold,ore)),TREE);
            check(readForSupply(folder,verified).nodes.get(2).amount==5,"重算投入不改变玩家的独立输出检测门槛");
            ExecutionPlan changed=tree(node(0,"assembly","result",16,Collections.singletonList(1)),
                    node(1,"different","plate",2,Collections.emptyList()));
            check(readForSupply(folder,changed).recipes.group(1)==null,"异配方不能借余量抵扣绑定旧端点");
            ExecutionPlan strict=tree(node(0,"assembly","result",16,Collections.emptyList()));
            SerialRoute zero=new SerialRoute(WORLD,PLAYER,0,Collections.singletonList(ore))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"assembly",ore.id))));
            write(folder,strict,zero,TREE);
            check(readForSupply(folder,strict).nodes.get(0).amount==1,"普通存档中有端点的零用量也恢复为当前单份投入");
        }finally{deleteTree(folder);}
    }

    private static ExecutionPlan.Node cut(int id,String fluid,boolean candidates,boolean projected){
        String other="water".equals(fluid)?"oil":"water";
        long amount="water".equals(fluid)?337L:84L;
        return new ExecutionPlan.Node(id,"cut","sheet",16,8,Collections.singletonMap("plate",projected?2L:1L),
                Collections.emptyMap(),Collections.singletonMap(fluid,projected?amount*2:amount),Collections.emptyList(),
                true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),8,false,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonList("sheet"),Collections.emptyMap(),
                candidates?Collections.singletonMap(fluid,Arrays.asList(fluid,other)):Collections.emptyMap(),
                candidates?Collections.singletonMap(fluid,Collections.singletonMap(other,"water".equals(other)?337L:84L)):Collections.emptyMap());
    }

    private static void bookmarkReselectionKeepsVerifiedEndpoints()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-switch-");
        try{
            for(boolean projection:Arrays.asList(true,false)){
                ExecutionPlan previous=tree(cut(18,"oil",!projection,projection));
                if(projection){previous=previous.asConfigurationOnly(String.join("",Collections.nCopies(64,"a")));}
                ExecutionPlan current=tree(cut(18,"water",true,false));
                SerialRoute.Node feed=new SerialRoute.Node("old-port",SerialRoute.Kind.FLUID_INPUT,"oil",100,null,
                        new org.betterautosteve.inventory.GenericFluidPort.Address(WORLD,0,3,64,0,2));
                SerialRoute.Node item=new SerialRoute.Node("old-slot",SerialRoute.Kind.ITEM_INPUT,"plate",3,INPUT,null);
                Group cut=new Group(18,"cut",Arrays.asList(feed.id,item.id),Collections.singletonMap(
                        SerialRecipeConfiguration.fluidKey(feed.fluid,"oil"),SerialRecipeConfiguration.Capacity.fluid(1000)));
                SerialRoute saved=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(feed,item))
                        .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(cut)));
                Path file=SerialRouteStore.write(folder,previous,saved,TREE);
                byte[] before=Files.readAllBytes(file);
                SerialRoute rebound=open(folder,current,TREE,false);
                check(rebound.nodes.size()==2&&rebound.recipes.group(18)!=null,"切换同槽合法流体不丢失旧配置，投影="+projection);
                SerialRoute.Node water=rebound.nodes.get(0);
                check(water.identity.equals("water")&&water.amount==337&&water.fluid.toData().equals(feed.fluid.toData())
                        &&rebound.nodes.get(1).amount==1,"新候选按当前单份用量重绑，原物理端点不变");
                check(!rebound.recipes.group(18).capacities.containsKey(SerialRecipeConfiguration.fluidKey(feed.fluid,"water")),
                        "旧容量不自动授予新材料");
                check(readForSupply(folder,current).nodes.get(0).amount==337&&Arrays.equals(before,Files.readAllBytes(file)),
                        "启动和预览同量且不改原基线");
                check(readForSupply(folder,tree(cut(18,"water",false,false))).recipes.group(18)==null,
                        "同一个配方键不足以证明可把旧端口改绑为其它材料");
            }
        }finally{deleteTree(folder);}
    }

    private static void repeatedBranchesDoNotFollowSwappedMaterials()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-swapped-");
        try{
            ExecutionPlan.Node root=node(0,"root","result",1,Arrays.asList(1,2));
            ExecutionPlan.Node left=node(1,"left","left-result",1,Collections.singletonList(3));
            ExecutionPlan.Node right=node(2,"right","right-result",1,Collections.singletonList(4));
            ExecutionPlan old=tree(root,left,right,cut(3,"oil",true,false),cut(4,"water",true,false));
            ExecutionPlan current=tree(root,left,right,cut(3,"water",true,false),cut(4,"oil",true,false));
            SerialRoute.Node a=new SerialRoute.Node("a",SerialRoute.Kind.FLUID_INPUT,"oil",84,null,
                    new org.betterautosteve.inventory.GenericFluidPort.Address(WORLD,0,3,64,0,2));
            SerialRoute.Node b=new SerialRoute.Node("b",SerialRoute.Kind.FLUID_INPUT,"water",337,null,
                    new org.betterautosteve.inventory.GenericFluidPort.Address(WORLD,0,4,64,0,2));
            SerialRoute saved=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(a,b)).withRecipes(
                    new SerialRecipeConfiguration(Arrays.asList(group(3,"cut",a.id),group(4,"cut",b.id))));
            write(folder,old,saved,TREE);
            SerialRoute next=readForSupply(folder,current);
            check(next.recipes.group(3).nodeIds.contains(a.id)&&next.recipes.group(4).nodeIds.contains(b.id)
                    &&next.nodes.get(0).amount==337&&next.nodes.get(1).amount==84,
                    "交换两个同配方分支的候选后各自物理绑定不得随材料互串");
        }finally{deleteTree(folder);}
    }

    private static void splitProjectedInputsKeepTheirOwnShares()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-projection-split-");
        try{
            ExecutionPlan projection=tree(new ExecutionPlan.Node(0,"mix","result",4,1,Collections.singletonMap("ore",12L),
                    Collections.emptyMap(),Collections.emptyList(),true)).asConfigurationOnly(String.join("",Collections.nCopies(64,"b")));
            ExecutionPlan strict=tree(new ExecutionPlan.Node(0,"mix","result",4,1,Collections.singletonMap("ore",3L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                    false,Collections.emptyMap(),1,false,Collections.singletonMap("ore",Arrays.asList("ore","other"))));
            SerialRoute.Node left=new SerialRoute.Node("ore",SerialRoute.Kind.ITEM_INPUT,"ore",6,INPUT,null);
            SerialRoute.Node right=new SerialRoute.Node("ore~slot1",SerialRoute.Kind.ITEM_INPUT,"ore",6,OUTPUT,null);
            Group group=new Group(0,"mix",Arrays.asList(left.id,right.id),Collections.emptyMap());
            SerialRoute saved=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(left,right))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
            write(folder,projection,saved,TREE);
            SerialRoute current=readForSupply(folder,strict);
            check(current.nodes.size()==2&&current.nodes.get(0).amount==2&&current.nodes.get(1).amount==1
                    &&current.recipes.slotCandidates.isEmpty(),"同材质多槽按原绑定顺序分配，不给每槽重复填满一份候选数量");
            List<SerialRecipeConfiguration.Candidate> all=Arrays.asList(
                    new SerialRecipeConfiguration.Candidate(false,"ore",3,"NEI",true),
                    new SerialRecipeConfiguration.Candidate(false,"other",3,"NEI",true));
            SerialRecipeConfiguration.SlotCandidates first=new SerialRecipeConfiguration.SlotCandidates(0,left.id,true,false,
                    INPUT,null,all);
            SerialRecipeConfiguration.SlotCandidates second=new SerialRecipeConfiguration.SlotCandidates(0,right.id,true,false,
                    OUTPUT,null,all);
            write(folder,strict,saved.withRecipes(saved.recipes.withSlotCandidates(Arrays.asList(first,second))),TREE);
            SerialRoute split=readForSupply(folder,strict);
            check(split.recipes.slotCandidates.isEmpty()&&split.nodes.size()==2
                    &&split.nodes.get(0).amount+split.nodes.get(1).amount==3,
                    "相同物料已经绑定多个允许端点时，完整同槽候选交给统一容量分配，不重复冻结每槽一份");
            SerialRecipeConfiguration.SlotCandidates narrow=new SerialRecipeConfiguration.SlotCandidates(0,right.id,true,false,
                    OUTPUT,null,Collections.singletonList(all.get(0)));
            write(folder,strict,saved.withRecipes(saved.recipes.withSlotCandidates(Arrays.asList(first,narrow))),TREE);
            check(readForSupply(folder,strict).recipes.slotCandidates.size()==2,"不抹去不等价的多槽绑定");
        }finally{deleteTree(folder);}
    }

    private static void switchedItemUsesNewSlotAmount()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-switched-item-");
        try{
            ExecutionPlan old=tree(node(0,"mix","result",1,Collections.emptyList()));
            ExecutionPlan current=tree(new ExecutionPlan.Node(0,"mix","result",1,1,Collections.singletonMap("dust",3L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                    false,Collections.emptyMap(),1,false,Collections.singletonMap("dust",Arrays.asList("dust","ore")),
                    Collections.singletonMap("dust",Collections.singletonMap("ore",1L)),Collections.singletonList("result"),
                    Collections.emptyMap()));
            SerialRoute.Node feed=new SerialRoute.Node("old",SerialRoute.Kind.ITEM_INPUT,"ore",7,INPUT,null);
            SerialRecipeConfiguration.SlotCandidates slot=new SerialRecipeConfiguration.SlotCandidates(0,feed.id,true,false,
                    INPUT,null,Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"ore",1,"NEI",true)));
            write(folder,old,new SerialRoute(WORLD,PLAYER,0,Collections.singletonList(feed))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"mix",feed.id)),
                            Collections.singletonList(slot))),TREE);
            SerialRoute next=readForSupply(folder,current);
            check(next.nodes.get(0).identity.equals("dust")&&next.nodes.get(0).amount==3
                    &&next.nodes.get(0).item.sameInventorySlot(INPUT),"物品切换到同槽另一用量，旧手填数无效");
            List<SerialRecipeConfiguration.Candidate> candidates=next.recipes.slotCandidates.get(0).candidates;
            check(candidates.size()==2&&candidates.get(0).identity.equals("dust")&&candidates.get(0).amount==3
                    &&candidates.get(1).identity.equals("ore")&&candidates.get(1).amount==1,"候选顺序和用量遵循当前树");
        }finally{deleteTree(folder);}
    }

    /** 正式第 36 组卷板机使用 GT 上游板作路线绑定，但同槽书签优先选择匠魂板。 */
    private static void linkedProducerDoesNotOverrideBookmarkPreference()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-linked-preference-");
        try{
            String gt="23:gregtech:gt.metaitem.01:11804:null",bookmark="20:TConstruct:materials:18:null";
            ExecutionPlan plan=tree(new ExecutionPlan.Node(0,"press","dense",1,1,Collections.singletonMap(gt,9L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                    false,Collections.emptyMap(),1,false,Collections.singletonMap(gt,Arrays.asList(bookmark,gt))),
                    node(1,"solidifier",gt,9,Collections.emptyList()));
            SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,gt,9,INPUT,null);
            SerialRoute.Node out=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"dense",1,OUTPUT,null);
            Map<String,SerialRecipeConfiguration.Capacity> caps=new java.util.LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(INPUT,gt),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.alternativeItemKey(INPUT,gt,bookmark),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(OUTPUT,"dense"),SerialRecipeConfiguration.Capacity.item(64,64));
            Group group=new Group(0,"press",Arrays.asList(feed.id,out.id),caps);
            SerialRecipeConfiguration.SlotCandidates previous=new SerialRecipeConfiguration.SlotCandidates(0,feed.id,true,false,
                    INPUT,null,Arrays.asList(new SerialRecipeConfiguration.Candidate(false,gt,9,"NEI",true),
                    new SerialRecipeConfiguration.Candidate(false,bookmark,9,"NEI",true)));
            for(boolean explicit:new boolean[]{true,false}){
                SerialRoute saved=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(feed,out)).withRecipes(new SerialRecipeConfiguration(
                        Collections.singletonList(group),explicit?Collections.singletonList(previous):Collections.emptyList()));
                write(folder,plan,saved,TREE);
                SerialRoute current=readForSupply(folder,plan);
                check(current.nodes.get(0).identity.equals(gt)&&current.nodes.get(0).item.sameInventorySlot(INPUT)
                        &&current.recipes.group(0).capacities.keySet().equals(caps.keySet()),"不得改写上游绑定、端点和容量授权");
                Map<String,Long> stock=new java.util.LinkedHashMap<>();stock.put(gt,9L);stock.put(bookmark,9L);
                for(boolean enough:new boolean[]{true,false}){
                    if(!enough){stock.put(bookmark,8L);}
                    SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,current,stock,Collections.emptyMap());
                    SlotCandidateAllocator.Result allocation=result.slotInputAllocations.get(0).get(0);
                    String selected=enough?bookmark:gt;
                    check(result.missing.isEmpty()&&allocation.consumedItems.equals(Collections.singletonMap("i:"+selected,9L)),
                            "完整库存优先书签，不够一份才用上游板 "+allocation.consumedItems);
                    SerialRecipePlan.Batch batch=SerialRecipePlan.batchWithSlotInputs(plan,current,0,1,1,
                            Collections.singletonMap(feed.id,selected));
                    check(batch.nodes.get(0).identity.equals(selected)&&batch.nodes.get(0).amount==9,
                            "冻结批次按同一授权槽和实际候选单份量投料");
                }
            }
            caps.remove(SerialRecipeConfiguration.alternativeItemKey(INPUT,gt,bookmark));
            Group limited=new Group(0,"press",Arrays.asList(feed.id,out.id),caps);
            write(folder,plan,new SerialRoute(WORLD,PLAYER,0,Arrays.asList(feed,out))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(limited))),TREE);
            Map<String,Long> stock=new java.util.LinkedHashMap<>();stock.put(gt,9L);stock.put(bookmark,9L);
            SerialRecipePlan.Result restricted=SerialRecipePlan.calculate(plan,readForSupply(folder,plan),stock,Collections.emptyMap());
            check(restricted.slotInputAllocations.get(0).get(0).runs(feed.id,gt)==1,
                    "书签现货未获得该端口容量授权时仍须使用允许的上游身份");
        }finally{deleteTree(folder);}
    }

    private static void incompleteAndLargeCandidateRowsDoNotBlockLoading()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-unbound-");
        try{
            List<String> variants=new ArrayList<>();
            variants.add("ore");
            for(int i=0;i<65;i++){variants.add("ore-"+i);}
            ExecutionPlan plan=tree(new ExecutionPlan.Node(0,"machine","result",1,1,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                    false,Collections.emptyMap(),1,false,Collections.singletonMap("ore",variants)));
            SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",1,INPUT,null);
            SerialRoute route=new SerialRoute(WORLD,PLAYER,0,Collections.singletonList(feed))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"machine",feed.id))));
            write(folder,plan,route,TREE);
            SerialRoute large=readForSupply(folder,plan);
            check(large.nodes.get(0).item.sameInventorySlot(INPUT)&&large.recipes.slotCandidates.isEmpty(),
                    "超出逐槽持久化规模时保留授权端点，不能截取前64候选");
            SerialRecipeConfiguration.SlotCandidates saved=new SerialRecipeConfiguration.SlotCandidates(0,"feed",true,false,
                    INPUT,null,Arrays.asList(new SerialRecipeConfiguration.Candidate(false,"ore",1,"NEI",true),
                    new SerialRecipeConfiguration.Candidate(false,"ore-64",1,"NEI",true),
                    new SerialRecipeConfiguration.Candidate(false,"removed",1,"NEI",true)));
            write(folder,plan,route.withRecipes(route.recipes.withSlotCandidates(Collections.singletonList(saved))),TREE);
            SerialRoute explicit=readForSupply(folder,plan);
            check(explicit.recipes.slotCandidates.size()==1&&explicit.recipes.slotCandidates.get(0).candidates.stream()
                    .map(value->value.identity).collect(java.util.stream.Collectors.toList()).equals(Arrays.asList("ore","ore-64")),
                    "显式槽遇到大候选集时仅沿用旧授权与本槽当前候选的交集");
            ExecutionPlan small=tree(node(0,"repeat","result",1,Collections.emptyList()));
            SerialRoute unbound=route.withNodes(Collections.singletonList(new SerialRoute.Node(feed.id,feed.kind,feed.identity,1,null,null)))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group(0,"repeat",feed.id))));
            write(folder,small,unbound,TREE);
            SerialRoute incomplete=readForSupply(folder,small);
            check(incomplete.nodes.get(0).item==null&&incomplete.recipes.slotCandidates.isEmpty()
                    &&!incomplete.configurationProblem().isEmpty(),"未绑定端点可读但不能生成可投料的候选");
            ExecutionPlan mixed=tree(new ExecutionPlan.Node(0,"repeat","result",1,1,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.singletonMap("water",144L),Collections.emptyList(),true,
                    ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                    Collections.singletonMap("ore",Arrays.asList("ore","alternative"))));
            SerialRoute.Node water=new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,"water",144,null,
                    new org.betterautosteve.inventory.GenericFluidPort.Address(WORLD,0,3,64,0,2));
            SerialRoute mixedRoute=route.withNodes(Arrays.asList(feed,water)).withRecipes(new SerialRecipeConfiguration(
                    Collections.singletonList(new Group(0,"repeat",Arrays.asList(feed.id,water.id),Collections.emptyMap()))));
            write(folder,mixed,mixedRoute,TREE);
            check(readForSupply(folder,mixed).recipes.slotCandidates.isEmpty(),"混合配方沿用原生容量适配，不能进入纯物品逐槽批次");
        }finally{deleteTree(folder);}
    }

    private static void automaticInputSlotsMustHaveAnExecutableBatch()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-batch-");
        try{
            Map<String,List<String>> alternatives=Collections.singletonMap("ore",Arrays.asList("ore","other"));
            ExecutionPlan fluid=tree(new ExecutionPlan.Node(0,"melt","water",2000,1000,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,
                    false,Collections.emptyMap(),1000,false,alternatives));
            SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",1,INPUT,null);
            org.betterautosteve.inventory.GenericFluidPort.Address port=
                    new org.betterautosteve.inventory.GenericFluidPort.Address(WORLD,0,1,64,0,2);
            SerialRoute.Node output=new SerialRoute.Node("out",SerialRoute.Kind.FLUID_OUTPUT,"water",1000,null,port);
            Map<String,SerialRecipeConfiguration.Capacity> caps=new java.util.LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(INPUT,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.alternativeItemKey(INPUT,"ore","other"),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.fluidKey(port,"water"),SerialRecipeConfiguration.Capacity.fluid(16000));
            SerialRoute route=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(feed,output)).withRecipes(new SerialRecipeConfiguration(
                    Collections.singletonList(new Group(0,"melt",Arrays.asList(feed.id,output.id),caps))));
            write(folder,fluid,route,TREE);
            SerialRoute current=readForSupply(folder,fluid);
            Map<String,Long> stock=new java.util.LinkedHashMap<>();
            stock.put("ore",1L);stock.put("other",1L);
            SerialRecipePlan.Result result=SerialRecipePlan.calculate(fluid,current,stock,Collections.emptyMap());
            SerialRecipePlan.Batch second=SerialRecipePlan.batch(fluid,current,0,1,1000,
                    Collections.singletonMap("ore",Collections.singletonMap("other",1L)));
            check(current.recipes.slotCandidates.isEmpty()&&result.missing.isEmpty()&&result.machineItemBudgets.get(0).get("ore").equals(stock)
                    &&result.batches.get(0).runs==1&&result.batches.get(0).nodes.get(0).identity.equals("ore")
                    &&second.runs==1&&second.nodes.get(0).identity.equals("other")&&second.nodes.get(1).amount==1000,
                    "纯物品投料制流体时沿用逐身份预算，首批树选现货、次批替代现货");
            SerialRecipeConfiguration.SlotCandidates explicit=new SerialRecipeConfiguration.SlotCandidates(0,feed.id,true,false,
                    INPUT,null,Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"ore",1,"PLAYER",true)));
            write(folder,fluid,route.withRecipes(route.recipes.withSlotCandidates(Collections.singletonList(explicit))),TREE);
            SerialRoute restricted=readForSupply(folder,fluid);
            check(restricted.recipes.slotCandidates.size()==1&&restricted.recipes.slotCandidates.get(0).item.sameInventorySlot(INPUT),
                    "不支持逐槽批次时不能丢弃玩家已保存的输入端点限制");
            for(String mode:Arrays.asList("ordinary","return","alternatives")){
                Map<String,Long> outputs=new java.util.LinkedHashMap<>();
                outputs.put("plate",1L);
                if(mode.equals("alternatives")){outputs.put("sheet",1L);}
                ExecutionPlan plan=tree(new ExecutionPlan.Node(0,"press","plate",1,1,Collections.singletonMap("ore",1L),
                        mode.equals("return")?Collections.singletonMap("empty",1L):Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),
                        true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,alternatives,Collections.emptyMap(),
                        new ArrayList<>(outputs.keySet())));
                Group group=new Group(0,"press",Collections.singletonList(feed.id),Collections.emptyMap(),outputs,Collections.emptyMap());
                SerialRoute item=new SerialRoute(WORLD,PLAYER,0,Collections.singletonList(feed)).withRecipes(
                        new SerialRecipeConfiguration(Collections.singletonList(group)));
                write(folder,plan,item,TREE);
                check(readForSupply(folder,plan).recipes.slotCandidates.size()==(mode.equals("ordinary")?1:0),
                        "只为无返还、单产物身份的纯物品配方自动生成逐槽候选，模式 "+mode);
            }
        }finally{deleteTree(folder);}
    }

    private static void additionalRootKeepsConfiguredRecipes()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-added-root-");
        ExecutionPlan original=original();
        write(folder,original,configured(true),TREE);
        ExecutionPlan edited=ExecutionPlan.compile("extra-root",Arrays.asList(
                node(10,"root","result",1,Arrays.asList(11,12)),
                node(11,"craft","plate",1,Collections.emptyList()),
                node(12,"mold-route","ring",1,Collections.emptyList()),
                node(13,"added-glass","glass",1,Collections.emptyList())),Arrays.asList(10,13));
        SerialRoute preview=readForSupply(folder,edited);
        check(preview!=null&&preview.nodes.size()==5,"同组重新加配方时即使 NEI 改变根集合，已有绑定仍可读取");
        SerialRoute inherited=open(folder,edited,TREE,false);
        check(inherited.recipes.group(11)!=null&&inherited.recipes.group(12)!=null&&inherited.recipes.group(13)==null,
                "同组额外根继承原有配方，新增配方仍待配置");
        write(folder,edited,inherited,TREE);
        check(open(folder,original,TREE,false).recipes.group(3)==null,"回到旧根集合不复活已经移除的组");
        check(open(folder,edited,OTHER,false)==null,"另一书签组不会看到本组路线");
    }

    private static void schemaEightIndependentCatalystRouteStillLoads()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-schema-eight-");
        SerialRoute current=configured(true);
        SerialRoute schemaEight=current.withRecipes(new SerialRecipeConfiguration(current.recipes.groups));
        Path saved=SerialRouteStore.write(folder,original(),schemaEight);
        try{
            String json=new String(Files.readAllBytes(saved),java.nio.charset.StandardCharsets.UTF_8);
            check(json.contains("\"schema\":8"),"没有逐槽候选时仍写独立催化剂 schema 8");
            SerialRoute restored=SerialRouteStore.read(folder,original(),WORLD,PLAYER,0);
            check(restored.catalystBindings.size()==1&&restored.catalystBindings.get(0).independent(),
                    "schema 8 独立催化剂绑定保持原解码语义");
            saved=SerialRouteStore.write(folder,original(),current);
            String schemaNineJson=new String(Files.readAllBytes(saved),java.nio.charset.StandardCharsets.UTF_8);
            check(schemaNineJson.contains("\"schema\":9"),"槽候选与独立催化剂共存时写 schema 9");
            SerialRoute schemaNine=SerialRouteStore.read(folder,original(),WORLD,PLAYER,0);
            check(schemaNine.recipes.slotCandidates.size()==1&&schemaNine.catalystBindings.size()==1
                            &&schemaNine.catalystBindings.get(0).independent()
                            &&schemaNine.recipes.slotCandidates.get(0).routeNodeId.equals("feed"),
                    "schema 9 同时保留逐槽候选和独立催化剂物理授权");
        }finally{
            Files.deleteIfExists(saved);
            Files.deleteIfExists(folder);
        }
    }

    private static void savedInputCandidatesMustMatchCurrentRecipeSlot()throws Exception {
        ExecutionPlan plan=original();
        SerialRoute route=configured(true);
        SerialRecipeConfiguration.SlotCandidates unauthorized=new SerialRecipeConfiguration.SlotCandidates(2,"feed",true,
                false,INPUT,null,Arrays.asList(new SerialRecipeConfiguration.Candidate(false,"ore",1,"PLAYER",true),
                        new SerialRecipeConfiguration.Candidate(false,"foreign",1,"PLAYER",true)));
        SerialRoute forged=route.withRecipes(route.recipes.withSlotCandidates(Collections.singletonList(unauthorized)));
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-foreign-candidate-");
        try{
            write(folder,plan,forged,TREE);
            SerialRoute current=read(folder,plan,TREE);
            check(current.recipes.slotCandidates.size()==1&&current.recipes.slotCandidates.get(0).candidates.size()==1
                            &&current.recipes.slotCandidates.get(0).candidates.get(0).identity.equals("ore"),
                    "读取按当前配方刷新候选并清除不属于该输入槽的旧身份");
        }finally{deleteTree(folder);}
    }

    private static void openingConfigurationDoesNotPersistClaimOrInheritance()throws Exception {
        Path legacyFolder=Files.createTempDirectory(Paths.get("build"),"serial-route-cancel-legacy-");
        ExecutionPlan original=original();
        Path legacy=SerialRouteStore.write(legacyFolder,original,configured(true));
        Path wal=legacyFolder.resolve("task-runtime.json");byte[] walBytes="pending-wal-sentinel".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Files.write(wal,walBytes);byte[] legacyBytes=Files.readAllBytes(legacy);
        check(open(legacyFolder,original,TREE,true)!=null,"打开可认领的旧路线仍提供内存配置");
        check(Arrays.equals(legacyBytes,Files.readAllBytes(legacy))&&Arrays.equals(walBytes,Files.readAllBytes(wal))
                        &&directoryFiles(legacyFolder).size()==2,
                "打开后取消不写旧路线、认领marker、迁移路线或WAL");
        check(open(legacyFolder,original,TREE,true)!=null&&Arrays.equals(legacyBytes,Files.readAllBytes(legacy))
                        &&directoryFiles(legacyFolder).size()==2,
                "取消后重开同组仍只读旧路线且不留下磁盘认领");
        try(java.nio.file.DirectoryStream<Path> markers=Files.newDirectoryStream(legacyFolder,"serial-legacy-claim-*.json")){
            check(!markers.iterator().hasNext(),"未保存编辑不创建旧路线认领marker");
        }

        Path inheritedFolder=Files.createTempDirectory(Paths.get("build"),"serial-route-cancel-inherit-");
        Path oldScoped=writeOldScope(inheritedFolder,original,configured(true),TREE);
        byte[] oldScopedBytes=Files.readAllBytes(oldScoped);
        Files.write(inheritedFolder.resolve("task-runtime.json"),walBytes);
        ExecutionPlan edited=ExecutionPlan.compile("changed-roots",Arrays.asList(
                node(10,"root","result",1,Arrays.asList(11,12)),
                node(11,"craft","plate",1,Collections.emptyList()),
                node(12,"mold-route","ring",1,Collections.emptyList()),
                node(13,"added-glass","glass",1,Collections.emptyList())),Arrays.asList(10,13));
        SerialRoute inherited=open(inheritedFolder,edited,TREE,false);
        check(inherited!=null&&inherited.recipes.group(11)!=null,"打开时仍能在内存继承唯一旧绑定");
        check(Arrays.equals(oldScopedBytes,Files.readAllBytes(oldScoped))
                        &&Arrays.equals(walBytes,Files.readAllBytes(inheritedFolder.resolve("task-runtime.json")))
                        &&directoryFiles(inheritedFolder).size()==2,
                "打开后取消不改旧书签路线、创建新基线或改写WAL");

        Path handoffFolder=Files.createTempDirectory(Paths.get("build"),"serial-route-cancel-scope-");
        Path sharedLegacy=SerialRouteStore.write(handoffFolder,original,configured(true));
        byte[] sharedLegacyBytes=Files.readAllBytes(sharedLegacy);
        check(open(handoffFolder,original,TREE,true)!=null,"先打开旧组建立仅内存认领意图");
        SerialRoute otherGroup=open(handoffFolder,original,OTHER,true);
        check(otherGroup!=null&&Arrays.equals(sharedLegacyBytes,Files.readAllBytes(sharedLegacy)),
                "取消旧组后新组仍可只读认领，旧文件未改");
        write(handoffFolder,original,otherGroup,OTHER);
        check(open(handoffFolder,original,TREE,true)==null,
                "保存新组后marker只归新组，已取消旧组不能继续认领");
        deleteTree(legacyFolder);deleteTree(inheritedFolder);deleteTree(handoffFolder);
    }

    private static List<String> directoryFiles(Path directory)throws Exception {
        List<String> names=new ArrayList<>();try(java.nio.file.DirectoryStream<Path> files=Files.newDirectoryStream(directory)){
            for(Path file:files){names.add(file.getFileName().toString());}
        }Collections.sort(names);return names;
    }

    private static void deleteTree(Path directory)throws Exception {
        try(java.nio.file.DirectoryStream<Path> files=Files.newDirectoryStream(directory)){
            for(Path file:files){Files.deleteIfExists(file);}
        }Files.deleteIfExists(directory);
    }

    private static void oldScopedFileMigratesWithChangedRoots()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-root-migration-");
        ExecutionPlan previous=original();
        ExecutionPlan current=ExecutionPlan.compile("changed-roots",Arrays.asList(
                node(10,"root","result",1,Arrays.asList(11,12)),
                node(11,"craft","plate",1,Collections.emptyList()),
                node(12,"mold-route","ring",1,Collections.emptyList()),
                node(13,"added-glass","glass",1,Collections.emptyList())),Arrays.asList(10,13));
        Path old=writeOldScope(folder,previous,configured(true),TREE);
        byte[] oldBytes=Files.readAllBytes(old);
        check(SerialRouteStore.readSavedCatalysts(folder,PLAYER,CATALYST,Collections.singleton(TREE))
                .equals(Collections.singleton("mold")),"旧版同组的唯一绑定可用于退件");
        check(SerialRouteStore.readSavedCatalysts(folder,PLAYER,CATALYST,Collections.singleton(OTHER)).isEmpty(),
                "其它书签组不能认领旧版绑定");
        check(SerialRouteStore.readForSupply(folder,current,WORLD,PLAYER,0,OTHER)==null,"旧文件迁移核对原组 UUID");
        check(readForSupply(folder,current).nodes.size()==5,"同组补料可只读投影旧版配置");
        try(java.nio.file.DirectoryStream<Path> migrated=Files.newDirectoryStream(folder,"serial-bookmark-group-v2-*.json")){
            check(!migrated.iterator().hasNext(),"补料投影不写入迁移文件");
        }
        check(open(folder,current,TREE,false).nodes.size()==5,"正式配置继承旧组中唯一的配置");
        check(Arrays.equals(oldBytes,Files.readAllBytes(old)),"保留旧版配置文件");
        write(folder,current,open(folder,current,TREE,false),TREE);
        check(open(folder,previous,TREE,false).recipes.group(3)==null,"已迁移的路线优先于旧根对应文件");
        SerialRoute cleared=new SerialRoute(WORLD,PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        Path latest=SerialRouteStore.write(folder,current,cleared,TREE);
        check(SerialRouteStore.readSavedCatalysts(folder,PLAYER,CATALYST,Collections.singleton(TREE)).isEmpty(),
                "新版已取消绑定时不得从旧版恢复退件许可");
        Files.write(latest,new byte[]{123});
        check(SerialRouteStore.readSavedCatalysts(folder,PLAYER,CATALYST,Collections.singleton(TREE)).isEmpty(),
                "新版损坏时不得借用旧版许可");
    }

    private static Path writeOldScope(Path directory,ExecutionPlan plan,SerialRoute route,String scope)throws Exception {
        java.lang.reflect.Method key=SerialRouteStore.class.getDeclaredMethod("oldScopeKey",
                String.class,ExecutionPlan.class,String.class,String.class,int.class);
        key.setAccessible(true);
        String old=(String)key.invoke(null,scope,plan,WORLD,PLAYER,0);
        Path path=directory.resolve("serial-bookmark-group-"+old+".json");
        java.lang.reflect.Method write=SerialRouteStore.class.getDeclaredMethod("writeScoped",
                Path.class,String.class,ExecutionPlan.class,SerialRoute.class);
        write.setAccessible(true);
        write.invoke(null,path,old,plan,route);
        return path;
    }

    private static void changedTreeKeepsOnlyUniqueBindings()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-inheritance-");
        ExecutionPlan original=original();
        SerialRoute configured=configured(false);
        Path oldFile=SerialRouteStore.write(folder,original,configured);
        byte[] oldBytes=Files.readAllBytes(oldFile);
        check(open(folder,original,TREE,true).nodes.size()==5,"打开配置时可读取旧版整树路线");
        check(directoryFiles(folder).size()==1,"打开旧路线本身不建立持久基线");
        write(folder,original,configured,TREE);
        check(directoryFiles(folder).size()==3,"玩家保存后才创建认领标记和书签组基线");

        ExecutionPlan edited=tree(node(11,"root","result",13,Arrays.asList(12,13,14)),
                node(12,"craft","plate",13,Collections.emptyList()),
                node(13,"mold-route","ring",13,Collections.emptyList()),
                node(14,"new-machine","spare",13,Collections.emptyList()));
        SerialRoute inherited=read(folder,edited,TREE);
        check(inherited.nodes.size()==4&&inherited.nodes.get(0).craftRecipeNodeId()==12,"工作台绑定映射到当前节点");
        check(inherited.nodes.get(1).amount==9&&inherited.nodes.get(1).item.sameInventorySlot(CIRCUIT),"保存的电路编号和机器保持");
        check(inherited.recipes.group(13).capacities.containsKey(SerialRecipeConfiguration.itemKey(INPUT,"ore")),
                "投料槽与已核实容量继续有效");
        check(inherited.recipes.slotCandidates.size()==1&&inherited.recipes.slotCandidates.get(0).recipeNodeId==13,
                "树结构唯一映射后候选槽跟随配方节点编号");
        check(inherited.catalystBindings.get(0).recipeNodeId==13&&inherited.catalystBindings.get(0).catalystSlots.get("mold").sameInventorySlot(CATALYST),
                "显式模具绑定与同组步骤一起映射");
        check(inherited.recipes.group(14)==null&&inherited.recipes.group(3)==null,"替换配方未配置，已删节点离开当前树");
        check(read(folder,edited,OTHER)==null,"另一书签组不借用本组基线");
        check(read(folder,original,TREE).nodes.size()==4,"恢复旧树形不会复活已删绑定");
        check(Arrays.equals(oldBytes,Files.readAllBytes(oldFile)),"保留旧版路线原文件");

        write(folder,original,configured(true),OTHER);
        check(read(folder,edited,OTHER).catalystBindings.get(0).independent(),"独立模具绑定也映射到当前配方");
    }

    private static void ambiguousOccurrencesStayUnconfigured()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-ambiguity-");
        ExecutionPlan original=original();
        write(folder,original,configured(true),TREE);
        ExecutionPlan duplicates=tree(node(10,"root","result",1,Arrays.asList(11,12,13)),
                node(11,"craft","plate",1,Collections.emptyList()),
                node(12,"craft","plate",1,Collections.emptyList()),
                node(13,"mold-route","ring",1,Collections.emptyList()));
        SerialRoute inherited=read(folder,duplicates,TREE);
        check(inherited.recipes.group(11)==null&&inherited.recipes.group(12)==null,
                "同签名的新节点无法唯一对应");
        check(inherited.recipes.group(13)!=null,"歧义限于该配方");
        check(read(folder,original,TREE).recipes.group(1)==null,"已放弃的歧义绑定不会复活");

        List<SerialRoute.Node> configuredNodes=new ArrayList<>(inherited.nodes);
        configuredNodes.add(SerialRoute.Node.craft("craft-step",11,1,TABLE));
        write(folder,duplicates,inherited.withNodes(configuredNodes)
                .withRecipes(inherited.recipes.withGroup(group(11,"craft","craft-step"))),OTHER);
        check(read(folder,original,OTHER).recipes.group(1)==null,"旧树里未配置的重复配方也参与对应判定");
    }

    private static void uniqueBranchesKeepRepeatedRecipes()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-branches-");
        Endpoint leftInput=INPUT.inventorySlot(8,0,1),rightInput=INPUT.inventorySlot(8,1,1);
        ExecutionPlan previous=tree(node(0,"root","result",1,Arrays.asList(1,2)),
                node(1,"left","left-result",1,Collections.singletonList(3)),
                node(2,"right","right-result",1,Collections.singletonList(4)),
                node(3,"repeat","plate",1,Collections.emptyList()),
                node(4,"repeat","plate",1,Collections.emptyList()));
        SerialRoute.Node left=SerialRoute.Node.craft("left-binding",3,1,TABLE);
        SerialRoute.Node right=SerialRoute.Node.craft("right-binding",4,1,TABLE);
        SerialRoute.Node leftFeed=new SerialRoute.Node("left-input",SerialRoute.Kind.ITEM_INPUT,"ore",1,leftInput,null);
        SerialRoute.Node rightFeed=new SerialRoute.Node("right-input",SerialRoute.Kind.ITEM_INPUT,"ore",1,rightInput,null);
        Map<String,SerialRecipeConfiguration.Capacity> leftCap=new java.util.LinkedHashMap<>();
        leftCap.put(SerialRecipeConfiguration.itemKey(leftInput,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        leftCap.put(SerialRecipeConfiguration.alternativeItemKey(leftInput,"ore","A"),SerialRecipeConfiguration.Capacity.item(64,64));
        leftCap.put(SerialRecipeConfiguration.alternativeItemKey(leftInput,"ore","B"),SerialRecipeConfiguration.Capacity.item(64,64));
        Map<String,SerialRecipeConfiguration.Capacity> rightCap=new java.util.LinkedHashMap<>();
        rightCap.put(SerialRecipeConfiguration.itemKey(rightInput,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
        rightCap.put(SerialRecipeConfiguration.alternativeItemKey(rightInput,"ore","B"),SerialRecipeConfiguration.Capacity.item(64,64));
        rightCap.put(SerialRecipeConfiguration.alternativeItemKey(rightInput,"ore","A"),SerialRecipeConfiguration.Capacity.item(64,64));
        Group leftGroup=new Group(3,"repeat",Arrays.asList(left.id,leftFeed.id),leftCap);
        Group rightGroup=new Group(4,"repeat",Arrays.asList(right.id,rightFeed.id),rightCap);
        List<SerialRecipeConfiguration.SlotCandidates> candidates=Arrays.asList(
                new SerialRecipeConfiguration.SlotCandidates(3,leftFeed.id,true,false,leftInput,null,Arrays.asList(
                        new SerialRecipeConfiguration.Candidate(false,"ore",1,"PLAYER",true),
                        new SerialRecipeConfiguration.Candidate(false,"A",1,"PLAYER",true),
                        new SerialRecipeConfiguration.Candidate(false,"B",1,"PLAYER",true))),
                new SerialRecipeConfiguration.SlotCandidates(4,rightFeed.id,true,false,rightInput,null,Arrays.asList(
                        new SerialRecipeConfiguration.Candidate(false,"ore",1,"PLAYER",true),
                        new SerialRecipeConfiguration.Candidate(false,"B",1,"PLAYER",true),
                        new SerialRecipeConfiguration.Candidate(false,"A",1,"PLAYER",true))));
        SerialRoute route=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(left,right,leftFeed,rightFeed))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(leftGroup,rightGroup),candidates));
        write(folder,previous,route,TREE);
        ExecutionPlan current=tree(node(20,"root","result",1,Arrays.asList(22,21,25)),
                node(21,"left","left-result",1,Collections.singletonList(24)),
                node(22,"right","right-result",1,Collections.singletonList(23)),
                node(23,"repeat","plate",1,Collections.emptyList()),
                node(24,"repeat","plate",1,Collections.emptyList()),
                node(25,"added","new-item",1,Collections.emptyList()));
        SerialRoute inherited=read(folder,current,TREE);
        check(inherited.nodes.get(0).craftRecipeNodeId()==24&&inherited.nodes.get(1).craftRecipeNodeId()==23,
                "重复配方按唯一消费路径继承，即使扫描编号和父级顺序变化");
        check(inherited.recipes.group(24).nodeIds.contains("left-input")
                        &&inherited.recipes.group(23).nodeIds.contains("right-input"),
                "同键分支重排后输入端点仍分别归属原消费路径");
        SerialRecipeConfiguration.SlotCandidates leftCandidates=inherited.recipes.slotCandidates.stream()
                .filter(slot->slot.recipeNodeId==24).findFirst().orElse(null);
        SerialRecipeConfiguration.SlotCandidates rightCandidates=inherited.recipes.slotCandidates.stream()
                .filter(slot->slot.recipeNodeId==23).findFirst().orElse(null);
        check(leftCandidates!=null&&rightCandidates!=null&&leftInput.toData().equals(leftCandidates.item.toData())
                        &&rightInput.toData().equals(rightCandidates.item.toData())
                        &&leftCandidates.candidates.get(0).identity.equals("ore")
                        &&rightCandidates.candidates.get(0).identity.equals("ore"),
                "同键分支重排保留各自物理槽授权并优先树选投入");
    }

    private static void changedInputCandidatesRebindWithoutReusingOldCandidates()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-candidates-");
        ExecutionPlan previous=original();
        SerialRoute saved=configured(true);
        write(folder,previous,saved,TREE);

        List<ExecutionPlan.Node> currentNodes=new ArrayList<>();
        for(ExecutionPlan.Step step:previous.treeSteps){
            ExecutionPlan.Node old=step.node;
            if(old.id!=2){currentNodes.add(old);continue;}
            currentNodes.add(new ExecutionPlan.Node(old.id,old.recipeKey,old.output,old.target,old.outputPerRun,
                    old.inputsPerRun,old.returnsPerRun,old.fluidInputsMbPerRun,old.dependencies,true,old.outputKind,
                    old.multipleOutputs,old.catalysts,old.maximumOutputPerRun,old.verifiedChanceOutput,
                    Collections.singletonMap("ore",Arrays.asList("ore","new-ore")),Collections.emptyMap(),
                    old.verifiedOutputAlternatives,old.verifiedCatalystAlternatives));
        }
        ExecutionPlan current=ExecutionPlan.compile("new-candidates",currentNodes,previous.treeRoots);
        SerialRoute inherited=read(folder,current,TREE);
        check(inherited.recipes.group(2)!=null&&inherited.nodes.stream().anyMatch(node->node.id.equals("feed")),
                "候选增加不丢失同配方的加工站和已保存物理投料端点");
        check(inherited.recipes.slotCandidates.size()==1
                        &&inherited.recipes.slotCandidates.get(0).candidates.stream().map(value->value.identity)
                                .collect(java.util.stream.Collectors.toList()).equals(Arrays.asList("ore","new-ore")),
                "继承的投入端点刷新为当前配方候选，不复用旧候选列表");
        check(inherited.recipes.slotCandidates.get(0).candidates.stream().allMatch(value->value.amount==1&&value.consumed),
                "当前候选保留各自原生用量和消耗语义");
        write(folder,current,inherited,TREE);
        ExecutionPlan withoutFallback=original();
        SerialRoute narrowed=read(folder,withoutFallback,TREE);
        check(narrowed.recipes.slotCandidates.size()==1&&narrowed.recipes.slotCandidates.get(0).candidates.size()==1
                        &&narrowed.recipes.slotCandidates.get(0).candidates.get(0).identity.equals("ore"),
                "当前候选移除后清除旧授权，不把旧物品继续当作候选");
        deleteTree(folder);
    }

    private static void currentDiamondSlotReplacesHistoricalAlternatives()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-diamond-");
        try{
            String diamond="17:minecraft:diamond:0:null",industrial="29:IC2:itemPartIndustrialDiamond:0:null";
            String recipeKey="gt.recipe.category.macerator_recycling:"+industrial;
            ExecutionPlan both=tree(new ExecutionPlan.Node(31,recipeKey,"dust",16,1,Collections.singletonMap(diamond,1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                    false,Collections.emptyMap(),1,false,Collections.singletonMap(diamond,Arrays.asList(diamond,industrial))));
            ExecutionPlan onlyDiamond=tree(new ExecutionPlan.Node(31,recipeKey,"dust",16,1,Collections.singletonMap(diamond,1L),
                    Collections.emptyMap(),Collections.emptyList(),true));
            SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,diamond,1,INPUT,null);
            SerialRoute.Node out=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"dust",1,OUTPUT,null);
            Map<String,SerialRecipeConfiguration.Capacity> caps=new java.util.LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(INPUT,diamond),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.alternativeItemKey(INPUT,diamond,industrial),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(OUTPUT,"dust"),SerialRecipeConfiguration.Capacity.item(64,64));
            Group group=new Group(31,recipeKey,Arrays.asList(feed.id,out.id),caps);
            SerialRecipeConfiguration.SlotCandidates slot=new SerialRecipeConfiguration.SlotCandidates(31,feed.id,true,false,
                    INPUT,null,Arrays.asList(new SerialRecipeConfiguration.Candidate(false,diamond,1,"NEI",true),
                            new SerialRecipeConfiguration.Candidate(false,industrial,1,"NEI",true)));
            SerialRoute route=new SerialRoute(WORLD,PLAYER,0,Arrays.asList(feed,out)).withRecipes(
                    new SerialRecipeConfiguration(Collections.singletonList(group),Collections.singletonList(slot)));
            Path file=SerialRouteStore.write(folder,both,route,TREE);
            byte[] saved=Files.readAllBytes(file);
            SerialRoute narrowed=readForSupply(folder,onlyDiamond);
            Map<String,Long> stock=new java.util.LinkedHashMap<>();
            stock.put(industrial,16L);stock.put("dust",15L);
            SerialRecipePlan.Result missing=SerialRecipePlan.calculate(onlyDiamond,narrowed,stock,Collections.emptyMap());
            check(missing.missing.size()==1&&diamond.equals(missing.missing.get(0).identity)&&missing.missing.get(0).amount==1
                    &&missing.batches.isEmpty(),"15 份现货只缺一颗普通钻石，旧工业钻石及其容量不能抵扣或投料");
            stock.put(diamond,1L);
            SerialRecipePlan.Result ready=SerialRecipePlan.calculate(onlyDiamond,narrowed,stock,Collections.emptyMap());
            check(ready.missing.isEmpty()&&ready.runs.get(31)==1&&ready.slotInputAllocations.get(31).get(0).runs(feed.id,diamond)==1,
                    "只补一份并冻结当前唯一的普通钻石");
            stock.put("dust",16L);
            SerialRecipePlan.Result done=SerialRecipePlan.calculate(onlyDiamond,narrowed,stock,Collections.emptyMap());
            check(done.runs.isEmpty()&&done.missing.isEmpty()&&done.batches.isEmpty(),"成品现货够时不重复投料");
            check(Arrays.equals(saved,Files.readAllBytes(file))&&readForSupply(folder,both).recipes.slotCandidates.get(0).candidates.size()==2,
                    "只读核算保留旧文件，之后按新请求的真实双候选重新读取");
            Files.delete(file);
            Path legacy=SerialRouteStore.write(folder,both,route);
            byte[] before=Files.readAllBytes(legacy);
            SerialRoute claimed=open(folder,onlyDiamond,TREE,true);
            check(claimed.recipes.slotCandidates.get(0).candidates.size()==1
                    &&claimed.recipes.slotCandidates.get(0).candidates.get(0).identity.equals(diamond)
                    &&Arrays.equals(before,Files.readAllBytes(legacy)),"首次打开旧整树配置也应收窄候选，不改写旧记录");
        }finally{deleteTree(folder);}
    }

    private static void supplyPreviewKeepsCurrentBaseline()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-supply-");
        ExecutionPlan original=original();
        ExecutionPlan edited=tree(node(10,"root","result",1,Arrays.asList(11,12)),
                node(11,"craft","plate",1,Collections.emptyList()),
                node(12,"mold-route","ring",1,Collections.emptyList()));
        SerialRoute configured=configured(true);
        SerialRouteStore.write(folder,original,configured);
        check(readForSupply(folder,original)==null,"同树补料预览不能直接使用旧版路线");
        check(readForSupply(folder,edited)==null,"补料预览不为旧版路线创建书签组基线");

        Path baseline=SerialRouteStore.write(folder,original,configured,TREE);
        byte[] originalBytes=Files.readAllBytes(baseline);
        SerialRoute projected=readForSupply(folder,edited);
        check(projected.recipes.group(12)!=null&&projected.recipes.group(3)==null,"补料预览按候选树继承相同绑定");
        check(Arrays.equals(originalBytes,Files.readAllBytes(baseline)),"未选中的补料预览保留正式基线字节");
        check(read(folder,original,TREE).recipes.group(3)!=null,"预览不能移除当前树绑定");

        read(folder,edited,TREE);
        byte[] editedBytes=Files.readAllBytes(baseline);
        SerialRoute stalePreview=readForSupply(folder,original);
        check(stalePreview.recipes.group(3)==null,"过期补料预览不复活已删绑定");
        check(Arrays.equals(editedBytes,Files.readAllBytes(baseline)),"过期补料预览保留已编辑树的基线字节");
        check(read(folder,original,TREE).recipes.group(3)==null,"正式恢复旧树也只沿用当前绑定");
    }

    private static void legacyRouteHasOneOwner()throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-route-claim-");
        ExecutionPlan plan=original();
        SerialRoute legacy=configured(true);
        Path original=SerialRouteStore.write(folder,plan,legacy);
        byte[] originalBytes=Files.readAllBytes(original);
        check(open(folder,plan,OTHER,false)==null,"新建同形组不能先认领旧路线");
        check(open(folder,plan,TREE,true).nodes.size()==legacy.nodes.size(),"原组打开配置可认领旧路线");
        SerialRoute cleared=legacy.withNodes(Collections.emptyList()).withRecipes(new SerialRecipeConfiguration(Collections.emptyList()))
                .withCatalystBindings(Collections.emptyList());
        write(folder,plan,cleared,TREE);
        check(open(folder,plan,TREE,true).nodes.isEmpty(),"认领后的空配置不会回落旧档");
        check(open(folder,plan,OTHER,true)==null,"另一组无法再次认领原档");
        check(SerialRouteStore.readForSupply(folder,plan,WORLD,PLAYER,0,OTHER)==null,"新组选取补料时找不到旧档");
        expectUnknownScope(()->SerialRouteStore.readForSupply(folder,plan,WORLD,PLAYER,0,null));
        expectUnknownScope(()->SerialRouteStore.write(folder,plan,cleared,null));
        expectUnknownScope(()->open(folder,plan,"page/4",true));
        check(Arrays.equals(originalBytes,Files.readAllBytes(original)),"拒绝回落时原档字节保持");
    }

    private static void expectUnknownScope(Checked operation)throws Exception {
        try{operation.run();throw new AssertionError("身份缺失或为旧位置时禁止读写");}
        catch(IllegalArgumentException expected){checks++;}
    }

    private interface Checked { void run()throws Exception; }

    private static ExecutionPlan original(){
        return tree(node(0,"root","result",1,Arrays.asList(1,2,3)),
                node(1,"craft","plate",1,Collections.emptyList()),
                node(2,"mold-route","ring",1,Collections.emptyList()),
                node(3,"old-machine","spare",1,Collections.emptyList()));
    }

    private static ExecutionPlan.Node node(int id,String recipe,String output,long target,List<Integer> dependencies){
        if("repeat".equals(recipe)){
            return new ExecutionPlan.Node(id,recipe,output,target,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),
                    Collections.emptyMap(),dependencies,true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                    Collections.singletonMap("ore",Arrays.asList("ore","A","B")));
        }
        return new ExecutionPlan.Node(id,recipe,output,target,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),
                Collections.emptyMap(),dependencies,true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                "mold-route".equals(recipe)?Collections.singletonMap("mold",1L):Collections.emptyMap());
    }

    private static ExecutionPlan tree(ExecutionPlan.Node... recipes){
        return ExecutionPlan.compile("tree",Arrays.asList(recipes),Collections.singletonList(recipes[0].id));
    }

    private static SerialRoute configured(boolean independent){
        SerialRoute.Node craft=SerialRoute.Node.craft("craft-step",1,1,TABLE);
        SerialRoute.Node circuit=new SerialRoute.Node("circuit",SerialRoute.Kind.SET_CIRCUIT,null,9,CIRCUIT,null);
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",1,INPUT,null);
        SerialRoute.Node output=new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"ring",1,OUTPUT,null);
        SerialRoute.Node spare=new SerialRoute.Node("spare",SerialRoute.Kind.ITEM_OUTPUT,"spare",1,OUTPUT,null);
        SerialRoute.Node setup=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        Map<String,Endpoint> slots=Collections.singletonMap("mold",CATALYST);
        Binding mold=independent?Binding.forSlots(2,"mold-route",slots,setup.id):
                new Binding(2,"mold-route",slots,Collections.singletonList(feed.id),output.id);
        List<String> moldSteps=independent?Arrays.asList(circuit.id,setup.id,feed.id,output.id):Arrays.asList(circuit.id,feed.id,output.id);
        Group group=new Group(2,"mold-route",moldSteps,Collections.singletonMap(
                SerialRecipeConfiguration.itemKey(INPUT,"ore"),SerialRecipeConfiguration.Capacity.item(64,64)));
        SerialRecipeConfiguration.Candidate ore=new SerialRecipeConfiguration.Candidate(false,"ore",1,"PLAYER",true);
        SerialRecipeConfiguration.SlotCandidates feedCandidates=new SerialRecipeConfiguration.SlotCandidates(
                2,feed.id,true,false,INPUT,null,Collections.singletonList(ore));
        return new SerialRoute(WORLD,PLAYER,0,independent?Arrays.asList(craft,circuit,setup,feed,output,spare):
                Arrays.asList(craft,circuit,feed,output,spare))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(group(1,"craft",craft.id),group,group(3,"old-machine",spare.id)),
                        Collections.singletonList(feedCandidates)))
                .withCatalystBindings(Collections.singletonList(mold));
    }

    private static Group group(int id,String recipe,String step){
        return new Group(id,recipe,Collections.singletonList(step),Collections.emptyMap());
    }

    private static SerialRoute read(Path path,ExecutionPlan plan,String scope)throws Exception {
        return SerialRouteStore.read(path,plan,WORLD,PLAYER,0,scope);
    }

    private static SerialRoute readForSupply(Path path,ExecutionPlan plan)throws Exception {
        return SerialRouteStore.readForSupply(path,plan,WORLD,PLAYER,0,TREE);
    }

    private static SerialRoute open(Path path,ExecutionPlan plan,String scope,boolean eligible)throws Exception {
        return SerialRouteStore.openConfiguration(path,plan,WORLD,PLAYER,0,scope,eligible);
    }

    private static void write(Path path,ExecutionPlan plan,SerialRoute route,String scope)throws Exception {
        SerialRouteStore.write(path,plan,route,scope);
    }

    private static void check(boolean value,String detail){
        checks++;
        if(!value){throw new AssertionError(detail);}
    }
}
