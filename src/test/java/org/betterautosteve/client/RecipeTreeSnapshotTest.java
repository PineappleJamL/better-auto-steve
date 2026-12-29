package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.SerialRoute;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class RecipeTreeSnapshotTest {
    private static int checks;
    private RecipeTreeSnapshotTest() {}

    public static void main(String[] args) throws Exception {
        Fake access = new Fake();
        NeiPlanAdapter adapter = new NeiPlanAdapter(access);
        Fixture fixture = new Fixture();
        RecipeTreeSnapshot snapshot = adapter.captureTreeSnapshotFields(fixture.screen, "snapshot");
        check(snapshot.roots.equals(Collections.singletonList(0)), "快照保留根节点");
        check(snapshot.nodes.size() == 2, "快照保留零量展示槽节点");
        check(snapshot.nodes.get(0).children.equals(Collections.singletonList(1)), "快照保留父子连接");
        check(snapshot.nodes.get(1).requestedAmount == 0, "快照允许零量展示槽");
        check("plate".equals(snapshot.nodes.get(0).preferredIdentity), "快照保留可读代表项");
        check("{\"key\":\"recipe-a\"}".equals(snapshot.nodes.get(0).recipeKey), "快照记录当前配方身份供保存配置核对");
        check(snapshot.nodes.get(0).catalysts.isEmpty(),"没有零消耗实体条件时快照不虚构催化剂");
        catalystProjectionAndMaterialBoundaries(adapter);
        RecipeTreeSnapshot capturedFluidDisplay=fluidDisplayCapture();
        check("5:water:null".equals(capturedFluidDisplay.nodes.get(0).inputIdentity)
                        &&"9:distilled:null".equals(capturedFluidDisplay.nodes.get(0).preferredIdentity)
                        &&capturedFluidDisplay.nodes.get(0).inputFluidAmountMb==1000L
                        &&capturedFluidDisplay.nodes.get(0).preferredFluidAmountMb==1500L,
                "原生树选和代表流体显示分别保留身份与mB");
        ExecutionPlan configurationProjection = snapshot.configurationProjection();
        check(configurationProjection.configurationOnly, "配置入口计划明确禁止任务执行");
        check(snapshot.matchesConfigurationPlan(configurationProjection), "配置快照可核验自己的展示计划");
        check(!snapshot.matches(configurationProjection), "展示计划不满足任务启动的严格路线匹配");
        ExecutionPlan strictWithStockLeaf = ExecutionPlan.compile("strict-stock",Collections.singletonList(
                new ExecutionPlan.Node(0,"{\"key\":\"recipe-a\"}","plate",3,1,Collections.singletonMap("ore",1L),
                        Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0),
                Collections.singletonMap(1,"ore"));
        check(snapshot.matchesConfigurationTree(strictWithStockLeaf),"严格路线与完整树中的现货叶节点相符");
        RecipeTreeSnapshot positiveFluidLeaf = new RecipeTreeSnapshot("positive-fluid-leaf",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),1,false,"recipe-fluid","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),144,true,144L,144L,null,
                        "14:water:null","14:water:null")));
        ExecutionPlan strictWithFluidLeaf = ExecutionPlan.compile("strict-fluid-leaf",Collections.singletonList(
                new ExecutionPlan.Node(0,"recipe-fluid","product",1,1,Collections.emptyMap(),Collections.emptyMap(),
                        Collections.singletonMap("14:water:null",144L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT)),
                Collections.singletonList(0),Collections.emptyMap());
        check(positiveFluidLeaf.matchesConfigurationTree(strictWithFluidLeaf),"严格路线承认配方下的正量普通流体叶节点："+positiveFluidLeaf.configurationTreeMismatch(strictWithFluidLeaf));
        RecipeTreeSnapshot changedFluidLeaf = new RecipeTreeSnapshot("positive-fluid-leaf",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),1,false,"recipe-fluid","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),288,true,288L,288L,null,
                        "14:water:null","14:water:null")));
        check(!changedFluidLeaf.matchesConfigurationTree(strictWithFluidLeaf),"严格路线拒绝普通流体叶节点数量变化");
        String previewLines=TaskControlClient.scopeSummary(configurationProjection,Collections.singletonList(0),false);
        check(previewLines.toString().contains("用量待核验")&&!previewLines.toString().contains("每份产率 1"),
                "任务预览不把配置快照占位产率显示为真实用量");
        check(ConfigurationClient.recipeRateLabel(configurationProjection,1,"件").contains("待核验")
                        &&ConfigurationClient.recipeAmountLabel(configurationProjection,1,"件").contains("待核验"),
                "配置面板不把占位输入或产率显示为真实数量");
        upstreamFluidProjection();
        multipleOutputProjection();
        completeFluidByproductProjection();
        RecipeTreeSnapshot unreadableBranch = partiallyReadableTree(adapter);
        ExecutionPlan partialProjection = unreadableBranch.configurationProjection();
        check(partialProjection.treeSteps.size()==1&&partialProjection.treeSteps.get(0).node.id==0,
                "单个节点缺少代表产物身份时仍可打开其余可读配置树");
        check(unreadableBranch.matchesConfigurationPlan(partialProjection),
                "部分配置投影仍由完整只读快照身份保护");
        RecipeTreeSnapshot fluidInputTree=new RecipeTreeSnapshot("fluid-input",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),1,false,"recipe-fluid-input","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),1,true,null,"5:water:null","5:water:null")));
        ExecutionPlan fluidInputProjection=fluidInputTree.configurationProjection();
        check(fluidInputProjection.configurationOnly&&fluidInputProjection.stockOnlyNodes.get(1).equals("5:water:null")
                        &&fluidInputProjection.treeSteps.get(0).node.fluidInputsMbPerRun.containsKey("5:water:null")
                        &&fluidInputTree.matchesConfigurationPlan(fluidInputProjection),
                "配置投影接受连接到逐槽配方的流体现货叶节点，并保留只读树身份");
        ExecutionPlan legacyFluidProjection=ExecutionPlan.compileConfigurationProjection("legacy-fluid-input",
                Collections.singletonList(new ExecutionPlan.Node(0,"recipe-fluid-input","product",1,1,
                        Collections.emptyMap(),Collections.emptyMap(),Collections.singletonMap("5:water:null",1L),
                        Collections.emptyList(),true)),Collections.singletonList(0),
                Collections.singletonMap(1,"5:water:null"),Collections.emptyMap(),fluidInputProjection.configurationSnapshotKey);
        ExecutionPlan strictFluidInput=ExecutionPlan.compile("strict-fluid-input",Collections.singletonList(
                new ExecutionPlan.Node(0,"recipe-fluid-input","product",1,1,Collections.emptyMap(),Collections.emptyMap(),
                        Collections.singletonMap("5:water:null",1L),Collections.emptyList(),true)),Collections.singletonList(0));
        check(!StationBindings.sameConfigurationTree(legacyFluidProjection,strictFluidInput),
                "没有当前树快照时不放宽严格计划比较");
        check(StationBindings.sameConfigurationTree(legacyFluidProjection,strictFluidInput,fluidInputTree),
                "旧配置投影遗留的非根普通流体现货节点不阻断严格路线");
        check(StationBindings.empty(legacyFluidProjection,"world","episode","00000000-0000-0000-0000-000000000001",0)
                        .forCurrentTarget(strictFluidInput,fluidInputTree).plan==strictFluidInput,
                "严格捕获后把旧配置绑定转换为当前严格计划");
        stockOnlyIdentityTypes();
        RecipeTreeSnapshot splitUnitFluidTree=new RecipeTreeSnapshot("split-unit-fluid",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Arrays.asList(1,2),1,false,"recipe-split-unit","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),2,false,null,"ore","ore"),
                new RecipeTreeSnapshot.Node(2,0,Collections.emptyList(),1250,true,1000L,null,"5:water:null","5:water:null")));
        ExecutionPlan splitUnitFluidProjection=splitUnitFluidTree.configurationProjection();
        ExecutionPlan restoredFluidProjection=ExecutionPlan.fromData(splitUnitFluidProjection.toData());
        check(splitUnitFluidProjection.stockOnlyNodes.get(2).equals("5:water:null")
                        &&splitUnitFluidProjection.treeSteps.get(0).node.inputsPerRun.get("ore")==2L
                        &&splitUnitFluidProjection.treeSteps.get(0).node.fluidInputsMbPerRun.get("5:water:null")==1250L
                        &&restoredFluidProjection.configurationOnly
                        &&restoredFluidProjection.stockOnlyNodes.get(2).equals("5:water:null"),
                "混合物品件数和流体毫桶投影使用树需求量并保留配置专用边界");
        RecipeTreeSnapshot fluidCandidatesA=new RecipeTreeSnapshot("fluid-candidates",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),1,false,"recipe-fluid-candidates","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),1250,true,1500L,1000L,null,"5:water:null","9:distilled:null")));
        RecipeTreeSnapshot fluidCandidatesB=new RecipeTreeSnapshot("fluid-candidates",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),1,false,"recipe-fluid-candidates","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),1250,true,1000L,1500L,null,"5:water:null","9:distilled:null")));
        check(!fluidCandidatesA.matchesConfigurationPlan(fluidCandidatesB.configurationProjection()),
                "树指纹保留树选流体与代表流体各自的mB数量");
        try{
            restoredFluidProjection.requireDispatchable();
            throw new AssertionError("流体现货配置投影不可派发");
        }catch(IllegalArgumentException expected){
            check(expected.getMessage().contains("仅用于配置"),"流体现货配置投影保持不可派发");
        }
        Map<String,Object> forgedFluidPlan=new java.util.LinkedHashMap<>(splitUnitFluidProjection.toData());
        forgedFluidPlan.remove("configurationOnly");forgedFluidPlan.remove("configurationSnapshotKey");
        try{
            ExecutionPlan.fromData(forgedFluidPlan);
            throw new AssertionError("流体现货配置投影不可伪装成严格计划");
        }catch(IllegalArgumentException expected){
            check(true,"反序列化不能去掉配置标记把流体现货扩成执行授权");
        }
        RecipeTreeSnapshot zeroDisplayTree=new RecipeTreeSnapshot("zero-display",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),1,false,"recipe-zero-display","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),0,true,250L,null,"5:zero:null","5:zero:null")));
        ExecutionPlan zeroDisplayProjection=zeroDisplayTree.configurationProjection();
        check(!zeroDisplayProjection.stockOnlyNodes.containsKey(1)
                        &&!zeroDisplayProjection.treeSteps.get(0).node.fluidInputsMbPerRun.containsKey("5:zero:null")
                        &&zeroDisplayTree.matchesConfigurationPlan(zeroDisplayProjection),
                "零量展示流体叶只保留快照，不伪造一单位现货消费或授权");
        RecipeTreeSnapshot fluidStockTargetTree=new RecipeTreeSnapshot("fluid-stock-target",Arrays.asList(0,1),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.emptyList(),1250,true,1000L,null,"5:water:null","5:water:null"),
                new RecipeTreeSnapshot.Node(1,-1,Collections.emptyList(),1,false,"recipe-fluid-target","product","product")));
        ExecutionPlan fluidStockTargetProjection=fluidStockTargetTree.configurationProjection();
        check(fluidStockTargetProjection.stockOnlyTargets.get(0)==1250L
                        &&fluidStockTargetTree.matchesConfigurationPlan(fluidStockTargetProjection)
                        &&TaskControlClient.targetLines(fluidStockTargetTree).get(0).contains("1250 mB")
                        &&!TaskControlClient.targetLines(fluidStockTargetTree).get(0).contains("1000 mB"),
                "流体现货根目标及快照匹配使用树需求量而非显示栈体积");
        RecipeTreeSnapshot identityOnlyStockTarget=new RecipeTreeSnapshot("identity-only-stock-target",Arrays.asList(0,1),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.emptyList(),3,false,null,"ore",null),
                new RecipeTreeSnapshot.Node(1,-1,Collections.emptyList(),1,false,"recipe-target","product","product")));
        check(!TaskControlClient.targetLines(identityOnlyStockTarget).get(0).contains("待识别"),
                "无配方现货根回退到原料身份显示目标");
        check(ConfigurationClient.configurationNodeAvailable(partialProjection,0)
                        &&!ConfigurationClient.configurationNodeAvailable(partialProjection,1),
                "不可读代表产物的节点不能沿用上一个节点编辑表单");
        RecipeTreeSnapshot unknownRoot = new RecipeTreeSnapshot("unknown-root",Collections.singletonList(0),
                Collections.singletonList(new RecipeTreeSnapshot.Node(0,-1,Collections.emptyList(),3,false,
                        "{\"key\":\"recipe-a\"}","ore",null)));
        check(TaskControlClient.targetLines(unknownRoot).get(0).contains("待识别")
                        &&!TaskControlClient.targetLines(unknownRoot).get(0).contains("ore"),
                "根产物身份不可读时不能把投入身份显示成目标");
        RecipeTreeSnapshot stockOnlyTree = new RecipeTreeSnapshot("stock-root",Collections.singletonList(0),
                Collections.singletonList(new RecipeTreeSnapshot.Node(0,-1,Collections.emptyList(),3,false,null,"ore","ore")));
        try{
            stockOnlyTree.configurationProjection();
            throw new AssertionError("纯现货树不能进入空配方编辑表单");
        }catch(IllegalArgumentException expected){
            check(expected.getMessage().contains("配方节点"),"无配方步骤时在容器交接前拒绝空编辑计划");
        }
        check(ExecutionPlan.fromData(configurationProjection.toData()).configurationOnly,
                "保存和重开后仍保留仅配置标记");
        String player="00000000-0000-0000-0000-000000000001";
        StationBindings projectedBindings = StationBindings.empty(configurationProjection, "world", "episode", player, 0);
        TreeConfigurationFlow flow=new TreeConfigurationFlow();
        flow.open(fixture.screen);flow.ready();flow.select();flow.world();flow.returned();
        check(flow.canEdit(fixture.screen),"同树配置可打开、进入编辑、返回原树继续编辑");
        ConfigurationDraft.Marker source=new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE,-1,0,1,4,2,5);
        StationBindings editedBindings=projectedBindings.replaceSlots(0,TaskConfiguration.Role.SOURCE,source,Collections.singletonList(0));
        Path folder=Files.createTempDirectory("walking-snapshot-lifecycle-");
        String scope="nei-group:00000000-0000-0000-0000-000000000001";
        StationBindings.write(folder,editedBindings,scope);
        RecipeTreeSnapshot reopened = adapter.captureTreeSnapshotFields(fixture.screen, "reopened");
        StationBindings reopenedBindings = projectedBindings.forCurrentTarget(reopened.configurationProjection());
        check("reopened".equals(reopenedBindings.plan.snapshotId)
                        && reopened.matchesConfigurationPlan(reopenedBindings.plan),
                "重开同一棵含零量展示槽的树后可恢复配置绑定");
        StationBindings.Latest persisted=StationBindings.readLatest(folder,reopenedBindings.plan,"world","reopened",player,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),scope);
        check(persisted!=null&&persisted.treeMatched&&persisted.bindings.bindings.size()==1,
                "返回后保存的物理槽在同一树重开时恢复");
        Map<String, Object> projectedState = map("hostState", "READY", "worldKey", "world", "episode", "episode",
                "playerUuid", player, "dimension", 0);
        check(TaskControlClient.directReason(editedBindings, configurationProjection, projectedState, true, "")
                .contains("仅用于配置"), "配置快照不能打开任务启动入口");
        check(access.reads > 0, "快照只读树字段");
        ExecutionPlan validSavedPlan = ExecutionPlan.compile("saved", Collections.singletonList(
                new ExecutionPlan.Node(0, "{\"key\":\"recipe-a\"}", "plate", 3, 1, Collections.singletonMap("ore", 1L),
                        Collections.emptyMap(), Collections.emptyList(), true)), Collections.singletonList(0));
        check(snapshot.matches(validSavedPlan), "相同根目标和拓扑可识别已有路线");
        ExecutionPlan changedPlan = ExecutionPlan.compile("saved", Collections.singletonList(
                new ExecutionPlan.Node(0, "{\"key\":\"recipe-a\"}", "plate", 4, 1, Collections.singletonMap("ore", 1L),
                        Collections.emptyMap(), Collections.emptyList(), true)), Collections.singletonList(0));
        check(!snapshot.matches(changedPlan), "快照不复用目标已变化的路线");
        ExecutionPlan changedRecipe = ExecutionPlan.compile("saved", Collections.singletonList(
                new ExecutionPlan.Node(0, "{\"key\":\"recipe-b\"}", "plate", 3, 1, Collections.singletonMap("ore", 1L),
                        Collections.emptyMap(), Collections.emptyList(), true)), Collections.singletonList(0));
        check(!snapshot.matches(changedRecipe), "同目标同拓扑更换配方时不得恢复旧配置");
        Fixture changedTopology = new Fixture();
        Map<String,Object> downstreamRecipe=map("key","recipe-b");
        Map<String,Object> intermediate=node(item("ore",downstreamRecipe),item("ore",downstreamRecipe),0);
        Map<String,Object> downstreamLeaf=node(item("raw",downstreamRecipe),null,0);
        changedTopology.math.put("items",Arrays.asList(changedTopology.root,intermediate,downstreamLeaf));
        changedTopology.children.put(changedTopology.root,Collections.singletonList(intermediate));
        changedTopology.children.put(intermediate,Collections.singletonList(downstreamLeaf));
        changedTopology.parents.remove(changedTopology.leaf);
        changedTopology.parents.put(intermediate,changedTopology.root);
        changedTopology.parents.put(downstreamLeaf,intermediate);
        RecipeTreeSnapshot expandedTree=adapter.captureTreeSnapshotFields(changedTopology.screen,"changed-topology");
        check(!expandedTree.matchesConfigurationTree(strictWithStockLeaf),
                "原现货节点变为新配方并增加下游节点时拒绝旧严格路线");
        try {
            adapter.captureFields(fixture.screen, "strict");
            throw new AssertionError("配置快照不可替代严格任务捕获");
        } catch (ReflectiveOperationException expected) {
            check(true, "任务捕获继续拒绝未完整物化路线");
        }
        Map<String, Object> state = map("serialRouteRunning", false, "worldKey", "world", "episode", "episode",
                "playerUuid", "player", "dimension", 0);
        int[] strictCaptures = {0};
        ExecutionPlan actionPlan = TaskControlClient.captureForAction(false, state,
                Arrays.<Object>asList("world", "episode", "player", Integer.valueOf(0)), true,
                (screen, snapshotId) -> { strictCaptures[0]++; return validSavedPlan; }, fixture.screen, validSavedPlan,
                () -> null, command -> {});
        check(actionPlan == validSavedPlan && strictCaptures[0] == 1,
                "任务动作仍重新走严格树捕获，不使用预览快照");
        try {
            adapter.captureTreeSnapshot(fixture.screen, "fake-screen");
            throw new AssertionError("伪造屏幕不能生成快照");
        } catch (ReflectiveOperationException expected) {
            check(true, "快照入口拒绝非真实 NEI 屏幕类型");
        }

        fixture.parents.put(fixture.leaf, fixture.leaf);
        reject(adapter, fixture.screen, "损坏父连接必须拒绝");
        fixture.parents.put(fixture.leaf, fixture.root);
        fixture.children.put(fixture.root, Collections.emptyList());
        reject(adapter, fixture.screen, "父子连接不一致必须拒绝");
        fixture.children.put(fixture.root, Collections.singletonList(fixture.leaf));
        Fixture foreignParent = new Fixture();
        foreignParent.parents.put(new Object(), foreignParent.root);
        reject(adapter, foreignParent.screen, "父映射中的计划外节点必须拒绝");

        fixture = new Fixture();
        fixture.math.put("items", Collections.nCopies(513, fixture.root));
        reject(adapter, fixture.screen, "超限节点数必须拒绝");
        System.out.println("RecipeTreeSnapshotTest: " + checks + " checks passed");
    }

    private static void stockOnlyIdentityTypes(){
        RecipeTreeSnapshot rootStockTree=new RecipeTreeSnapshot("root-stock-preserved",Arrays.asList(0,2),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),1,false,"recipe-root-stock","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),1,true,1L,1L,null,"5:water:null","5:water:null"),
                new RecipeTreeSnapshot.Node(2,-1,Collections.emptyList(),4,false,null,"ore","ore")));
        ExecutionPlan.Node rootRecipe=new ExecutionPlan.Node(0,"recipe-root-stock","product",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap("5:water:null",1L),Collections.emptyList(),true);
        Map<Integer,String> oldRootStock=new LinkedHashMap<>();oldRootStock.put(1,"5:water:null");oldRootStock.put(2,"ore");
        Map<Integer,String> strictRootStock=Collections.singletonMap(2,"ore");
        Map<Integer,Long> rootStockTarget=Collections.singletonMap(2,4L);
        ExecutionPlan oldRootProjection=ExecutionPlan.compileConfigurationProjection("root-stock-preserved",
                Collections.singletonList(rootRecipe),Arrays.asList(0,2),oldRootStock,rootStockTarget,"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        ExecutionPlan strictRootPlan=ExecutionPlan.compile("root-stock-preserved",Collections.singletonList(rootRecipe),
                Arrays.asList(0,2),strictRootStock,rootStockTarget);
        check(StationBindings.sameConfigurationTree(oldRootProjection,strictRootPlan,rootStockTree),
                "旧普通叶清理后保留根现货身份并允许严格匹配");
        ExecutionPlan missingRootStock=ExecutionPlan.compile("root-stock-preserved",Collections.singletonList(rootRecipe),
                Collections.singletonList(0));
        check(!StationBindings.sameConfigurationTree(oldRootProjection,missingRootStock,rootStockTree),
                "快照归一化不能删除根现货授权");

        RecipeTreeSnapshot recipeStockTree=new RecipeTreeSnapshot("recipe-stock-preserved",Collections.singletonList(0),Arrays.asList(
                new RecipeTreeSnapshot.Node(0,-1,Arrays.asList(1,2),1,false,"recipe-parent","product","product"),
                new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),1,true,1L,1L,null,"5:water:null","5:water:null"),
                new RecipeTreeSnapshot.Node(2,0,Collections.emptyList(),1,false,"recipe-stock","gear","gear")));
        ExecutionPlan.Node recipeStockParent=new ExecutionPlan.Node(0,"recipe-parent","product",1,1,
                Collections.singletonMap("gear",1L),Collections.emptyMap(),Collections.singletonMap("5:water:null",1L),
                Collections.emptyList(),true);
        Map<Integer,String> oldRecipeStock=new LinkedHashMap<>();oldRecipeStock.put(1,"5:water:null");oldRecipeStock.put(2,"gear");
        ExecutionPlan oldRecipeProjection=ExecutionPlan.compileConfigurationProjection("recipe-stock-preserved",
                Collections.singletonList(recipeStockParent),Collections.singletonList(0),oldRecipeStock,Collections.emptyMap(),
                "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        ExecutionPlan strictRecipePlan=ExecutionPlan.compile("recipe-stock-preserved",Collections.singletonList(recipeStockParent),
                Collections.singletonList(0),Collections.singletonMap(2,"gear"));
        check(StationBindings.sameConfigurationTree(oldRecipeProjection,strictRecipePlan,recipeStockTree),
                "归一化保留指向非根配方节点的现货身份");
    }

    private static void upstreamFluidProjection(){
        RecipeTreeSnapshot.Node upstream=new RecipeTreeSnapshot.Node(1,0,Collections.emptyList(),8000,true,500L,500L,
                "{\"key\":\"sulfuricacid\"}","12:sulfuricacid:null","12:sulfuricacid:null",
                Collections.emptyMap(),false,true);
        RecipeTreeSnapshot.Node consumer=new RecipeTreeSnapshot.Node(0,-1,Collections.singletonList(1),16,false,0L,0L,
                "{\"key\":\"plastic-board\"}","23:board:null","23:board:null",
                Collections.emptyMap(),false,true);
        RecipeTreeSnapshot snapshot=new RecipeTreeSnapshot("upstream-fluid",Collections.singletonList(0),Arrays.asList(consumer,upstream));
        ExecutionPlan projection=snapshot.configurationProjection();
        ExecutionPlan.Node node=projection.treeSteps.stream().filter(step->step.node.id==0).findFirst().get().node;
        check(node.dependencies.equals(Collections.singletonList(1)),"上游流体配方保留依赖");
        check(node.fluidInputsMbPerRun.equals(Collections.singletonMap("12:sulfuricacid:null",500L)),
                "上游流体产物按单份mB进入当前配方输入投影");
        List<SerialRouteGraph.Candidate> candidates=SerialRouteGraph.resourceCandidates(projection,SerialRoute.Kind.FLUID_INPUT);
        check(candidates.size()==1&&candidates.get(0).recipeId==0
                        &&candidates.get(0).identity.equals("12:sulfuricacid:null")&&candidates.get(0).amount==500L,
                "流体输入选择页可看到当前配方的上游流体候选");
        ExecutionPlan stale=ExecutionPlan.compileConfigurationProjection("stale-upstream-fluid",
                Arrays.asList(
                        new ExecutionPlan.Node(0,"{\"key\":\"plastic-board\"}","23:board:null",16,1,
                                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList(1),true),
                        new ExecutionPlan.Node(1,"{\"key\":\"sulfuricacid\"}","12:sulfuricacid:null",8000,1,
                                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true)),
                Collections.singletonList(0),Collections.emptyMap(),Collections.emptyMap(),projection.configurationSnapshotKey);
        check(!snapshot.matchesConfigurationTree(stale),"旧保存计划缺少新流体投入时必须失配");
    }

    private static void multipleOutputProjection(){
        Map<String,Long> itemOutputs=new LinkedHashMap<>();itemOutputs.put("1:main:null",16L);itemOutputs.put("1:byproduct:null",4L);
        Map<String,Long> fluidOutputs=new LinkedHashMap<>();fluidOutputs.put("12:acid:null",1000L);fluidOutputs.put("12:water:null",3000L);
        RecipeTreeSnapshot.Node node=new RecipeTreeSnapshot.Node(0,-1,Collections.emptyList(),16,false,0L,0L,
                "{\"key\":\"multi-output\"}","1:main:null","1:main:null",Collections.emptyMap(),true,true,-1,itemOutputs,fluidOutputs);
        RecipeTreeSnapshot snapshot=new RecipeTreeSnapshot("multi-output",Collections.singletonList(0),Collections.singletonList(node));
        ExecutionPlan.Node projected=snapshot.configurationProjection().treeSteps.get(0).node;
        check(projected.outputItemsPerRun.equals(itemOutputs)&&projected.outputFluidsMbPerRun.equals(fluidOutputs),
                "配置投影保留主产物和副产物身份及每份数量");
        ExecutionPlan restored=ExecutionPlan.fromData(snapshot.configurationProjection().toData());
        check(restored.treeSteps.get(0).node.outputItemsPerRun.equals(itemOutputs)
                        &&restored.treeSteps.get(0).node.outputFluidsMbPerRun.equals(fluidOutputs),
                "多产物只读元数据序列化恢复");
    }

    private static void completeFluidByproductProjection() throws Exception {
        Map<String,Long> fluidAmounts=new LinkedHashMap<>();
        fluidAmounts.put("ferric_chloride",1000L);fluidAmounts.put("chlorine",3000L);
        Fake access=new Fake(fluidAmounts);access.requireMaterializedHandlerIdentity=true;access.coldRecipeReference=true;
        NeiPlanAdapter adapter=new NeiPlanAdapter(access);
        Fixture fixture=new Fixture();
        Map<String,Object> main=item("ferric_chloride",fixture.recipe);
        main.put("count",0);main.put("chance",10000L);main.put("factor",1000L);
        Map<String,Object> displayNode=node(fixture.input,main,1);displayNode.put("isFluidDisplay",true);
        fixture.math.put("items",Collections.singletonList(displayNode));fixture.math.put("rootSlots",Collections.singletonList(displayNode));
        fixture.math.put("childrenOf",new IdentityHashMap<>());fixture.math.put("parentOf",new IdentityHashMap<>());
        fixture.math.put("recipeResults",Collections.singletonList(main));
        fixture.recipe.put("materializedResults",new Object[]{
                map("items",new Object[]{new NeiGenericMachineSelectionTest.Raw("ferric_chloride",0)},"activeIndex",0,"amount",1000L,"chance",10000L),
                map("items",new Object[]{new NeiGenericMachineSelectionTest.Raw("chlorine",0)},"activeIndex",0,"amount",3000L,"chance",10000L),
                map("items",new Object[]{new NeiGenericMachineSelectionTest.Raw("dust-salt",4)},"activeIndex",0,"amount",4L,"chance",10000L)});
        Map<String,Object> salt=item("dust-salt",fixture.recipe);salt.put("count",0);salt.put("factor",4L);
        fixture.math.put("recipeResults",Arrays.asList(main,salt));
        RecipeTreeSnapshot snapshot=adapter.captureTreeSnapshotFields(fixture.screen,"complete-fluid-products");
        RecipeTreeSnapshot.Node captured=snapshot.nodes.get(0);
        ExecutionPlan.Node projection=snapshot.configurationProjection().treeSteps.get(0).node;
        NeiPlanAdapter.MachineOutputs resourceCandidates=NeiPlanAdapter.RouteSelections.configurationProjection(snapshot).machineOutputs.get(0);
        check(captured.outputMetadataKnown&&captured.outputFluidsMbPerRun.size()==2
                        &&captured.outputFluidsMbPerRun.containsValue(3000L)
                        &&captured.outputItemsPerRun.size()==1&&captured.outputItemsPerRun.containsValue(4L),
                "同一已选GT RecipeId的物化结果补齐树省略的流体和物品副产物及每份数量");
        check(projection.outputPerRun==1000L&&projection.outputFluidsMbPerRun.get(projection.output)==1000L,
                "配置投影用已核验主流体每份mB，不显示占位1 mB");
        check(resourceCandidates!=null&&resourceCandidates.fluids.equals(captured.outputFluidsMbPerRun)
                        &&resourceCandidates.items.equals(captured.outputItemsPerRun),
                "当前配方资源选择页接收完整物品及流体输出候选");
        NeiPlanAdapter.RouteSelections restoredRoutes=NeiPlanAdapter.RouteSelections.configurationPlan(
                snapshot.configurationProjection(),Collections.emptyList(),Collections.emptyList(),snapshot);
        check(restoredRoutes.machineOutputs.get(0)!=null
                        &&restoredRoutes.machineOutputs.get(0).fluids.equals(captured.outputFluidsMbPerRun)
                        &&restoredRoutes.machineOutputs.get(0).items.equals(captured.outputItemsPerRun),
                "重新打开已保存配置时恢复物品及流体副产物候选");
        check(captured.outputItemsPerRun.containsValue(4L),"NEI物品副产物Count归零时使用每份配方数量，不读取显示栈Count");
        fixture.math.put("recipeResults",Collections.emptyList());
        RecipeTreeSnapshot missingVisibleResults=adapter.captureTreeSnapshotFields(fixture.screen,"materialized-products-without-index");
        check(missingVisibleResults.nodes.get(0).outputMetadataKnown
                        &&missingVisibleResults.nodes.get(0).outputFluidsMbPerRun.containsValue(3000L)
                        &&missingVisibleResults.nodes.get(0).outputItemsPerRun.containsValue(4L)
                        &&missingVisibleResults.nodes.get(0).multipleOutputs,
                "NEI结果索引缺失时仍按当前GT RecipeId的完整物化结果显示物品及流体副产物");
        main.put("chance",5000L);
        RecipeTreeSnapshot missingIndexWithUncertainPreferred=adapter.captureTreeSnapshotFields(fixture.screen,"missing-index-probabilistic-preferred");
        check(!missingIndexWithUncertainPreferred.nodes.get(0).outputMetadataKnown
                        &&missingIndexWithUncertainPreferred.nodes.get(0).outputFluidsMbPerRun.isEmpty()
                        &&missingIndexWithUncertainPreferred.nodes.get(0).outputItemsPerRun.isEmpty(),
                "NEI结果索引缺失时仍核树选产物chance，不把概率产物当固定副产物");
        main.put("chance",10000L);
        fixture.recipe.put("verifiedGt",false);
        RecipeTreeSnapshot unverifiedHandler=adapter.captureTreeSnapshotFields(fixture.screen,"unverified-gt-handler-output");
        check(!unverifiedHandler.nodes.get(0).outputMetadataKnown&&unverifiedHandler.nodes.get(0).outputFluidsMbPerRun.isEmpty()
                        &&unverifiedHandler.nodes.get(0).outputItemsPerRun.isEmpty(),
                "GT handler 身份未验证时不把 NEI 只显示的主产物当完整输出向量");
        fixture.recipe.put("verifiedGt",true);
        Object[] stableMaterialized= (Object[])fixture.recipe.get("materializedResults");
        Map<String,Object> ambiguousResult=map("items",new Object[]{new NeiGenericMachineSelectionTest.Raw("ferric_chloride",0),
                new NeiGenericMachineSelectionTest.Raw("ferric_chloride_variant",0)},"activeIndex",0,"amount",1000L,"chance",10000L);
        Object[] ambiguousMaterialized=stableMaterialized.clone();ambiguousMaterialized[0]=ambiguousResult;
        fixture.recipe.put("materializedResults",ambiguousMaterialized);
        RecipeTreeSnapshot ambiguousOutput=adapter.captureTreeSnapshotFields(fixture.screen,"ambiguous-materialized-output");
        check(!ambiguousOutput.nodes.get(0).outputMetadataKnown&&ambiguousOutput.nodes.get(0).outputFluidsMbPerRun.isEmpty()
                        &&ambiguousOutput.nodes.get(0).outputItemsPerRun.isEmpty(),
                "NEI物化结果槽含多个置换身份时不把activeIndex误认作同时产物");
        fixture.recipe.put("materializedResults",stableMaterialized);
        fixture.math.put("recipeResults",Collections.singletonList(main));
        main.put("chance",5000L);
        RecipeTreeSnapshot uncertain=adapter.captureTreeSnapshotFields(fixture.screen,"probabilistic-fluid-output");
        check(!uncertain.nodes.get(0).outputMetadataKnown&&uncertain.nodes.get(0).outputFluidsMbPerRun.isEmpty()
                        &&uncertain.nodes.get(0).outputItemsPerRun.isEmpty(),
                "NEI结果概率非确定时不暴露物品或流体副产物候选");
        itemCountZeroMainProjection();
    }

    private static void itemCountZeroMainProjection()throws Exception{
        Fixture fixture=new Fixture();Fake access=new Fake();NeiPlanAdapter adapter=new NeiPlanAdapter(access);
        Map<String,Object> main=item("main-ingot",fixture.recipe);main.put("count",0);main.put("factor",2L);
        Map<String,Object> byproduct=item("plate-fragment",fixture.recipe);byproduct.put("count",0);byproduct.put("factor",3L);
        fixture.root.put("prefItem",main);fixture.root.put("requestedAmount",8L);fixture.math.put("recipeResults",Arrays.asList(main,byproduct));
        fixture.recipe.put("materializedResults",new Object[]{
                map("items",new Object[]{new NeiGenericMachineSelectionTest.Raw("main-ingot",2)},"activeIndex",0,"amount",2L,"chance",10000L),
                map("items",new Object[]{new NeiGenericMachineSelectionTest.Raw("plate-fragment",3)},"activeIndex",0,"amount",3L,"chance",10000L)});
        RecipeTreeSnapshot snapshot=adapter.captureTreeSnapshotFields(fixture.screen,"zero-count-item-products");
        ExecutionPlan.Node projected=snapshot.configurationProjection().treeSteps.get(0).node;
        check(snapshot.nodes.get(0).outputMetadataKnown&&snapshot.nodes.get(0).outputItemsPerRun.containsValue(3L)
                        &&projected.outputPerRun==2L,
                "GT物品主产物与副产物Count归零时按NEI单份量核对物化结果");
    }

    private static void reject(NeiPlanAdapter adapter, Object screen, String message) throws Exception {
        try {
            adapter.captureTreeSnapshotFields(screen, "snapshot");
        } catch (ReflectiveOperationException | IllegalArgumentException expected) {
            check(true, message);
            return;
        }
        throw new AssertionError(message);
    }

    private static RecipeTreeSnapshot partiallyReadableTree(NeiPlanAdapter adapter)throws Exception {
        Fixture fixture=new Fixture();
        Map<String,Object> recipeB=map("key","recipe-b");
        Map<String,Object> unavailable=node(item("intermediate",recipeB),item("unreadable",recipeB),0);
        Map<String,Object> tail=node(item("raw",recipeB),null,0);
        fixture.math.put("items",Arrays.asList(fixture.root,unavailable,tail));
        fixture.children.put(fixture.root,Collections.singletonList(unavailable));
        fixture.children.put(unavailable,Collections.singletonList(tail));
        fixture.parents.remove(fixture.leaf);
        fixture.parents.put(unavailable,fixture.root);
        fixture.parents.put(tail,unavailable);
        return adapter.captureTreeSnapshotFields(fixture.screen,"partially-readable");
    }

    private static RecipeTreeSnapshot fluidDisplayCapture()throws Exception {
        Map<String,Long> amounts=new LinkedHashMap<>();amounts.put("water",1000L);amounts.put("distilled",1500L);
        NeiPlanAdapter adapter=new NeiPlanAdapter(new Fake(amounts));Object recipe=map("key","recipe-a");
        Map<String,Object> input=item("water",recipe),preferred=item("distilled",recipe);
        input.put("factor",1000L);preferred.put("factor",1500L);
        Map<String,Object> root=node(input,preferred,1250);root.put("isFluidDisplay",true);
        Map<Object,Object> children=new IdentityHashMap<>(),parents=new IdentityHashMap<>();
        Map<String,Object> math=map("items",Collections.singletonList(root),"rootSlots",Collections.singletonList(root),
                "childrenOf",children,"parentOf",parents);
        return adapter.captureTreeSnapshotFields(map("math",math),"fluid-display-capture");
    }

    private static void catalystProjectionAndMaterialBoundaries(NeiPlanAdapter adapter)throws Exception {
        Fixture fixture=new Fixture();
        Map<String,Object> fluidInput=item("5:water:null",fixture.recipe);fluidInput.put("factor",144L);
        fixture.leaf.put("ingrItem",fluidInput);fixture.leaf.put("requestedAmount",144L);fixture.leaf.put("producedAmount",144L);
        fixture.leaf.put("isFluidDisplay",true);
        Map<String,Object> catalyst=item("mold",fixture.recipe);catalyst.put("factor",0L);catalyst.put("emptyFactor",true);
        Map<String,Object> circuit=item("30:gregtech:gt.integrated_circuit:3:null",fixture.recipe);
        circuit.put("factor",0L);circuit.put("emptyFactor",true);
        fixture.math.put("recipeIngredients",Arrays.asList(fluidInput,catalyst,circuit));
        fixture.math.put("recipeResults",Collections.singletonList(item("plate",fixture.recipe)));
        adapter=new NeiPlanAdapter(new Fake(Collections.singletonMap("5:water:null",144L)));
        RecipeTreeSnapshot withCatalyst=adapter.captureTreeSnapshotFields(fixture.screen,"catalyst-projection");
        ExecutionPlan projected=withCatalyst.configurationProjection();
        check(withCatalyst.nodes.get(0).catalysts.equals(Collections.singletonMap("mold",1L))
                        &&projected.treeSteps.get(0).node.catalysts.equals(Collections.singletonMap("mold",1L)),
                "流体树节点投影保留实体催化剂并排除虚拟电路");
        check(projected.treeSteps.get(0).node.fluidInputsMbPerRun.size()==1
                        &&projected.treeSteps.get(0).node.fluidInputsMbPerRun.containsValue(144L),
                "催化剂元数据不覆盖流体投入投影: "+projected.treeSteps.get(0).node.fluidInputsMbPerRun);
        check(CatalystEditorDraft.supports(projected.treeSteps.get(0).node),"含流体投入和已识别催化剂的节点允许配置槽位");
        ExecutionPlan restored=ExecutionPlan.fromData(projected.toData());
        check(restored.configurationOnly&&restored.treeSteps.get(0).node.catalysts.equals(Collections.singletonMap("mold",1L)),
                "催化剂只读配置元数据序列化恢复");
        try{restored.requireDispatchable();throw new AssertionError("配置催化剂投影不得派发");}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains("仅用于配置"),"催化剂投影保持不可派发");}
        catalyst.put("identity","different-mold");
        RecipeTreeSnapshot changedCatalyst=adapter.captureTreeSnapshotFields(fixture.screen,"catalyst-projection");
        check(!withCatalyst.matchesConfigurationPlan(changedCatalyst.configurationProjection()),
                "催化剂身份变化会使旧树配置快照失配");
        catalyst.put("identity","mold");

        Map<String,Object> tool=item("tool",fixture.recipe);tool.put("factor",1L);tool.put("emptyFactor",true);
        fixture.math.put("recipeIngredients",Arrays.asList(fluidInput,tool));
        RecipeTreeSnapshot toolOnly=adapter.captureTreeSnapshotFields(fixture.screen,"tool-not-catalyst");
        check(toolOnly.nodes.get(0).catalysts.isEmpty(),"正消耗工具或emptyFactor书签不识别为实体催化剂");

        Map<String,Object> zeroTool=item("tool",fixture.recipe);zeroTool.put("factor",0L);zeroTool.put("emptyFactor",false);
        fixture.math.put("recipeIngredients",Arrays.asList(fluidInput,zeroTool));
        RecipeTreeSnapshot unmarkedZeroTool=adapter.captureTreeSnapshotFields(fixture.screen,"unmarked-zero-tool");
        check(unmarkedZeroTool.nodes.get(0).catalysts.isEmpty(),"未标记emptyFactor的零量工具不识别为催化剂");

        Map<String,Object> prefixedNonGt=map("key","recipe-a","handlerName","gt.recipe.lookalike","verifiedGt",false);
        Map<String,Object> fakeCatalyst=item("mold",prefixedNonGt);fakeCatalyst.put("factor",0L);fakeCatalyst.put("emptyFactor",true);
        Map<String,Object> fakeOutput=item("plate",prefixedNonGt);
        Map<String,Object> fakeRoot=node(item("product",prefixedNonGt),fakeOutput,1);
        Map<String,Object> fakeTree=map("math",map("items",Collections.singletonList(fakeRoot),"rootSlots",Collections.singletonList(fakeRoot),
                "childrenOf",new IdentityHashMap<>(),"parentOf",new IdentityHashMap<>(),"initialItems",Collections.emptyList(),
                "recipeIngredients",Collections.singletonList(fakeCatalyst),"recipeResults",Collections.singletonList(fakeOutput)));
        RecipeTreeSnapshot nonGtPrefix=adapter.captureTreeSnapshotFields(fakeTree,"non-gt-prefix");
        check(nonGtPrefix.nodes.get(0).catalysts.isEmpty(),"仅伪造GT处理器名前缀不能认证实体催化剂");

        fixture.math.put("recipeIngredients",Arrays.asList(fluidInput,catalyst));
        fixture.recipe.put("materializedKey","recipe-other");
        RecipeTreeSnapshot staleMaterialization=adapter.captureTreeSnapshotFields(fixture.screen,"stale-materialized-recipe");
        check(staleMaterialization.nodes.get(0).catalysts.isEmpty(),"同处理器的陈旧物化配方键不能提供催化剂身份");
        fixture.recipe.remove("materializedKey");

        Map<String,Object> badCircuit=item("30:gregtech:gt.integrated_circuit:30:null",fixture.recipe);
        badCircuit.put("factor",0L);badCircuit.put("emptyFactor",true);
        fixture.math.put("recipeIngredients",Arrays.asList(fluidInput,badCircuit));
        RecipeTreeSnapshot unknownCircuit=adapter.captureTreeSnapshotFields(fixture.screen,"unknown-circuit");
        check(unknownCircuit.nodes.get(0).catalysts.isEmpty(),"未知虚拟电路身份不会降级成实体催化剂");

        String circuitIdentity="30:gregtech:gt.integrated_circuit:7:null";
        Map<String,Object> circuitBookmark=item(circuitIdentity,fixture.recipe);circuitBookmark.put("factor",0L);circuitBookmark.put("emptyFactor",true);circuitBookmark.put("count",0);
        fixture.math.put("recipeIngredients",Collections.singletonList(circuitBookmark));
        Map<String,Object> circuitSlot=map("amount",0L,"chance",10000,"items",new Object[]{new NeiGenericMachineSelectionTest.Raw(circuitIdentity,0)});
        fixture.recipe.put("materializedInputs",new Object[]{circuitSlot,
                map("amount",0L,"chance",10000,"items",new Object[]{new NeiGenericMachineSelectionTest.Raw("mold",0)})});
        RecipeTreeSnapshot withCircuit=adapter.captureTreeSnapshotFields(fixture.screen,"circuit-default");
        check(withCircuit.nodes.get(0).circuitDefault==7,"精确NEI与物化GT零耗电路产生默认提示");
        circuitSlot.put("chance",9999);
        check(adapter.captureTreeSnapshotFields(fixture.screen,"uncertain-circuit").nodes.get(0).circuitDefault==-1,
                "物化电路槽概率不足时不生成默认提示");
        circuitSlot.put("chance",10000);
        NeiPlanAdapter.RouteSelections projectedCircuit=NeiPlanAdapter.RouteSelections.configurationProjection(withCircuit);
        check(Collections.singletonMap(0,7).equals(projectedCircuit.circuitDefaults),"真实配置投影保留电路默认值映射");
        check(Collections.singletonMap(0,7).equals(NeiPlanAdapter.RouteSelections.configurationPlan(projectedCircuit.plan,
                        Collections.emptyList(),Collections.emptyList(),withCircuit).circuitDefaults),
                "恢复既有配置时仍从当前树捕获新节点默认值");
        check(projectedCircuit.plan.treeSteps.get(0).node.inputsPerRun.isEmpty()
                        &&projectedCircuit.plan.treeSteps.get(0).node.catalysts.isEmpty(),
                "电路提示不进入材料投入或实体催化剂授权");
        check(withCircuit.configurationProjection().configurationOnly,"电路提示投影仍仅用于配置");
        try{withCircuit.configurationProjection().requireDispatchable();throw new AssertionError("电路配置投影不得派发");}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains("仅用于配置"),"电路提示保持不可派发");}
        Map<String,Object> changedCircuit=item("30:gregtech:gt.integrated_circuit:8:null",fixture.recipe);
        changedCircuit.put("factor",0L);changedCircuit.put("emptyFactor",true);changedCircuit.put("count",0);
        fixture.math.put("recipeIngredients",Collections.singletonList(changedCircuit));
        fixture.recipe.put("materializedInputs",new Object[]{map("amount",0L,"chance",10000,"items",new Object[]{new NeiGenericMachineSelectionTest.Raw("30:gregtech:gt.integrated_circuit:8:null",0)})});
        RecipeTreeSnapshot changedCircuitSnapshot=adapter.captureTreeSnapshotFields(fixture.screen,"circuit-default");
        check(changedCircuitSnapshot.nodes.get(0).circuitDefault==8,"改号后仍取得新电路提示");
        check(!withCircuit.matchesConfigurationPlan(changedCircuitSnapshot.configurationProjection()),
                "电路默认编号变化使旧配置快照失配");
        fixture.math.put("recipeIngredients",Arrays.asList(circuitBookmark,changedCircuit));
        check(adapter.captureTreeSnapshotFields(fixture.screen,"multiple-circuits").nodes.get(0).circuitDefault==-1,
                "多个电路条件不生成默认提示");
        fixture.math.put("recipeIngredients",Collections.singletonList(circuitBookmark));
        fixture.recipe.put("materializedInputs",new Object[]{map("amount",0L,"chance",10000,"items",new Object[]{
                new NeiGenericMachineSelectionTest.Raw(circuitIdentity,0),new NeiGenericMachineSelectionTest.Raw(circuitIdentity,0)})});
        check(adapter.captureTreeSnapshotFields(fixture.screen,"ambiguous-circuit").nodes.get(0).circuitDefault==-1,
                "物化原生电路槽含多候选时不生成默认提示");
        fixture.math.put("recipeIngredients",Collections.singletonList(circuitBookmark));
        fixture.recipe.put("materializedInputs",new Object[]{map("amount",0L,"chance",10000,"items",new Object[]{
                new NeiGenericMachineSelectionTest.Raw("30:gregtech:gt.integrated_circuit:8:null",0)})});
        check(adapter.captureTreeSnapshotFields(fixture.screen,"mismatched-circuit").nodes.get(0).circuitDefault==-1,
                "NEI与GT物化电路编号不一致时不生成默认提示");
        fixture.recipe.put("materializedInputs",new Object[]{circuitSlot,map("amount",0L,"chance",10000,"items",new Object[]{
                new NeiGenericMachineSelectionTest.Raw("mold-a",0),new NeiGenericMachineSelectionTest.Raw("mold-b",0)})});
        check(adapter.captureTreeSnapshotFields(fixture.screen,"ambiguous-zero-catalyst").nodes.get(0).circuitDefault==-1,
                "额外零耗实体候选不唯一时电路提示失败关闭");
        Map<String,Object> range=item("30:gregtech:gt.integrated_circuit:25:null",fixture.recipe);
        range.put("factor",0L);range.put("emptyFactor",true);range.put("count",0);
        fixture.math.put("recipeIngredients",Collections.singletonList(range));
        fixture.recipe.put("materializedInputs",new Object[]{map("amount",0L,"chance",10000,"items",new Object[]{new NeiGenericMachineSelectionTest.Raw("30:gregtech:gt.integrated_circuit:25:null",0)})});
        check(adapter.captureTreeSnapshotFields(fixture.screen,"out-of-range-circuit").nodes.get(0).circuitDefault==-1,
                "超界电路编号不生成默认提示");
        fixture.math.put("recipeIngredients",Collections.emptyList());
        check(adapter.captureTreeSnapshotFields(fixture.screen,"no-circuit-default").nodes.get(0).circuitDefault==-1,
                "无电路条件保持空白默认");
        RecipeTreeSnapshot nonzeroId=new RecipeTreeSnapshot("nonzero-circuit",Collections.singletonList(7),Collections.singletonList(
                new RecipeTreeSnapshot.Node(7,-1,Collections.emptyList(),1,false,0L,0L,"recipe-a","plate","plate",
                        Collections.emptyMap(),false,true,7)));
        check(Collections.singletonMap(7,7).equals(NeiPlanAdapter.RouteSelections.configurationProjection(nonzeroId).circuitDefaults),
                "电路默认值按非零原始recipe node ID映射");

        Map<String,Object> malformed=item("mold",fixture.recipe);malformed.put("factor",0L);
        fixture.math.put("recipeIngredients",Arrays.asList(fluidInput,malformed));
        RecipeTreeSnapshot malformedCondition=adapter.captureTreeSnapshotFields(fixture.screen,"malformed-condition");
        check(malformedCondition.nodes.get(0).catalysts.isEmpty(),"缺少emptyFactor确认的零量输入不能绑定");

        fixture.math.put("recipeIngredients",Arrays.asList(fluidInput,catalyst));
        fixture.math.put("recipeResults",Arrays.asList(item("plate",fixture.recipe),item("dust",fixture.recipe)));
        RecipeTreeSnapshot multiOutput=adapter.captureTreeSnapshotFields(fixture.screen,"multi-output-catalyst");
        ExecutionPlan.Node multiNode=multiOutput.configurationProjection().treeSteps.get(0).node;
        check(multiNode.multipleOutputs&&!CatalystEditorDraft.supports(multiNode),"多产物催化剂配方不误放行为单产物");
        fixture.math.put("recipeResults",Collections.emptyList());
        RecipeTreeSnapshot unknownOutputs=adapter.captureTreeSnapshotFields(fixture.screen,"unknown-output-index");
        ExecutionPlan.Node unknownOutputNode=unknownOutputs.configurationProjection().treeSteps.get(0).node;
        check(unknownOutputNode.multipleOutputs&&!CatalystEditorDraft.supports(unknownOutputNode),
                "缺失结果索引不能被当作已确认单产物");

        fixture.math.put("recipeResults",Collections.singletonList(item("plate",fixture.recipe)));
        fixture.leaf.put("ingrItem",item("ore",fixture.recipe));fixture.leaf.put("requestedAmount",3L);
        fixture.leaf.put("producedAmount",3L);fixture.leaf.put("isFluidDisplay",false);
        Map<String,Object> consumedCatalyst=item("ore",fixture.recipe);consumedCatalyst.put("factor",0L);consumedCatalyst.put("emptyFactor",true);
        fixture.math.put("recipeIngredients",Arrays.asList(item("ore",fixture.recipe),consumedCatalyst));
        RecipeTreeSnapshot overlap=adapter.captureTreeSnapshotFields(fixture.screen,"consumed-catalyst-overlap");
        ExecutionPlan.Node overlapNode=overlap.configurationProjection().treeSteps.get(0).node;
        check(overlapNode.catalysts.isEmpty()&&!CatalystEditorDraft.supports(overlapNode),
                "同身份消耗投入与催化剂冲突时保持可查看但拒绝绑定");
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
        checks++;
    }

    private static final class Fixture {
        final Map<String, Object> recipe = map("key", "recipe-a", "handlerName", "gt.recipe.test", "verifiedGt", true);
        final Map<String, Object> input = item("ore", recipe);
        final Map<String, Object> output = item("plate", recipe);
        final Map<String, Object> leaf = node(input, null, 0);
        final Map<String, Object> root = node(input, output, 3);
        final Map<Object, Object> children = new IdentityHashMap<>();
        final Map<Object, Object> parents = new IdentityHashMap<>();
        final Map<String, Object> math;
        final Map<String, Object> screen;

        Fixture() {
            children.put(root, Collections.singletonList(leaf));
            parents.put(leaf, root);
            math = map("items", Arrays.asList(root, leaf), "rootSlots", Collections.singletonList(root),
                    "childrenOf", children, "parentOf", parents, "initialItems", Collections.emptyList(),
                    "recipeIngredients", Collections.emptyList(), "recipeResults", Collections.emptyList());
            screen = map("math", math, "uiState", map("useInventorySnapshot", true));
        }
    }

    private static Map<String, Object> node(Object input, Object output, long amount) {
        return map("ingrItem", input, "prefItem", output, "requestedAmount", amount,
                "producedAmount", amount, "containerAmount", 0L, "ingeritRequestedAmount", 0L,
                "isFluidDisplay", false, "isContainerItem", false, "multiplier", amount);
    }

    private static Map<String, Object> item(String identity, Object recipe) {
        return map("identity", identity, "recipeId", recipe, "factor", 1L, "chance", 10000L,
                "fluidCellAmount", 1, "container", false, "rawContainer", false, "fluid", false,
                "foreign", false);
    }

    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) { result.put((String) pairs[i], pairs[i + 1]); }
        return result;
    }

    private static final class Fake implements NeiPlanAdapter.Access {
        final NeiPlanAdapter.Access nativeFields = (NeiPlanAdapter.Access) (Object) new NeiGenericMachineSelectionTest.Fixture().access;
        int reads;
        boolean requireMaterializedHandlerIdentity;
        boolean materializedHandlerIdentity;
        boolean coldRecipeReference;
        final Map<String,Long> fluidAmounts;
        Fake(){this(Collections.emptyMap());}
        Fake(Map<String,Long> fluidAmounts){this.fluidAmounts=fluidAmounts;}
        @Override public Object field(Object owner, String name) {
            reads++;
            return ((Map<?, ?>) owner).get(name);
        }
        @Override public Object call(Object owner, String name, Object... arguments) {
            if ("toJsonObject".equals(name) && owner instanceof Map<?, ?>) {
                Object key=((Map<?,?>)owner).get("key");
                return "{\"key\":\""+(key==null?"recipe-a":key)+"\"}";
            }
            if("getRecipeId".equals(name)&&owner instanceof Map<?,?>){return ((Map<?,?>)owner).get("recipeId");}
            if("getHandlerName".equals(name)&&owner instanceof Map<?,?>){return ((Map<?,?>)owner).get("handlerName");}
            if("emptyFactor".equals(name)&&owner instanceof Map<?,?>){return Boolean.TRUE.equals(((Map<?,?>)owner).get("emptyFactor"));}
            if(("getAmount".equals(name)||"getStackSize".equals(name))&&owner instanceof Map<?,?>){return ((Map<?,?>)owner).get("factor");}
            if("isForeignBoxBoundary".equals(name)){return false;}
            throw new AssertionError(name);
        }
        @Override public Map<String, Object> stack(Object bookmark) {
            return map("identity", ((Map<?, ?>) bookmark).get("identity"));
        }
        @Override public boolean fluid(Object bookmark) { return false; }
        @Override public boolean isGtRecipeHandler(Object recipe,String handler){
            return recipe instanceof Map<?,?>&&Boolean.TRUE.equals(((Map<?,?>)recipe).get("verifiedGt"))
                    &&(!requireMaterializedHandlerIdentity||materializedHandlerIdentity);
        }
        @Override public Object materializedRecipe(Object recipe){
            if(coldRecipeReference){return null;}
            materializedHandlerIdentity=true;
            return materialized(recipe);
        }
        @Override public Object resolveSelectedRecipe(Object recipe){
            materializedHandlerIdentity=true;
            return materialized(recipe);
        }
        private Object materialized(Object recipe){
            Map<?,?> selected=(Map<?,?>)recipe;Object key=selected.get("materializedKey");
            return map("handlerName",selected.get("handlerName"),"ingredients",selected.get("materializedInputs"),
                    "results",selected.get("materializedResults"),"recipeId",map("key",key==null?selected.get("key"):key));
        }
        @Override public NeiPlanAdapter.FluidDisplay fluidDisplay(Object stack) {
            NeiGenericMachineSelectionTest.Raw raw=(NeiGenericMachineSelectionTest.Raw)stack;
            Long amount=fluidAmounts.get(raw.identity);
            return amount==null?null:new NeiPlanAdapter.FluidDisplay(raw.identity,amount);
        }
        @Override public boolean rawHasContainer(Object bookmark) { return false; }
        @Override public Object itemStack(Object bookmark) {
            String identity=(String)((Map<?,?>)bookmark).get("identity");
            if("unreadable".equals(identity)){throw new IllegalArgumentException("fixture identity unavailable");}
            Object count=((Map<?,?>)bookmark).get("count");
            return new NeiGenericMachineSelectionTest.Raw(identity,count instanceof Number?((Number)count).intValue():0);
        }
        @Override public NeiPlanAdapter.RawStack rawStack(Object stack) throws ReflectiveOperationException {
            return nativeFields.rawStack(stack);
        }
        @Override public Map<String, Object> rawValue(Object stack) throws ReflectiveOperationException {
            return nativeFields.rawValue(stack);
        }
    }
}
