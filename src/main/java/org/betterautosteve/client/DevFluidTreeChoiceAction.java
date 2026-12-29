package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 固定隔离树的原生面粉候选切换；不创建栈、保存树或改配方。 */
final class DevFluidTreeChoiceAction {
    static final String PAM="22:harvestcraft:flourItem:0:null",GT="23:gregtech:gt.metaitem.01:2881:null";
    interface Access {
        Object freeze() throws Exception;
        ExecutionPlan capture() throws Exception;
        Object copy(Object frozen) throws Exception;
        void verify(Object frozen,Object replacement,boolean replaced) throws Exception;
        void replace(Object frozen,Object replacement) throws Exception;
        void rebuild() throws Exception;
    }
    interface Scope { void require() throws Exception; }
    private boolean attempted;
    synchronized Map<String,Object> run(Access access,Scope scope)throws Exception {
        if(attempted||access==null||scope==null){throw failure();}
        String stage="authority";
        try {
        scope.require();stage="freeze";Object frozen=access.freeze();scope.require();
        stage="plan-before";ExecutionPlan before=access.capture();requirePlan(before,PAM);
        stage="candidate";access.verify(frozen,null,false);scope.require();
        // copyWithPerm会运行原生物品钩子；所有直接字段和会话必须在替换前再次核验。
        stage="copy";attempted=true;Object replacement=access.copy(frozen);access.verify(frozen,replacement,false);scope.require();
        access.verify(frozen,replacement,false);
        stage="replace";access.replace(frozen,replacement);access.verify(frozen,replacement,true);scope.require();
        stage="rebuild";access.rebuild();access.verify(frozen,replacement,true);scope.require();
        stage="plan-after";ExecutionPlan after=access.capture();requirePlan(after,GT);
        if(!before.snapshotId.equals(after.snapshotId)||!before.steps.get(0).node.recipeKey.equals(after.steps.get(0).node.recipeKey)){throw failure();}
        access.verify(frozen,replacement,true);scope.require();
        Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("selectedExistingNativeCandidate",true);
        result.put("material",GT);result.put("materialCount",1);result.put("waterMb",1000);result.put("target",2);result.put("yield",2);
        result.put("groupId",1);result.put("bookmarks",3);result.put("saveTreeAttempted",false);result.put("inventoryWriteAttempted",false);
        return Collections.unmodifiableMap(result);
        } catch(Exception rejected){throw new IllegalStateException("固定原生面粉候选阶段["+stage+"]拒绝；nativeCopyAttempted="+attempted+"；未知结果不重发",rejected);}
    }
    static void requireHost(Map<String,Object> host){
        Object raw=host==null?null:host.get("runtime");Map<?,?> state=raw instanceof Map<?,?>?(Map<?,?>)raw:Collections.emptyMap();
        if(host==null||!"READY".equals(host.get("hostState"))||!Boolean.FALSE.equals(host.get("savedTaskPresent"))
                ||!Boolean.FALSE.equals(host.get("configuredStartPending"))||host.get("configurationToken")!=null
                ||!("IDLE".equals(state.get("phase"))||"PAUSED".equals(state.get("phase")))||state.get("taskId")!=null
                ||state.get("pendingActionId")!=null||!Integer.valueOf(0).equals(state.get("receiptCount"))
                ||!Integer.valueOf(0).equals(state.get("workbenchReceiptCount"))){throw failure();}
    }
    static void requirePlan(ExecutionPlan plan,String material){
        if(plan==null||!plan.roots.equals(Collections.singletonList(0))||plan.steps.size()!=1){throw failure();}
        ExecutionPlan.Step step=plan.steps.get(0);ExecutionPlan.Node node=step.node;
        if(node.id!=0||node.target!=2||node.outputPerRun!=2||step.runs!=1||step.surplus!=0
                ||!"23:gregtech:gt.metaitem.02:32559:null".equals(node.output)||!node.dependencies.isEmpty()||!node.returnsPerRun.isEmpty()
                ||!node.inputsPerRun.equals(Collections.singletonMap(material,1L))
                ||!node.fluidInputsMbPerRun.equals(Collections.singletonMap("5:water:null",1000L))){throw failure();}
        com.google.gson.JsonObject recipe=com.google.gson.JsonParser.parseString(node.recipeKey).getAsJsonObject();
        if(!recipe.has("handlerName")||!"gt.recipe.mixer".equals(recipe.get("handlerName").getAsString())){throw failure();}
    }
    static void requireCrafting(Object value,Class<?> exact){if(value==null||value.getClass()!=exact){throw failure();}}
    static IllegalStateException failure(){return new IllegalStateException("固定原生面粉候选或空闲现场未确认；未知结果不重发");}

    /** 只反射精确NEI发行接口；所有候选均取自原书签permutations。 */
    static final class ReflectiveAccess implements Access {
        private final Object screen;private final Scope scope;private final Class<?> bookmark,stack,recipe;
        private Object grid;private Frozen frozen;private NativeSource source;
        ReflectiveAccess(Object screen,Scope scope)throws Exception {
            this.screen=screen;this.scope=scope;bookmark=Class.forName("codechicken.nei.bookmark.BookmarkItem");stack=Class.forName("net.minecraft.item.ItemStack");
            recipe=Class.forName("codechicken.nei.recipe.Recipe$RecipeId");
            if(screen==null||screen.getClass()!=Class.forName("codechicken.nei.bookmark.tree.GuiCraftingTree")){throw failure();}
        }
        private Object active()throws Exception {
            Object panel=Class.forName("codechicken.nei.ItemPanels").getField("bookmarkPanel").get(null);
            if(source==null){source=new NativeSource(panel,screen,Class.forName("codechicken.nei.BookmarkPanel"),
                    Class.forName("codechicken.nei.bookmark.BookmarkStorage"),Class.forName("codechicken.nei.bookmark.BookmarkGrid"),
                    Class.forName("codechicken.nei.bookmark.tree.GuiCraftingTree"));}
            return source.require(panel);
        }
        @Override public Object freeze()throws Exception {
            grid=active();if(read(screen,"grid")!=grid||!Integer.valueOf(1).equals(read(screen,"groupId"))){throw failure();}
            frozen=new Frozen(grid,screen,bookmark,recipe,stack);
            int flour=-1;
            for(int i=0;i<3;i++){
                Object item=frozen.items[i];
                if(!Integer.valueOf(1).equals(read(item,"groupId"))){throw failure();}
                Object raw=read(item,"itemStack");
                if(Long.valueOf(1).equals(read(item,"factor"))&&is(raw,PAM)){if(flour!=-1){throw failure();}flour=i;}
            }
            if(flour<0){throw failure();}frozen.index=flour;Object old=frozen.items[flour];
            if(!"INGREDIENT".equals(((Enum<?>)read(old,"type")).name())||!Long.valueOf(1).equals(invoke(old,"getAmount",new Class<?>[0]))){throw failure();}
            Map<?,?> permutations=(Map<?,?>)read(old,"permutations");
            if(permutations.size()!=2){throw failure();}
            int pam=0;
            for(Object candidate:permutations.values()){
                if(is(candidate,GT)){if(frozen.candidate!=null){throw failure();}frozen.candidate=candidate;}
                else if(is(candidate,PAM)){pam++;}else{throw failure();}
            }
            if(frozen.candidate==null||pam!=1){throw failure();}
            frozen.require(null,false);return frozen;
        }
        private boolean is(Object raw,String identity)throws Exception {
            Map<String,Object> value=new PlayerInventoryReader().captureStack(raw);
            return identity.equals(value.get("identity"))&&Integer.valueOf(1).equals(value.get("count"));
        }
        @Override public ExecutionPlan capture()throws Exception {return new NeiPlanAdapter().captureConfigurationRoutes(screen,"fluid-tree-choice").plan;}
        @Override public Object copy(Object state)throws Exception {
            Frozen value=(Frozen)state;Object replacement=invoke(value.items[value.index],"copyWithPerm",new Class<?>[]{stack},value.candidate);
            if(replacement==null||replacement==value.items[value.index]||replacement.getClass()!=bookmark){throw failure();}
            Object old=value.items[value.index];
            for(String name:new String[]{"groupId","multiplier","factor","fluidCellAmount","chance"}){
                if(!read(old,name).equals(read(replacement,name))){throw failure();}
            }
            if(read(replacement,"recipeId")!=read(old,"recipeId")||read(replacement,"type")!=read(old,"type")
                    ||read(replacement,"permutations")!=read(old,"permutations")||!is(read(replacement,"itemStack"),GT)
                    ||!Long.valueOf(1).equals(invoke(replacement,"getAmount",new Class<?>[0]))){throw failure();}
            value.freezeObject(replacement,bookmark);value.require(replacement,false);return replacement;
        }
        @Override public void verify(Object state,Object replacement,boolean replaced)throws Exception {
            if(active()!=grid||read(screen,"grid")!=grid||!Integer.valueOf(1).equals(read(screen,"groupId"))){throw failure();}
            ((Frozen)state).require(replacement,replaced);
        }
        @Override public void replace(Object state,Object replacement)throws Exception {
            Frozen value=(Frozen)state;
            int index=((Integer)invoke(grid,"indexOf",new Class<?>[]{int.class,stack,recipe,boolean.class},1,
                    read(value.items[value.index],"itemStack"),read(value.items[value.index],"recipeId"),true)).intValue();
            if(index!=value.index){throw failure();}scope.require();value.require(replacement,false);
            invoke(grid,"replaceBookmarkItem",new Class<?>[]{int.class,bookmark},index,replacement);
        }
        @Override public void rebuild()throws Exception {
            Method rebuild=screen.getClass().getDeclaredMethod("rebuildTree",Class.forName("codechicken.nei.bookmark.tree.ItemTreeSlot"));
            rebuild.setAccessible(true);rebuild.invoke(screen,new Object[]{null});
        }
    }
    /** 生产反射路径的精确布局入口，测试仅替换元数据类。 */
    static Object activeFields(Object panel,Object screen,Class<?> panelType,Class<?> storageType,Class<?> gridType,Class<?> screenType)throws Exception {
        if(panel==null||panel.getClass()!=panelType){throw sourceFailure("panel-type");}
        if(screen==null||screen.getClass()!=screenType){throw sourceFailure("tree-type");}
        Object storage=read(panel,"storage");if(storage==null||storage.getClass()!=storageType){throw sourceFailure("storage-type");}
        // BookmarkPanel.getGrid是显示缓存：首次绘制/隐藏面板时可以仍是构造器空占位。
        // 当前树只接受原storage选中namespace；不主动update面板，也不以显示缓存替代来源。
        Object raw=read(storage,"namespaces"),ordinal=read(storage,"activeNamespaceIndex");
        if(raw==null||raw.getClass()!=ArrayList.class||!(ordinal instanceof Integer)){throw sourceFailure("namespace-layout");}
        List<?> namespaces=(List<?>)raw;int index=((Integer)ordinal).intValue();
        if(namespaces.isEmpty()||namespaces.size()>16||index<0||index>=namespaces.size()){throw sourceFailure("namespace-index");}
        Object[] originals=namespaces.toArray();
        for(Object member:originals){if(member==null||member.getClass()!=gridType){throw sourceFailure("namespace-member");}}
        Object active=invoke(storage,"getActiveGrid",new Class<?>[0]);
        if(active!=originals[index]||read(screen,"grid")!=active){throw sourceFailure("tree-grid");}
        if(read(panel,"storage")!=storage||read(storage,"namespaces")!=raw||!ordinal.equals(read(storage,"activeNamespaceIndex"))
                ||namespaces.size()!=originals.length){throw sourceFailure("namespace-changed");}
        for(int i=0;i<originals.length;i++){if(namespaces.get(i)!=originals[i]){throw sourceFailure("namespace-changed");}}
        return active;
    }
    private static IllegalStateException sourceFailure(String stage){return new IllegalStateException("原生候选来源拒绝["+stage+"]；不自动重发");}
    /** 跨整个动作保留原panel/storage/namespace身份，不仅认证单次getter结果。 */
    static final class NativeSource {
        final Object panel,screen,storage,namespaces,ordinal,grid;final Class<?> panelType,storageType,gridType,screenType;
        NativeSource(Object panel,Object screen,Class<?> panelType,Class<?> storageType,Class<?> gridType,Class<?> screenType)throws Exception {
            this.panel=panel;this.screen=screen;this.panelType=panelType;this.storageType=storageType;this.gridType=gridType;this.screenType=screenType;
            grid=activeFields(panel,screen,panelType,storageType,gridType,screenType);storage=read(panel,"storage");
            namespaces=read(storage,"namespaces");ordinal=read(storage,"activeNamespaceIndex");require(panel);
        }
        Object require(Object currentPanel)throws Exception {
            if(currentPanel!=panel||read(panel,"storage")!=storage||read(storage,"namespaces")!=namespaces
                    ||!ordinal.equals(read(storage,"activeNamespaceIndex"))){throw sourceFailure("original-authority-changed");}
            if(activeFields(panel,screen,panelType,storageType,gridType,screenType)!=grid){throw sourceFailure("original-grid-changed");}
            if(read(panel,"storage")!=storage||read(storage,"namespaces")!=namespaces||!ordinal.equals(read(storage,"activeNamespaceIndex"))){throw sourceFailure("original-authority-changed");}
            return grid;
        }
    }
    private static final class Frozen {
        final Object grid,screen;final Object[] items;final List<?> list;final List<Value> fields=new ArrayList<Value>();
        final List<Container> containers=new ArrayList<Container>();final IdentityHashMap<Object,Boolean> seen=new IdentityHashMap<Object,Boolean>();
        final List<NeiPlanAdapter.RawStack> stacks=new ArrayList<NeiPlanAdapter.RawStack>();
        final Class<?> bookmark,recipe,stack;final Object math;CacheGuard cache;int index;Object candidate;
        Frozen(Object grid,Object screen,Class<?> bookmark,Class<?> recipe,Class<?> stack)throws Exception {
            this.grid=grid;this.screen=screen;this.bookmark=bookmark;this.recipe=recipe;this.stack=stack;math=read(screen,"math");
            Object ui=read(screen,"uiState");if(ui==null||!Boolean.FALSE.equals(read(ui,"useInventorySnapshot"))){throw failure();}
            fields.add(new Value(screen,field(screen.getClass(),"uiState"),ui));
            fields.add(new Value(ui,field(ui.getClass(),"useInventorySnapshot"),Boolean.FALSE));
            Object raw=read(grid,"bookmarkItems");if(raw==null||raw.getClass()!=ArrayList.class){throw failure();}
            list=(List<?>)raw;items=list.toArray();if(items.length!=3){throw failure();}
            fields.add(new Value(grid,field(grid.getClass(),"bookmarkItems"),raw));
            Object groups=read(grid,"groups");if(!(groups instanceof Map<?,?>)||!((Map<?,?>)groups).keySet().equals(new java.util.HashSet<Integer>(Arrays.asList(0,1)))){throw failure();}
            fields.add(new Value(grid,field(grid.getClass(),"groups"),groups));freezeContainer(groups);
            for(Object group:((Map<?,?>)groups).values()){
                if(group==null||group.getClass()!=Class.forName("codechicken.nei.bookmark.BookmarkGroup")){throw failure();}freezeObject(group,group.getClass());
            }
            Object group=((Map<?,?>)groups).get(1);requireCrafting(read(group,"crafting"),Class.forName("codechicken.nei.bookmark.RecipeChainDetails"));
            if(!((java.util.Set<?>)read(group,"collapsedRecipes")).isEmpty()){throw failure();}
            cache=new CacheGuard(read(group,"crafting"),Class.forName("codechicken.nei.bookmark.RecipeChainDetails"),
                    Class.forName("codechicken.nei.bookmark.RecipeChainDetails$BookmarkChainItem"),bookmark,recipe,stack);
            for(Object item:items){freezeObject(item,bookmark);}
        }
        void freezeObject(Object owner,Class<?> exact)throws Exception {
            if(owner==null||owner.getClass()!=exact){throw failure();}if(seen.put(owner,true)!=null){return;}
            for(Field field:exact.getDeclaredFields()){
                if(Modifier.isStatic(field.getModifiers())){continue;}field.setAccessible(true);Object value=field.get(owner);fields.add(new Value(owner,field,value));
                if(value==null||field.getType().isPrimitive()||value instanceof String||value instanceof Enum<?>){continue;}
                if(value.getClass()==Class.forName("codechicken.nei.bookmark.RecipeChainDetails")){continue;}
                if(value.getClass()==stack){freezeStack(value);}else if(value.getClass()==recipe){freezeObject(value,recipe);}
                else if(value instanceof Map<?,?>||value instanceof List<?>||value instanceof java.util.Set<?>){freezeContainer(value);}else{throw failure();}
            }
        }
        void freezeStack(Object raw)throws Exception {
            if(raw==null||raw.getClass()!=stack){throw failure();}if(seen.put(raw,true)!=null){return;}
            ClassLoader loader=stack.getClassLoader();stacks.add(new NeiPlanAdapter.RawStack(raw,stack,Class.forName("net.minecraft.item.Item",false,loader),
                    Class.forName("net.minecraft.nbt.NBTTagCompound",false,loader),Class.forName("cpw.mods.fml.common.registry.RegistryDelegate",false,loader),
                    Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate",false,loader),true));
        }
        void freezeContainer(Object value)throws Exception {
            if(seen.put(value,true)!=null){return;}Container container=new Container(value);containers.add(container);
            for(Object child:container.values){
                if(child==null||child instanceof String||child instanceof Enum<?>||child instanceof Integer){continue;}
                if(child.getClass()==stack){freezeStack(child);}else if(child.getClass()==Class.forName("codechicken.nei.bookmark.BookmarkGroup")){/* 下方直接冻结组字段。 */}
                else{throw failure();}
            }
        }
        void require(Object replacement,boolean replaced)throws Exception {
            if(!replaced){cache.require();if(read(screen,"math")!=math){throw failure();}}
            if(list.size()!=3){throw failure();}
            for(int i=0;i<3;i++){if(list.get(i)!=(replaced&&i==index?replacement:items[i])){throw failure();}}
            for(Value value:fields){if(!value.unchanged()){throw failure();}}
            for(Container value:containers){if(!value.unchanged()){throw failure();}}
            for(NeiPlanAdapter.RawStack value:stacks){if(!value.unchanged()){throw failure();}}
        }
    }
    /** 派生链缓存只在原生replace前冻结；rebuild本来就必须重算这些对象。 */
    static final class CacheGuard {
        private final List<Value> fields=new ArrayList<Value>();private final List<Container> containers=new ArrayList<Container>();
        private final List<NeiPlanAdapter.RawStack> stacks=new ArrayList<NeiPlanAdapter.RawStack>();
        private final IdentityHashMap<Object,Boolean> seen=new IdentityHashMap<Object,Boolean>();
        private final Class<?> chain,chainItem,bookmark,recipe,stack;
        CacheGuard(Object root,Class<?> chain,Class<?> chainItem,Class<?> bookmark,Class<?> recipe,Class<?> stack)throws Exception {
            this.chain=chain;this.chainItem=chainItem;this.bookmark=bookmark;this.recipe=recipe;this.stack=stack;
            if(root==null||root.getClass()!=chain){throw failure();}freeze(root,0);require();
        }
        private void freeze(Object value,int depth)throws Exception {
            if(value==null||value instanceof String||value instanceof Enum<?>||value instanceof Integer||value instanceof Long||value instanceof Boolean){return;}
            if(depth>10||seen.size()>128){throw failure();}if(seen.put(value,true)!=null){return;}
            Class<?> type=value.getClass();
            if(type==stack){
                ClassLoader loader=stack.getClassLoader();stacks.add(new NeiPlanAdapter.RawStack(value,stack,Class.forName("net.minecraft.item.Item",false,loader),
                        Class.forName("net.minecraft.nbt.NBTTagCompound",false,loader),Class.forName("cpw.mods.fml.common.registry.RegistryDelegate",false,loader),
                        Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate",false,loader),true));return;
            }
            if(value instanceof Map<?,?>||value instanceof List<?>||value instanceof java.util.Set<?>){
                Container container=new Container(value,recipe);containers.add(container);
                if(container.keys!=null){for(Object key:container.keys){freeze(key,depth+1);}}
                for(Object child:container.values){freeze(child,depth+1);}return;
            }
            if(type!=chain&&type!=chainItem&&type!=bookmark&&type!=recipe){throw failure();}
            for(Field field:type.getDeclaredFields()){
                if(Modifier.isStatic(field.getModifiers())){continue;}field.setAccessible(true);Object child=field.get(value);
                fields.add(new Value(value,field,child));if(!field.getType().isPrimitive()){freeze(child,depth+1);}
            }
        }
        void require()throws Exception {
            for(Value value:fields){if(!value.unchanged()){throw failure();}}
            for(Container value:containers){if(!value.unchanged()){throw failure();}}
            for(NeiPlanAdapter.RawStack value:stacks){if(!value.unchanged()){throw failure();}}
        }
    }
    private static final class Value {
        final Object owner,value;final Field field;Value(Object owner,Field field,Object value){this.owner=owner;this.field=field;this.value=value;}
        boolean unchanged()throws Exception {Object now=field.get(owner);return field.getType().isPrimitive()?value.equals(now):value==now;}
    }
    private static final class Container {
        final Object original;final Object[] keys,values;
        Container(Object value){this(value,null);}
        Container(Object value,Class<?> recipeType){
            original=value;Class<?> type=value.getClass();
            if(value instanceof Map<?,?>){
                if(type!=HashMap.class&&type!=LinkedHashMap.class&&type!=Collections.emptyMap().getClass()&&type!=Collections.singletonMap(null,null).getClass()){throw failure();}
                Map<?,?> map=(Map<?,?>)value;if(map.size()>16){throw failure();}keys=map.keySet().toArray();values=map.values().toArray();
                for(Object key:keys){if(!(key instanceof String)&&!(key instanceof Integer)&&(recipeType==null||key==null||key.getClass()!=recipeType)){throw failure();}}
            }else if(value instanceof java.util.Set<?>){
                if(type!=java.util.HashSet.class&&type!=Collections.emptySet().getClass()){throw failure();}
                java.util.Set<?> set=(java.util.Set<?>)value;if(set.size()>16){throw failure();}keys=set.toArray();values=keys.clone();
            }else{
                if(type!=ArrayList.class&&type!=Arrays.asList().getClass()&&type!=Collections.emptyList().getClass()){throw failure();}
                List<?> list=(List<?>)value;if(list.size()>16){throw failure();}keys=null;values=list.toArray();
            }
        }
        boolean unchanged(){
            if(original instanceof java.util.Set<?>){
                java.util.Set<?> set=(java.util.Set<?>)original;if(set.size()!=values.length){return false;}
                for(Object entry:set){boolean found=false;for(Object value:values){if(entry==value){found=true;break;}}if(!found){return false;}}return true;
            }
            if(keys==null){List<?> list=(List<?>)original;if(list.size()!=values.length){return false;}for(int i=0;i<values.length;i++){if(list.get(i)!=values[i]){return false;}}return true;}
            Map<?,?> map=(Map<?,?>)original;if(map.size()!=keys.length){return false;}int count=0;
            for(Map.Entry<?,?> entry:map.entrySet()){boolean found=false;for(int i=0;i<keys.length;i++){if(entry.getKey()==keys[i]&&entry.getValue()==values[i]){found=true;break;}}if(!found){return false;}count++;}return count==keys.length;
        }
    }
    private static Field field(Class<?> type,String name)throws Exception {
        Field field=type.getDeclaredField(name);if(Modifier.isStatic(field.getModifiers())){throw failure();}field.setAccessible(true);return field;
    }
    private static Object read(Object owner,String name)throws Exception {return field(owner.getClass(),name).get(owner);}
    private static Object invoke(Object owner,String name,Class<?>[] types,Object... args)throws Exception {return owner.getClass().getMethod(name,types).invoke(owner,args);}
}
