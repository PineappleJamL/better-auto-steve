package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.function.Function;

/** 对一次原生采集的树与配方证据运行当前产品配置校验，不读取旧的校验结果。 */
public final class OriginalTreeReplay {
    private static final String RECIPE="codechicken.nei.recipe.Recipe";
    private static final String GT="gregtech.nei.GTNEIDefaultHandler";
    private static final String SOURCE="gregtech.api.util.GTRecipe";
    private static final String STACK="net.minecraft.item.ItemStack";
    private static final String FLUID="net.minecraftforge.fluids.FluidStack";
    private static final String TAG="net.minecraft.nbt.NBTTagCompound";
    private static final String DELEGATE="cpw.mods.fml.common.registry.RegistryDelegate";
    private static final String ORIGINAL_CAPTURE="C2B819B42FF245A8FC41B51298925F3C8C8E3F8F583AEF8F921CA3AE305ADC35";
    private static final String DIAMOND_RECYCLING="gt.recipe.category.macerator_recycling";
    private static final String INDUSTRIAL_DIAMOND="29:IC2:itemPartIndustrialDiamond:0:null";
    private static final String VANILLA_DIAMOND="17:minecraft:diamond:0:null";

    private OriginalTreeReplay(){ }

    public static void main(String[] args)throws Exception {
        String argument=System.getenv("GTNHWALKING_ORIGINAL_TREE_EVIDENCE");
        String expectedSha=System.getenv("GTNHWALKING_ORIGINAL_TREE_BOOK_SHA256");
        String audit=System.getenv("GTNHWALKING_ORIGINAL_TREE_BOOK_AUDIT");
        require(argument!=null&&audit!=null&&expectedSha!=null&&expectedSha.matches("[0-9A-F]{64}"),"缺少原始采集路径或已核验书签审计");
        JsonObject report=readJson(Paths.get(argument));
        require("original-tree-configuration-review".equals(string(report,"kind"))&&number(report,"schemaVersion")==1
                &&number(report,"groupId")==18&&!bool(report,"executable")&&expectedSha.equals(string(report,"bookmarkSha256"))
                &&expectedSha.equals(nullableString(report,"observedBookmarkSha256"))
                &&"2.8.175-GTNH".equals(string(report,"neiVersion")),"采集协议、书签哈希、NEI 发行或第 18 组不符");
        if(report.has("evidenceFailure")||!bool(report,"captureComplete")){
            JsonObject validation=object(report,"validation");
            if(validation.has("failure")){System.err.println("采集时首错："+string(validation,"failure"));}
            throw new ReflectiveOperationException("原生证据采集未完成，停止整树回放");
        }
        JsonObject evidence=object(report,"evidence");
        verifyOriginalBook(evidence,readJson(Paths.get(audit)),expectedSha);
        Set<String> containerFree=new HashSet<>();
        if(ORIGINAL_CAPTURE.equals(System.getenv("GTNHWALKING_ORIGINAL_TREE_CONTAINER_PROOF"))
                &&ORIGINAL_CAPTURE.equals(sha256(Paths.get(argument)))){
            containerFree.addAll(capturedWithoutContainers(report,evidence));
            addPinnedContainerProof(containerFree);
        }
        // 第 18 组旧录制没有 GT RecipeItemInput 的匹配器缓存及 matchesType 结果。
        // 新入口只重放采集到的 NEI 物流证据，保留独立的旧 GT 证明入口供具备证据的夹具使用。
        boolean logistics=ORIGINAL_CAPTURE.equals(sha256(Paths.get(argument)))&&!Boolean.getBoolean("gtnh.replayLegacyGt");
        if(logistics){System.out.println("original-board mode=NEI_LOGISTICS legacyGtMatcher=NOT_RECORDED");}
        run(evidence,containerFree,true,logistics);
        JsonObject scaled=scaledOriginalBoard(evidence);
        String diamondKey=selectIndustrialDiamondRow(scaled,!logistics);
        try(OriginalTreeReplayNative nativeTypes=new OriginalTreeReplayNative(); Replay replay=new Replay(scaled,nativeTypes,containerFree)){
            ExecutionPlan plan=replay.validate(false,logistics);
            require(boardStep(plan,0).node.target==3
                    &&glueBranch(boardStep(plan,5),72,2)&&glueBranch(boardStep(plan,18),576,12),
                    "原树缩放后应保留两个精炼胶分支及各自目标");
            if(!logistics){verifyDiamondBatch(plan,diamondKey);}
            else{
                ExecutionPlan.Node diamond=plan.treeSteps.stream().map(step->step.node).filter(node->diamondKey.equals(node.recipeKey))
                        .findFirst().orElseThrow(()->new ReflectiveOperationException("原树缺少钻石回收步骤"));
                require(diamond.inputsPerRun.equals(Collections.singletonMap(INDUSTRIAL_DIAMOND,1L))
                        &&diamond.verifiedAlternativeAmounts.isEmpty(),"单候选工业钻石不应借另一行授予普通钻石投入权限");
                System.out.println("industrial-diamond-single-display status=CHECKED_NEI_SINGLE_SLOT legacyGtMatcher=NOT_RECORDED");
            }
            System.out.println("original-board-scaled target=3 status=CHECKED nodes=35 refinedGlue=72+576 incrementalRuns=2+11");
        }
    }

    private static String selectIndustrialDiamondRow(JsonObject evidence,boolean simulateConditions)throws ReflectiveOperationException {
        JsonArray stacks=array(evidence,"stackTable",8192);
        for(JsonElement value:array(evidence,"recipeEvidence",128)){
            JsonObject recipe=value.getAsJsonObject();
            if(!DIAMOND_RECYCLING.equals(string(recipe,"handlerName"))){continue;}
            JsonObject reference=null;
            for(JsonElement registry:array(recipe,"sameProjection",512)){
                for(JsonElement match:array(registry.getAsJsonObject(),"matches",128)){
                    JsonObject candidate=match.getAsJsonObject();
                    JsonObject source=object(candidate,"gtSource");
                    JsonArray inputs=array(source,"itemInputs",512);
                    if(inputs.size()!=1){continue;}
                    String nativeInput=string(stacks.get(index(inputs.get(0),stacks.size())).getAsJsonObject(),"identity");
                    if(!INDUSTRIAL_DIAMOND.equals(nativeInput)&&!VANILLA_DIAMOND.equals(nativeInput)){continue;}
                    // 旧采集没有这些条件，本派生夹具显式模拟两条原配方条件一致。
                    if(simulateConditions){source.addProperty("testMatchingRecyclingConditions",true);}
                    JsonArray slots=array(candidate,"materializedInputs",512);
                    if(slots.size()!=1){continue;}
                    JsonArray choices=array(slots.get(0).getAsJsonObject(),"items",4096);
                    if(choices.size()==1&&INDUSTRIAL_DIAMOND.equals(nativeInput)
                            &&choices.get(0).equals(inputs.get(0))){
                        // 复用原采集的单候选行作为物化代表，维持完整已选配方键和全部原生候选。
                        reference=candidate;
                    }
                }
            }
            if(reference!=null){
                recipe.add("reference",reference.deepCopy());
                return string(recipe,"recipeKey");
            }
        }
        throw new ReflectiveOperationException("原树没有录制单候选工业钻石配方行");
    }

    private static void verifyDiamondBatch(ExecutionPlan plan,String recipeKey)throws ReflectiveOperationException {
        ExecutionPlan.Node recipe=plan.treeSteps.stream().map(step->step.node).filter(node->recipeKey.equals(node.recipeKey))
                .findFirst().orElseThrow(()->new ReflectiveOperationException("原树缺少钻石回收步骤"));
        require(recipe.inputsPerRun.equals(Collections.singletonMap(INDUSTRIAL_DIAMOND,1L))
                &&recipe.verifiedAlternativeAmounts.equals(Collections.singletonMap(INDUSTRIAL_DIAMOND,
                        Collections.singletonMap(VANILLA_DIAMOND,1L))),"工业钻石单候选行没有核出普通钻石替代及真实用量");
        ExecutionPlan diamondPlan=ExecutionPlan.compile(plan.snapshotId,Collections.singletonList(recipe),Collections.singletonList(recipe.id));
        String world="original-tree-replay";
        Endpoint input=Endpoint.inventory(world,0,19,64,7,9,5,1);
        Endpoint output=input.inventorySlot(9,6,1);
        SerialRoute.Node feed=new SerialRoute.Node("diamond",SerialRoute.Kind.ITEM_INPUT,INDUSTRIAL_DIAMOND,1,input,null);
        SerialRoute.Node receive=new SerialRoute.Node("dust",SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        SerialRecipeConfiguration.Capacity stack=SerialRecipeConfiguration.Capacity.item(64,64);
        capacities.put(SerialRecipeConfiguration.itemKey(input,INDUSTRIAL_DIAMOND),stack);
        capacities.put(SerialRecipeConfiguration.alternativeItemKey(input,INDUSTRIAL_DIAMOND,VANILLA_DIAMOND),stack);
        capacities.put(SerialRecipeConfiguration.itemKey(output,recipe.output),stack);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,
                java.util.Arrays.asList(feed.id,receive.id),capacities);
        SerialRoute route=new SerialRoute(world,"00000000-0000-0000-0000-000000000001",0,java.util.Arrays.asList(feed,receive))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRecipePlan.Result stock=SerialRecipePlan.calculate(diamondPlan,route,Collections.singletonMap(VANILLA_DIAMOND,128L),Collections.emptyMap());
        require(stock.missing.isEmpty()&&stock.batches.size()==1,"只有普通钻石的库存应满足磨粉回收");
        SerialRecipePlan.Batch batch=stock.batches.get(0);
        require(batch.runs==1&&VANILLA_DIAMOND.equals(batch.nodes.get(0).identity)&&batch.nodes.get(0).amount==1
                &&batch.nodes.get(1).amount==1,"钻石回收批次应投一颗普通钻石，收一份钻石粉");
        System.out.println("industrial-diamond-single-display status=CHECKED_STOCK_BATCH input=minecraft:diamond amount=1 output=1 conditions=simulated");
    }

    private static JsonObject scaledOriginalBoard(JsonObject evidence)throws ReflectiveOperationException {
        JsonObject scaled=evidence.deepCopy();
        JsonArray nodes=array(scaled,"nodes",512);
        require(nodes.size()==35,"原树缩放夹具节点变化");
        // 对照 NEI RecipeChainMath，第二处精炼胶沿用第一处留下的 28 mB。
        long[][] requests={
                {0,3,3},{1,3,1},{10,6,2},{11,2,1},{14,8,1},{16,8,4},{17,4,4},
                {18,576,12},{19,11,11},{20,6,3},{21,3,3},{22,3,3},{23,12,12},
                {24,6,3},{25,6,6},{26,864,6},{27,6,6},{28,12,6},{29,6,6},
                {30,12,6},{31,6,6},{32,432,3},{33,3,3},{34,432,3}
        };
        for(long[] request:requests){
            JsonObject node=nodes.get((int)request[0]).getAsJsonObject();
            for(String field:new String[]{"requestedAmount","currentRequestedAmount","producedAmount","leftAmount"}){
                node.addProperty(field,request[1]);
            }
            node.addProperty("multiplier",request[2]);
        }
        return scaled;
    }

    private static JsonObject readJson(Path file)throws Exception {
        require(Files.isRegularFile(file)&&Files.size(file)<=16*1024*1024,"采集文件缺失或超出大小上限");
        try(java.io.Reader reader=Files.newBufferedReader(file,StandardCharsets.UTF_8)){
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static String sha256(Path file)throws Exception {
        byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));
        StringBuilder text=new StringBuilder();
        for(byte value:digest){text.append(String.format(java.util.Locale.ROOT,"%02X",value));}return text.toString();
    }

    private static void addPinnedContainerProof(Set<String> containerFree){
        // 首次原树采集缺少这些布尔值。启动脚本先核对取证文件及四个精确发行 jar。
        // GTGenericItem 委托 getContainerItem：下列 Meta01 原料为无容器的 ingot/stick/dust，
        // 32700 无专用返还。Meta03 32012 不在 X32 原料段。ItemMachines 1360 的同类已实查。
        for(int damage:new int[]{11305,11308,23305,2500,2896,32700}){
            containerFree.add("23:gregtech:gt.metaitem.01:"+damage+":null");
        }
        containerFree.add("23:gregtech:gt.metaitem.03:32012:null");
        containerFree.add("25:gregtech:gt.blockmachines:2000:null");
        // 精确发行 BlocksItems 的 ItemIC2、vanilla 红石和沙子注册不设容器，均继承 Forge 默认实现。
        for(String name:new String[]{"IC2:itemPartIndustrialDiamond","minecraft:redstone","minecraft:sand"}){
            containerFree.add(name.length()+":"+name+":0:null");
        }
    }

    private static void verifyOriginalBook(JsonObject evidence,JsonObject audit,String expectedSha)throws ReflectiveOperationException {
        JsonObject source=object(audit,"source"),counts=object(audit,"counts");
        require("persisted-nei-bookmark-audit".equals(string(audit,"evidence"))&&number(audit,"schemaVersion")==1
                &&"global".equals(string(source,"namespace"))&&number(source,"page")==1&&number(source,"group")==18
                &&expectedSha.equals(string(source,"sha256"))&&number(counts,"rows")==61&&number(counts,"recipes")==18
                &&number(counts,"inputRows")==42&&number(counts,"outputRows")==19,"书签审计与固定原树不符");
        Map<JsonElement,Integer> expectedRecipes=new HashMap<>(),actualRecipes=new HashMap<>();
        Map<List<Object>,Integer> expectedInputs=new HashMap<>(),expectedOutputs=new HashMap<>();
        for(JsonElement value:array(audit,"recipes",128)){
            JsonObject recipe=value.getAsJsonObject();JsonElement key=JsonParser.parseString(string(recipe,"recipeId"));
            expectedRecipes.merge(key,1,Integer::sum);
            for(String direction:new String[]{"savedInputs","savedOutputs"}){
                Map<List<Object>,Integer> target=direction.equals("savedInputs")?expectedInputs:expectedOutputs;
                for(JsonElement raw:array(recipe,direction,512)){
                    JsonObject entry=raw.getAsJsonObject(),stack=object(entry,"stack");
                    JsonObject identity=JsonParser.parseString(string(stack,"identity")).getAsJsonObject();
                    String name=string(stack,"registryName");boolean fluid="fluid".equals(string(stack,"kind"));
                    require(identity.size()==(fluid?1:2),"原书签存在待比较完整 NBT 的额外字段");
                    String keyIdentity=fluid?name.length()+":"+name+":null":name.length()+":"+name+":"+number(stack,"metadata")+":null";
                    // 合成树计算会改写组内 multiplier。书签的单份语义与运行时树的数量分别核对。
                    target.merge(java.util.Arrays.asList(key,keyIdentity,number(entry,"factor"),number(entry,"chance")),1,Integer::sum);
                }
            }
        }
        JsonArray recipes=array(evidence,"recipeEvidence",128);
        for(JsonElement raw:recipes){actualRecipes.merge(JsonParser.parseString(string(raw.getAsJsonObject(),"recipeKey")),1,Integer::sum);}
        require(expectedRecipes.equals(actualRecipes),"并非所有原书签配方键都已录制");
        JsonArray stackRows=array(evidence,"stackTable",8192),bookmarks=array(evidence,"bookmarkTable",4096);
        require(expectedInputs.equals(originalSignatures(stackRows,bookmarks,array(evidence,"recipeIngredients",4096))),"原书签选料或批量未完整录制");
        require(expectedOutputs.equals(originalSignatures(stackRows,bookmarks,array(evidence,"recipeResults",4096))),"原书签产出或批量未完整录制");
        JsonArray roots=array(evidence,"roots",512),nodes=array(evidence,"nodes",512);
        require(roots.size()==1,"原电路板树应当只有一个根目标");
        JsonObject root=nodes.get(index(roots.get(0),nodes.size())).getAsJsonObject();
        JsonObject preferred=bookmarks.get(index(element(root,"preferredBookmark"),bookmarks.size())).getAsJsonObject();
        JsonObject target=stackRows.get(index(element(preferred,"stack"),stackRows.size())).getAsJsonObject();
        require("19:IC2:itemPartCircuit:0:null".equals(string(target,"identity"))&&number(root,"requestedAmount")==1,
                "原电路板根目标或目标数量变化");
    }

    private static Map<List<Object>,Integer> originalSignatures(JsonArray stacks,JsonArray bookmarks,JsonArray indexes)throws ReflectiveOperationException {
        Map<List<Object>,Integer> signatures=new HashMap<>();
        for(JsonElement index:indexes){
            JsonObject row=bookmarks.get(index(index,bookmarks.size())).getAsJsonObject();
            JsonObject stack=stacks.get(index(element(row,"stack"),stacks.size())).getAsJsonObject();
            String identity=stack.has("fluidIdentity")?string(stack,"fluidIdentity"):string(stack,"identity");
            signatures.merge(java.util.Arrays.asList(JsonParser.parseString(string(row,"recipeKey")),identity,
                    number(row,"factor"),number(row,"chance")),1,Integer::sum);
        }
        return signatures;
    }

    static void run(JsonObject evidence)throws Exception {
        run(evidence,Collections.emptySet(),false,false);
    }

    private static void run(JsonObject evidence,Set<String> containerFree,boolean originalBoard,boolean logistics)throws Exception {
        require("original-nei-tree-recipe-evidence".equals(string(evidence,"kind"))&&number(evidence,"schemaVersion")==1
                &&number(evidence,"groupId")==18&&!bool(evidence,"executable"),"树证据协议不符");
        try(OriginalTreeReplayNative nativeTypes=new OriginalTreeReplayNative(!originalBoard); Replay replay=new Replay(evidence,nativeTypes,containerFree)){
            replay.validate(originalBoard,logistics);
        }
    }

    private static void verifyOriginalPlan(ExecutionPlan plan)throws ReflectiveOperationException {
        ExecutionPlan.Step wood=boardStep(plan,3),carbon=boardStep(plan,11),consumer=boardStep(plan,10);
        require("23:gregtech:gt.metaitem.01:2809:null".equals(wood.node.output)&&wood.node.target==64
                &&wood.node.outputPerRun==6&&wood.node.maximumOutputPerRun==7&&wood.node.verifiedChanceOutput&&wood.runs==11,
                "木粉需求、经核验的保底或规划次数变化");
        require("23:gregtech:gt.metaitem.01:2010:null".equals(carbon.node.output)&&carbon.node.target==1
                &&consumer.node.dependencies.contains(carbon.node.id),"碳粉生产到普通电阻组装的依赖未保留");
        boolean usesProducedCarbon=Long.valueOf(1).equals(consumer.node.inputsPerRun.get(carbon.node.output));
        for(Map.Entry<String,List<String>> input:consumer.node.verifiedItemAlternatives.entrySet()){
            usesProducedCarbon|=Long.valueOf(1).equals(consumer.node.inputsPerRun.get(input.getKey()))&&input.getValue().contains(carbon.node.output);
        }
        require(usesProducedCarbon,"普通电阻的真实投入许可未包含所生产的碳粉");
        require(consumer.node.outputPerRun==4&&consumer.node.verifiedOutputAlternatives.equals(
                Collections.singletonList("23:gregtech:gt.metaitem.01:32716:null")),
                "普通电阻只允许原生和输出接口共同证明的每份 4 件树选产物");
        ExecutionPlan.Step first=boardStep(plan,5),second=boardStep(plan,18);
        require(first.node.recipeKey.equals(second.node.recipeKey)&&first.node.id!=second.node.id
                &&glueBranch(first,72,2)&&glueBranch(second,288,6),"同一离心配方的两条精炼胶需求或完整次数改变");
        verifySolidifierBatch(plan,boardStep(plan,25).node);
    }

    private static void verifySolidifierBatch(ExecutionPlan plan,ExecutionPlan.Node recipe)throws ReflectiveOperationException {
        String glass="12:molten.glass:null",mold="23:gregtech:gt.metaitem.01:32307:null";
        require(recipe.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT&&recipe.target==2&&recipe.outputPerRun==1
                &&"23:gregtech:gt.metaitem.03:32012:null".equals(recipe.output)&&recipe.inputsPerRun.isEmpty()
                &&recipe.fluidInputsMbPerRun.equals(Collections.singletonMap(glass,144L))
                &&recipe.catalysts.equals(Collections.singletonMap(mold,1L)),"solidifier plan mismatch: "+recipe.recipeKey+" -> "+recipe.output
                +" @ "+recipe.target+" / "+recipe.outputPerRun+", input="+recipe.inputsPerRun+", fluid="+recipe.fluidInputsMbPerRun+", mold="+recipe.catalysts);
        String world="original-tree-replay";
        Endpoint moldSlot=Endpoint.inventory(world,0,1,64,0,9,5,1);
        Endpoint output=moldSlot.inventorySlot(9,6,1);
        GenericFluidPort.Address inlet=new GenericFluidPort.Address(world,0,1,64,0,2);
        SerialRoute.Node setup=new SerialRoute.Node("mold",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute.Node feed=new SerialRoute.Node("glass",SerialRoute.Kind.FLUID_INPUT,glass,144,null,inlet);
        SerialRoute.Node receive=new SerialRoute.Node("tube",SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,output,null);
        List<SerialRoute.Node> nodes=java.util.Arrays.asList(setup,feed,receive);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.fluidKey(inlet,glass),SerialRecipeConfiguration.Capacity.fluid(288));
        capacities.put(SerialRecipeConfiguration.itemKey(output,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,
                java.util.Arrays.asList(setup.id,feed.id,receive.id),capacities);
        SerialRoute route=new SerialRoute(world,"00000000-0000-0000-0000-000000000001",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(recipe.id,recipe.recipeKey,
                        Collections.singletonMap(mold,moldSlot),setup.id)));
        SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,route,recipe.id,recipe.target);
        require(batch.runs==2&&batch.nodes.size()==3&&batch.nodes.get(0).kind.catalyst()
                &&batch.nodes.get(1).amount==288&&batch.nodes.get(2).amount==2,"原玻璃管独立模具绑定未冻结为两份投收批次");
        System.out.println("node="+recipe.id+" status=CHECKED_CATALYST_BATCH mold=1 fluidMb=288 output=2");
    }

    private static ExecutionPlan.Step boardStep(ExecutionPlan plan,int node)throws ReflectiveOperationException {
        for(ExecutionPlan.Step step:plan.treeSteps){if(step.node.id==node){return step;}}
        throw new ReflectiveOperationException("原树缺少已验证节点 "+node);
    }

    private static boolean glueBranch(ExecutionPlan.Step step,long amount,long runs){
        return step.node.outputKind==ExecutionPlan.OutputKind.FLUID_MB&&"11:refinedglue:null".equals(step.node.output)
                &&step.node.outputPerRun==50&&step.node.target==amount&&step.runs==runs;
    }

    private static Set<String> capturedWithoutContainers(JsonObject report,JsonObject evidence)throws ReflectiveOperationException {
        // 旧采集没有独立回报布尔值。原版正式入口通过的普通物品已经核对过容器返还。
        Set<String> covered=new HashSet<>();
        JsonArray nodes=array(evidence,"nodes",512),bookmarks=array(evidence,"bookmarkTable",4096),stacks=array(evidence,"stackTable",8192);
        JsonObject validation=object(report,"validation");
        String failure=nullableString(validation,"detail");
        for(JsonElement status:array(validation,"nodes",512)){
            JsonObject row=status.getAsJsonObject();
            int index=index(element(row,"index"),nodes.size());
            String check=string(row,"status");
            boolean recipe="CHECKED_RECIPE".equals(check)||"CHECKED_STOCK_ONLY".equals(check);
            boolean checkedBookmarks=recipe||"CHECKED_LEAF".equals(check)||("REJECTED".equals(check)
                    &&failure!=null&&failure.contains("stage=substitution node="+index+" ")
                    &&failure.contains("requires-workbench-consumer"));
            if(!checkedBookmarks){continue;}
            JsonObject node=nodes.get(index).getAsJsonObject();
            for(String field:new String[]{"ingredientBookmark","preferredBookmark"}){
                JsonElement bookmark=optional(node,field);
                if(!bookmark.isJsonNull()){coverBookmarkedItem(bookmarks.get(index(bookmark,bookmarks.size())).getAsJsonObject(),stacks,covered);}
            }
            JsonElement preferred=optional(node,"preferredBookmark");
            if(!recipe||preferred.isJsonNull()){continue;}
            String key=nullableString(bookmarks.get(index(preferred,bookmarks.size())).getAsJsonObject(),"recipeKey");
            require(key!=null,"录制的已检查配方缺少配方键");
            for(JsonElement input:array(evidence,"recipeIngredients",4096)){
                JsonObject bookmark=bookmarks.get(index(input,bookmarks.size())).getAsJsonObject();
                if(key.equals(nullableString(bookmark,"recipeKey"))){coverBookmarkedItem(bookmark,stacks,covered);}
            }
        }
        return covered;
    }

    private static void coverBookmarkedItem(JsonObject bookmark,JsonArray stacks,Set<String> names)throws ReflectiveOperationException {
        String key=nullableString(bookmark,"recipeKey");
        if(key==null||!string(JsonParser.parseString(key).getAsJsonObject(),"handlerName").startsWith("gt.recipe.")||number(bookmark,"factor")==0){return;}
        JsonObject stack=stacks.get(index(element(bookmark,"stack"),stacks.size())).getAsJsonObject();
        if(!stack.has("fluidIdentity")){names.add(string(stack,"identity"));}
    }

    private static final class Replay implements NeiPlanAdapter.Access,AutoCloseable {
        private final JsonObject evidence;
        private final OriginalTreeReplayNative nativeTypes;
        private final JsonArray stackRows;
        private final List<URLClassLoader> recipeLoaders=new ArrayList<>();
        private final Map<String,Object> recipeIds=new LinkedHashMap<>();
        private final IdentityHashMap<Object,Object> materialized=new IdentityHashMap<>();
        private final IdentityHashMap<Object,List<?>> rawInputs=new IdentityHashMap<>();
        private final IdentityHashMap<Object,JsonObject> stackEvidence=new IdentityHashMap<>();
        private final Map<ClassLoader,Map<Integer,Object>> restoredStacks=new IdentityHashMap<>();
        private final Set<String> capturedContainerFree;
        private int sourceChecks;

        Replay(JsonObject evidence,OriginalTreeReplayNative nativeTypes,Set<String> capturedContainerFree)throws ReflectiveOperationException {
            this.evidence=evidence;this.nativeTypes=nativeTypes;stackRows=array(evidence,"stackTable",8192);
            this.capturedContainerFree=capturedContainerFree;
        }

        ExecutionPlan validate(boolean originalBoard,boolean logistics)throws Exception {
            JsonArray recipes=array(evidence,"recipeEvidence",128);
            require(recipes.size()>0,"缺少配方证据");
            for(JsonElement value:recipes){restoreRecipe(value.getAsJsonObject());}
            List<Object> bookmarks=new ArrayList<>();
            for(JsonElement value:array(evidence,"bookmarkTable",4096)){
                JsonObject row=value.getAsJsonObject();
                String key=nullableString(row,"recipeKey");
                Object recipe=key==null?null:recipeIds.get(key);
                require(key==null||recipe!=null,"书签没有对应原生配方证据");
                // 这版现场记录没有书签 permutations。仅使用已采集的物化槽，不补造候选。
                bookmarks.add(map("recipeId",recipe,"itemStack",stack(nativeTypes.loader,element(row,"stack")),
                        "permutations",Collections.emptyMap(),
                        "amount",number(row,"amount"),"stackCount",number(row,"stackCount"),
                        "unitAmount",unitAmount(row),"emptyFactor",bool(row,"emptyFactor"),
                        "foreignBoundary",bool(row,"foreignBoundary"),"hasContainer",row.has("hasContainer")?bool(row,"hasContainer"):null,
                        "factor",number(row,"factor"),"chance",number(row,"chance"),
                        "fluidCellAmount",number(row,"fluidCellAmount")));
            }
            JsonArray nodeRows=array(evidence,"nodes",512);
            List<Object> nodes=new ArrayList<>();
            for(JsonElement value:nodeRows){
                JsonObject row=value.getAsJsonObject();
                require(number(row,"index")==nodes.size(),"原树节点顺序不符");
                nodes.add(map("ingrItem",reference(bookmarks,element(row,"ingredientBookmark")),
                        "prefItem",reference(bookmarks,optional(row,"preferredBookmark")),
                        "requestedAmount",number(row,"requestedAmount"),"producedAmount",number(row,"producedAmount"),
                        "containerAmount",number(row,"containerAmount"),"ingeritRequestedAmount",number(row,"ingeritRequestedAmount"),
                        "multiplier",number(row,"multiplier"),"isFluidDisplay",bool(row,"isFluidDisplay"),
                        "isContainerItem",bool(row,"isContainerItem")));
            }
            Map<Object,Object> parents=new IdentityHashMap<>();
            Map<Object,List<Object>> children=new IdentityHashMap<>();
            for(int i=0;i<nodes.size();i++){
                JsonObject row=nodeRows.get(i).getAsJsonObject();
                Object parent=reference(nodes,optional(row,"parentIndex"));
                if(parent!=null){parents.put(nodes.get(i),parent);}
                List<Object> remaining=references(nodes,array(row,"childIndices",512));
                if(!remaining.isEmpty()){children.put(nodes.get(i),remaining);}
            }
            Map<String,Object> math=map("items",nodes,"rootSlots",references(nodes,array(evidence,"roots",512)),
                    "initialItems",Collections.emptyList(),"childrenOf",children,"parentOf",parents,
                    "recipeIngredients",references(bookmarks,array(evidence,"recipeIngredients",4096)),
                    "recipeResults",references(bookmarks,array(evidence,"recipeResults",4096)));
            Map<Integer,String> checked=new LinkedHashMap<>();
            ExecutionPlan plan;
            try{
                NeiPlanAdapter adapter=new NeiPlanAdapter(this,checked::put);
                Object screen=map("math",math,"uiState",map("useInventorySnapshot",false));
                plan=logistics?adapter.captureLogisticsFields(screen,"original-tree-offline-replay").routes.plan
                        :adapter.captureConfigurationRoutesFields(screen,"original-tree-offline-replay").plan;
                require(plan.unavailableRecipes.isEmpty(),"未解析配方 "+plan.unavailableRecipes);
                require(checked.size()==nodes.size()&&!checked.containsValue("CHECKING"),"原树存在未校验节点");
                if(logistics){require(sourceChecks==0,"物流入口不应重查 GT 配方来源");}
                else{require(sourceChecks>0,"原树没有运行 GT 原配方来源验证");}
                if(originalBoard){verifyOriginalPlan(plan);}
            }catch(ReflectiveOperationException rejected){
                String detail=new TreeCaptureDiagnostics().report("离线整树回放",true,18,"original-tree-offline-replay",rejected,System.nanoTime());
                if(detail!=null){System.err.println(detail);}
                throw rejected;
            }finally{
                for(int index=0;index<nodes.size();index++){
                    String status=checked.getOrDefault(index,"NOT_REACHED");
                    System.out.println("node="+index+" status="+("CHECKING".equals(status)?"REJECTED":status));
                }
            }
            System.out.println("离线回放通过：节点 "+nodes.size()+"，录制配方 "+recipes.size()+"，GT 来源复核 "+sourceChecks+"。仍需真实游戏验收。");
            return plan;
        }

        private void restoreRecipe(JsonObject row)throws Exception {
            require(!row.has("error")&&!row.has("referenceError"),"录制原生配方证据不完整");
            String key=string(row,"recipeKey"),handlerName=string(row,"handlerName");
            require(handlerName.startsWith("gt.recipe."),"当前回放仅支持已录制的 GT 配方");
            URLClassLoader scope=nativeTypes.newLoader();recipeLoaders.add(scope);
            Object id=create(scope,RECIPE+"$RecipeId");
            set(id,"key",key);set(id,"handlerName",handlerName);
            set(id,"result",stack(scope,element(row,"declaredResult")));
            set(id,"ingredients",stacks(scope,array(row,"declaredInputs",512)));
            require(recipeIds.putIfAbsent(key,id)==null,"录制配方键重复");
            JsonObject ref=object(row,"reference");
            require(GT.equals(string(ref,"handler")),"原树材料缺少精确 GT 处理器参考");
            materialized.put(id,materialized(scope,ref,materializedId(scope,ref),handlerName));
            rawInputs.put(id,positioned(scope,ref,"rawInputs"));

            for(JsonElement value:array(row,"sameProjection",512)){
                JsonObject registry=value.getAsJsonObject();
                String registryName=string(registry,"registry");
                require(GT.equals(string(registry,"handler"))&&(registryName.equals("craftinghandlers")
                        ||registryName.equals("serialCraftingHandlers")),"未知的同投影录制注册表");
                long candidateCount=number(registry,"candidateCount");
                JsonArray matches=array(registry,"matches",128);
                require(candidateCount>=matches.size()&&candidateCount<=4096,"同投影 GT 候选计数不符");
                Object handler=create(scope,GT);
                set(get(handler,"info"),"handlerName",handlerName);
                List<Object> candidates=mutableList(get(handler,"arecipes"));
                IdentityHashMap<Object,Object[]> getters=new IdentityHashMap<>();
                long lastIndex=-1;
                for(JsonElement match:matches){
                    JsonObject candidate=match.getAsJsonObject();
                    long index=number(candidate,"index");
                    require(!candidate.has("error")&&index>lastIndex&&index<candidateCount&&GT.equals(string(candidate,"handler")),"同投影 GT 匹配证据缺失或顺序不符");
                    lastIndex=index;
                    Object cached=create(scope,GT+"$CachedDefaultRecipe");
                    set(cached,"mInputs",positioned(scope,candidate,"rawInputs"));
                    set(cached,"mOutputs",positioned(scope,candidate,"rawOutputs"));
                    set(cached,"materialized",materialized(scope,candidate,materializedId(scope,candidate),handlerName));
                    set(cached,"mRecipe",nativeRecipe(scope,object(candidate,"gtSource"),getters));
                    candidates.add(cached);
                }
                Object properties=get(handler,"neiProperties");
                set(properties,"itemInputsGetter",(Function<Object,Object>) source->getters.get(source)[0]);
                set(properties,"itemOutputsGetter",(Function<Object,Object>) source->getters.get(source)[1]);
                set(properties,"fluidInputsGetter",(Function<Object,Object>) source->getters.get(source)[2]);
                set(properties,"fluidOutputsGetter",(Function<Object,Object>) source->getters.get(source)[3]);
                mutableList(type(scope,"codechicken.nei.recipe.GuiCraftingRecipe").getField(registryName).get(null)).add(handler);
            }
        }

        private Object nativeRecipe(ClassLoader scope,JsonObject source,Map<Object,Object[]> getters)throws Exception {
            String kind=string(source,"type");
            require(kind.equals(SOURCE)||kind.equals(SOURCE+"$GTRecipe_WithAlt"),"GT 源类型缺失或不支持");
            Object result=create(scope,kind);
            set(result,"mInputs",stackArray(scope,array(source,"itemInputs",512)));
            set(result,"mOutputs",stackArray(scope,array(source,"itemOutputs",512)));
            set(result,"mFluidInputs",fluidArray(scope,element(source,"fluidInputs")));
            set(result,"mFluidOutputs",fluidArray(scope,element(source,"fluidOutputs")));
            set(result,"mAltFluidInputs",fluidRows(scope,optional(source,"altFluidInputs")));
            set(result,"mSpecialValue",Math.toIntExact(number(source,"specialValue")));
            set(result,"mFakeRecipe",bool(source,"fakeRecipe"));
            if(source.has("testMatchingRecyclingConditions")&&bool(source,"testMatchingRecyclingConditions")){
                set(result,"mEnabled",true);
                set(result,"mEUt",4);
                set(result,"mDuration",16);
                set(result,"recipeCategory",DIAMOND_RECYCLING);
            }
            if(bool(source,"hasSpecialItems")){set(result,"mSpecialItems",new Object());}
            for(String field:new String[]{"mInputChances","mOutputChances","mFluidInputChances","mFluidOutputChances"}){
                set(result,field,intArray(optional(source,field)));
            }
            if(kind.endsWith("$GTRecipe_WithAlt")){
                JsonElement raw=optional(source,"mOreDictAlt");
                Object alternatives=null;
                if(!raw.isJsonNull()){
                    JsonArray rows=boundedArray(raw,512);alternatives=Array.newInstance(Array.newInstance(type(scope,STACK),0).getClass(),rows.size());
                    for(int i=0;i<rows.size();i++){
                        if(!rows.get(i).isJsonNull()){Array.set(alternatives,i,stackArray(scope,boundedArray(rows.get(i),4096)));}
                    }
                }
                set(result,"mOreDictAlt",alternatives);set(result,"mOreDictIds",intArray(optional(source,"mOreDictIds")));
            }
            getters.put(result,new Object[]{stackArray(scope,array(source,"displayItemInputs",512)),
                    stackArray(scope,array(source,"displayItemOutputs",512)),fluidArray(scope,element(source,"displayFluidInputs")),
                    fluidArray(scope,element(source,"displayFluidOutputs"))});
            return result;
        }

        private List<Object> positioned(ClassLoader scope,JsonObject candidate,String field)throws Exception {
            JsonArray raw=array(candidate,field,512);
            JsonArray projected=field.equals("rawInputs")?array(candidate,"projectedInputs",512):null;
            require(projected==null||projected.size()==raw.size(),"原生逐槽物化证据不齐");
            List<Object> result=new ArrayList<>();
            for(int i=0;i<raw.size();i++){
                JsonObject slot=raw.get(i).getAsJsonObject();Object nativeSlot=create(scope,"codechicken.nei.PositionedStack");
                restoreSlot(scope,nativeSlot,slot);set(nativeSlot,"item",stack(scope,element(slot,"selectedStack")));
                set(nativeSlot,"effectiveChance",Math.toIntExact(number(slot,"effectiveChance")));
                if(projected!=null){
                    JsonObject observed=projected.get(i).getAsJsonObject();
                    verifyVisibleProjection(slot,observed);
                    set(nativeSlot,"projected",ingredient(scope,observed));
                }
                result.add(nativeSlot);
            }
            return result;
        }

        private void verifyVisibleProjection(JsonObject slot,JsonObject observed)throws ReflectiveOperationException {
            JsonArray raw=array(slot,"items",4096),hidden=array(slot,"hidden",4096);
            require(raw.size()==hidden.size()&&raw.size()>0,"缺少同槽隐藏状态");
            List<String> all=new ArrayList<>(),visible=new ArrayList<>();
            for(int i=0;i<raw.size();i++){
                String identity=projectionKey(row(raw.get(i)));all.add(identity);
                if(!booleanValue(hidden.get(i))){visible.add(identity);}
            }
            List<String> actual=new ArrayList<>();
            for(JsonElement stack:array(observed,"items",4096)){actual.add(projectionKey(row(stack)));}
            require((visible.isEmpty()?all:visible).equals(actual),"录制逐槽物化与隐藏候选不一致");
            require(number(slot,"effectiveChance")==number(observed,"chance"),"录制逐槽物化概率变化");
            for(String field:new String[]{"relx","rely","width","height"}){
                require(number(slot,field)==number(observed,field),"录制逐槽物化位置变化");
            }
        }

        private String projectionKey(JsonObject stack)throws ReflectiveOperationException {
            return stack.has("fluidIdentity")?string(stack,"fluidIdentity")+"/"+number(stack,"amountMb")
                    :string(stack,"identity")+"/"+number(stack,"count");
        }

        private Object materializedId(ClassLoader scope,JsonObject evidence)throws Exception {
            Object id=create(scope,RECIPE+"$RecipeId");String key=string(evidence,"materializedKey");
            set(id,"key",key);
            if(evidence.has("materializedId")){
                JsonObject row=object(evidence,"materializedId");
                set(id,"handlerName",string(row,"handlerName"));
                set(id,"result",stack(scope,element(row,"result")));set(id,"ingredients",stacks(scope,array(row,"ingredients",512)));
            }else{
                // 首次采集只保存正式 RecipeId 序列化。按其完整计数和身份找同份采集中的实际栈。
                JsonObject row=JsonParser.parseString(key).getAsJsonObject();
                set(id,"handlerName",string(row,"handlerName"));set(id,"result",keyStack(scope,object(row,"result")));
                List<Object> ingredients=new ArrayList<>();
                for(JsonElement value:array(row,"ingredients",512)){ingredients.add(keyStack(scope,value.getAsJsonObject()));}
                set(id,"ingredients",ingredients);
            }
            return id;
        }

        private Object keyStack(ClassLoader scope,JsonObject key)throws ReflectiveOperationException {
            boolean fluid=key.has("neiFluidName");
            require(key.size()==(fluid?2:3),"序列化配方栈含未录制的完整标签字段");
            String name=string(key,fluid?"neiFluidName":"strId");
            String identity=fluid?name.length()+":"+name+":null":name.length()+":"+name+":"+number(key,"Damage")+":null";
            long amount;
            if(fluid){
                String rawCount=string(key,"Count");
                require(rawCount.matches("[0-9]{1,10}L"),"序列化流体量无效");amount=Long.parseLong(rawCount.substring(0,rawCount.length()-1));
            }else{amount=number(key,"Count");}
            for(int i=0;i<stackRows.size();i++){
                JsonObject candidate=stackRows.get(i).getAsJsonObject();
                if(fluid){
                    if(identity.equals(nullableString(candidate,"fluidIdentity"))&&amount==number(candidate,"amountMb")){
                        return stack(scope,new com.google.gson.JsonPrimitive(i));
                    }
                }else if(identity.equals(string(candidate,"identity"))&&amount==number(candidate,"count")){
                    return stack(scope,new com.google.gson.JsonPrimitive(i));
                }
            }
            throw new ReflectiveOperationException("录制源中缺少序列化配方键的精确栈："+identity+" ×"+amount);
        }

        private Object materialized(ClassLoader scope,JsonObject evidence,Object id,String handlerName)throws Exception {
            Object recipe=create(scope,RECIPE);
            set(recipe,"handlerName",handlerName);set(recipe,"recipeId",id);
            set(recipe,"ingredients",ingredients(scope,array(evidence,"materializedInputs",512)));
            set(recipe,"results",ingredients(scope,array(evidence,"materializedOutputs",512)));
            return recipe;
        }

        private Object ingredients(ClassLoader scope,JsonArray rows)throws Exception {
            Object parts=Array.newInstance(type(scope,RECIPE+"$RecipeIngredient"),rows.size());
            for(int i=0;i<rows.size();i++){Array.set(parts,i,ingredient(scope,rows.get(i).getAsJsonObject()));}
            return parts;
        }

        private Object ingredient(ClassLoader scope,JsonObject row)throws Exception {
            Object part=create(scope,RECIPE+"$RecipeIngredient");restoreSlot(scope,part,row);
            set(part,"activeIndex",Math.toIntExact(number(row,"activeIndex")));
            set(part,"amount",Math.toIntExact(number(row,"amount")));return part;
        }

        private void restoreSlot(ClassLoader scope,Object part,JsonObject row)throws Exception {
            set(part,"items",stackArray(scope,array(row,"items",4096)));
            for(String field:new String[]{"chance","relx","rely","width","height"}){
                set(part,field,Math.toIntExact(number(row,field)));
            }
        }

        private Object stack(ClassLoader scope,JsonElement index)throws ReflectiveOperationException {
            if(index.isJsonNull()){return null;}
            int position=index(index,stackRows.size());
            Map<Integer,Object> existing=restoredStacks.computeIfAbsent(scope,key->new HashMap<>());
            Object restored=existing.get(position);if(restored!=null){return restored;}
            JsonObject data=stackRows.get(position).getAsJsonObject();
            require(!data.has("fluidDisplayError"),"录制物品存在未解析的流体显示");
            String registryName=string(data,"registryName");
            int count=Math.toIntExact(number(data,"count")),damage=Math.toIntExact(number(data,"damage"));
            boolean fluid=data.has("fluidIdentity");
            String itemClass=nullableString(data,"itemClass");
            if(itemClass==null&&fluid&&registryName.equals("NotEnoughItems:neiFluidDisplay")){itemClass="codechicken.nei.item.ItemFluidDisplay";}
            String tag=nullableString(data,"tagSnbt");
            String restoredClass=fluid?itemClass:"net.minecraft.item.Item";
            require(!fluid||"codechicken.nei.item.ItemFluidDisplay".equals(itemClass)
                    ||"gregtech.common.items.ItemFluidDisplay".equals(itemClass),"录制流体显示类型不受支持");
            require(fluid||tag==null,"普通物品 NBT 缺少可靠离线恢复支持");
            restored=type(scope,STACK).getConstructor(type(scope,"net.minecraft.item.Item"),String.class,int.class,int.class)
                    .newInstance(create(scope,restoredClass),registryName,damage,count);
            if(fluid){
                JsonObject tags;
                if(data.has("tagScalars")){tags=object(data,"tagScalars");}
                else{
                    require(tag!=null&&tag.matches("\\{neiFluidDisplayAmount:[0-9]{1,10}L\\}"),"旧采集缺少可核验的流体显示标签");
                    long nativeAmount=Long.parseLong(tag.substring(tag.indexOf(':')+1,tag.length()-2));
                    require(nativeAmount==number(data,"amountMb"),"录制流体显示标签与 mB 不符");
                    tags=new JsonObject();tags.addProperty("neiFluidDisplayAmount",nativeAmount);
                }
                set(restored,"stackTagCompound",displayTag(scope,tags));
            }
            existing.put(position,restored);stackEvidence.put(restored,data);return restored;
        }

        private Object displayTag(ClassLoader scope,JsonObject data)throws ReflectiveOperationException {
            Object tag=create(scope,TAG);
            @SuppressWarnings("unchecked") Map<String,Object> values=(Map<String,Object>)get(tag,"tagMap");
            for(Map.Entry<String,JsonElement> entry:data.entrySet()){
                String key=entry.getKey();JsonElement value=entry.getValue();
                if(key.equals("mFluidMaterialName")){
                    require(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString(),"流体显示字符串类型错误");
                    values.put(key,type(scope,"net.minecraft.nbt.NBTTagString").getConstructor(String.class).newInstance(value.getAsString()));
                }else if(key.equals("mFluidState")||key.equals("mHideStackSize")){
                    long number=integer(value);require(number>=Byte.MIN_VALUE&&number<=Byte.MAX_VALUE,"流体显示字节越界");
                    values.put(key,type(scope,"net.minecraft.nbt.NBTTagByte").getConstructor(byte.class).newInstance((byte)number));
                }else{
                    require(key.equals("mFluidDisplayAmount")||key.equals("neiFluidDisplayAmount")||key.equals("mFluidDisplayHeat"),"未知流体显示标签");
                    values.put(key,type(scope,"net.minecraft.nbt.NBTTagLong").getConstructor(long.class).newInstance(integer(value)));
                }
            }
            return tag;
        }

        private List<Object> stacks(ClassLoader scope,JsonArray rows)throws ReflectiveOperationException {
            List<Object> result=new ArrayList<>();
            for(JsonElement row:rows){result.add(stack(scope,row));}
            return result;
        }

        private Object stackArray(ClassLoader scope,JsonArray rows)throws ReflectiveOperationException {
            Object result=Array.newInstance(type(scope,STACK),rows.size());
            for(int i=0;i<rows.size();i++){Array.set(result,i,stack(scope,rows.get(i)));}
            return result;
        }

        private Object fluidArray(ClassLoader scope,JsonElement value)throws ReflectiveOperationException {
            if(value.isJsonNull()){return null;}
            JsonArray rows=boundedArray(value,4096);Class<?> fluid=type(scope,FLUID);
            Object restored=Array.newInstance(fluid,rows.size());
            for(int i=0;i<rows.size();i++){
                JsonElement entry=rows.get(i);
                if(entry.isJsonNull()){continue;}
                JsonObject row=entry.getAsJsonObject();Object tag=nullableString(row,"tagSnbt")==null?null:create(scope,TAG);
                Array.set(restored,i,fluid.getConstructor(String.class,int.class,type(scope,TAG)).newInstance(
                        string(row,"registryName"),Math.toIntExact(number(row,"amountMb")),tag));
            }
            return restored;
        }

        private Object fluidRows(ClassLoader scope,JsonElement value)throws ReflectiveOperationException {
            if(value.isJsonNull()){return null;}
            JsonArray rows=boundedArray(value,512);Object restored=Array.newInstance(Array.newInstance(type(scope,FLUID),0).getClass(),rows.size());
            for(int i=0;i<rows.size();i++){Array.set(restored,i,fluidArray(scope,rows.get(i)));}
            return restored;
        }

        private JsonObject row(JsonElement index)throws ReflectiveOperationException {return stackRows.get(index(index,stackRows.size())).getAsJsonObject();}

        @Override public Object field(Object owner,String name)throws ReflectiveOperationException {
            return owner instanceof Map<?,?>?mapValue(owner,name):get(owner,name);
        }
        @Override public Object call(Object owner,String name,Object... arguments)throws ReflectiveOperationException {
            if(owner.getClass().getName().equals(RECIPE+"$RecipeId")||owner.getClass().getName().equals(RECIPE)){
                return owner.getClass().getMethod(name).invoke(owner);
            }
            switch(name){
                case "emptyFactor":return mapValue(owner,"emptyFactor");
                case "getAmount":
                    if(arguments.length==0){return mapValue(owner,"amount");}
                    require(arguments.length==1&&Long.valueOf(1).equals(arguments[0]),"未录制该书签份数");
                    return mapValue(owner,"unitAmount");
                case "getStackSize":
                    if(arguments.length==0){return mapValue(owner,"stackCount");}
                    long amount=((Number)arguments[0]).longValue(),unit=((Number)mapValue(owner,"fluidCellAmount")).longValue();
                    return unit<=1?amount:Math.addExact(amount,unit-1)/unit;
                case "isForeignBoxBoundary":return mapValue(arguments[0],"foreignBoundary");
                default:throw new ReflectiveOperationException("没有录制的方法 "+name);
            }
        }
        @Override public Map<String,Object> stack(Object bookmark)throws ReflectiveOperationException {return rawValue(itemStack(bookmark));}
        @Override public boolean fluid(Object bookmark)throws ReflectiveOperationException {return stackEvidence(itemStack(bookmark)).has("fluidIdentity");}
        @Override public boolean rawHasContainer(Object bookmark)throws ReflectiveOperationException {
            Object hasContainer=mapValue(bookmark,"hasContainer");
            if(hasContainer instanceof Boolean){return (Boolean)hasContainer;}
            String identity=string(stackEvidence(itemStack(bookmark)),"identity");
            require(capturedContainerFree.contains(identity),"旧采集缺少容器返还证据："+identity);
            return false;
        }
        @Override public Object itemStack(Object bookmark)throws ReflectiveOperationException {return mapValue(bookmark,"itemStack");}
        @Override public boolean isGtRecipeHandler(Object recipe,String name){return rawInputs.containsKey(recipe);}
        @Override public Object materializedRecipe(Object recipe){return materialized.get(recipe);}
        @Override public List<?> rawGtInputSlots(Object recipe){return rawInputs.get(recipe);}
        @Override public Map<String,Object> rawValue(Object stack)throws ReflectiveOperationException {
            JsonObject data=stackEvidence(stack);
            return map("identity",string(data,"identity"),"registryName",string(data,"registryName"),
                    "damage",number(data,"damage"),"count",number(data,"count"));
        }
        @Override public NeiPlanAdapter.FluidDisplay fluidDisplay(Object stack)throws ReflectiveOperationException {
            JsonObject data=stackEvidence(stack);
            if(!data.has("fluidIdentity")){return null;}
            String identity=string(data,"fluidIdentity");int separator=identity.indexOf(':');
            require(separator>0&&identity.endsWith(":null"),"录制流体完整身份无效");
            String registry=identity.substring(separator+1,identity.length()-5);
            require(Integer.parseInt(identity.substring(0,separator))==registry.length(),"录制流体名字长度不符");
            return new NeiPlanAdapter.FluidDisplay(registry,number(data,"amountMb"));
        }
        @Override public String fluidRecipeResultIdentity(Object stack)throws ReflectiveOperationException {
            return nullableString(stackEvidence(stack),"fluidIdentity");
        }
        @Override public NeiPlanAdapter.RawStack rawStack(Object stack)throws ReflectiveOperationException {return rawStack(stack,true,false);}
        @Override public NeiPlanAdapter.RawStack rawMixedRouteStack(Object stack)throws ReflectiveOperationException {return rawStack(stack,true,true);}
        @Override public NeiPlanAdapter.RawStack rawWorkbenchStack(Object stack)throws ReflectiveOperationException {return rawStack(stack,false,true);}
        private NeiPlanAdapter.RawStack rawStack(Object stack,boolean fluid,boolean tool)throws ReflectiveOperationException {
            stackEvidence(stack);ClassLoader scope=stack.getClass().getClassLoader();
            return new NeiPlanAdapter.RawStack(stack,type(scope,STACK),type(scope,"net.minecraft.item.Item"),type(scope,TAG),
                    type(scope,DELEGATE),type(scope,DELEGATE+"$Delegate"),fluid,tool,true);
        }
        @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,
                Map<String,Long> products,Map<String,Long> outputFluids,Map<String,Long> catalysts)throws ReflectiveOperationException {
            sourceChecks++;
            return NeiFluidRecipeSource.capture(recipe,this,items,fluids,products,outputFluids,catalysts);
        }
        @Override public NeiPlanAdapter.SourceProof fluidRecipeSource(Object recipe,Map<String,Long> items,Map<String,Long> fluids,
                Map<String,Long> products,Map<String,Long> outputFluids,Map<String,Long> catalysts,Map<String,Long> candidates)
                throws ReflectiveOperationException {
            if(candidates.isEmpty()){return fluidRecipeSource(recipe,items,fluids,products,outputFluids,catalysts);}
            sourceChecks++;
            return NeiFluidRecipeSource.captureOutputCandidates(recipe,this,items,fluids,candidates,catalysts);
        }
        @Override public NeiPlanAdapter.ChanceItemSource chanceItemRecipeSource(Object recipe,Map<String,Long> items,
                Map<String,Long> fluids,String output,long weighted,Map<String,Long> catalysts)throws ReflectiveOperationException {
            sourceChecks++;
            return NeiFluidRecipeSource.captureChancedItem(recipe,this,items,fluids,output,weighted,catalysts);
        }
        private JsonObject stackEvidence(Object stack)throws ReflectiveOperationException {
            JsonObject result=stackEvidence.get(stack);require(result!=null,"缺少录制原始栈");return result;
        }
        @Override public void close()throws java.io.IOException {for(URLClassLoader loader:recipeLoaders){loader.close();}}
    }

    private static int[] intArray(JsonElement value)throws ReflectiveOperationException {
        if(value.isJsonNull()){return null;}
        JsonArray rows=boundedArray(value,4096);int[] result=new int[rows.size()];
        for(int i=0;i<rows.size();i++){result[i]=Math.toIntExact(integer(rows.get(i)));}
        return result;
    }
    private static long unitAmount(JsonObject bookmark)throws ReflectiveOperationException {
        if(bookmark.has("unitAmount")){return number(bookmark,"unitAmount");}
        long factor=number(bookmark,"factor"),chance=number(bookmark,"chance"),cell=number(bookmark,"fluidCellAmount");
        long multiplier=number(bookmark,"multiplier");
        require(factor>=0&&chance>=1&&cell>=1&&multiplier>=0,"旧采集书签量字段无效");
        boolean roundUp="INGREDIENT".equals(string(bookmark,"type"));
        long unweighted=Math.multiplyExact(factor,cell);
        require(weightedAmount(Math.multiplyExact(unweighted,multiplier),chance,roundUp)==number(bookmark,"amount"),
                "旧采集书签数量与发行的份数计算不符");
        return weightedAmount(unweighted,chance,roundUp);
    }
    private static long weightedAmount(long amount,long chance,boolean roundUp){
        long weighted=Math.multiplyExact(amount,chance);
        return roundUp?Math.addExact(weighted,9999)/10000:weighted/10000;
    }
    private static Object create(ClassLoader scope,String name)throws ReflectiveOperationException {return type(scope,name).getConstructor().newInstance();}
    private static Class<?> type(ClassLoader scope,String name)throws ClassNotFoundException {return Class.forName(name,true,scope);}
    private static Object get(Object instance,String name)throws ReflectiveOperationException {return fieldOf(instance,name).get(instance);}
    private static void set(Object instance,String name,Object value)throws ReflectiveOperationException {fieldOf(instance,name).set(instance,value);}
    private static Field fieldOf(Object instance,String name)throws ReflectiveOperationException {
        for(Class<?> type=instance.getClass();type!=null;type=type.getSuperclass()){
            try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}
            catch(NoSuchFieldException absent){/* 允许精确字段继承。 */}
        }
        throw new NoSuchFieldException(name);
    }
    @SuppressWarnings("unchecked") private static List<Object> mutableList(Object list){return (List<Object>)list;}
    private static Map<String,Object> map(Object... fields){
        Map<String,Object> result=new LinkedHashMap<>();
        for(int i=0;i<fields.length;i+=2){result.put((String)fields[i],fields[i+1]);}return result;
    }
    private static Object mapValue(Object map,String key)throws ReflectiveOperationException {
        require(map instanceof Map<?,?>&&((Map<?,?>)map).containsKey(key),"缺少录制字段 "+key);
        return ((Map<?,?>)map).get(key);
    }
    private static List<Object> references(List<Object> rows,JsonArray values)throws ReflectiveOperationException {
        List<Object> result=new ArrayList<>();
        for(JsonElement value:values){Object row=reference(rows,value);require(row!=null,"录制表引用缺失");result.add(row);}return result;
    }
    private static Object reference(List<Object> rows,JsonElement value)throws ReflectiveOperationException {
        return value.isJsonNull()?null:rows.get(index(value,rows.size()));
    }
    private static int index(JsonElement value,int size)throws ReflectiveOperationException {
        long index=integer(value);require(index>=0&&index<size,"录制表引用越界");return (int)index;
    }
    private static JsonElement element(JsonObject row,String name)throws ReflectiveOperationException {
        require(row.has(name),"缺少录制字段 "+name);return row.get(name);
    }
    private static JsonElement optional(JsonObject row,String name){return row.has(name)?row.get(name):com.google.gson.JsonNull.INSTANCE;}
    private static JsonObject object(JsonObject row,String name)throws ReflectiveOperationException {
        JsonElement element=element(row,name);require(element.isJsonObject(),"录制对象字段不符 "+name);return element.getAsJsonObject();
    }
    private static JsonArray array(JsonObject row,String name,int maximum)throws ReflectiveOperationException {
        return boundedArray(element(row,name),maximum);
    }
    private static JsonArray boundedArray(JsonElement element,int maximum)throws ReflectiveOperationException {
        require(element.isJsonArray()&&element.getAsJsonArray().size()<=maximum,"录制数组类型或规模不符");return element.getAsJsonArray();
    }
    private static String nullableString(JsonObject row,String name)throws ReflectiveOperationException {
        JsonElement value=row.get(name);return value==null||value.isJsonNull()?null:string(row,name);
    }
    private static String string(JsonObject row,String name)throws ReflectiveOperationException {
        JsonElement value=element(row,name);require(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString(),"录制文本类型不符 "+name);return value.getAsString();
    }
    private static long number(JsonObject row,String name)throws ReflectiveOperationException {return integer(element(row,name));}
    private static long integer(JsonElement value)throws ReflectiveOperationException {
        require(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isNumber(),"录制整数字段类型不符");
        try{return value.getAsBigDecimal().longValueExact();}catch(ArithmeticException invalid){throw new ReflectiveOperationException("录制数值不是整数",invalid);}
    }
    private static boolean bool(JsonObject row,String name)throws ReflectiveOperationException {return booleanValue(element(row,name));}
    private static boolean booleanValue(JsonElement value)throws ReflectiveOperationException {
        require(value.isJsonPrimitive()&&value.getAsJsonPrimitive().isBoolean(),"录制布尔字段类型不符");return value.getAsBoolean();
    }
    private static void require(boolean valid,String message)throws ReflectiveOperationException {
        if(!valid){throw new ReflectiveOperationException(message);}
    }
}
