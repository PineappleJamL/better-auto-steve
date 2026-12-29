package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 完整多炉树逐节点捕获；配置资格不查询真实机器或扩大旧单炉入口。 */
public final class NeiFurnaceLogisticsSelectionTest {
    private static int checks;
    private NeiFurnaceLogisticsSelectionTest() { }
    public static void main(String[] args)throws Exception {
        Fixture f=new Fixture();List<FurnaceSelection> selected=f.capture("chain-snapshot");
        check(selected.size()==2,"两个实际炉节点都保留");FurnaceSelection a=selected.get(0),b=selected.get(1);
        check(a.plan==b.plan&&a.plan.steps.size()==2,"每个资格共享完整同一计划，不截子树");
        check(a.nodeId==1&&b.nodeId==0&&b.plan.roots.equals(Collections.singletonList(0)),"拓扑次序与原始node/root身份保留");
        check(a.plan.steps.get(1).node.dependencies.equals(Collections.singletonList(1)),"完整父节点依赖保留");
        check(a.target==3&&a.outputPerRun==2&&a.runs==2&&a.surplus==1,"上游真实目标产率份数余量保留");
        check(b.target==3&&b.outputPerRun==1&&b.runs==3&&b.input.equals("ingot"),"下游完整输入与输出数量");
        check(a.input.equals("ore")&&a.output.equals("ingot")&&b.output.equals("final"),"原生树原料与产物路线");
        check(a.snapshotId.equals("chain-snapshot")&&b.snapshotId.equals("chain-snapshot"),"同快照重验");
        List<FurnaceSelection> again=f.capture("chain-snapshot");
        check(again.get(0).plan!=a.plan&&again.get(0).recipeKey.equals(a.recipeKey),"重验重读完整树不复用旧计划");
        immutable(()->selected.clear());immutable(()->a.plan.steps.clear());immutable(()->a.plan.roots.clear());
        immutable(()->a.inputsPerRun.clear());immutable(()->b.plan.steps.get(1).node.dependencies.clear());
        reject(()->f.adapter.captureFurnaceSelectionFields(f.screen,"legacy"),"旧single selection不扩多节点");
        reject(()->f.adapter.captureFurnacePreviewFields(f.screen),"旧preview不扩多节点");
        reject(()->f.adapter.captureFields(f.screen,"old"),"旧工作台不接受炉树");
        reject(()->FurnaceSelection.fromCapturedPlan(a.plan),"旧factory不截完整多炉计划");
        reject(()->f.adapter.captureFurnaceSelections(f.screen),"public新入口仍只真实NEI screen");
        reject(()->f.adapter.captureFurnaceSelections(null,"snapshot"),"public新入口拒nullscreen");
        Fixture multi=new Fixture();multi.addRoot();List<FurnaceSelection> roots=multi.capture("roots");
        check(roots.size()==3&&roots.get(0).plan==roots.get(2).plan&&roots.get(0).plan.roots.equals(Arrays.asList(0,3)),"完整多个根不截断");
        NeiFurnacePreviewTest.Fixture single=new NeiFurnacePreviewTest.Fixture(1,1);
        List<FurnaceSelection> singleList=single.adapter.captureFurnaceSelectionsFields(single.screen,"single");
        check(singleList.size()==1&&singleList.get(0).plan.steps.size()==1,"新完整入口也保留正常单炉树");
        check(!single.adapter.captureFurnaceSelectionsFields(single.screen).get(0).snapshotId.equals(singleList.get(0).snapshotId),"默认捕获分配新快照");
        for(int kind=0;kind<27;kind++) {
            Fixture bad=new Fixture();
            switch(kind) {
                case 0:bad.recipeA.put("handlerName","codechicken.nei.recipe.ShapedRecipeHandler");break;
                case 1:bad.recipeB.put("handlerName","codechicken.nei.recipe.FurnaceRecipeHandler$Other");break;
                case 2:bad.math.put("recipeIngredients",Arrays.asList(bad.raw,bad.midInput,bad.item("extra",1,bad.recipeA)));break;
                case 3:bad.math.put("recipeResults",Collections.singletonList(bad.resultB));break;
                case 4:bad.raw.put("container",true);break;
                case 5:bad.raw.put("fluid",true);break;
                case 6:((NeiFurnacePreviewTest.SrgStack)bad.raw.get("itemStack")).field_77990_d=new Object();break;
                case 7:bad.raw.put("chance",9999L);break;
                case 8:bad.raw.put("factor",2L);break;
                case 9:bad.recipeB.put("key","recipe-a");break;
                case 10:bad.middle.put("requestedAmount",2L);bad.middle.put("producedAmount",2L);break;
                case 11:bad.ui.put("useInventorySnapshot",true);break;
                case 12:bad.math.put("initialItems",Collections.singletonList(bad.raw));break;
                case 13:bad.math.put("recipeResults",Arrays.asList(bad.resultA,bad.resultB,bad.item("extra-result",1,bad.recipeB)));break;
                case 14:bad.math.put("recipeIngredients",Arrays.asList(bad.raw,bad.midInput,bad.item("unrelated",1,recipe("extra-key"))));break;
                case 15:Map<String,Object> orphan=node(bad.raw,null,2,2);bad.items.add(orphan);bad.parents.put(orphan,bad.middle);break;
                case 16:bad.children.put(new Object(),Collections.singletonList(bad.leaf));break;
                case 17:bad.parents.put(new Object(),bad.root);break;
                case 18:bad.children.put(bad.root,Arrays.asList(bad.middle,bad.middle));break;
                case 19:bad.math.put("items",new UnknownList(bad.items));break;
                case 20:bad.middle.put("prefItem",null);break;
                case 21:bad.recipeA.put("ingredients",Arrays.asList(new NeiFurnacePreviewTest.SrgStack(),new NeiFurnacePreviewTest.SrgStack()));break;
                case 22:bad.recipeA.put("ingredients",Collections.emptyList());break;
                case 23:bad.raw.put("foreign",true);break;
                case 24:bad.middle.put("containerAmount",1L);break;
                case 25:while(bad.items.size()<=512){bad.items.add(node(bad.raw,null,1,1));}break;
                case 26:bad.math.put("rootSlots",Arrays.asList(bad.root,bad.root));break;
                default:throw new AssertionError();
            }
            reject(()->bad.capture("bad"),"拒残缺/额外材料或未知handler："+kind);
        }
        Fixture probe=new Fixture();probe.capture("probe");
        for(int kind=0;kind<11;kind++) {
            Fixture late=new Fixture();late.access.at=probe.access.fluidCalls;
            switch(kind) {
                case 0:late.access.late=()->late.middle.put("requestedAmount",4L);break;
                case 1:late.access.late=()->late.children.get(late.root).clear();break;
                case 2:late.access.late=()->late.recipeA.put("handlerName","late-handler");break;
                case 3:late.access.late=()->((NeiFurnacePreviewTest.SrgStack)late.raw.get("itemStack")).field_77994_a++;break;
                case 4:late.access.late=()->((NeiFurnacePreviewTest.SrgStack)late.recipeA.get("result")).field_77990_d=new Object();break;
                case 5:late.access.late=()->late.math.put("rootSlots",Collections.singletonList(late.middle));break;
                case 6:late.access.late=()->late.parents.put(late.middle,late.leaf);break;
                case 7:late.access.late=()->late.math.put("recipeIngredients",Collections.singletonList(late.raw));break;
                case 8:late.access.late=()->rawField(late.raw.get("itemStack"),"field_151002_e",new Object());break;
                case 9:late.access.late=()->delegateField(late.resultA.get("itemStack"),"referant",new Object());break;
                case 10:late.access.late=()->delegateField(late.resultA.get("itemStack"),"name","late-name");break;
                default:throw new AssertionError();
            }
            reject(()->late.capture("late"),"末callback整树/rawguard拒："+kind);
        }
        Fixture newQuantity=new Fixture();newQuantity.root.put("requestedAmount",4L);newQuantity.root.put("producedAmount",4L);newQuantity.root.put("multiplier",4L);
        newQuantity.middle.put("requestedAmount",4L);newQuantity.middle.put("producedAmount",4L);
        List<FurnaceSelection> changed=newQuantity.capture("chain-snapshot");
        check(changed.get(1).target==4&&changed.get(0).target==4&&changed.get(0).surplus==0,"同snapshotID仍保留当前完整变化供外层对比");
        reject(()->new Fixture().capture(""),"快照空拒绝");reject(()->new Fixture().capture(null),"快照null拒绝");
        reject(()->FurnaceSelection.fromCapturedNode(a.plan,99),"逐nodefactory不接受计划外node");
        System.out.println("NeiFurnaceLogisticsSelectionTest: "+checks+" checks passed");
    }
    static final class Fixture {
        final Fake access=new Fake();final NeiPlanAdapter adapter=new NeiPlanAdapter(access);
        final Map<String,Object> recipeA=recipe("recipe-a"),recipeB=recipe("recipe-b");
        final Map<String,Object> raw=item("ore",1,recipeA),midInput=item("ingot",1,recipeB),resultA=item("ingot",2,recipeA),resultB=item("final",1,recipeB);
        final Map<String,Object> root=node(resultB,resultB,3,3),middle=node(midInput,resultA,3,2),leaf=node(raw,null,2,2);
        final List<Object> items=new ArrayList<Object>(Arrays.asList(root,middle,leaf));
        final Map<Object,List<Object>> children=new IdentityHashMap<Object,List<Object>>();final Map<Object,Object> parents=new IdentityHashMap<Object,Object>();
        final Map<String,Object> ui=map("useInventorySnapshot",false),math,screen;
        Fixture(){children.put(root,new ArrayList<Object>(Collections.singletonList(middle)));children.put(middle,new ArrayList<Object>(Collections.singletonList(leaf)));parents.put(middle,root);parents.put(leaf,middle);
            math=map("items",items,"rootSlots",Collections.singletonList(root),"childrenOf",children,"parentOf",parents,"initialItems",Collections.emptyList(),"recipeIngredients",new ArrayList<Object>(Arrays.asList(raw,midInput)),"recipeResults",new ArrayList<Object>(Arrays.asList(resultA,resultB)));screen=map("math",math,"uiState",ui);}
        Map<String,Object> item(String identity,long factor,Map<String,Object> recipe){return map("identity",identity,"recipeId",recipe,"factor",factor,"chance",10000L,"fluidCellAmount",1,"container",false,"fluid",false,"foreign",false,"itemStack",new NeiFurnacePreviewTest.SrgStack());}
        List<FurnaceSelection> capture(String snapshot)throws ReflectiveOperationException {
            try{Method method=NeiPlanAdapter.class.getDeclaredMethod("captureFurnaceSelectionsFields",Object.class,String.class);Object value=method.invoke(adapter,screen,snapshot);List<FurnaceSelection> result=new ArrayList<FurnaceSelection>();for(Object row:(List<?>)value){result.add((FurnaceSelection)row);}return view(value,result);}
            catch(NoSuchMethodException missing){throw new AssertionError("缺少完整多炉物流选择入口，不能截成单根",missing);}
            catch(InvocationTargetException wrapped){Throwable error=wrapped.getCause();if(error instanceof ReflectiveOperationException){throw (ReflectiveOperationException)error;}if(error instanceof RuntimeException){throw (RuntimeException)error;}if(error instanceof Error){throw (Error)error;}throw new AssertionError(error);}
        }
        @SuppressWarnings("unchecked") private static List<FurnaceSelection> view(Object original,List<FurnaceSelection> checked){if(((List<?>)original).size()!=checked.size()){throw new AssertionError();}return (List<FurnaceSelection>)original;}
        @SuppressWarnings("unchecked") void addRoot(){Map<String,Object> recipe=recipe("recipe-c"),rawC=item("other",1,recipe),resultC=item("third",1,recipe);Map<String,Object> rootC=node(resultC,resultC,1,1),leafC=node(rawC,null,1,1);items.add(rootC);items.add(leafC);children.put(rootC,new ArrayList<Object>(Collections.singletonList(leafC)));parents.put(leafC,rootC);math.put("rootSlots",Arrays.asList(root,rootC));((List<Object>)math.get("recipeIngredients")).add(rawC);((List<Object>)math.get("recipeResults")).add(resultC);}
    }
    private static final class Fake implements NeiPlanAdapter.Access {
        final NeiFurnacePreviewTest.Fake base=new NeiFurnacePreviewTest.Fake();int fluidCalls,at;Runnable late;
        public Object field(Object owner,String name)throws ReflectiveOperationException{return base.field(owner,name);}
        public Object call(Object owner,String name,Object...arguments)throws ReflectiveOperationException{return base.call(owner,name,arguments);}
        public Map<String,Object> stack(Object bookmark)throws ReflectiveOperationException{return base.stack(bookmark);}
        public boolean fluid(Object bookmark)throws ReflectiveOperationException{boolean result=base.fluid(bookmark);if(++fluidCalls==at&&late!=null){late.run();}return result;}
        public boolean rawHasContainer(Object bookmark)throws ReflectiveOperationException{return base.rawHasContainer(bookmark);}
        public Object itemStack(Object bookmark)throws ReflectiveOperationException{return base.itemStack(bookmark);}
        public NeiPlanAdapter.RawStack rawStack(Object stack)throws ReflectiveOperationException{return base.rawStack(stack);}
    }
    private static Map<String,Object> recipe(String key){NeiFurnacePreviewTest.SrgStack result=new NeiFurnacePreviewTest.SrgStack();result.field_77994_a=0;return map("key",key,"handlerName","codechicken.nei.recipe.FurnaceRecipeHandler","ingredients",Collections.singletonList(new NeiFurnacePreviewTest.SrgStack()),"result",result);}
    private static Map<String,Object> node(Object input,Object preferred,long requested,long runs){return map("ingrItem",input,"prefItem",preferred,"requestedAmount",requested,"producedAmount",requested,"containerAmount",0L,"ingeritRequestedAmount",0L,"isFluidDisplay",false,"isContainerItem",false,"multiplier",runs);}
    private static Map<String,Object> map(Object...pairs){Map<String,Object> value=new LinkedHashMap<String,Object>();for(int i=0;i<pairs.length;i+=2){value.put((String)pairs[i],pairs[i+1]);}return value;}
    private static void rawField(Object owner,String name,Object value){try{java.lang.reflect.Field field=owner.getClass().getDeclaredField(name);field.setAccessible(true);field.set(owner,value);}catch(ReflectiveOperationException error){throw new AssertionError(error);}}
    private static void delegateField(Object stack,String name,Object value){try{java.lang.reflect.Field field=stack.getClass().getDeclaredField("delegate");field.setAccessible(true);rawField(field.get(stack),name,value);}catch(ReflectiveOperationException error){throw new AssertionError(error);}}
    private static final class UnknownList extends ArrayList<Object>{private static final long serialVersionUID=1L;UnknownList(List<?> list){super(list);}}
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {checks++;try{action.run();}catch(ReflectiveOperationException|IllegalArgumentException expected){return;}throw new AssertionError(message);}
    private static void immutable(Action action)throws Exception {checks++;try{action.run();}catch(UnsupportedOperationException expected){return;}throw new AssertionError("完整资格集合可变");}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
