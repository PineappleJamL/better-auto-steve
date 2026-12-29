package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** 原生调用次序、正式计划保持、晚变拒绝与未知不重发。 */
public final class DevFluidTreeChoiceActionTest {
    private static int checks;
    private DevFluidTreeChoiceActionTest() { }
    public static void main(String[] args)throws Exception {
        Fake access=new Fake();DevFluidTreeChoiceAction action=new DevFluidTreeChoiceAction();action.run(access,()->{});
        check(access.copies==1&&access.replaces==1&&access.rebuilds==1,"合法原生候选恰一次copy/replace/rebuild");
        reject(action,access,()->{});check(access.copies==1&&access.replaces==1,"完成不再重发");
        for(int phase=1;phase<=7;phase++){
            final int stop=phase;final int[] calls={0};access=new Fake();action=new DevFluidTreeChoiceAction();
            reject(action,access,()->{if(++calls[0]==stop){throw new IllegalStateException("会话晚变");}});
            check(access.replaces<=(phase>=5?1:0),"同屏/server/epoch/host晚变不会越过下一次写");
        }
        for(int phase=1;phase<=5;phase++){
            access=new Fake();access.verifyFailure=phase;action=new DevFluidTreeChoiceAction();reject(action,access,()->{});
            check(access.replaces<=(phase>=4?1:0),"候选/直接字段晚变先拒绝");
            if(access.copies>0){int copies=access.copies;reject(action,access,()->{});check(access.copies==copies,"copy后未知不重发");}
        }
        for(String operation:new String[]{"copy","replace","rebuild","post-capture"}){
            access=new Fake();access.failure=operation;action=new DevFluidTreeChoiceAction();reject(action,access,()->{});
            int copies=access.copies,replaces=access.replaces,rebuilds=access.rebuilds;
            reject(action,access,()->{});check(access.copies==copies&&access.replaces==replaces&&access.rebuilds==rebuilds,"原生异常绝不自动重发："+operation);
        }
        for(int invalid=1;invalid<=9;invalid++){
            access=new Fake();access.invalid=invalid;action=new DevFluidTreeChoiceAction();reject(action,access,()->{});
            check(access.replaces==0,"原树数量/路线/组根/流体不符零replace");
        }
        access=new Fake();access.postWrong=true;action=new DevFluidTreeChoiceAction();reject(action,access,()->{});
        check(access.replaces==1,"copyWithPerm静默旧copy由正式capture拒绝且不循环");
        host();
        layout();
        activeLayout();
        diagnostics();
        System.out.println("DevFluidTreeChoiceActionTest: "+checks+" checks");
    }
    private static void diagnostics()throws Exception {
        for(String stage:new String[]{"authority","freeze","plan-before","candidate","copy","replace","rebuild","plan-after"}){
            Fake access=new Fake();
            if("plan-before".equals(stage)){access.invalid=4;}
            else if("candidate".equals(stage)){access.verifyFailure=1;}
            else if("plan-after".equals(stage)){access.postWrong=true;}
            else{access.failure=stage;}
            try{new DevFluidTreeChoiceAction().run(access,()->{if("authority".equals(stage)){throw new IllegalStateException("host changed");}});throw new AssertionError("阶段应拒绝");}
            catch(IllegalStateException expected){
                check(expected.getMessage().contains("["+stage+"]"),"开发日志区分确切拒绝阶段");
                check(expected.getMessage().contains("nativeCopyAttempted="+(access.copies>0)),"诊断如实保留copy是否已尝试");
            }
        }
    }
    private static void activeLayout()throws Exception {
        GridPanel panel=new GridPanel();GridScreen screen=new GridScreen(panel.storage.namespaces.get(0));
        check(panel.getGrid()!=panel.storage.getActiveGrid(),"复现BookmarkPanel构造器的独立空显示占位");
        Object actual=DevFluidTreeChoiceAction.activeFields(panel,screen,GridPanel.class,GridStorage.class,Grid.class,GridScreen.class);
        check(actual==screen.grid,"已打开原树绑定真实namespace，显示面板尚未update也必须认证");
        check(panel.getGrid()!=actual,"认证不偷偷调用update或写显示缓存");
        for(int replacement=0;replacement<3;replacement++){
            GridPanel original=new GridPanel();GridScreen tree=new GridScreen(original.storage.namespaces.get(0));
            DevFluidTreeChoiceAction.NativeSource binding=new DevFluidTreeChoiceAction.NativeSource(original,tree,GridPanel.class,GridStorage.class,Grid.class,GridScreen.class);
            check(binding.require(original)==tree.grid,"生产来源绑定通过同对象复核");
            if(replacement==0){GridStorage moved=new GridStorage();moved.namespaces.set(0,tree.grid);original.storage=moved;}
            else if(replacement==1){original.storage.namespaces=new java.util.ArrayList<Grid>(Collections.singletonList(tree.grid));}
            else{original.storage.namespaces.add(tree.grid);original.storage.activeNamespaceIndex=1;}
            try{binding.require(original);throw new AssertionError("换storage/list/index即使同grid也不能继承来源");}catch(IllegalStateException expected){checks++;}
        }
        panel.storage.namespaces.add(new Grid());panel.storage.activeNamespaceIndex=1;
        GridScreen next=new GridScreen(panel.storage.namespaces.get(1));
        check(active(panel,next)==next.grid,"第二namespace依索引与原树认证");
        rejectedActive(panel,screen);
        for(int mutation=0;mutation<7;mutation++){
            final GridPanel changed=new GridPanel();final GridScreen original=new GridScreen(changed.storage.namespaces.get(0));
            switch(mutation){
                case 0:changed.storage.activeNamespaceIndex=-1;break;
                case 1:changed.storage.activeNamespaceIndex=1;break;
                case 2:changed.storage.namespaces.set(0,null);break;
                case 3:changed.storage=null;break;
                case 4:changed.storage.onGet=()->changed.storage.namespaces.set(0,new Grid());break;
                case 5:changed.storage.onGet=()->changed.storage=new GridStorage();break;
                default:changed.storage.onGet=()->changed.storage.activeNamespaceIndex=1;break;
            }
            rejectedActive(changed,original);
        }
        try{DevFluidTreeChoiceAction.activeFields(new Object(),screen,GridPanel.class,GridStorage.class,Grid.class,GridScreen.class);throw new AssertionError("unknown panel");}
        catch(IllegalStateException expected){checks++;}
        try{DevFluidTreeChoiceAction.activeFields(panel,new Object(),GridPanel.class,GridStorage.class,Grid.class,GridScreen.class);throw new AssertionError("unknown tree");}
        catch(IllegalStateException expected){checks++;}
    }
    private static Object active(GridPanel panel,GridScreen screen)throws Exception {
        return DevFluidTreeChoiceAction.activeFields(panel,screen,GridPanel.class,GridStorage.class,Grid.class,GridScreen.class);
    }
    private static void rejectedActive(GridPanel panel,GridScreen screen)throws Exception {
        try{active(panel,screen);throw new AssertionError("storage/namespace/tree不一致应拒绝");}catch(IllegalStateException expected){checks++;}
    }
    public static final class Grid { }
    public static final class GridStorage {
        protected java.util.List<Grid> namespaces=new java.util.ArrayList<Grid>(Collections.singletonList(new Grid()));
        protected int activeNamespaceIndex;
        Runnable onGet;
        public Grid getActiveGrid(){Grid result=namespaces.get(activeNamespaceIndex);if(onGet!=null){onGet.run();}return result;}
    }
    public static final class GridPanel {
        protected GridStorage storage=new GridStorage();private final Grid grid=new Grid();
        public Grid getGrid(){return grid;}
    }
    public static final class GridScreen {private final Grid grid;GridScreen(Grid grid){this.grid=grid;}}
    private static void layout()throws Exception {
        LayoutGroup group=new LayoutGroup();LayoutChain chain=group.crafting;
        DevFluidTreeChoiceAction.requireCrafting(group.crafting,LayoutChain.class);checks++;
        for(Object wrong:new Object[]{null,Boolean.TRUE,new Object()}){
            try{DevFluidTreeChoiceAction.requireCrafting(wrong,LayoutChain.class);throw new AssertionError("crafting不是boolean或unknown");}
            catch(IllegalStateException expected){checks++;}
        }
        for(int mutation=0;mutation<8;mutation++){
            chain=new LayoutChain();LayoutRecipe recipe=new LayoutRecipe();LayoutChainItem item=new LayoutChainItem();
            chain.calculatedItems.put(0,item);chain.itemToRecipe.put(0,recipe);chain.recipeToItems.put(recipe,new java.util.ArrayList<Integer>(Collections.singletonList(0)));
            chain.outputRecipes.add(recipe);chain.recipeRelations.put(recipe,new java.util.HashSet<LayoutRecipe>());
            DevFluidTreeChoiceAction.CacheGuard guard=new DevFluidTreeChoiceAction.CacheGuard(chain,LayoutChain.class,LayoutChainItem.class,LayoutBookmark.class,LayoutRecipe.class,Void.class);
            guard.require();checks++;
            switch(mutation){
                case 0:chain.calculatedItems.clear();break;
                case 1:item.realMultiplier++;break;
                case 2:chain.itemToRecipe.put(0,new LayoutRecipe());break;
                case 3:chain.recipeToItems.get(recipe).add(1);break;
                case 4:chain.outputRecipes.clear();break;
                case 5:chain.recipeRelations.get(recipe).add(new LayoutRecipe());break;
                case 6:recipe.handlerName="changed";break;
                default:item.item.multiplier++;break;
            }
            try{guard.require();throw new AssertionError("精确链字段/容器内容晚变应拒绝");}catch(IllegalStateException expected){checks++;}
        }
        chain=new LayoutChain();chain.calculatedItems.put(0,new Object());
        try{new DevFluidTreeChoiceAction.CacheGuard(chain,LayoutChain.class,LayoutChainItem.class,LayoutBookmark.class,LayoutRecipe.class,Void.class);throw new AssertionError("unknown不能跳过");}
        catch(IllegalStateException expected){checks++;}
    }
    static final class LayoutGroup {LayoutChain crafting=new LayoutChain();}
    static final class LayoutChain {
        final Map<Integer,Object> calculatedItems=new HashMap<Integer,Object>();
        final Map<Integer,LayoutRecipe> itemToRecipe=new HashMap<Integer,LayoutRecipe>();
        final Map<LayoutRecipe,java.util.List<Integer>> recipeToItems=new HashMap<LayoutRecipe,java.util.List<Integer>>();
        final java.util.Set<LayoutRecipe> outputRecipes=new java.util.HashSet<LayoutRecipe>(),recipeInMiddle=new java.util.HashSet<LayoutRecipe>();
        final Map<LayoutRecipe,java.util.Set<LayoutRecipe>> recipeRelations=new HashMap<LayoutRecipe,java.util.Set<LayoutRecipe>>();
    }
    static final class LayoutChainItem {private final LayoutBookmark item=new LayoutBookmark();private long realMultiplier=1,shiftAmount,calculatedMultiplier=1;}
    static final class LayoutBookmark {long multiplier=1;}
    static final class LayoutRecipe {private String handlerName="gt.recipe.mixer";private final java.util.List<Integer> ingredients=new java.util.ArrayList<Integer>();}
    private static void host(){
        Map<String,Object> host=new HashMap<String,Object>(),state=new HashMap<String,Object>();
        host.put("hostState","READY");host.put("savedTaskPresent",false);host.put("configuredStartPending",false);host.put("runtime",state);
        state.put("phase","IDLE");state.put("receiptCount",0);state.put("workbenchReceiptCount",0);DevFluidTreeChoiceAction.requireHost(host);checks++;
        state.put("phase","PAUSED");DevFluidTreeChoiceAction.requireHost(host);checks++;
        for(String key:new String[]{"savedTaskPresent","configuredStartPending","configurationToken","hostState"}){
            Object old=host.put(key,"wrong");try{DevFluidTreeChoiceAction.requireHost(host);throw new AssertionError(key);}catch(IllegalStateException expected){checks++;}host.put(key,old);
        }
        for(String key:new String[]{"phase","taskId","pendingActionId","receiptCount","workbenchReceiptCount"}){
            Object old=state.put(key,"wrong");try{DevFluidTreeChoiceAction.requireHost(host);throw new AssertionError(key);}catch(IllegalStateException expected){checks++;}state.put(key,old);
        }
    }
    private static void reject(DevFluidTreeChoiceAction action,Fake access,DevFluidTreeChoiceAction.Scope scope)throws Exception {
        try{action.run(access,scope);throw new AssertionError("应拒绝");}catch(IllegalStateException expected){checks++;}
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    static ExecutionPlan plan(boolean changed,int invalid){
        ExecutionPlan.Node node=new ExecutionPlan.Node(invalid==1?1:0,invalid==2?"{\"handlerName\":\"other\"}":"{\"handlerName\":\"gt.recipe.mixer\"}",
                invalid==3?"other":"23:gregtech:gt.metaitem.02:32559:null",invalid==4?1:2,invalid==5?3:2,
                Collections.singletonMap(invalid==6?"other":changed?DevFluidTreeChoiceAction.GT:DevFluidTreeChoiceAction.PAM,invalid==7?2L:1L),
                invalid==8?Collections.singletonMap("return",1L):Collections.<String,Long>emptyMap(),
                Collections.singletonMap("5:water:null",invalid==9?999L:1000L),Collections.<Integer>emptyList(),true);
        return ExecutionPlan.compile("fluid-tree-choice",Collections.singletonList(node),Collections.singletonList(node.id));
    }
    static final class Fake implements DevFluidTreeChoiceAction.Access {
        int copies,replaces,rebuilds,verifies,verifyFailure,invalid;boolean changed,postWrong;String failure="";
        public Object freeze(){fail("freeze");return this;}
        public ExecutionPlan capture(){if(changed&&failure.equals("post-capture")){throw new IllegalStateException("capture未知");}return plan(changed&&!postWrong,invalid);}
        public Object copy(Object frozen){copies++;fail("copy");return new Object();}
        public void verify(Object frozen,Object replacement,boolean replaced){if(++verifies==verifyFailure){throw new IllegalStateException("原生对象晚变");}}
        public void replace(Object frozen,Object replacement){replaces++;changed=true;fail("replace");}
        public void rebuild(){rebuilds++;fail("rebuild");}
        private void fail(String operation){if(failure.equals(operation)){throw new IllegalStateException("原生结果未知");}}
    }
}
