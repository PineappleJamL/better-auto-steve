package org.betterautosteve.client;

import org.betterautosteve.nei.NeiSnapshotReader;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 隔离验收按需从当前 NEI 树读取离线证据，不生成配置或任务。 */
final class OriginalTreeRecipeEvidence {
    private static final String TREE = "codechicken.nei.bookmark.tree.GuiCraftingTree";
    private static final String NEI = "codechicken.nei.recipe.";
    private static final String GT = "gregtech.nei.GTNEIDefaultHandler";
    private static final int MAX_NODES = 512;
    private static final int MAX_RECIPES = 128;
    private static final int MAX_CANDIDATES = 4096;
    private static final int MAX_MATCHES = 128;
    private static final int MAX_DISTINCT_STACKS = 8192;
    private static final int MAX_STACK_REFERENCES = 16384;

    private OriginalTreeRecipeEvidence() { }

    static Map<String,Object> capture(Object screen)throws ReflectiveOperationException {
        if(screen==null||!TREE.equals(screen.getClass().getName())){throw failure("诊断只读当前原生 NEI 合成树");}
        return new Capture(screen.getClass().getClassLoader()).read(screen);
    }

    private static final class Capture {
        private final ClassLoader loader;
        private final NeiPlanAdapter.Access access;
        private final Class<?> recipeId, handler, gtHandler, reference;
        private final Method ingredientStacks, resultStacks, materialize, referenceOf, matchesIngredients;
        private final Method projectSlot, isHidden;
        private final Method fluidOf, nameOfFluid;
        private final Map<String,Object> recipes = new LinkedHashMap<>();
        private final IdentityHashMap<Object,Integer> bookmarkIds = new IdentityHashMap<>();
        private final List<Map<String,Object>> bookmarks = new ArrayList<>();
        private final Map<Map<String,Object>,Integer> stackIds = new LinkedHashMap<>();
        private int stackReferences;
        private int scannedCandidates;

        Capture(ClassLoader loader)throws ReflectiveOperationException {
            this.loader=loader;
            Constructor<?> constructor=Class.forName(NeiPlanAdapter.class.getName()+"$ReflectiveAccess")
                    .getDeclaredConstructor();
            constructor.setAccessible(true);
            access=(NeiPlanAdapter.Access)constructor.newInstance();
            Class<?> recipe=type(NEI+"Recipe"), fluidStack=type("net.minecraftforge.fluids.FluidStack");
            recipeId=type(NEI+"Recipe$RecipeId");
            handler=type(NEI+"IRecipeHandler");
            gtHandler=type(GT);
            reference=type(NEI+"RecipeHandlerRef");
            ingredientStacks=handler.getMethod("getIngredientStacks",int.class);
            resultStacks=handler.getMethod("getResultStacks",int.class);
            materialize=recipe.getMethod("of",handler,int.class);
            referenceOf=reference.getMethod("of",recipeId);
            matchesIngredients=recipeId.getMethod("equalsIngredients",List.class);
            projectSlot=type(NEI+"Recipe$RecipeIngredient").getMethod("of",type("codechicken.nei.PositionedStack"));
            isHidden=type("codechicken.nei.api.ItemInfo").getMethod("isHidden",type("net.minecraft.item.ItemStack"));
            fluidOf=fluidStack.getMethod("getFluid");
            nameOfFluid=type("net.minecraftforge.fluids.FluidRegistry").getMethod("getFluidName",
                    type("net.minecraftforge.fluids.Fluid"));
        }

        Map<String,Object> read(Object screen)throws ReflectiveOperationException {
            Object math=access.field(screen,"math");
            int group=number(access.field(screen,"groupId")).intValue();
            if(group!=18){throw failure("诊断只读原书签第 18 组");}
            if(Boolean.TRUE.equals(access.field(access.field(screen,"uiState"),"useInventorySnapshot"))
                    ||!list(access.field(math,"initialItems"),MAX_CANDIDATES).isEmpty()){
                throw failure("原树存在初始库存，无法导出仅配方证据");
            }
            Map<String,Object> report=fields("schemaVersion",1,"kind","original-nei-tree-recipe-evidence",
                    "executable",false,"groupId",group);
            // 旧导出有自己的短时限，失败不能挡住当前整组的配方证据。
            try{report.put("tree",new NeiSnapshotReader().capture(screen));}
            catch(ReflectiveOperationException error){report.put("legacySnapshotError",message(error));}

            List<?> originalNodes=list(access.field(math,"items"),MAX_NODES);
            List<Object> nodes=new ArrayList<>(originalNodes);
            IdentityHashMap<Object,Integer> nodeIds=new IdentityHashMap<>();
            for(int i=0;i<nodes.size();i++){
                if(nodes.get(i)==null||nodeIds.put(nodes.get(i),i)!=null){throw failure("诊断树节点为空或重复");}
            }
            List<Object> rows=new ArrayList<>();
            Map<?,?> parents=mapping(access.field(math,"parentOf")),children=mapping(access.field(math,"childrenOf"));
            for(Object node:nodes){
                Map<String,Object> row=fields("index",nodeIds.get(node),"parentIndex",nodeIndex(nodeIds,parents.get(node)),
                        "childIndices",nodeIndexes(nodeIds,children.get(node)),
                        "ingredientBookmark",bookmark(math,access.field(node,"ingrItem")),
                        "preferredBookmark",bookmark(math,access.field(node,"prefItem")));
                for(String name:new String[]{"requestedAmount","producedAmount","multiplier","currentRequestedAmount",
                        "ingeritRequestedAmount","containerAmount","leftAmount"}){
                    row.put(name,number(access.field(node,name)));
                }
                row.put("isFluidDisplay",bool(access.field(node,"isFluidDisplay")));
                row.put("isContainerItem",bool(access.field(node,"isContainerItem")));
                rows.add(row);
            }
            report.put("nodes",rows);
            report.put("roots",nodeIndexes(nodeIds,access.field(math,"rootSlots")));
            for(String name:new String[]{"recipeIngredients","recipeResults"}){
                List<Integer> indexes=new ArrayList<>();
                for(Object bookmark:list(access.field(math,name),MAX_CANDIDATES)){indexes.add(bookmark(math,bookmark));}
                report.put(name,indexes);
            }
            report.put("bookmarkTable",bookmarks);

            List<Object> evidence=new ArrayList<>();
            for(Map.Entry<String,Object> entry:recipes.entrySet()){
                Map<String,Object> recipe=fields("recipeKey",entry.getKey());
                try{readRecipe(entry.getValue(),recipe);}
                catch(ReflectiveOperationException|RuntimeException|LinkageError error){recipe.put("error",message(error));}
                evidence.add(recipe);
            }
            if(access.field(screen,"math")!=math||!sameReferences(nodes,originalNodes)
                    ||number(access.field(screen,"groupId")).intValue()!=group){throw failure("读取证据期间原树对象已变化");}
            report.put("recipeEvidence",evidence);
            report.put("stackTable",new ArrayList<>(stackIds.keySet()));
            report.put("scannedCandidates",scannedCandidates);
            return report;
        }

        private Integer bookmark(Object math,Object value)throws ReflectiveOperationException {
            if(value==null){return null;}
            Integer index=bookmarkIds.get(value);
            if(index!=null){return index;}
            if(bookmarks.size()>=MAX_CANDIDATES){throw failure("书签证据超出上限");}
            Object id=access.field(value,"recipeId");
            String recipeKey=id==null?null:recipeKey(id);
            if(id!=null&&!recipes.containsKey(recipeKey)){
                if(recipes.size()>=MAX_RECIPES){throw failure("诊断配方数超出上限");}
                recipes.put(recipeKey,id);
            }
            Map<String,Object> row=fields("recipeKey",recipeKey,"stack",stack(access.itemStack(value)),
                    "amount",number(access.call(value,"getAmount")),"stackCount",number(access.call(value,"getStackSize")),
                    "emptyFactor",bool(access.call(value,"emptyFactor")),
                    "foreignBoundary",bool(access.call(math,"isForeignBoxBoundary",value)));
            for(String name:new String[]{"factor","multiplier","chance","fluidCellAmount","groupId"}){
                row.put(name,number(access.field(value,name)));
            }
            Object kind=access.field(value,"type");
            if(!(kind instanceof Enum<?>)){throw failure("书签类型不是原生枚举");}
            row.put("type",((Enum<?>)kind).name());
            index=bookmarks.size();
            bookmarks.add(row);
            bookmarkIds.put(value,index);
            return index;
        }

        private void readRecipe(Object id,Map<String,Object> row)throws ReflectiveOperationException {
            Object product=access.field(id,"result");
            String name=text(access.field(id,"handlerName").toString());
            row.put("handlerName",name);
            row.put("declaredInputs",stackList(list(access.field(id,"ingredients"),MAX_NODES)));
            row.put("declaredResult",stack(product));
            try{
                Object selectedRef=referenceOf.invoke(null,id);
                if(selectedRef==null){throw failure("正规 NEI 处理器无法解析原书签");}
                Object selectedHandler=reference.getField("handler").get(selectedRef);
                int selectedIndex=reference.getField("recipeIndex").getInt(selectedRef);
                row.put("reference",candidate(selectedHandler,selectedIndex,null));
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){row.put("referenceError",message(error));}
            row.put("sameProjection",readSameProjection(id,access.call(id,"getResult"),name));
        }

        private List<Object> readSameProjection(Object id,Object product,String name)throws ReflectiveOperationException {
            Class<?> gui=type(NEI+"GuiCraftingRecipe"), tab=type(NEI+"GuiRecipeTab");
            Method handlerInfo=tab.getMethod("getHandlerInfo",handler);
            Method load=type(NEI+"ICraftingHandler").getMethod("getRecipeHandler",String.class,Object[].class);
            List<Object> matches=new ArrayList<>();
            IdentityHashMap<Object,Boolean> seen=new IdentityHashMap<>();
            int candidates=0;
            for(String registry:new String[]{"craftinghandlers","serialCraftingHandlers"}){
                for(Object prototype:list(gui.getField(registry).get(null),MAX_NODES)){
                    if(prototype==null||seen.put(prototype,true)!=null||seen.size()>MAX_NODES){throw failure("NEI 注册处理器不完整");}
                    Object info=handlerInfo.invoke(null,prototype);
                    if(!name.equals(access.field(info,"handlerName"))){continue;}
                    if(prototype.getClass()!=gtHandler){throw failure("同投影处理器尚无 GT 来源适配");}
                    Object resolved=load.invoke(prototype,"item",new Object[]{product});
                    if(resolved==null||resolved.getClass()!=gtHandler){throw failure("GT 同投影的原生处理器无效");}
                    Object actualInfo=handlerInfo.invoke(null,resolved);
                    if(!name.equals(access.field(actualInfo,"handlerName"))){throw failure("GT 同投影处理器类别变化");}
                    List<?> source=list(access.field(resolved,"arecipes"),MAX_CANDIDATES);
                    int count=number(handler.getMethod("numRecipes").invoke(resolved)).intValue();
                    if(count!=source.size()||(candidates+=count)>MAX_CANDIDATES
                            ||(scannedCandidates+=count)>4*MAX_CANDIDATES){throw failure("GT 同投影候选未完整读取或超过上限");}
                    List<Object> matchedRows=new ArrayList<>();
                    for(int i=0;i<count;i++){
                        List<?> raw=list(ingredientStacks.invoke(resolved,i),MAX_NODES);
                        if(!bool(matchesIngredients.invoke(id,raw))){continue;}
                        if(matchedRows.size()>=MAX_MATCHES){throw failure("GT 同投影匹配超过上限");}
                        Map<String,Object> matched=fields("index",i);
                        try{matched.putAll(candidate(resolved,i,raw));}
                        catch(ReflectiveOperationException|RuntimeException|LinkageError error){matched.put("error",message(error));}
                        matchedRows.add(matched);
                    }
                    matches.add(fields("registry",registry,"handler",resolved.getClass().getName(),
                            "candidateCount",count,"matches",matchedRows));
                }
            }
            return matches;
        }

        private Map<String,Object> candidate(Object value,int index,List<?> rawInputs)throws ReflectiveOperationException {
            if(value==null||!handler.isInstance(value)||index<0||index>=MAX_CANDIDATES){throw failure("NEI 配方引用越界");}
            List<?> inputs=rawInputs==null?list(ingredientStacks.invoke(value,index),MAX_NODES):rawInputs;
            List<Object> rawInputRows=slots(inputs,false);
            List<Object> projected=new ArrayList<>();
            for(Object slot:inputs){projected.add(projectSlot.invoke(null,slot));}
            List<Object> projectedInputRows=slots(projected,true);
            List<?> outputs=list(resultStacks.invoke(value,index),MAX_NODES);
            List<Object> rawOutputRows=slots(outputs,false);
            Object actual=materialize.invoke(null,value,index);
            if(actual==null){throw failure("NEI 无法物化原配方");}
            Map<String,Object> row=fields("handler",value.getClass().getName(),"index",index,
                    "materializedKey",recipeKey(access.call(actual,"getRecipeId")),
                    "rawInputs",rawInputRows,"rawOutputs",rawOutputRows,"projectedInputs",projectedInputRows,
                    "materializedInputs",slots(array(access.field(actual,"ingredients"),MAX_NODES),true),
                    "materializedOutputs",slots(array(access.field(actual,"results"),MAX_NODES),true));
            if(value.getClass()==gtHandler){
                List<?> cached=list(access.field(value,"arecipes"),MAX_CANDIDATES);
                if(index>=cached.size()){throw failure("GT 原生配方索引越界");}
                Object source=access.field(cached.get(index),"mRecipe");
                row.put("gtSource",source(value,source));
            }
            return row;
        }

        private Map<String,Object> source(Object value,Object source)throws ReflectiveOperationException {
            if(source==null){throw failure("GT 真实来源为空");}
            String sourceClass=source.getClass().getName();
            Map<String,Object> row=fields("type",sourceClass,
                    "itemInputs",stackList(array(access.field(source,"mInputs"),MAX_NODES)),
                    "itemOutputs",stackList(array(access.field(source,"mOutputs"),MAX_NODES)),
                    "fluidInputs",fluidList(access.field(source,"mFluidInputs")),
                    "fluidOutputs",fluidList(access.field(source,"mFluidOutputs")),
                    "altFluidInputs",fluidList(access.field(source,"mAltFluidInputs")),
                    "specialValue",number(access.field(source,"mSpecialValue")),
                    "fakeRecipe",bool(access.field(source,"mFakeRecipe")),
                    "hasSpecialItems",access.field(source,"mSpecialItems")!=null);
            for(String chance:new String[]{"mInputChances","mOutputChances","mFluidInputChances","mFluidOutputChances"}){
                row.put(chance,integers(access.field(source,chance)));
            }
            if(sourceClass.equals("gregtech.api.util.GTRecipe$GTRecipe_WithAlt")){
                Object rows=access.field(source,"mOreDictAlt");
                List<Object> alternatives=new ArrayList<>();
                if(rows!=null){
                    for(Object part:array(rows,MAX_NODES)){alternatives.add(part==null?null:stackList(array(part,MAX_CANDIDATES)));}
                }
                row.put("mOreDictAlt",rows==null?null:alternatives);
                row.put("mOreDictIds",integers(access.field(source,"mOreDictIds")));
            }
            Object properties=access.field(value,"neiProperties");
            row.put("displayItemInputs",stackList(array(getter(properties,"itemInputsGetter",source),MAX_NODES)));
            row.put("displayItemOutputs",stackList(array(getter(properties,"itemOutputsGetter",source),MAX_NODES)));
            row.put("displayFluidInputs",fluidList(getter(properties,"fluidInputsGetter",source)));
            row.put("displayFluidOutputs",fluidList(getter(properties,"fluidOutputsGetter",source)));
            return row;
        }

        @SuppressWarnings("unchecked")
        private Object getter(Object owner,String name,Object source)throws ReflectiveOperationException {
            Object getter=access.field(owner,name);
            if(!(getter instanceof Function<?,?>)){throw failure("GT 配方显示 getter 未就绪");}
            return ((Function<Object,Object>)getter).apply(source);
        }

        private List<Object> slots(List<?> raw,boolean materialized)throws ReflectiveOperationException {
            List<Object> result=new ArrayList<>();
            for(Object slot:raw){
                List<?> options=array(access.field(slot,"items"),MAX_CANDIDATES);
                List<Integer> indexes=stackList(options);
                Map<String,Object> row=fields("relx",number(access.field(slot,"relx")),"rely",number(access.field(slot,"rely")),
                        "width",number(access.field(slot,"width")),"height",number(access.field(slot,"height")),
                        "chance",number(access.field(slot,"chance")),"items",indexes);
                if(materialized){
                    int activeIndex=number(access.field(slot,"activeIndex")).intValue();
                    if(activeIndex<0||activeIndex>=indexes.size()){throw failure("物化原料的活动候选索引越界");}
                    row.put("activeIndex",activeIndex);
                    row.put("activeStack",indexes.get(activeIndex));
                    row.put("amount",number(access.field(slot,"amount")));
                }else{
                    List<Boolean> hidden=new ArrayList<>();
                    for(Object option:options){hidden.add(bool(isHidden.invoke(null,option)));}
                    row.put("hidden",hidden);
                    row.put("selectedStack",stack(access.field(slot,"item")));
                    row.put("effectiveChance",number(access.call(slot,"getChance")));
                }
                result.add(row);
            }
            return result;
        }

        private List<Integer> stackList(List<?> raw)throws ReflectiveOperationException {
            List<Integer> result=new ArrayList<>();
            for(Object value:raw){result.add(stack(value));}
            return result;
        }

        private Integer stack(Object value)throws ReflectiveOperationException {
            if(value==null){return null;}
            if(++stackReferences>MAX_STACK_REFERENCES){throw failure("配方栈引用超过取证上限");}
            int count=number(fieldEither(value,"stackSize","field_77994_a")).intValue();
            Map<String,Object> item=access.rawValue(value);
            Object tag=fieldEither(value,"stackTagCompound","field_77990_d");
            Map<String,Object> row=fields("identity",text((String)item.get("identity")),
                    "registryName",text((String)item.get("registryName")),"damage",number(item.get("damage")),"count",count,
                    "tagSnbt",tag==null?null:text(tag.toString()));
            try{
                NeiPlanAdapter.FluidDisplay display=access.fluidDisplay(value);
                if(display!=null){row.put("fluidIdentity",display.identity);row.put("amountMb",display.amountMb);}
            }catch(ReflectiveOperationException error){
                // RecipeId 的显示流体可能为零毫桶，保留其身份而不当作可搬运数量。
                try{
                    String fluid=access.fluidRecipeResultIdentity(value);
                    if(fluid==null){throw error;}
                    row.put("fluidIdentity",fluid);
                    row.put("amountMb",0L);
                }catch(ReflectiveOperationException unsupported){row.put("fluidDisplayError",message(unsupported));}
            }
            Integer key=stackIds.get(row);
            if(key==null){
                if(stackIds.size()>=MAX_DISTINCT_STACKS){throw failure("诊断物品样本超过上限");}
                key=stackIds.size();
                stackIds.put(row,key);
            }
            return key;
        }

        private List<Object> fluidList(Object values)throws ReflectiveOperationException {
            if(values==null){return null;}
            List<Object> result=new ArrayList<>();
            for(Object fluid:array(values,MAX_CANDIDATES)){
                if(fluid==null){result.add(null);}
                else if(fluid.getClass().isArray()){result.add(fluidList(fluid));}
                else{
                    String name=text((String)nameOfFluid.invoke(null,fluidOf.invoke(fluid)));
                    Object tag=access.field(fluid,"tag");
                    result.add(fields("registryName",name,"amountMb",number(access.field(fluid,"amount")),
                            "tagSnbt",tag==null?null:text(tag.toString())));
                }
            }
            return result;
        }

        private Object fieldEither(Object value,String first,String second)throws ReflectiveOperationException {
            try{return access.field(value,first);}
            catch(NoSuchFieldException ignored){return access.field(value,second);}
        }

        private String recipeKey(Object id)throws ReflectiveOperationException {
            if(id==null||id.getClass()!=recipeId){throw failure("诊断配方键不是原生 NEI RecipeId");}
            return text(access.call(id,"toJsonObject").toString());
        }

        private Class<?> type(String name)throws ClassNotFoundException {return Class.forName(name,false,loader);}
    }

    private static boolean sameReferences(List<?> copy,List<?> live){
        if(copy.size()!=live.size()){return false;}
        for(int i=0;i<copy.size();i++){if(copy.get(i)!=live.get(i)){return false;}}
        return true;
    }

    private static Integer nodeIndex(IdentityHashMap<Object,Integer> nodes,Object node)throws ReflectiveOperationException {
        if(node==null){return null;}
        Integer index=nodes.get(node);
        if(index==null){throw failure("原树连线指向列表外节点");}
        return index;
    }

    private static List<Integer> nodeIndexes(IdentityHashMap<Object,Integer> nodes,Object value)throws ReflectiveOperationException {
        List<Integer> result=new ArrayList<>();
        if(value!=null){for(Object node:list(value,MAX_NODES)){result.add(nodeIndex(nodes,node));}}
        return result;
    }

    private static Map<?,?> mapping(Object value)throws ReflectiveOperationException {
        if(!(value instanceof Map<?,?>)||((Map<?,?>)value).size()>MAX_NODES){throw failure("诊断树连线表无效");}
        return (Map<?,?>)value;
    }

    private static List<?> list(Object value,int limit)throws ReflectiveOperationException {
        if(!(value instanceof List<?>)||((List<?>)value).size()>limit){throw failure("配方原生列表缺失或大于 "+limit);}
        return (List<?>)value;
    }

    private static List<Object> array(Object value,int limit)throws ReflectiveOperationException {
        if(value==null){return new ArrayList<>();}
        if(!value.getClass().isArray()||Array.getLength(value)>limit){throw failure("配方原生数组无效或大于 "+limit);}
        List<Object> result=new ArrayList<>(Array.getLength(value));
        for(int i=0;i<Array.getLength(value);i++){result.add(Array.get(value,i));}
        return result;
    }

    private static List<Number> integers(Object value)throws ReflectiveOperationException {
        if(value==null){return null;}
        List<Number> result=new ArrayList<>();
        for(Object element:array(value,MAX_NODES)){result.add(number(element));}
        return result;
    }

    private static String text(String value)throws ReflectiveOperationException {
        if(value==null||value.length()>65536){throw failure("配方诊断文本缺失或超出上限");}
        return value;
    }

    private static Number number(Object value)throws ReflectiveOperationException {
        if(!(value instanceof Integer||value instanceof Long||value instanceof Short||value instanceof Byte)){
            throw failure("诊断字段不是整数");
        }
        return (Number)value;
    }

    private static Boolean bool(Object value)throws ReflectiveOperationException {
        if(!(value instanceof Boolean)){throw failure("诊断字段不是布尔值");}
        return (Boolean)value;
    }

    private static Map<String,Object> fields(Object...pairs){
        Map<String,Object> result=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2){result.put((String)pairs[i],pairs[i+1]);}
        return result;
    }

    private static String message(Throwable error){
        Throwable cause=error.getCause()==null?error:error.getCause();
        String text=cause.getClass().getSimpleName()+": "+String.valueOf(cause.getMessage());
        return text.length()<=1024?text:text.substring(0,1024);
    }

    private static ReflectiveOperationException failure(String message){return new ReflectiveOperationException(message);}
}
