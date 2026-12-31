package org.betterautosteve.task;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 单份工作台加工的完整槽事实；与同物品双端转移日志分离，预测结果不是回执。 */
public final class WorkbenchTransaction {
    public static final String STATION_RESULT_SLOT="tconstruct.tools.inventory.SlotCraftingStation";
    public static boolean nativeResultSlot(String type){
        return "net.minecraft.inventory.SlotCrafting".equals(type)||STATION_RESULT_SLOT.equals(type);
    }
    private WorkbenchTransaction() {}

    /** 空容器向量由当次原生捕获得出，不能改变原工作台绑定的配置索引。 */
    public static Object configurationReturns(Object recipeKey,Object returns) {
        return returns instanceof Map<?,?>&&!((Map<?,?>)returns).isEmpty()&&isStandardRecipeKey(recipeKey)
                ?Collections.emptyMap():returns;
    }

    public static boolean isStandardRecipeKey(Object recipeKey) {
        if(!(recipeKey instanceof String)||!((String)recipeKey).startsWith("{")){return false;}
        try{
            JsonElement handler=JsonParser.parseString((String)recipeKey).getAsJsonObject().get("handlerName");
            return handler!=null&&("codechicken.nei.recipe.ShapedRecipeHandler".equals(handler.getAsString())
                    ||"codechicken.nei.recipe.ShapelessRecipeHandler".equals(handler.getAsString()));
        }catch(RuntimeException malformed){/* 其它键保持完整配置身份。 */}
        return false;
    }

    public static final class Stack {
        public final String item;
        public final int count;
        public final int stackLimit;
        public final int slotLimit;
        public final Stack alternativeReturn;
        public Stack(String item, int count, int stackLimit, int slotLimit) {
            this(item,count,stackLimit,slotLimit,null);
        }
        private Stack(String item,int count,int stackLimit,int slotLimit,Stack alternativeReturn) {
            if (item != null) { text(item); }
            if (stackLimit < 1 || stackLimit > 64 || slotLimit < 1 || slotLimit > 64
                    || count < 0 || count > Math.min(stackLimit, slotLimit) || (item == null) != (count == 0)) {
                throw new IllegalArgumentException("加工槽物品、数量或上限无效");
            }
            this.item = item; this.count = count; this.stackLimit = stackLimit; this.slotLimit = slotLimit;
            this.alternativeReturn=alternativeReturn;
        }
        /** 外部库存已经按单人 Slot 规则核实。背包、加工和返还仍走单栈构造器。 */
        public static Stack external(TaskRuntime.Slot observed){return new Stack(observed);}
        private Stack(TaskRuntime.Slot observed){
            item=observed.item;count=observed.count;stackLimit=observed.stackLimit;slotLimit=observed.slotLimit;
            alternativeReturn=null;
        }
        public Stack withAlternativeReturn(Stack alternative) {
            if (count!=1||stackLimit!=1||alternative==null||alternative.alternativeReturn!=null||alternativeReturn!=null
                    || toolCandidateKey(item)==null) { throw new IllegalArgumentException("电动工具的原生返还选项无效"); }
            if (sameValue(alternative)) { return this; }
            return new Stack(item,count,stackLimit,slotLimit,alternative);
        }
        /** 完整槽值含可选的原生返还，热路径直接比较，证据落盘时再序列化。 */
        public boolean sameValue(Stack other) {
            return this==other||other!=null&&count==other.count&&stackLimit==other.stackLimit&&slotLimit==other.slotLimit
                    &&Objects.equals(item,other.item)&&(alternativeReturn==other.alternativeReturn
                    ||alternativeReturn!=null&&alternativeReturn.sameValue(other.alternativeReturn));
        }
        public Map<String,Object> toData() {
            return alternativeReturn==null?data("item",item,"count",count,"stackLimit",stackLimit,"slotLimit",slotLimit):
                    data("item",item,"count",count,"stackLimit",stackLimit,"slotLimit",slotLimit,"alternativeReturn",alternativeReturn.toData());
        }
        public static Stack fromData(Map<String,Object> value) {
            return readPlainStack(value);
        }
        private static Stack fromExpectedReturnData(Map<String,Object> value) {
            if (value.containsKey("alternativeReturn")) {
                fields(value,"item","count","stackLimit","slotLimit","alternativeReturn");
                return plain(value).withAlternativeReturn(readPlainStack(map(value.get("alternativeReturn"))));
            }
            return readPlainStack(value);
        }
        private static Stack readPlainStack(Map<String,Object> value) {
            fields(value,"item","count","stackLimit","slotLimit");
            return plain(value);
        }
        private static Stack plain(Map<String,Object> value) {
            return new Stack(nullableString(value,"item"),integer(value,"count"),integer(value,"stackLimit"),integer(value,"slotLimit"));
        }
    }

    public static final class Intent {
        public final String taskId, snapshotId, actionId, episode, recipeKey, output;
        public final long generation, bindingRevision, serverSequence, outputCount;
        public final int stepIndex;
        public final Endpoint station;
        public final List<Integer> grid;
        public final List<Stack> before, expectedReturns;
        public final List<String> nominalGrid;
        public final List<Integer> privateReserved;
        public Intent(String taskId, String snapshotId, long generation, String actionId, long bindingRevision,
                String episode, long serverSequence, int stepIndex, Endpoint station, String recipeKey,
                List<Integer> grid, List<Stack> before, List<Integer> privateReserved, String output, long outputCount) {
            this(taskId,snapshotId,generation,actionId,bindingRevision,episode,serverSequence,stepIndex,station,recipeKey,
                    grid,before,privateReserved,output,outputCount,null,Collections.<Stack>emptyList());
        }
        public Intent(String taskId, String snapshotId, long generation, String actionId, long bindingRevision,
                String episode, long serverSequence, int stepIndex, Endpoint station, String recipeKey,
                List<Integer> grid, List<Stack> before, List<Integer> privateReserved, String output, long outputCount,
                List<String> nominalGrid, List<Stack> expectedReturns) {
            text(taskId); text(snapshotId); text(actionId); text(episode); text(recipeKey); text(output);
            if (generation < 1 || bindingRevision < 0 || serverSequence < 0 || serverSequence == Long.MAX_VALUE
                    || stepIndex < 0 || stepIndex >= 512 || outputCount < 1 || outputCount > 64 || station == null
                    || station.location != Location.BLOCK || !"minecraft-workbench".equals(station.adapter)
                    || station.adapterVersion != 1 || station.side != -1 || station.slot != 0) {
                throw new IllegalArgumentException("工作台意图身份、时序或站点不支持");
            }
            this.grid = integers(grid,9,-1,35); this.before = concreteStacks(before,36);
            this.privateReserved = integers(privateReserved,36,0,64);
            this.nominalGrid = describeGrid(this.grid, this.before, nominalGrid);
            if (expectedReturns == null || expectedReturns.size() > 9) { throw new IllegalArgumentException("工作台返还列表超限"); }
            this.expectedReturns = stacks(expectedReturns, expectedReturns.size());
            for (Stack stack : this.expectedReturns) {
                if (stack.count == 0) { throw new IllegalArgumentException("无效工作台空返还"); }
            }
            int[] used = consumed(this.grid); int total = 0;
            for (int i = 0; i < 36; i++) {
                if (this.before.get(i).count - used[i] < this.privateReserved.get(i)) {
                    throw new IllegalArgumentException("摆格材料不足或会消耗私人预留");
                }
                total += used[i];
            }
            if (total == 0) { throw new IllegalArgumentException("摆格不能为空"); }
            this.taskId=taskId; this.snapshotId=snapshotId; this.generation=generation; this.actionId=actionId;
            this.bindingRevision=bindingRevision; this.episode=episode; this.serverSequence=serverSequence;
            this.stepIndex=stepIndex; this.station=station; this.recipeKey=recipeKey; this.output=output; this.outputCount=outputCount;
        }
        /** 每个真实网格槽消耗一件，不从配方标识中的示例物品重建替代材料。 */
        public Map<String,Long> inputs() {
            return counts(describeGrid(grid,before,null));
        }
        public Map<String,Long> nominalInputs() { return counts(nominalGrid); }
        /** 仅放过等待写前记录期间与本次配方无关的占位更新。空位、私人预留和可合堆身份仍须重算。 */
        public boolean compatibleBackpack(List<Stack> current) {
            if (current==null||current.size()!=36) { return false; }
            Set<String> protectedItems=null;
            for (int i=0;i<36;i++) {
                Stack old=before.get(i),now=current.get(i);
                if (old.sameValue(now)) { continue; }
                if (now==null||old.count==0||now.count==0||old.slotLimit!=now.slotLimit
                        ||now.alternativeReturn!=null||privateReserved.get(i)>0) { return false; }
                if (protectedItems==null) {
                    protectedItems=new HashSet<>(nominalGrid);
                    protectedItems.addAll(inputs().keySet());
                    protectedItems.add(output);
                    for (Stack returned:expectedReturns) {
                        protectedItems.add(returned.item);
                        if (returned.alternativeReturn!=null) { protectedItems.add(returned.alternativeReturn.item); }
                    }
                    for (String item:new ArrayList<>(protectedItems)) {
                        if (item!=null) { protectedItems.add(toolCandidateKey(item)); }
                    }
                }
                if (matchesIngredient(protectedItems,old.item)||matchesIngredient(protectedItems,now.item)) { return false; }
            }
            return true;
        }
        private static Map<String,Long> counts(List<String> gridItems) {
            Map<String,Long> result = new LinkedHashMap<String,Long>();
            for (String item : gridItems) {
                if (item != null) { result.merge(item,1L,Long::sum); }
            }
            return Collections.unmodifiableMap(result);
        }
        public Map<String,Object> toData() {
            Map<String,Object> result = data("taskId",taskId,"snapshotId",snapshotId,"generation",generation,"actionId",actionId,
                    "bindingRevision",bindingRevision,"episode",episode,"serverSequence",serverSequence,"stepIndex",stepIndex,
                    "station",station.toData(),"recipeKey",recipeKey,"grid",grid,"before",stackData(before),
                    "privateReserved",privateReserved,"output",output,"outputCount",outputCount);
            // 原样保留旧格式，只有实际存在不同身份或返还时需要扩展加工事实。
            if (!expectedReturns.isEmpty() || !nominalGrid.equals(describeGrid(grid,before,null))) {
                result=new LinkedHashMap<String,Object>(result);
                result.put("nominalGrid",nominalGrid);
                result.put("expectedReturns",stackData(expectedReturns));
                return Collections.unmodifiableMap(result);
            }
            return result;
        }
        public static Intent fromData(Map<String,Object> value) {
            boolean extended = value.containsKey("nominalGrid") || value.containsKey("expectedReturns");
            if (extended) {
                fields(value,"taskId","snapshotId","generation","actionId","bindingRevision","episode","serverSequence","stepIndex",
                        "station","recipeKey","grid","before","privateReserved","output","outputCount","nominalGrid","expectedReturns");
            } else {
                fields(value,"taskId","snapshotId","generation","actionId","bindingRevision","episode","serverSequence","stepIndex",
                        "station","recipeKey","grid","before","privateReserved","output","outputCount");
            }
            return new Intent(string(value,"taskId"),string(value,"snapshotId"),number(value,"generation"),string(value,"actionId"),
                    number(value,"bindingRevision"),string(value,"episode"),number(value,"serverSequence"),integer(value,"stepIndex"),
                    Endpoint.fromData(map(value.get("station"))),string(value,"recipeKey"),readIntegers(value.get("grid"),9),
                    readStacks(value.get("before"),36),readIntegers(value.get("privateReserved"),36),string(value,"output"),number(value,"outputCount"),
                    extended ? readGridItems(value.get("nominalGrid")) : null,
                    extended ? readReturns(value.get("expectedReturns")) : Collections.<Stack>emptyList());
        }
    }

    public static final class Receipt {
        public final Intent intent;
        public final String episode, resultSlotClass;
        public final long serverSequence;
        public final List<Stack> operationBefore, after, gridAfter;
        public final Stack output;
        private final Map<String,Long> actualReturns;
        public Receipt(Intent intent, String episode, long serverSequence, List<Stack> after, List<Stack> gridAfter,
                Stack output, String resultSlotClass) {
            this(intent,episode,serverSequence,after,gridAfter,output,resultSlotClass,intent==null?null:intent.before);
        }
        public Receipt(Intent intent,String episode,long serverSequence,List<Stack> after,List<Stack> gridAfter,
                Stack output,String resultSlotClass,List<Stack> operationBefore) {
            text(episode); text(resultSlotClass);
            if (intent == null || !nativeResultSlot(resultSlotClass)
                    || !episode.equals(intent.episode) || serverSequence <= intent.serverSequence || output == null
                    || !intent.output.equals(output.item) || intent.outputCount != output.count || output.alternativeReturn!=null) {
                throw new IllegalArgumentException("加工回执身份、真实结果或时序不符");
            }
            if (!intent.compatibleBackpack(operationBefore)) { throw new IllegalArgumentException("工作台实际背包与写前记录不兼容"); }
            this.operationBefore=sameValues(intent.before,operationBefore)?intent.before:concreteStacks(operationBefore,36);
            this.after = concreteStacks(after,36); this.gridAfter = concreteStacks(gridAfter,9);
            for (Stack slot : this.gridAfter) { if (slot.count != 0) { throw new IllegalArgumentException("原生加工余料尚未进入背包"); } }
            int[] used = consumed(intent.grid);
            Map<String,Long> added = new LinkedHashMap<String,Long>();
            Map<String,Integer> limits = new LinkedHashMap<String,Integer>();
            recordLimit(limits,output);
            for (Stack stack : intent.expectedReturns) {
                recordLimit(limits,stack);
                if (stack.alternativeReturn!=null) { recordLimit(limits,stack.alternativeReturn); }
            }
            for (int i = 0; i < 36; i++) {
                Stack before = this.operationBefore.get(i), actual = this.after.get(i);
                int remaining = before.count - used[i];
                if (actual.slotLimit != before.slotLimit || actual.count < intent.privateReserved.get(i)) {
                    throw new IllegalArgumentException("加工改变槽规则或私人预留");
                }
                if (remaining > 0) {
                    if (!before.item.equals(actual.item) || actual.count < remaining || actual.stackLimit != before.stackLimit) {
                        throw new IllegalArgumentException("加工后未保留原槽剩余物品");
                    }
                }
                if (actual.count > remaining) {
                    if (!Objects.equals(actual.stackLimit,limits.get(actual.item))) { throw new IllegalArgumentException("产物或返还堆叠规则不符"); }
                    added.merge(actual.item,(long)(actual.count-remaining),Long::sum);
                }
            }
            long addedOutput=added.getOrDefault(output.item,0L)-output.count;
            if (addedOutput==0) { added.remove(output.item); }
            else { added.put(output.item,addedOutput); }
            if (!matchesReturns(intent.expectedReturns,added)) { throw new IllegalArgumentException("完整背包加工产物与返还向量不守恒"); }
            this.actualReturns=Collections.unmodifiableMap(added);
            this.intent=intent; this.episode=episode; this.serverSequence=serverSequence; this.output=output; this.resultSlotClass=resultSlotClass;
        }
        public long returnedCount(String item) { return actualReturns.getOrDefault(item,0L); }
        private static void recordLimit(Map<String,Integer> limits,Stack stack) {
            if (stack.count==0) { return; }
            Integer previous=limits.put(stack.item,stack.stackLimit);
            if (previous!=null&&previous!=stack.stackLimit) { throw new IllegalArgumentException("同身份返还堆叠规则不符"); }
        }
        private static boolean sameValues(List<Stack> frozen,List<Stack> current) {
            for (int i=0;i<36;i++) { if (!frozen.get(i).sameValue(current.get(i))) { return false; } }
            return true;
        }
        public Map<String,Object> toData() {
            Map<String,Object> base=data("intent",intent.toData(),"episode",episode,"serverSequence",serverSequence,"after",stackData(after),
                    "gridAfter",stackData(gridAfter),"output",output.toData(),"resultSlotClass",resultSlotClass);
            if (operationBefore==intent.before) { return base; }
            Map<String,Object> value=new LinkedHashMap<>(base);
            value.put("operationBefore",stackData(operationBefore));
            return Collections.unmodifiableMap(value);
        }
        /** 串行路线额外保存扣料时的真实基线，历史整包回放仍只接受旧格式。 */
        public static Receipt fromSerialData(Map<String,Object> value) {
            if (!value.containsKey("operationBefore")) { return fromData(value); }
            fields(value,"intent","episode","serverSequence","after","gridAfter","output","resultSlotClass","operationBefore");
            Receipt receipt=new Receipt(Intent.fromData(map(value.get("intent"))),string(value,"episode"),number(value,"serverSequence"),
                    readStacks(value.get("after"),36),readStacks(value.get("gridAfter"),9),Stack.fromData(map(value.get("output"))),
                    string(value,"resultSlotClass"),readStacks(value.get("operationBefore"),36));
            if (receipt.operationBefore==receipt.intent.before) { throw new IllegalArgumentException("工作台实际背包基线重复"); }
            return receipt;
        }
        public static Receipt fromData(Map<String,Object> value) {
            fields(value,"intent","episode","serverSequence","after","gridAfter","output","resultSlotClass");
            return new Receipt(Intent.fromData(map(value.get("intent"))),string(value,"episode"),number(value,"serverSequence"),
                    readStacks(value.get("after"),36),readStacks(value.get("gridAfter"),9),Stack.fromData(map(value.get("output"))),string(value,"resultSlotClass"));
        }
    }
    public static boolean matchesReturns(List<Stack> expected,Map<String,Long> actual) {
        return matchesReturns(expected,0,new LinkedHashMap<String,Long>(actual));
    }
    private static boolean matchesReturns(List<Stack> expected,int index,Map<String,Long> left) {
        if (index==expected.size()) { return left.isEmpty(); }
        Stack stack=expected.get(index);
        return subtractReturn(expected,index,left,stack)
                || stack.alternativeReturn!=null&&subtractReturn(expected,index,left,stack.alternativeReturn);
    }
    private static boolean subtractReturn(List<Stack> expected,int index,Map<String,Long> left,Stack stack) {
        if (stack.count==0) { return matchesReturns(expected,index+1,left); }
        long current=left.getOrDefault(stack.item,0L);
        if (current<stack.count) { return false; }
        if (current==stack.count) { left.remove(stack.item); }
        else { left.put(stack.item,current-stack.count); }
        boolean matches=matchesReturns(expected,index+1,left);
        left.put(stack.item,current);
        return matches;
    }
    private static List<String> describeGrid(List<Integer> grid,List<Stack> before,List<String> nominal) {
        if (nominal != null && nominal.size() != 9) { throw new IllegalArgumentException("配方格身份列表规模无效"); }
        List<String> result = new ArrayList<String>(9);
        for (int cell = 0; cell < 9; cell++) {
            int source = grid.get(cell);
            String item = nominal == null ? (source < 0 ? null : before.get(source).item) : nominal.get(cell);
            if ((source < 0) != (item == null)) { throw new IllegalArgumentException("配方投入格与背包投入格不符"); }
            if (item != null) { text(item); }
            result.add(item);
        }
        return Collections.unmodifiableList(result);
    }
    private static List<String> readGridItems(Object value) {
        List<String> result = new ArrayList<String>();
        for (Object item : list(value,9)) { result.add(nullableString(data("item",item),"item")); }
        return result;
    }
    private static List<Stack> readReturns(Object value) {
        if (!(value instanceof List<?>) || ((List<?>)value).size() > 9) { throw new IllegalArgumentException("工作台返还列表超限"); }
        List<Stack> result=new ArrayList<Stack>();
        for (Object item : (List<?>)value) { result.add(Stack.fromExpectedReturnData(map(item))); }
        return result;
    }
    public static List<Integer> selectGrid(List<String> nominalGrid,List<? extends Set<String>> candidates,
            List<Stack> before,List<Integer> reserved) {
        int[] owner = new int[36*9];
        Arrays.fill(owner,-1);
        for (int cell = 0; cell < 9; cell++) {
            if (nominalGrid.get(cell) != null) {
                findSource(cell,nominalGrid,candidates,before,reserved,owner,new boolean[owner.length]);
            }
        }
        List<Integer> result = new ArrayList<Integer>(Collections.nCopies(9,-1));
        for (int unit = 0; unit < owner.length; unit++) {
            if (owner[unit] >= 0) { result.set(owner[unit],unit/9); }
        }
        return Collections.unmodifiableList(result);
    }
    private static boolean findSource(int cell,List<String> nominalGrid,List<? extends Set<String>> candidates,
            List<Stack> before,List<Integer> reserved,int[] owner,boolean[] visited) {
        // 先用同身份，再用 NEI 候选。多个格共享候选时，可重新分配已用的物品。
        for (int pass = 0; pass < 2; pass++) {
            for (int source = 0; source < 36; source++) {
                Stack stack = before.get(source);
                if (pass == 0 ? !nominalGrid.get(cell).equals(stack.item) :
                        candidates == null || !matchesIngredient(candidates.get(cell),stack.item)) { continue; }
                int available = Math.min(9,stack.count-reserved.get(source));
                for (int index = 0; index < available; index++) {
                    int unit = source*9+index;
                    if (visited[unit]) { continue; }
                    visited[unit] = true;
                    if (owner[unit] < 0 || findSource(owner[unit],nominalGrid,candidates,before,reserved,owner,visited)) {
                        owner[unit] = cell;
                        return true;
                    }
                }
            }
        }
        return false;
    }
    public static boolean matchesIngredient(Set<String> candidates,String actual) {
        if (actual == null) { return false; }
        if (candidates.contains(actual)) { return true; }
        String key = toolCandidateKey(actual);
        return key != null && candidates.contains(key);
    }
    public static long guaranteedReturn(List<Stack> returns,String identity){
        long count=0;
        for(Stack returned:returns){
            if(!identity.equals(returned.item)){continue;}
            Stack alternative=returned.alternativeReturn;
            // 有条件的工具返还只有在两种原生结果都满足时才可作为后续容器库存。
            count+=alternative==null?returned.count:identity.equals(alternative.item)
                    ?Math.min(returned.count,alternative.count):0;
        }
        return count;
    }
    public static String toolCandidateKey(String identity) {
        String registry = "gregtech:gt.metatool.01";
        String prefix = registry.length()+":"+registry+":";
        if (!identity.startsWith(prefix)) { return null; }
        int separator = identity.indexOf(':',prefix.length());
        return separator < 0 ? null : "gt-tool|" + identity.substring(0,separator);
    }
    private static int[] consumed(List<Integer> grid) {
        int[] result = new int[36]; for (Integer slot : grid) { if (slot >= 0) { result[slot]++; } } return result;
    }
    private static List<Integer> integers(List<Integer> values, int size, int min, int max) {
        if (values == null || values.size() != size) { throw new IllegalArgumentException("加工整数列表规模无效"); }
        List<Integer> result = new ArrayList<Integer>();
        for (Integer value : values) {
            if (value == null || value < min || value > max) { throw new IllegalArgumentException("加工槽号或预留无效"); }
            result.add(value);
        }
        return Collections.unmodifiableList(result);
    }
    private static List<Stack> stacks(List<Stack> values, int size) {
        if (values == null || values.size() != size || values.contains(null)) { throw new IllegalArgumentException("加工物品列表规模无效"); }
        return Collections.unmodifiableList(new ArrayList<Stack>(values));
    }
    private static List<Stack> concreteStacks(List<Stack> values,int size) {
        List<Stack> result=stacks(values,size);
        for (Stack stack : result) {
            if (stack.alternativeReturn!=null) { throw new IllegalArgumentException("真实槽记录必须只有一个实际物品状态"); }
        }
        return result;
    }
    private static List<Object> stackData(List<Stack> values) {
        List<Object> result = new ArrayList<Object>(); for (Stack value : values) { result.add(value.toData()); }
        return Collections.unmodifiableList(result);
    }
    private static List<?> list(Object value, int size) {
        if (!(value instanceof List<?>) || ((List<?>)value).size() != size) { throw new IllegalArgumentException("加工列表缺失或规模无效"); }
        return (List<?>)value;
    }
    private static List<Stack> readStacks(Object value, int size) {
        List<Stack> result = new ArrayList<Stack>(); for (Object slot : list(value,size)) { result.add(Stack.fromData(map(slot))); } return result;
    }
    private static List<Integer> readIntegers(Object value, int size) {
        List<Integer> result = new ArrayList<Integer>();
        for (Object slot : list(value,size)) { result.add(integer(data("value",slot),"value")); } return result;
    }
}
