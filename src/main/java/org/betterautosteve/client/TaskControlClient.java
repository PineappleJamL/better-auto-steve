package org.betterautosteve.client;

import cpw.mods.fml.common.gameevent.TickEvent;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRecipeConfiguration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraftforge.client.event.GuiScreenEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** 当前树直接开始或暂停；范围和阻塞原因留在树中，不创建任务菜单。 */
final class TaskControlClient {
    private static final Logger PREVIEW_LOG=LogManager.getLogger("betterautosteve");
    interface TreeAccess { ExecutionPlan capture(Object screen,String snapshotId)throws ReflectiveOperationException; }
    interface SnapshotAccess { RecipeTreeSnapshot capture(Object screen,String snapshotId)throws ReflectiveOperationException; }
    interface CraftCapture { NeiPlanAdapter.RouteSelections capture(Object screen,String snapshotId)throws ReflectiveOperationException; }
    private static final String WORKBENCH_SCOPE="当前认证：串行工作台链，无返还";
    private static final String START_LABEL="开始自动任务";
    private static final String CATALYST_BINDING_REQUIRED="请在配置中添加并保存「绑定催化剂」节点";
    private static final String NO_SAVED_PLAN="没有已保存任务计划";
    private final TaskRuntimeHost host;
    private final ConfigurationClient.NativeUi ui;
    private final BooleanSupplier cameraClosed;
    private final TreeAccess trees;
    private SnapshotAccess snapshots;
    private CraftCapture craftCapture;
    private final ConfigurationKeys keys;
    private StationBindings saved;
    private String savedFile="",notice="配置完成后开始；已有材料优先",pending;
    private Object entryScreen,entryButton;
    private ExecutionPlan treePlan;
    private RecipeTreeSnapshot previewSnapshot;
    private ConfigurationClient.TreeSavedLoadGate savedReadGate;
    private boolean waitingForSavedRead;
    private ConfigurationClient.TreeSavedLoadGate previewGate=new ConfigurationClient.TreeSavedLoadGate();
    private boolean displayedSerialStop;
    private String treeFailure="";
    private long submitted;
    private List<Object> pendingContext;
    private boolean pendingNotice;
    private int refresh;
    private String entryReason="";
    private List<String> entryHint=Collections.emptyList();
    private java.lang.reflect.Field nativeStatsMenuVisible;
    private Object nativeStatsMenu;
    private Map<String,Object> expectedRecovery=Collections.emptyMap();
    private PendingHandoff startHandoff;
    private java.util.concurrent.Future<SerialRoute> serialLoading;
    private ExecutionPlan serialPlan;
    private String serialTreeScope;
    private String savedTreeScope;
    private SerialRoute serialRoute;
    private String serialContext="",serialError="";
    private String previousHostState="";
    private List<Object> displayedContext;
    private Object lastStartedTree;
    private List<Object> lastStartedContext;
    private String lastStartedScope;
    private ExecutionPlan lastStartedPlan;

    void setSnapshotCapture(SnapshotAccess capture){snapshots=capture;}
    void setSavedReadGate(ConfigurationClient.TreeSavedLoadGate gate){savedReadGate=gate;}
    void setCraftCapture(CraftCapture capture){craftCapture=capture;}
    Object reviewSource(){
        Map<String,Object> state=host.snapshot();
        // 原树只保留在同一世界代次，换世界不能显示旧容器或旧配置入口。
        return lastStartedContext!=null&&lastStartedContext.equals(handoffContext(state))?lastStartedTree:null;
    }
    ExecutionPlan reviewPlan(String scope){
        return scope!=null&&scope.equals(lastStartedScope)&&reviewSource()!=null?lastStartedPlan:null;
    }

    TaskControlClient(TaskRuntimeHost host,ConfigurationClient.NativeUi ui,BooleanSupplier cameraClosed,TreeAccess trees){
        this.host=host;this.ui=ui;this.cameraClosed=cameraClosed;this.trees=trees;
        keys=new ConfigurationKeys(new ConfigurationKeys.Access(){
            public int code(ConfigurationKeys.Action action){return action==ConfigurationKeys.Action.CONFIGURE?ui.code(ui.task):0;}
            public int takePresses(ConfigurationKeys.Action action){return action==ConfigurationKeys.Action.CONFIGURE?ui.takePresses(ui.task):0;}
            public boolean down(ConfigurationKeys.Action action){return action==ConfigurationKeys.Action.CONFIGURE&&ui.down(ui.task);}
        });
    }
    /** 只有持久保存或严格加载成功后发布；未完成编辑不影响启动候选。 */
    void rememberSaved(StationBindings value,String file){
        rememberSaved(value,file,null);
    }
    void rememberSaved(StationBindings value,String file,String treeScope){
        String nextFile=file==null?"":file,nextScope=value==null?null:treeScope;
        if(saved!=value||!java.util.Objects.equals(savedFile,nextFile)||!java.util.Objects.equals(savedTreeScope,nextScope)){
            clearPreview();
        }
        saved=value;savedFile=nextFile;savedTreeScope=nextScope;
    }
    private void clearPreview(){
        previewGate.reset();treePlan=null;previewSnapshot=null;
        serialPlan=null;serialTreeScope=null;serialRoute=null;serialLoading=null;serialError="";serialContext="";
    }
    StationBindings savedForConfiguration(RecipeTreeSnapshot snapshot,String treeScope){
        return saved!=null&&treeScope!=null&&treeScope.equals(savedTreeScope)
                &&snapshot.matchesConfigurationTree(saved.plan)?saved:null;
    }
    void refreshPreview(Map<String,Object> state)throws ReflectiveOperationException {
        waitingForSavedRead=false;
        previewGate.observeContext(state);
        if(!ConfigurationClient.TreeSavedLoadGate.ready(state)){treePlan=null;previewSnapshot=null;treeFailure=hostReadinessReason(state);return;}
        Object math=ConfigurationClient.NativeUi.field(entryScreen.getClass(),"math").get(entryScreen);
        Object items=math==null?null:ConfigurationClient.NativeUi.field(math.getClass(),"items").get(math);
        if(items==null){treePlan=null;previewSnapshot=null;treeFailure="当前合成树尚未就绪";previewGate=new ConfigurationClient.TreeSavedLoadGate();return;}
        // 同一树的后台配置读取将决定预览路线。避免先按空配置解析，随即丢弃结果重做。
        if(savedReadGate!=null&&savedReadGate.current(entryScreen,math,items,state)&&!runningTask(state)
                &&!Boolean.TRUE.equals(state.get("serialRouteRunning"))){
            // 只有串行路线的树没有站点保存记录，换树时也必须丢弃旧步骤和读盘回调。
            waitingForSavedRead=true;clearPreview();
            treeFailure="正在读取本树保存配置";return;
        }
        if(!previewGate.begin(entryScreen,math,items,state,System.nanoTime())){return;}
        String previewStage="snapshot";
        boolean savedPlanMatches=false,configurationPlanMatches=false;
        try{
            String snapshotId=saved==null?java.util.UUID.randomUUID().toString():saved.plan.snapshotId;
            if(snapshots==null||runningTask(state)){
                previewStage="direct-capture";
                treePlan=trees.capture(entryScreen,snapshotId);
                previewSnapshot=null;
            }else{
                previewSnapshot=snapshots.capture(entryScreen,snapshotId);
                savedPlanMatches=saved!=null&&!saved.plan.configurationOnly&&previewSnapshot.matches(saved.plan);
                configurationPlanMatches=saved!=null&&saved.plan.configurationOnly
                        &&previewSnapshot.matchesConfigurationPlan(saved.plan);
                treePlan=savedPlanMatches?saved.plan:null;
                tracePreview("snapshot-complete",savedPlanMatches,configurationPlanMatches,"");
                if(treePlan==null&&strictCaptureEligible(saved,configurationPlanMatches)){
                    previewStage="strict-capture";
                    String expectedScope=NeiSupplyCatalog.treeScope(entryScreen);
                    // 预览独立捕获本次九格，不借用配置页的许可。启动前仍重新核验原树。
                    NeiPlanAdapter.RouteSelections routes=craftCapture==null?null:craftCapture.capture(entryScreen,snapshotId);
                    ExecutionPlan verified=routes==null?trees.capture(entryScreen,snapshotId):routes.plan;
                    RecipeTreeSnapshot checked=routes==null?previewSnapshot:previewSnapshot.withVerifiedWorkbenches(routes.workbenches);
                    String snapshotMismatch=checked.configurationTreeMismatch(verified);
                    boolean savedMismatch=saved!=null&&(saved.plan.configurationOnly
                            ?!StationBindings.sameConfigurationTree(saved.plan,verified,checked):!saved.plan.sameTreeAndScope(verified));
                    if(!snapshotMismatch.isEmpty()||savedMismatch){
                        tracePreview(previewStage,false,configurationPlanMatches,
                                "snapshotMismatch="+(snapshotMismatch.isEmpty()?"":snapshotMismatch)
                                        +(savedMismatch?" savedConfigurationMismatch":""));
                        throw new IllegalStateException("当前树无法严格核验已保存配置；未启动任务");
                    }
                    Object currentScreen=ui.screen();
                    Object currentMath=currentScreen==entryScreen?ConfigurationClient.NativeUi.field(entryScreen.getClass(),"math").get(entryScreen):null;
                    Object currentItems=currentMath==math?ConfigurationClient.NativeUi.field(math.getClass(),"items").get(math):null;
                    Map<String,Object> currentState=host.snapshot();
                    if(!previewGate.current(currentScreen,currentMath,currentItems,currentState)
                            ||expectedScope==null||!java.util.Objects.equals(expectedScope,NeiSupplyCatalog.treeScope(entryScreen))){
                        throw new IllegalStateException("严格核验期间当前树、世界或书签组已变化；未启动任务");
                    }
                    if(saved!=null){saved=saved.forCurrentTarget(verified,checked);}
                    treePlan=verified;
                    tracePreview("strict-capture-complete",savedPlanMatches,configurationPlanMatches,"");
                }
                if(treePlan==null){serialPlan=null;serialRoute=null;serialLoading=null;serialError="";}
            }
            treeFailure="";previewGate.completed();
        }catch(ReflectiveOperationException|IllegalArgumentException|IllegalStateException error){
            tracePreview(previewStage,savedPlanMatches,configurationPlanMatches,error.getMessage()==null?error.getClass().getSimpleName():error.getMessage());
            treePlan=null;previewSnapshot=null;treeFailure=treeCaptureFailure(error);previewGate.failed(System.nanoTime());
        }
    }
    private void tracePreview(String stage,boolean savedPlanMatches,boolean configurationPlanMatches,String reason){
        PREVIEW_LOG.info("event=task_preview stage="+stage+" saved="+(saved!=null)
                +" savedConfigurationOnly="+(saved!=null&&saved.plan.configurationOnly)
                +" savedScopePresent="+(savedTreeScope!=null&&!savedTreeScope.isEmpty())
                +" savedPlanMatches="+savedPlanMatches+" configurationPlanMatches="+configurationPlanMatches
                +" treePlanReady="+(treePlan!=null&&!treePlan.configurationOnly)
                +(reason.isEmpty()?"":" reason="+reason.replace('\n',' ')));
    }
    void tick(TickEvent.ClientTickEvent event)throws Exception {
        if(event.phase!=TickEvent.Phase.END){return;}
        Map<String,Object> state=host.snapshot();
        previewGate.observeContext(state);
        String currentHostState=String.valueOf(state.get("hostState"));
        if("READY".equals(currentHostState)&&!previousHostState.isEmpty()&&!"READY".equals(previousHostState)){
            notice="配置入口已恢复；任务保持暂停，点击开始才重新检查物资";
        }
        previousHostState=currentHostState;
        serviceHandoff(state);
        if(saved!=null&&!sameContext(saved,state)){rememberSaved(null,"");}
        Object screen=ui.screen();
        if(entryScreen!=null&&screen!=entryScreen){entryScreen=null;entryButton=null;treePlan=null;previewSnapshot=null;serialPlan=null;serialRoute=null;serialLoading=null;}
        String identity=state.get("episode") instanceof String?state.get("episode")+":"+state.get("playerUuid")+":"+state.get("dimension"):null;
        if(keys.tick(identity,screen!=null)==ConfigurationKeys.Action.CONFIGURE){ui.chat("请打开 NEI 合成树，直接点击顶部“开始自动任务”");}
        String commandNotice=pollCommandResult(state,System.nanoTime());
        if(commandNotice!=null){notice=commandNotice;ui.chat(notice);}
        if(entryScreen!=null&&startHandoff==null&&(++refresh%4==0
                ||waitingForSavedRead&&!savedReadGate.configurationReadPending()
                ||treePlan!=null&&serialLoading!=null&&serialLoading.isDone())){
            refreshPreview(state);
            loadSerialRoute(state);
            prepareEntry();
        }
    }
    private void loadSerialRoute(Map<String,Object> state)throws ReflectiveOperationException {
        if(treePlan==null||!ConfigurationClient.TreeSavedLoadGate.ready(state)){return;}
        String treeScope;
        try{treeScope=NeiSupplyCatalog.treeScope(entryScreen);}
        catch(ReflectiveOperationException unavailable){
            rememberSaved(null,"");serialTreeScope=null;serialPlan=null;serialRoute=null;serialLoading=null;serialError=unavailable.getMessage();return;
        }
        if(saved!=null&&(treeScope==null||!treeScope.equals(savedTreeScope))){
            tracePreview("saved-scope-mismatch",false,false,"currentScopePresent="+(treeScope!=null&&!treeScope.isEmpty()));
            rememberSaved(null,"");
        }
        String context=state.get("worldKey")+"|"+state.get("episode")+"|"+state.get("playerUuid")+"|"+state.get("dimension")+"|"+treeScope;
        if(!context.equals(serialContext)||serialPlan==null||!serialPlan.sameTreeAndScope(treePlan)){
            serialContext=context;serialPlan=treePlan;serialTreeScope=treeScope;serialRoute=null;serialLoading=null;serialError="";
            if(treeScope==null){serialRoute=recipeEntryRoute(null,state);return;}
            try{serialLoading=host.readSerialRoute(treePlan,(String)state.get("worldKey"),(String)state.get("playerUuid"),
                    ((Number)state.get("dimension")).intValue(),treeScope);}
            catch(java.util.concurrent.RejectedExecutionException busy){serialPlan=null;serialError="等待操作路线读取；请稍候";}
        }
        if(serialLoading!=null&&serialLoading.isDone()){
            try{
                serialRoute=recipeEntryRoute(serialLoading.get(),state);
            }
            catch(Exception error){serialError="操作路线读取失败："+String.valueOf(error.getCause()==null?error.getMessage():error.getCause().getMessage());}
            finally{serialLoading=null;}
        }
    }
    static SerialRoute recipeEntryRoute(SerialRoute saved,Map<String,Object> state){
        if(saved!=null&&saved.recipes!=null){return saved;}
        // 新任务不迁移旧固定数量路线，旧文件继续原样留在磁盘。
        return new SerialRoute((String)state.get("worldKey"),(String)state.get("playerUuid"),
                ((Number)state.get("dimension")).intValue(),Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
    }
    boolean init(GuiScreenEvent.InitGuiEvent.Post event){return false;}
    boolean background(GuiScreenEvent.DrawScreenEvent.Pre event){return false;}
    void clearEntry(Object screen,List<?> buttons){
        if(screen!=entryScreen){return;}
        buttons.remove(entryButton);
        entryScreen=null;entryButton=null;treePlan=null;previewSnapshot=null;serialPlan=null;
    }
    void resetEntry(Object screen){
        clearPreview();
        entryScreen=screen;treeFailure="";entryHint=Collections.emptyList();
    }
    void installEntry(GuiScreenEvent.InitGuiEvent.Post event,Object screen,int x,int y,int width,int height)throws ReflectiveOperationException {
        if(!NeiTreeBridge.isTreeScreen(screen)){return;}
        resetEntry(screen);
        nativeStatsMenu=ConfigurationClient.NativeUi.field(screen.getClass(),"statsSectionsMenu").get(screen);
        nativeStatsMenuVisible=ConfigurationClient.NativeUi.field(nativeStatsMenu.getClass(),"visible");
        Map<String,Object> state=host.snapshot();
        refreshPreview(state);
        loadSerialRoute(state);
        entryButton=ui.button(21844,x,y,width,height,startButtonLabel());
        List.class.getMethod("add",Object.class).invoke(event.getClass().getField("buttonList").get(event),entryButton);
        prepareEntry();
    }
    private void prepareEntry()throws ReflectiveOperationException {
        Map<String,Object> state=host.snapshot();expectedRecovery=recovery(state);
        displayedContext=handoffContext(state);
        boolean serialRunning=Boolean.TRUE.equals(state.get("serialRouteRunning"));
        boolean running=serialRunning||serialRoute==null&&runningTask(state);
        entryReason=directReason(saved,treePlan,state,cameraClosed.getAsBoolean(),treeFailure);
        displayedSerialStop=serialRunning;
        if(serialRunning){entryReason=cameraClosed.getAsBoolean()?hostReadinessReason(state):"请先退出配置";}
        if(!serialRunning&&cameraClosed.getAsBoolean()&&treeFailure.isEmpty()){
            if(serialLoading!=null){entryReason="正在读取操作路线";}
            else if(!serialError.isEmpty()){entryReason=serialError;}
            else if(hasConfiguredSerialRoute(serialRoute,saved)){entryReason=serialStartReason(serialRoute,state,saved,treePlan);}
        }
        if(pending!=null||startHandoff!=null){entryReason="正在等待原窗口关闭或上次请求；请勿重复点击";}
        ui.buttonLabel.set(entryButton,running?(serialRunning?"停止本轮":"暂停自动任务"):startButtonLabel());
        ui.buttonEnabled.setBoolean(entryButton,entryReason.isEmpty());
        List<String> targets=previewSnapshot==null?targetLines(treePlan):targetLines(previewSnapshot);
        entryHint=entryTip(targets,entryScope(state,serialRunning,running),entryReason);
    }
    private String entryScope(Map<String,Object> state,boolean serialRunning,boolean running){
        if(treePlan==null||!treeFailure.isEmpty()||!serialError.isEmpty()){return "执行范围：待核验";}
        if(serialLoading!=null||waitingForSavedRead){return "执行范围：读取中";}
        if(serialRoute!=null&&(serialRunning||!running)){
            int recipes=serialRoute.configuredRecipeCount(),steps=serialRoute.nodes.size(),links=serialRoute.supplyLinks.size();
            if(recipes==0&&steps==0&&links==0){return "执行范围：尚未配置";}
            return "执行范围：已配置 "+recipes+" 个配方 · "+steps+" 步"+(links==0?"":" · "+links+" 个链接")
                    +(treePlan.configurationOnly?" · 用量待核验":"");
        }
        if(running&&!expectedRecovery.isEmpty()){
            try{
                ExecutionPlan current=pausePlan(treePlan,state.get("taskPlan"));
                List<Integer> scope=new ArrayList<Integer>();
                for(ExecutionPlan.Step step:current.steps){scope.add(step.node.id);}
                return scopeSummary(current,scope,true);
            }catch(IllegalArgumentException rejected){return "执行范围：待核验";}
        }
        return saved!=null&&StationBindings.sameConfigurationTree(saved.plan,treePlan)
                ?scopeSummary(treePlan,saved.backpackExecutionNodeIds(),false):"执行范围：尚未配置";
    }
    static String scopeSummary(ExecutionPlan plan,List<Integer> scope,boolean active){
        if(scope.isEmpty()){return "执行范围：尚未配置";}
        StringBuilder text=new StringBuilder(active?"执行范围：当前任务 ":"执行范围：已配置 ").append(scope.size()).append(" 步");
        if(scope.size()<=3){
            for(int i=0;i<scope.size();i++){text.append(i==0?" · 步骤 ":"、").append(scope.get(i));}
        }
        if(plan.configurationOnly){text.append(" · 用量待核验");}
        return text.toString();
    }
    static List<String> entryTip(List<String> targets,String summary,String reason){
        List<String> lines=new ArrayList<String>();
        lines.add(targets.get(0));
        lines.add(summary);
        if(!reason.isEmpty()){lines.add(reason);}
        lines.addAll(targets.subList(1,targets.size()));
        return lines;
    }
    private static List<String> targetLines(ExecutionPlan plan){
        List<String> result=new ArrayList<String>();
        if(plan!=null){
            for(ExecutionPlan.Step step:plan.treeSteps){if(plan.treeRoots.contains(step.node.id)){
                ExecutionPlan.Node node=step.node;boolean fluid=node.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
                result.add("目标："+(fluid?ConfigurationClient.fluidLabel(node.output):ConfigurationClient.itemLabel(node.output))
                        +" ×"+node.target+(fluid?" mB":" 件"));
            }}
            plan.stockOnlyTargets.forEach((id,count)->result.add("目标："+ConfigurationClient.itemLabel(plan.stockOnlyNodes.get(id))
                    +" ×"+count+" 件 · 仅从现货供应"));
        }
        return result.isEmpty()?Collections.singletonList("目标待识别"):result;
    }
    static List<String> targetLines(RecipeTreeSnapshot snapshot){
        List<String> result=new ArrayList<String>();
        for(Integer id:snapshot.roots){
            RecipeTreeSnapshot.Node root=snapshot.nodes.get(id);
            String identity=root.recipeKey==null
                    ?root.inputIdentity==null?root.preferredIdentity:root.inputIdentity
                    :root.preferredIdentity;
            if(identity==null){result.add("目标：待识别 ×"+root.requestedAmount);continue;}
            boolean fluid=root.fluidDisplay;
            result.add("目标："+(fluid?ConfigurationClient.fluidLabel(identity):ConfigurationClient.itemLabel(identity))
                    +" ×"+root.requestedAmount+(fluid?" mB":" 件"));
        }
        return result.isEmpty()?Collections.singletonList("目标待识别"):result;
    }
    boolean action(GuiScreenEvent.ActionPerformedEvent.Pre event)throws Exception {
        Object button=event.getClass().getField("button").get(event),screen=ui.eventGui.get(event);
        if(screen!=entryScreen||button!=entryButton){return false;}event.setCanceled(true);
        if(pending!=null||startHandoff!=null){return true;}
        try{
            if(ui.screen()!=entryScreen||!NeiTreeBridge.isTreeScreen(entryScreen)){throw new IllegalStateException("请重新打开当前合成树");}
            Map<String,Object> clickState=host.snapshot();
            ExecutionPlan current=captureForAction(displayedSerialStop,clickState,displayedContext,cameraClosed.getAsBoolean(),trees,
                    entryScreen,treePlan,()->host.enqueuePause((String)clickState.get("episode"),clickState.get("serialSupplyRunId")),
                    command->submittedCommand(command,clickState));
            if(current==null){ui.display(null);return true;}
            Map<String,Object> state=host.snapshot();
            if(!handoffContext(clickState).equals(handoffContext(state))||Boolean.TRUE.equals(state.get("serialRouteRunning"))){
                throw new IllegalStateException("读取期间任务或世界已变化，请核对当前状态");
            }
            treePlan=current;treeFailure="";loadSerialRoute(state);
            prepareEntry();if(!entryReason.isEmpty()){notice=entryReason;ui.chat(notice);return true;}
            if(serialRoute!=null){
                StationBindings currentBindings=stationsForScope(saved,savedTreeScope,serialTreeScope,current);
                ConfigurationContainerHandoff handoff=ConfigurationContainerHandoff.forEntry(ui.minecraft,TreeWindowTransactions.current(ui.minecraft));
                String world=(String)state.get("worldKey"),episode=(String)state.get("episode"),player=(String)state.get("playerUuid");
                int dimension=((Number)state.get("dimension")).intValue();
                java.util.concurrent.Future<StationBindings> storage=host.readTaskStorage(current,world,episode,player,
                        dimension,serialTreeScope,currentBindings);
                String request=host.requestTreeEntry(world,episode,player,dimension,handoff.modularOrigin(entryScreen),handoff.placeholder(),true);
                if(request==null){storage.cancel(false);throw new IllegalStateException("正在等待原窗口或控制权确认；未开始任务");}
                startHandoff=new PendingHandoff(handoff,saved,currentBindings,state,entryScreen,current,request,serialRoute,serialTreeScope);
                startHandoff.storage=storage;
                notice="正在确认原容器和光标可安全关闭；确认后再检查物资，不重复关闭";return true;
            }
            if(!runningTask(state)){throw new IllegalStateException("当前合成树路线未就绪，请重新打开合成树");}
            String command=host.enqueueTreePause(current,expectedRecovery);
            if(command==null){notice="控制权未释放或请求队列忙；没有启动";ui.chat(notice);return true;}
            submittedCommand(command,state);notice="请求已提交，检查物资与执行结果见常驻面板";
            ui.display(null);
        }catch(ReflectiveOperationException|IllegalArgumentException|IllegalStateException error){notice=String.valueOf(error.getMessage());ui.chat(notice);}
        return true;
    }
    static StationBindings stationsForScope(StationBindings saved,String savedScope,String currentScope,ExecutionPlan plan){
        return saved!=null&&currentScope!=null&&currentScope.equals(savedScope)&&StationBindings.sameConfigurationTree(saved.plan,plan)
                ?saved.forCurrentTarget(plan):null;
    }
    static boolean strictCaptureEligible(StationBindings saved,boolean configurationPlanMatches){
        if(saved==null){return true;}
        return saved.plan.configurationOnly?configurationPlanMatches:ConfigurationClient.hasWorkbenchRecipe(saved.plan);
    }
    static boolean hasConfiguredSerialRoute(SerialRoute route,StationBindings saved){
        return route!=null&&(saved!=null||!route.nodes.isEmpty());
    }
    static ExecutionPlan captureForAction(boolean stop,Map<String,Object> state,List<Object> displayedContext,
            boolean cameraClosed,TreeAccess trees,Object screen,ExecutionPlan previous,java.util.function.Supplier<String> pause,
            java.util.function.Consumer<String> submitted)throws ReflectiveOperationException {
        boolean running=Boolean.TRUE.equals(state.get("serialRouteRunning"));
        if(running!=stop||!handoffContext(state).equals(displayedContext)){
            throw new IllegalStateException("任务或世界已变化，请核对当前状态");
        }
        if(stop){
            if(!cameraClosed||!hostReadinessReason(state).isEmpty()){throw new IllegalStateException("当前任务控制权未就绪");}
            String command=pause.get();
            if(command==null){throw new IllegalStateException("停止请求尚未受理，请重试");}
            submitted.accept(command);return null;
        }
        try{return trees.capture(screen,previous==null?java.util.UUID.randomUUID().toString():previous.snapshotId);}
        catch(ReflectiveOperationException|IllegalArgumentException|IllegalStateException error){throw new IllegalStateException(treeCaptureFailure(error),error);}
    }
    private void serviceHandoff(Map<String,Object> state)throws ReflectiveOperationException {
        PendingHandoff request=startHandoff;if(request==null){return;}
        try{
            if(!request.context.equals(handoffContext(state))||saved!=request.baseline){
                throw new IllegalStateException("原窗口关闭未确认或界面已变化；未开始任务，不重复关闭。请回原树查看原因");
            }
            Map<String,Object> permit=host.treeContainerCloseStatus(request.closeRequest);
            if("REJECTED".equals(permit.get("state"))||permit.isEmpty()){
                throw new IllegalStateException(String.valueOf(permit.getOrDefault("reason","原容器确认已失效")));
            }
            if(System.nanoTime()-request.created>5000000000L){
                throw new IllegalStateException("原容器确认超时；不会重复关闭或开始任务");
            }
            if(request.ticket==null){
                if(ui.screen()!=request.screen){throw new IllegalStateException("当前树界面已变化；未开始任务");}
                if(request.storage!=null){
                    if(!request.storage.isDone()){return;}
                    try{request.saved=request.storage.get();}
                    catch(java.util.concurrent.ExecutionException failed){
                        throw new IllegalStateException("仓储配置读取失败："+failed.getCause().getMessage(),failed);
                    }catch(InterruptedException interrupted){
                        Thread.currentThread().interrupt();throw new IllegalStateException("仓储核对已中断",interrupted);
                    }
                    request.storage=null;
                }
                if("WAITING".equals(permit.get("state"))){return;}
                if("CONFIRM_ORIGIN".equals(permit.get("state"))){
                    if(!request.confirmedOrigin){
                        verifyBeforeClose(request);
                        if(!host.confirmModularTreeClose(request.closeRequest,request.handoff.modularOrigin(request.screen))){
                            throw new IllegalStateException("原容器已变化或确认超时；未开始任务");
                        }
                        request.confirmedOrigin=true;
                    }
                    return;
                }
                if(!"READY".equals(permit.get("state"))&&!"CLIENT_CLOSE".equals(permit.get("state"))){throw new IllegalStateException(String.valueOf(permit.get("reason")));}
                if(!request.confirmedOrigin){verifyBeforeClose(request);}
                request.ticket=request.handoff.closeEntry(request.screen,permit,host.remoteSession());
                request.handoff.detachTaskParent(request.screen);
                request.beforeClose=state;
                return;
            }
            if(!"READY".equals(permit.get("state"))||!request.handoff.valid(request.ticket)){
                throw new IllegalStateException("原窗口关闭后客户端身份或界面变化；未开始任务");
            }
            // 联机要求关闭后的新客户端观察。只有集成服务端会产生真实服务端 END 序号。
            if(!observedDefaultAfterClose(request.beforeClose,state)){return;}
            startHandoff=null;
            String command=host.enqueueSerialStartAfterHandoff(request.plan,request.serial,request.saved,request.episode,
                    request.recipes,request.treeScope,request.closeRequest);
            if(command==null){throw new IllegalStateException("控制权或任务已变化；未开始，请回原树重新检查");}
            lastStartedTree=request.screen;lastStartedContext=request.context;
            lastStartedScope=request.treeScope;lastStartedPlan=request.plan;
            submittedCommand(command,state);notice="原容器已关闭；已提交物资检查和本次执行请求";
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            releaseHandoff(request);notice="任务未开始："+String.valueOf(error.getMessage());ui.chat(notice);
        }
    }
    static boolean observedDefaultAfterClose(Map<String,Object> before,Map<String,Object> now){
        if(before==null||before==now||!Boolean.TRUE.equals(now.get("defaultContainerReady"))
                ||!handoffContext(before).equals(handoffContext(now))){return false;}
        if(Boolean.TRUE.equals(before.get("remote"))){return Boolean.TRUE.equals(now.get("remote"));}
        Object old=before.get("serverObservationSequence"),current=now.get("serverObservationSequence");
        return !Boolean.TRUE.equals(now.get("remote"))&&old instanceof Number&&current instanceof Number
                &&((Number)current).longValue()>((Number)old).longValue();
    }
    private void verifyBeforeClose(PendingHandoff request)throws ReflectiveOperationException {
        // 必须在授权服务端关窗之前完成严格捕获。等待期间输入已被原树屏障拦截。
        ExecutionPlan current;
        if(request.serial.nodes.stream().anyMatch(node->node.kind.craft())){
            if(craftCapture==null){throw new IllegalStateException("合成配方读取入口未就绪");}
            NeiPlanAdapter.RouteSelections captured=craftCapture.capture(request.screen,request.plan.snapshotId);
            current=captured.plan;request.recipes=captured.workbenches;
            TaskRuntimeHost.requireSerialCraftRecipes(request.serial,current,request.recipes);
        }else{current=trees.capture(request.screen,request.plan.snapshotId);}
        if(!treeContextReason(request.plan,current).isEmpty()
                ||!java.util.Objects.equals(request.treeScope,NeiSupplyCatalog.treeScope(request.screen))){
            throw new IllegalStateException("确认窗口期间合成树页组、路线或数量变化；未关闭窗口");
        }
        if(System.nanoTime()-request.created>5000000000L){throw new IllegalStateException("原容器确认超时；未开始任务");}
    }
    private void releaseHandoff(PendingHandoff request){
        startHandoff=null;
        // 锁内撤销并核对是否已尝试关窗。Esc 和超时均不得让原树返回失效机器页。
        if(request.storage!=null){request.storage.cancel(false);}
        boolean attempted=host.revokeTreeContainerClose(request.closeRequest);
        if(request.confirmedOrigin&&attempted){
            try{request.handoff.detachTaskParent(request.screen);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError failure){
                PREVIEW_LOG.warn("event=task_parent_detach_failed",failure);
            }
        }
    }
    private static final class PendingHandoff {
        final ConfigurationContainerHandoff handoff;ConfigurationContainerHandoff.Ticket ticket;final StationBindings baseline;
        StationBindings saved;
        java.util.concurrent.Future<StationBindings> storage;
        final SerialRoute serial;final List<Object> context;final String episode;
        final Object screen;final ExecutionPlan plan;final String closeRequest,treeScope;Map<String,Object> beforeClose;
        final long created=System.nanoTime();
        boolean confirmedOrigin;
        List<WorkbenchSelection> recipes=Collections.emptyList();
        PendingHandoff(ConfigurationContainerHandoff handoff,StationBindings baseline,StationBindings saved,
                Map<String,Object> state,Object screen,ExecutionPlan plan,String closeRequest,SerialRoute serial,String treeScope){
            this.handoff=handoff;this.baseline=baseline;this.saved=saved;this.screen=screen;this.plan=plan;this.closeRequest=closeRequest;
            this.serial=serial;this.treeScope=treeScope;context=handoffContext(state);episode=(String)state.get("episode");
        }
    }
    private static List<Object> handoffContext(Map<String,Object> state){
        return java.util.Arrays.asList(state.get("worldKey"),state.get("episode"),state.get("playerUuid"),state.get("dimension"));
    }
    private void submittedCommand(String command,Map<String,Object> state){
        pending=command;submitted=System.nanoTime();pendingNotice=false;pendingContext=handoffContext(state);
    }
    private String pollCommandResult(Map<String,Object> state,long now){
        if(pending==null){return null;}
        // 等待不撤销已发送请求；同一上下文只能消费它自己的确定回执。
        if(pendingContext!=null&&!pendingContext.equals(handoffContext(state))){pending=null;pendingContext=null;return null;}
        if(pending.equals(state.get("completedCommandId"))){
            String error=String.valueOf(state.get("commandError"));pending=null;pendingContext=null;
            return error.isEmpty()?null:"请求未执行："+error;
        }
        if(pending.equals(state.get("cancelledCommandId"))){pending=null;pendingContext=null;return "停止请求已取消尚未执行的旧命令";}
        if(!pendingNotice&&now-submitted>7000000000L){pendingNotice=true;return "请求尚未确认；请查看当前状态，不会自动重发";}
        return null;
    }
    static String serialStartReason(SerialRoute route,Map<String,Object> state,StationBindings saved,ExecutionPlan tree){
        String readiness=hostReadinessReason(state);if(!readiness.isEmpty()){return readiness;}
        if(state.get("configurationToken")!=null){return "请先结束配置";}
        if(Boolean.TRUE.equals(state.get("remote"))){
            String protocol=TaskRuntimeHost.remoteStartProblem();if(!protocol.isEmpty()){return protocol;}
        }
        String problem=route.configurationProblem(tree);
        if(!problem.isEmpty()){return problem;}
        if(route.recipes==null&&tree!=null&&tree.hasPhysicalCatalysts()){
            if(route.catalystBindings.isEmpty()){return CATALYST_BINDING_REQUIRED;}
            try{SerialRouteWorldPort.validateCatalystRoute(route,tree);}
            catch(IllegalArgumentException error){return error.getMessage();}
        }
        return "";
    }
    void entryNotice(String value){notice=value;}
    void cancelPendingEntry(){
        if(startHandoff!=null){releaseHandoff(startHandoff);}
        notice="已取消窗口确认；未开始任务";
    }
    boolean pendingEntry(Object screen){return startHandoff!=null&&startHandoff.screen==screen&&startHandoff.ticket==null;}
    private boolean entryActive(Object source){
        return source!=null&&source==entryScreen&&entryButton!=null&&cameraClosed.getAsBoolean();
    }
    boolean draw(GuiScreenEvent.DrawScreenEvent.Post event,Object configurationButton)throws Exception {
        if(!entryActive(ui.eventGui.get(event))||nativeStatsMenuVisible.getBoolean(nativeStatsMenu)){return false;}
        ui.paintTreeButton(ui.rectangle,configurationButton,event.mouseX,event.mouseY);
        ui.paintTreeButton(ui.rectangle,entryButton,event.mouseX,event.mouseY);
        drawEntryHint(event.mouseX,event.mouseY);
        return false;
    }
    static boolean entryHovered(int x,int y,int width,int height,int mx,int my){
        return mx>=x&&mx<x+width&&my>=y&&my<y+height;
    }
    private void drawEntryHint(int mx,int my)throws ReflectiveOperationException {
        if(!ui.buttonVisible.getBoolean(entryButton)){return;}
        int x=ui.buttonX.getInt(entryButton),y=ui.buttonY.getInt(entryButton),h=ui.buttonHeight.getInt(entryButton);
        if(!entryHovered(x,y,ui.buttonWidthField.getInt(entryButton),h,mx,my)){return;}
        int screenWidth=ui.width(entryScreen),top=y+h+3,limit=Math.min(300,screenWidth-18);
        int rows=Math.min(10,(ui.height(entryScreen)-top-10)/11);
        if(rows<1||limit<12){return;}
        List<String> lines=new ArrayList<String>();
        int width=0,warningStart=-1,warningEnd=-1;
        for(int i=0;i<entryHint.size();i++){
            String value=SerialRouteStatus.fitQuantity(entryHint.get(i),limit,ui::textWidth);
            int start=lines.size();
            wrap(lines,value,limit,rows+1);
            if(i==2&&!entryReason.isEmpty()){warningStart=start;warningEnd=lines.size();}
            if(lines.size()>rows){
                int targets=entryHint.size()-(entryReason.isEmpty()?1:2);
                lines.set(rows-1,targets>1?"… 目标共 "+targets+" 项":"… 还有未显示的内容");
                break;
            }
        }
        int count=Math.min(rows,lines.size());
        for(int i=0;i<count;i++){width=Math.max(width,ui.textWidth(lines.get(i)));}
        int left=Math.max(4,Math.min(x,screenWidth-width-14));
        MonitorStyle.bevel(ui.rectangle,left,top,width+10,count*11+6,MonitorStyle.DARK,true);
        for(int i=0;i<count;i++){
            int color=i>=warningStart&&i<warningEnd?0xFFFFABAB:MonitorStyle.WHITE;
            ui.text(lines.get(i),left+5,top+4+11*i,width,color);
        }
    }
    private void wrap(List<String> lines,String value,int width,int maxRows)throws ReflectiveOperationException {
        int start=0;
        while(start<value.length()&&lines.size()<maxRows){
            int end=start;
            while(end<value.length()){
                int next=value.offsetByCodePoints(end,1);
                if(ui.textWidth(value.substring(start,next))>width&&end>start){break;}
                end=next;
            }
            lines.add(value.substring(start,end));start=end;
        }
    }
    void failed(){keys.invalidate();cancelPendingEntry();entryScreen=null;entryButton=null;treePlan=null;previewSnapshot=null;}
    Map<String,Object> observations(){Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("menu",false);result.put("notice",notice);result.put("savedRevision",saved==null?null:saved.revision);result.put("savedFile",savedFile);result.put("pendingCommand",pending);result.put("expectedRecovery",expectedRecovery);result.put("keyCode",ui.code(ui.task));return Collections.unmodifiableMap(result);}
    static boolean runningTask(Map<String,Object> state){
        Map<String,Object> original=recovery(state);String phase=String.valueOf(original.get("phase"));
        return "ACTIVE".equals(original.get("source"))&&!"PAUSED".equals(phase)&&!"BLOCKED".equals(phase)&&!"COMPLETED".equals(phase);
    }
    static boolean completedTask(Map<String,Object> task){return "COMPLETED".equals(task.get("sessionState"));}
    static String directReason(StationBindings saved,ExecutionPlan tree,Map<String,Object> state,boolean cameraClosed,String failure){
        if(!failure.isEmpty()){return failure;}
        if(!cameraClosed||state.get("configurationToken")!=null){return "请先完成或取消当前编辑，再结束配置返回合成树";}
        String readiness=hostReadinessReason(state);if(!readiness.isEmpty()){return readiness;}
        if(runningTask(state)){
            try{pausePlan(tree,state.get("taskPlan"));}catch(IllegalArgumentException rejected){return rejected.getMessage();}
            Map<String,Object> active=recovery(state);
            for(String key:new String[]{"worldKey","episode","playerUuid","dimension"}){
                if(state.get(key)==null||!state.get(key).equals(active.get(key))){return "当前活动任务的世界或玩家已变化，请重新打开原树";}
            }
            return pauseReason(state,active,cameraClosed);
        }
        if(Boolean.TRUE.equals(state.get("remote"))){
            String protocol=TaskRuntimeHost.remoteStartProblem();if(!protocol.isEmpty()){return protocol;}
        }
        if(tree==null||tree.configurationOnly){
            return "当前 NEI 树快照仅用于配置，物流路线尚未严格核验；未启动任务";
        }
        StationBindings verifiedSaved=saved;
        if(saved!=null&&saved.plan.configurationOnly){
            try{verifiedSaved=saved.forCurrentTarget(tree);}
            catch(IllegalArgumentException rejected){return "已保存配置无法匹配当前严格路线；未启动任务";}
        }
        if(tree!=null&&tree.requiresSerialRoute()){
            return tree.hasPhysicalCatalysts()?CATALYST_BINDING_REQUIRED:tree.serialRouteReason();
        }
        if(Boolean.TRUE.equals(state.get("retiredTaskUnconfirmed"))){return "原任务存在尚未持久确认的结果；已保留原记录和内存证据，当前仅可配置，不重复执行。请保留本提示供核对";}
        if(Boolean.TRUE.equals(state.get("unconfirmedTaskAction"))){return "原任务存在未知搬运；请核对提示，不重复发送";}
        if(verifiedSaved==null){return "尚无本树配置；点击配置合成树，完成所需步骤设置";}
        if(!sameContext(verifiedSaved,state)){return "世界或玩家已变化，请重新打开原树加载配置";}
        if(!StationBindings.sameConfigurationTree(verifiedSaved.plan,tree)){return "合成树配方已变化；请配置并保存当前路线";}
        Map<String,Object> old=recovery(state);
        if("NEEDS_CONFIRMATION".equals(old.get("sessionState"))){return "原任务存在未知搬运；请核对提示，不重复发送";}
        try{verifiedSaved.backpackExecutionBindings();return "";}catch(IllegalArgumentException rejected){return rejected.getMessage();}
    }
    static String hostReadinessReason(Map<String,Object> state){
        if("READY".equals(state.get("hostState"))){return "";}
        Object error=state.get("hostError");
        if(error instanceof String&&!((String)error).isEmpty()){return "当前入口暂不可用："+error+"；问题解除后原处重新检查。任务保持暂停，不会自动继续";}
        return "真实世界身份尚未就绪；请返回角色稍候，再打开原树";
    }
    static String treeCaptureFailure(Throwable error){
        Throwable root=error;while(root.getCause()!=null&&root.getCause()!=root){root=root.getCause();}
        String detail=root.getMessage();if(detail==null||detail.isEmpty()){detail=root.getClass().getSimpleName();}
        boolean stock=detail.contains("库存快照抵扣尚未适配")||detail.contains("存在初始库存抵扣");
        return "本树任务暂不可用："+detail+"；仍留在合成树。"+(stock?"请关闭库存快照抵扣后重试":"请保留此提示反馈")+"，未启动任务";
    }
    /** 暂停只核原任务完整树及其冻结范围，不依赖站点配置文件仍可读取。 */
    @SuppressWarnings("unchecked")
    static ExecutionPlan pausePlan(ExecutionPlan tree,Object raw){
        if(tree==null||!(raw instanceof Map<?,?>)){throw new IllegalArgumentException("原任务完整树尚未就绪，请稍候重新打开原树");}
        tree.requireDispatchable();
        ExecutionPlan original=ExecutionPlan.fromData((Map<String,Object>)raw);
        List<Integer> scope=new ArrayList<Integer>();for(ExecutionPlan.Step step:original.steps){scope.add(step.node.id);}
        ExecutionPlan matching=original.orderedConfiguredNodes()?tree.selectOrderedConfiguredNodes(scope):tree.selectConfiguredNodes(scope);
        if(!original.sameTreeAndScope(matching)){throw new IllegalArgumentException("原任务属于另一棵树；请打开原树暂停");}
        return original;
    }
    static String treeContextReason(ExecutionPlan expected,ExecutionPlan current){
        return ConfigurationClient.matchingTreePlan(expected,current)?"":"合成树路线或数量已变化；返回合成树重新配置并保存";
    }
    @SuppressWarnings("unchecked")
    static String originalTaskReason(ExecutionPlan current,Object raw){
        if(current==null){return "请先在当前树恢复已保存配置，再核对原任务";}
        if(!(raw instanceof Map<?,?>)){return "原任务的树和执行范围尚未就绪；请稍候后重新打开本树任务";}
        try{
            ExecutionPlan original=ExecutionPlan.fromData((Map<String,Object>)raw);
            return current.sameTreeAndScope(original)?"":"原任务属于另一棵树或另一执行范围；请打开原树并恢复原配置";
        }catch(IllegalArgumentException rejected){return "原任务树或范围格式无效；不能恢复、继续或暂停";}
    }
    static boolean layoutAvailable(int width,int height,int scale){
        int zoom=scale==1&&width>=640&&height>=460?2:1;
        return width/zoom>=320&&height/zoom>=300;
    }
    static String sourceSummary(StationBindings candidate,int legacySlots){
        return candidate.sharedStorage||candidate.storageCount()>0?"共享来源 "+candidate.storageCount()+"容器":"旧来源 "+legacySlots+"槽";
    }
    static String executionScope(StationBindings candidate,Map<String,Object> state) {
        Object runtime=state.get("runtime");
        return candidate!=null&&candidate.hasLogisticsMachines()
                ||runtime instanceof Map<?,?>&&Boolean.TRUE.equals(((Map<?,?>)runtime).get("inventoryLogistics"))
                ?"机器库存物流，按配置取料、投料、收货和存储":WORKBENCH_SCOPE;
    }
    static String startButtonLabel(){return START_LABEL;}
    static List<String> startAvailabilityLines(boolean hasSavedPlan,String reason){
        if(reason==null){throw new IllegalArgumentException("缺少开始状态原因");}
        if(!hasSavedPlan&&reason.startsWith(NO_SAVED_PLAN)){
            return java.util.Arrays.asList("开始按钮不可用：没有已保存计划","在 NEI 点“配置合成树”导入路线",
                    "配置站点后点“保存计划”","开始后检查物资；足够则执行，缺料即停");
        }
        return Collections.singletonList(reason.isEmpty()?"开始后扫描物资；足够则执行，缺料即停":"开始按钮不可用："+reason);
    }
    static String startReason(StationBindings candidate,Map<String,Object> state,boolean cameraClosed){
        if(!cameraClosed||state.get("configurationToken")!=null){return "请先结束配置并返回合成树，等待控制权释放";}
        if(!"READY".equals(state.get("hostState"))){return "真实世界运行入口尚未就绪";}
        Object runtime=state.get("runtime");
        if(Boolean.TRUE.equals(state.get("savedTaskPresent"))||runtime instanceof Map<?,?>&&((Map<?,?>)runtime).get("taskId")!=null){return "已有任务，不能新建覆盖；本入口不自动恢复";}
        if(candidate==null){return NO_SAVED_PLAN+"；请先配置并保存计划";}
        if(!sameContext(candidate,state)){return "配置世界、玩家或代次已变化，请重新恢复";}
        try{StationBindings execution=candidate.executionBindings();if(!execution.hasLogisticsMachines()){execution.executionConfiguration();}else{execution.logisticsConfiguration();}return "";}
        catch(IllegalArgumentException error){return error.getMessage();}
    }
    static String recoveryReason(Map<String,Object> state,Map<String,Object> expected,boolean cameraClosed){
        String common=recoveryContextReason(state,expected,cameraClosed);if(!common.isEmpty()){return common;}
        if("COMPLETED".equals(expected.get("sessionState"))){return "原任务已完成，无需恢复或继续";}
        if("PERSISTED".equals(expected.get("source"))){return "";}
        return "ACTIVE".equals(expected.get("source"))&&"PAUSED".equals(expected.get("phase"))&&"PAUSED".equals(expected.get("sessionState"))
                ?"":"任务未暂停或仍需确认；请先暂停并核对原因";
    }
    static String pauseReason(Map<String,Object> state,Map<String,Object> expected,boolean cameraClosed){
        if(!cameraClosed||state.get("configurationToken")!=null){return "请先结束配置并返回合成树，等待控制权释放";}
        if(!"READY".equals(state.get("hostState"))){return "真实世界运行入口尚未就绪";}
        Map<String,Object> current=recovery(state);
        if(expected==null||expected.isEmpty()||!samePauseIdentity(expected,current)){return "当前任务或世界身份已变化；请返回本树后重新打开任务";}
        if("COMPLETED".equals(current.get("sessionState"))){return "原任务已完成，无需暂停；确认记录保持不变";}
        if(!"ACTIVE".equals(current.get("source"))){return "原任务尚未载入；请先载入本树任务并核对";}
        if("PAUSED".equals(current.get("phase"))){return "本树任务已经暂停；核对物资后再继续";}
        return "";
    }
    private static boolean samePauseIdentity(Map<String,Object> expected,Map<String,Object> current){
        for(String key:new String[]{"taskId","worldKey","episode","playerUuid","dimension"}){
            if(expected.get(key)==null||!expected.get(key).equals(current.get(key))){return false;}
        }
        return true;
    }
    static String continuationReason(StationBindings candidate,Map<String,Object> state,Map<String,Object> expected,boolean cameraClosed){
        String common=recoveryContextReason(state,expected,cameraClosed);if(!common.isEmpty()){return common;}
        if("COMPLETED".equals(expected.get("sessionState"))){return "原任务已完成，无需恢复或继续";}
        Object runtime=state.get("runtime");
        if(runtime instanceof Map<?,?>&&(Boolean.TRUE.equals(((Map<?,?>)runtime).get("automaticWorkbench"))||Boolean.TRUE.equals(((Map<?,?>)runtime).get("automaticCompletion"))
                ||Boolean.TRUE.equals(((Map<?,?>)runtime).get("automaticLogistics")))){
            return "原任务已在自动执行，无需再次继续";
        }
        if(!"ACTIVE".equals(expected.get("source"))||!"READY".equals(expected.get("phase"))){return "须先重新核对且扫描就绪，缺料时不能自动继续";}
        if(candidate==null){return "请在合成树恢复匹配配置，重新核验配方布局";}
        if(!sameContext(candidate,state)||!Long.valueOf(candidate.revision).equals(expected.get("bindingRevision"))){return "配置身份或版本不同，不能改写原任务";}
        try{StationBindings execution=candidate.executionBindings();if(!execution.hasLogisticsMachines()){execution.executionConfiguration();}else{execution.logisticsConfiguration();}return "";}
        catch(IllegalArgumentException error){return error.getMessage();}
    }
    private static String recoveryContextReason(Map<String,Object> state,Map<String,Object> expected,boolean cameraClosed){
        if(!cameraClosed||state.get("configurationToken")!=null){return "请先结束配置并返回合成树，等待控制权释放";}
        if(!"READY".equals(state.get("hostState"))){return "真实世界运行入口尚未就绪";}
        if(expected==null||expected.isEmpty()){return "没有可恢复的已有任务";}
        if(!expected.equals(recovery(state))){return "任务已变化，请关闭后重新打开任务控制";}
        return "";
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> recovery(Map<String,Object> state){
        Object value=state.get("taskRecovery");return value instanceof Map<?,?>?(Map<String,Object>)value:Collections.<String,Object>emptyMap();
    }
    private static boolean sameContext(StationBindings candidate,Map<String,Object> state){
        return candidate.worldKey.equals(state.get("worldKey"))&&candidate.episode.equals(state.get("episode"))
                &&candidate.playerUuid.equals(state.get("playerUuid"))&&Integer.valueOf(candidate.dimension).equals(state.get("dimension"));
    }
}
