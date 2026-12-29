package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipePlan.Ingredient;
import org.betterautosteve.task.WorkbenchTransaction;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** 记录已选配方的九格布局与每格已物化的原生候选。 */
public final class WorkbenchSelection {
    public final int nodeId;
    public final String recipeKey;
    public final String output;
    public final long target;
    public final long outputPerRun;
    public final Map<String, Long> inputsPerRun;
    public final Map<String, Long> returnsPerRun;
    public final List<String> grid;
    public final List<Set<String>> candidates;
    public final Set<String> reusableInputs;

    private WorkbenchSelection(ExecutionPlan.Node node,List<String> grid,List<Set<String>> candidates,Set<String> reusableInputs) {
        nodeId = node.id; recipeKey = node.recipeKey; output = node.output;
        target = node.target; outputPerRun = node.outputPerRun; inputsPerRun = node.inputsPerRun;
        returnsPerRun = node.returnsPerRun;
        this.grid = Collections.unmodifiableList(new ArrayList<String>(grid));
        this.candidates = Collections.unmodifiableList(new ArrayList<Set<String>>(candidates));
        this.reusableInputs = Collections.unmodifiableSet(new LinkedHashSet<String>(reusableInputs));
    }

    WorkbenchSelection forCurrentTarget(ExecutionPlan.Node node) {
        return new WorkbenchSelection(node,grid,candidates,reusableInputs);
    }

    /** 旧背包任务只授权无序配方原选材料和该工具的损耗变体；串行合成使用完整逐格候选。 */
    List<Set<String>> legacyBackpackCandidates() {
        if (!recipeKey.startsWith("{")) { return candidates; }
        JsonElement handler=JsonParser.parseString(recipeKey).getAsJsonObject().get("handlerName");
        if (handler==null || !"codechicken.nei.recipe.ShapelessRecipeHandler".equals(handler.getAsString())) {
            return candidates;
        }
        List<Set<String>> permitted=new ArrayList<>(grid.size());
        for (String item:grid) {
            if (item==null) {
                permitted.add(Collections.emptySet());
                continue;
            }
            Set<String> cell=new LinkedHashSet<>();
            cell.add(item);
            String tool=reusableInputs.contains(item)?WorkbenchTransaction.toolCandidateKey(item):null;
            if (tool!=null) { cell.add(tool); }
            permitted.add(cell);
        }
        return permitted;
    }

    boolean reuses(int cell,String actual) {
        String tool=WorkbenchTransaction.toolCandidateKey(actual);
        return tool!=null && candidates.get(cell).contains(tool)
                || actual.equals(grid.get(cell)) && reusableInputs.contains(actual);
    }

    /** 混合工具格沿用实际合成的分配结果，避免把一次性锯当耐久锯或按次数重复预留耐久锯。 */
    List<Ingredient> selectTools(List<Ingredient> cells,long runs,Map<String,Long> stock,List<WorkbenchTransaction.Stack> bag,
            Iterable<WorkbenchSelection> recipes){
        List<Ingredient> result=null;
        SerialCraftIngredients.Allocation allocation=null;
        for(int cell=0,index=0;cell<grid.size();cell++){
            if(grid.get(cell)==null){continue;}
            Ingredient original=cells.get(index++);
            if(original.candidates.stream().noneMatch(WorkbenchSelection::singleUseTool)
                    ||original.candidates.stream().noneMatch(id->id.startsWith("gt-tool|"))){continue;}
            if(allocation==null){
                Map<String,Long> available=new LinkedHashMap<>(),carried=new LinkedHashMap<>();
                stock.forEach((id,n)->{if(id.startsWith("i:")&&n>0){available.put(id.substring(2),n);}});
                for(WorkbenchTransaction.Stack stack:bag){if(stack.count>0){carried.merge(stack.item,(long)stack.count,Math::addExact);}}
                allocation=SerialCraftIngredients.allocate(this,runs,available,carried);
                // 其它配方的固定格无法用耐久工具替代。若宽格不用这些消耗品也能完成，给窄格留下现货。
                boolean shared=false;
                for(WorkbenchSelection other:recipes){
                    if(other.nodeId==nodeId){continue;}
                    for(Set<String> options:other.candidates){
                        if(options.stream().anyMatch(id->id.startsWith("gt-tool|"))){continue;}
                        for(String item:options){
                            if(singleUseTool(item)&&available.remove(item)!=null){shared=true;}
                        }
                    }
                }
                if(shared){
                    SerialCraftIngredients.Allocation preserved=SerialCraftIngredients.allocate(this,runs,available,carried);
                    // 其它格可能仍缺料。只要每格缺口都不增加，就保留后续专用工具。
                    boolean noExtraShortage=true;
                    for(int i=0;i<grid.size();i++){
                        if(preserved.missingUsesAt(i)>allocation.missingUsesAt(i)){noExtraShortage=false;break;}
                    }
                    if(noExtraShortage){allocation=preserved;}
                }
                result=new ArrayList<>(cells);
            }
            String actual=allocation.firstItem(cell);
            boolean reuse=actual==null?original.reusable:reuses(cell,actual);
            Set<String> allowed=new LinkedHashSet<>();
            for(String id:original.candidates){
                if((id.startsWith("gt-tool|")||reuses(cell,id))==reuse){allowed.add(id);}
            }
            result.set(index-1,new Ingredient(original,allowed,reuse));
        }
        return result==null?cells:result;
    }

    static boolean singleUseTool(String identity) {
        String registry="ggfab:gt.ggfab.d1";
        String prefix=registry.length()+":"+registry+":";
        int metadata=prefix.length();
        return identity.startsWith(prefix)&&identity.length()>metadata+1&&identity.charAt(metadata+1)==':'
                &&identity.charAt(metadata)>='0'&&identity.charAt(metadata)<='7';
    }

    /** 在客户端线程读取当前树；数量仍由既有严格适配器确认。 */
    public static List<WorkbenchSelection> capture(Object screen) throws ReflectiveOperationException {
        return capture(screen,new NeiPlanAdapter().capture(screen));
    }

    /** 使用同一次显式导入的冻结计划，不再重新生成另一份数量快照。 */
    public static List<WorkbenchSelection> capture(Object screen,ExecutionPlan plan) throws ReflectiveOperationException {
        if(plan==null){throw failure("缺少冻结计划");}
        long started = System.nanoTime();
        Object math = field(screen, "math");
        Object raw = field(math, "recipeIngredients");
        if (!(raw instanceof List<?>) || ((List<?>) raw).size() > 4096) { throw failure("物化材料列表无效"); }
        List<WorkbenchSelection> result = new ArrayList<WorkbenchSelection>();
        for (ExecutionPlan.Step step : plan.steps) {
            check(started);
            JsonObject key;
            try { key = JsonParser.parseString(step.node.recipeKey).getAsJsonObject(); }
            catch (RuntimeException invalid) { throw new ReflectiveOperationException("工作台配方键无效", invalid); }
            if (!key.has("handlerName") || !"codechicken.nei.recipe.ShapedRecipeHandler".equals(key.get("handlerName").getAsString())
                    || !key.has("ingredients") || !key.get("ingredients").isJsonArray()) { throw failure("只认证标准有序配方"); }
            JsonArray ingredients = key.getAsJsonArray("ingredients");
            if (ingredients.size() != 9) { throw failure("当前只认证完整九格，缺格不能推测布局"); }
            List<String> originals = new ArrayList<String>();
            for (JsonElement ingredient : ingredients) {
                if (!ingredient.isJsonObject() || !ingredient.getAsJsonObject().has("Count")
                        || ingredient.getAsJsonObject().get("Count").getAsLong() != 1) { throw failure("原始每格件数不是一"); }
                originals.add(canonical(ingredient));
            }
            List<Material> materials = new ArrayList<Material>();
            for (Object bookmark : (List<?>) raw) {
                check(started);
                Object recipeId = field(bookmark, "recipeId");
                if (recipeId == null || !step.node.recipeKey.equals(call(recipeId, "toJsonObject").toString())) { continue; }
                Object selected = field(bookmark, "itemStack");
                Object permutations = field(bookmark, "permutations");
                if (!(permutations instanceof Map<?, ?>) || ((Map<?, ?>) permutations).isEmpty()
                        || ((Map<?, ?>) permutations).size() > 4096) { throw failure("材料候选缺失或超限"); }
                String identity = identity(selected);
                List<String> candidates = new ArrayList<String>();
                Set<String> identities = new LinkedHashSet<String>();
                boolean selectedPresent = false;
                for (Object candidate : ((Map<?, ?>) permutations).values()) {
                    check(started);
                    if (candidate == null) { throw failure("候选为空"); }
                    candidates.add(stackJson(candidate));
                    String actualIdentity=identity(candidate);
                    identities.add(actualIdentity);
                    if (identity.equals(actualIdentity)) { selectedPresent = true; }
                }
                if (!selectedPresent) { throw failure("实际选定物品不在真实候选中"); }
                materials.add(new Material(identity,candidates,stackJson(selected),identities,false));
            }
            result.add(select(step.node, originals, materials));
        }
        check(started);
        return Collections.unmodifiableList(result);
    }

    static final class Material {
        final String selected;
        final List<String> candidates;
        final String selectedCandidate;
        final Set<String> identities;
        final boolean tool;
        final boolean fixedReturn;
        Material(String selected, List<String> candidates, String selectedCandidate) {
            this(selected,candidates,selectedCandidate,new LinkedHashSet<String>(candidates),false);
        }
        Material(String selected,List<String> candidates,String selectedCandidate,Set<String> identities,boolean tool) {
            this(selected,candidates,selectedCandidate,identities,tool,false);
        }
        Material(String selected,List<String> candidates,String selectedCandidate,Set<String> identities,boolean tool,boolean fixedReturn) {
            this.selected = selected; this.candidates = candidates; this.selectedCandidate = selectedCandidate;
            this.identities=identities;this.tool=tool;this.fixedReturn=fixedReturn;
        }
    }

    static WorkbenchSelection select(ExecutionPlan.Node node, List<String> originals, List<Material> materials)
            throws ReflectiveOperationException {
        return select(node, originals, materials, null);
    }

    /** NEI 将无序配方键按代表物排序，物化格仍是处理器顺序。为旧布局的每个选择分配一个真实格。 */
    static WorkbenchSelection selectShapeless(ExecutionPlan.Node node,List<String> originals,List<Material> materials,
            List<Set<String>> nativeSlots,int count) throws ReflectiveOperationException {
        List<String> selected=new ArrayList<>(count);
        for(int index=0;index<count;index++){
            selected.add(matchMaterial(node,(index%3)*3+index/3,originals.get(index),materials,null).selected);
        }
        // 掩码仅包含九格。每个可达掩码保存最后选择的物化格，避免枚举所有排列。
        int full=(1<<count)-1;
        int[] last=new int[full+1];
        java.util.Arrays.fill(last,-1);
        for(int mask=0;mask<full;mask++){
            if(mask!=0&&last[mask]<0){continue;}
            String item=selected.get(Integer.bitCount(mask));
            for(int slot=0;slot<count;slot++){
                int bit=1<<slot;
                if((mask&bit)==0&&last[mask|bit]<0&&nativeSlots.get(slot).contains(item)){last[mask|bit]=slot;}
            }
        }
        if(last[full]<0){throw failure("无序配方的已选材料不能一一对应正规物化格");}
        List<Set<String>> aligned=new ArrayList<>(Collections.nCopies(9,null));
        for(int mask=full,index=count-1;index>=0;index--){
            int slot=last[mask];
            aligned.set(index,nativeSlots.get(slot));
            mask^=1<<slot;
        }
        return select(node,originals,materials,aligned);
    }

    static WorkbenchSelection select(ExecutionPlan.Node node, List<String> originals, List<Material> materials,
            List<Set<String>> positionedCandidates) throws ReflectiveOperationException {
        if (node == null || originals == null || originals.size() != 9 || materials == null || materials.isEmpty()
                || materials.size() > 9) { throw failure("布局未适配"); }
        Map<String, Long> counts = new LinkedHashMap<String, Long>();
        for (Material material : materials) {
            if (material == null || material.selected == null || material.candidates == null
                    || !material.candidates.contains(material.selectedCandidate) || counts.put(material.selected, 0L) != null) {
                throw failure("候选与选定材料不一致或重复");
            }
        }
        List<String> grid = new ArrayList<String>(Collections.nCopies(9, (String) null));
        List<Set<String>> candidates = new ArrayList<Set<String>>(Collections.nCopies(9,Collections.<String>emptySet()));
        Set<String> reusableInputs=new LinkedHashSet<String>();
        for (int index = 0; index < 9; index++) {
            String original = originals.get(index);
            if (original == null) { continue; }
            // 精确NEI版本的标准有序处理器先遍历列再遍历行；原生网格使用行优先。
            int cell=(index%3)*3+index/3;
            Set<String> nativeCandidates = positionedCandidates == null ? null : positionedCandidates.get(index);
            Material found = matchMaterial(node, cell, original, materials, nativeCandidates);
            grid.set(cell,found.selected);
            Set<String> identities=new LinkedHashSet<String>();
            if (nativeCandidates == null) {
                identities.add(found.selected);
            } else {
                identities.addAll(found.identities);
                identities.retainAll(nativeCandidates);
            }
            if (found.tool) {
                reusableInputs.add(found.selected);
            }
            boolean mixedTools=nativeCandidates!=null && nativeCandidates.stream().anyMatch(WorkbenchSelection::singleUseTool)
                    && nativeCandidates.stream().anyMatch(item->WorkbenchTransaction.toolCandidateKey(item)!=null);
            if (!found.fixedReturn && (mixedTools || found.tool)) {
                // 书签可能只保留一次性代表。工具类别由同一正规物化格证明。
                for (String identity : nativeCandidates==null?Collections.singleton(found.selected):nativeCandidates) {
                    String tool=WorkbenchTransaction.toolCandidateKey(identity);
                    if (mixedTools && singleUseTool(identity)) {
                        identities.add(identity);
                    } else if (tool!=null && (mixedTools || identities.contains(identity))) {
                        identities.add(identity);
                        identities.add(tool);
                    }
                }
            }
            candidates.set(cell,Collections.unmodifiableSet(identities));
            counts.put(found.selected, counts.get(found.selected) + 1L);
        }
        if (!counts.equals(node.inputsPerRun)) { throw failure("九格材料向量与冻结单份投入不符"); }
        return new WorkbenchSelection(node,grid,candidates,reusableInputs);
    }

    private static Material matchMaterial(ExecutionPlan.Node node, int cell, String original, List<Material> materials,
            Set<String> nativeCandidates) throws ReflectiveOperationException {
        Material found = null;
        boolean hasRepresentative = false;
        for (Material material : materials) {
            if (!material.candidates.contains(original)) { continue; }
            hasRepresentative = true;
            if (nativeCandidates != null && !nativeCandidates.contains(material.selected)) { continue; }
            if (found != null) { throw slotFailure("原始格对应多个材料，不能猜测替代", node, cell, original, materials, nativeCandidates); }
            found = material;
        }
        if (nativeCandidates != null) {
            if (hasRepresentative && found == null) {
                throw slotFailure("工作台实际选定材料不在该正规物化格的候选中", node, cell, original, materials, nativeCandidates);
            }
            if (found == null) {
                // RecipeId 记录未过滤的原生代表，物化格可能过滤该样本。只在该格能唯一对应书签实际材料时恢复。
                for (Material material : materials) {
                    if (!nativeCandidates.contains(material.selected)) { continue; }
                    if (found != null) { throw slotFailure("原始格对应多个材料，不能猜测替代", node, cell, original, materials, nativeCandidates); }
                    found = material;
                }
            }
        }
        if (found == null) { throw slotFailure("原始格没有已证明的实际选定候选", node, cell, original, materials, nativeCandidates); }
        return found;
    }

    private static ReflectiveOperationException slotFailure(String reason, ExecutionPlan.Node node, int cell, String original,
            List<Material> materials, Set<String> nativeCandidates) {
        List<String> selected = new ArrayList<String>();
        for (Material material : materials) {
            selected.add(TreeCaptureDiagnostics.identity(material.selected) + "(candidates=" + material.candidates.size() + ")");
        }
        List<String> nativeSample = new ArrayList<String>();
        if (nativeCandidates != null) {
            for (String candidate : nativeCandidates) {
                nativeSample.add(TreeCaptureDiagnostics.identity(candidate));
                if (nativeSample.size() == 4) { break; }
            }
        }
        return TreeCaptureDiagnostics.rejection("工作台选定布局未适配：" + reason,
                "node=" + node.id + " output=" + TreeCaptureDiagnostics.identity(node.output)
                + " recipeKeyHash=" + TreeCaptureDiagnostics.fingerprint(node.recipeKey) + " row=" + (cell / 3 + 1)
                + " column=" + (cell % 3 + 1) + " original=" + TreeCaptureDiagnostics.identity(original)
                + " selected=" + selected + " nativeCandidateCount=" + (nativeCandidates == null ? "unresolved" : nativeCandidates.size())
                + " nativeSample=" + nativeSample);
    }

    private static String identity(Object stack) throws ReflectiveOperationException {
        return (String) new PlayerInventoryReader().captureStack(NeiPlanAdapter.copySingleStack(stack)).get("identity");
    }
    private static String stackJson(Object stack) throws ReflectiveOperationException {
        Object single = NeiPlanAdapter.copySingleStack(stack);
        ClassLoader loader = single.getClass().getClassLoader();
        Class<?> stackType = Class.forName("net.minecraft.item.ItemStack", false, loader);
        Object nbt = Class.forName("codechicken.nei.recipe.StackInfo", false, loader)
                .getMethod("itemStackToNBT", stackType).invoke(null, single);
        Class<?> base = Class.forName("net.minecraft.nbt.NBTBase", false, loader);
        Object json = Class.forName("codechicken.nei.util.NBTJson", false, loader)
                .getMethod("toJsonObject", base).invoke(null, nbt);
        if (!(json instanceof JsonElement)) { throw failure("候选序列化无效"); }
        return canonical((JsonElement) json);
    }
    private static String canonical(JsonElement element) {
        if (element.isJsonObject()) {
            TreeMap<String, JsonElement> sorted = new TreeMap<String, JsonElement>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) { sorted.put(entry.getKey(), entry.getValue()); }
            JsonObject result = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : sorted.entrySet()) { result.add(entry.getKey(), JsonParser.parseString(canonical(entry.getValue()))); }
            return result.toString();
        }
        if (element.isJsonArray()) {
            JsonArray result = new JsonArray();
            for (JsonElement value : element.getAsJsonArray()) { result.add(JsonParser.parseString(canonical(value))); }
            return result.toString();
        }
        return element.toString();
    }
    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        if (owner == null) { throw failure("字段所属对象缺失"); }
        for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
            try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(owner); }
            catch (NoSuchFieldException absent) { /* 沿已知对象继承链读取，不扫描全配方。 */ }
        }
        throw new NoSuchFieldException(name);
    }
    private static Object call(Object owner, String name) throws ReflectiveOperationException {
        Method method = owner.getClass().getMethod(name); return method.invoke(owner);
    }
    private static void check(long started) throws ReflectiveOperationException {
        if (System.nanoTime() - started > 50000000L) { throw failure("超过50ms合作读取预算"); }
    }
    private static ReflectiveOperationException failure(String reason) { return new ReflectiveOperationException("工作台选定布局未适配：" + reason); }
}
