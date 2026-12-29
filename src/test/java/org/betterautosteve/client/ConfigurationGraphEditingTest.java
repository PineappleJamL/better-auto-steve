package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;

/** 直接调用生产图的对象选择和读取回调，覆盖共享仓储保存与失败恢复。 */
public final class ConfigurationGraphEditingTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private ConfigurationGraphEditingTest(){ }
    static Path attachSave(TaskRuntimeHost host,Path instance)throws Exception {
        Path save=instance.resolve("saves/editor");
        java.lang.reflect.Constructor<?> files=Class.forName(TaskRuntimeHost.class.getName()+"$WorldFiles")
                .getDeclaredConstructor(Path.class,String.class);
        files.setAccessible(true);
        put(host,"instance",instance);
        put(host,"ready",files.newInstance(save,"world"));
        return save.resolve("data/gtnhwalking/stations");
    }
    public static void main(String[] args)throws Exception {
        try(java.net.URLClassLoader loader=bookmarkFixture()){
            loader.loadClass(ConfigurationGraphEditingTest.class.getName()).getMethod("runInFixture").invoke(null);
        }
    }
    /** 只在本测试的类加载器中提供 NEI 书签结构，避免影响其它测试的缺类/正式发行检查。 */
    private static java.net.URLClassLoader bookmarkFixture()throws Exception{
        java.nio.file.Path root=java.nio.file.Files.createTempDirectory("graph-bookmark-");
        String panel="package codechicken.nei; public class ItemPanels {"
                +"static BookmarkPanel bookmarkPanel=new BookmarkPanel();"
                +"public Object nbt=this; private String index=\"\";"
                +"public String getString(String key){return index;} public void setString(String key,String value){index=value;}}"
                +"class BookmarkPanel {Object storage=new codechicken.nei.bookmark.BookmarkStorage();}"
                +"class NEIClientConfig {static Object world=new ItemPanels();}";
        String storage="package codechicken.nei.bookmark; import java.util.*; public class BookmarkStorage {"
                +"public static final Object GROUP=new Object(), GRID=new BookmarkGrid();"
                +"Object bookmarkFile=new java.io.File(\"test-bookmarks.ini\"), namespaces=Collections.singletonList(GRID);}"
                +"class BookmarkGrid {BookmarkGrid gridGenerator=this; Object gridMask=new Object();boolean isDirty;"
                +"Object groups=Collections.singletonMap(1,BookmarkStorage.GROUP),bookmarkItems=Collections.singletonList(new BookmarkItem());}"
                +"class BookmarkItem {enum Type{RESULT} Type type=Type.RESULT;int groupId=1;long multiplier=1;Object itemStack,recipeId;"
                +"com.google.gson.JsonObject toJsonObject(){return new com.google.gson.JsonObject();}}";
        String state="package codechicken.nei.bookmark.tree; import codechicken.nei.bookmark.BookmarkStorage;"
                +"public class CraftingTreeState {static final Object STATE=new Object();"
                +"static Object GROUP_STATES=java.util.Collections.singletonMap(BookmarkStorage.GROUP,STATE);"
                +"Object grid=BookmarkStorage.GRID,uiState=STATE; int groupId=1;}";
        String[] names={"ItemPanels","BookmarkStorage","CraftingTreeState"},sources={panel,storage,state};
        for(int i=0;i<names.length;i++){
            java.nio.file.Path path=root.resolve(names[i]+".java");
            java.nio.file.Files.write(path,sources[i].getBytes(java.nio.charset.StandardCharsets.UTF_8));
            names[i]=path.toString();
        }
        int status=javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"-proc:none","-d",root.toString(),
                names[0],names[1],names[2]);
        if(status!=0){throw new AssertionError("无法编译书签结构夹具");}
        java.util.List<java.net.URL> urls=new java.util.ArrayList<>();
        urls.add(root.toUri().toURL());
        for(String entry:System.getProperty("java.class.path").split(java.io.File.pathSeparator)){
            urls.add(new java.io.File(entry).toURI().toURL());
        }
        return new java.net.URLClassLoader(urls.toArray(new java.net.URL[0]),ConfigurationGraphEditingTest.class.getClassLoader().getParent());
    }

    public static void runInFixture()throws Exception {
        legacySourceDelete();
        restoreLegacyReceiverMarkers();
        storageRead(false,false,false,"");
        storageRead(false,true,false,"");
        storageRead(false,true,true,"");
        failureFeedback();
        System.out.println("ConfigurationGraphEditingTest: "+checks+" checks passed");
    }
    static void failureFeedback()throws Exception {
        storageRead(true,false,false,"通用库存距离、原生访问权限或当前站点变化");
        storageRead(true,false,false,"通用库存合作预算超限");
    }
    private static void legacySourceDelete() {
        Fixture f=new Fixture();Endpoint other=Endpoint.inventory("world",0,2,4,2,54,0,4);
        StationBindings old=f.saved.replaceSlots(0,Role.SOURCE,f.box,54,Arrays.asList(0,2))
                .replaceSlots(0,Role.SOURCE,other,54,Collections.singletonList(5));
        StationBindings removed=old.removeStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,4));
        int source=0,deposit=0;for(Binding binding:removed.bindings){
            if(binding.role==Role.SOURCE){source++;check(binding.endpoint.physicalInventoryId().equals(other.physicalInventoryId()),"只删除所点旧取料容器");}
            if(binding.role==Role.DEPOSIT){deposit++;}
        }
        check(source==1&&deposit==2&&!removed.sharedStorage&&removed.storageContainers.isEmpty(),"旧SOURCE红叉撤销取料且保同箱接收，不升级共享池");
        check(removed.receivingRange(0,f.box).mode==SlotSelectionRange.Mode.FIXED&&removed.receivingRange(0,f.box).selected.equals(Arrays.asList(1,53)),"删除旧取料用途不扩大同箱历史固定接收范围");
    }
    private static void restoreLegacyReceiverMarkers()throws ReflectiveOperationException {
        Fixture fixture=new Fixture();
        StationBindings saved=fixture.saved.replaceSlots(0,Role.SOURCE,fixture.box,54,Collections.singletonList(0));
        for(int i=1;i<ConfigurationDraft.MAX_MARKERS;i++){
            Endpoint receiver=Endpoint.inventory("world",0,10+i,4,2,1,0,4);
            saved=saved.replaceSlots(0,Role.DEPOSIT,receiver,1,Collections.singletonList(0));
        }
        WorkbenchSelection choice=WorkbenchSelection.select(fixture.plan.steps.get(0).node,
                Arrays.asList("raw",null,null,null,null,null,null,null,null),
                Collections.singletonList(new WorkbenchSelection.Material("raw",Collections.singletonList("raw"),"raw")));
        Endpoint workbench=Endpoint.block("world",0,2,4,2,"minecraft-workbench",1,0,-1);
        saved=saved.putWorkbench(choice,workbench);
        ConfigurationDraft restored=ConfigurationClient.restoreDraftMarkers(ConfigurationDraft.empty("world","episode",PLAYER,0),saved);
        check(restored.markers.size()==2,"旧接收位置不占用恢复后的位置标记预算");
        check(restored.markers.stream().anyMatch(marker->marker.x==fixture.box.x),"共用旧接收箱的来源标记仍能恢复");
        check(restored.markers.stream().anyMatch(marker->marker.x==workbench.x),"所有实际工作台位置仍能恢复");
        check(saved.receivingRange(0,fixture.box).selected.equals(Arrays.asList(1,53)),"旧任务仍可读取历史接收配置");
    }
    private static void storageRead(boolean failure,boolean structure,boolean save,String failureReason)throws Exception {
        Fixture f=new Fixture();
        if(save){
            Object tree=Class.forName("codechicken.nei.bookmark.tree.CraftingTreeState").getConstructor().newInstance();
            TreeConfigurationFlow flow=(TreeConfigurationFlow)get(f.client,"treeFlow");
            flow.close();flow.open(tree);flow.ready();flow.graph(new Object());
            String scope=NeiSupplyCatalog.openGroup(tree).scope;
            check(scope!=null&&scope.equals(NeiSupplyCatalog.treeScope(tree)),"当前组已通过生产书签身份核验");
            set(f.client,"serialTreeScope",scope);
        }
        ConfigurationDraft draft=((ConfigurationDraft)get(f.client,"draft")).mark(
                new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,f.box.x,f.box.y,f.box.z,f.box.side));
        set(f.client,"draft",draft);set(f.client,"selected",0);
        FakeGame game=new FakeGame();FakeScreen screen=new FakeScreen();
        ConfigurationClient.NativeUi ui=(ConfigurationClient.NativeUi)allocate(ConfigurationClient.NativeUi.class);
        put(ui,"minecraft",game);put(ui,"currentScreen",FakeGame.class.getField("screen"));
        put(ui,"display",FakeGame.class.getMethod("display",Object.class));
        put(ui,"screenWidth",FakeScreen.class.getField("width"));put(ui,"screenHeight",FakeScreen.class.getField("height"));
        put(ui,"displayWidth",FakeGame.class.getField("width"));put(ui,"displayHeight",FakeGame.class.getField("height"));
        put(ui,"resolutionConstructor",FakeResolution.class.getConstructor(FakeGame.class,int.class,int.class));
        put(ui,"scaleFactor",FakeResolution.class.getMethod("scale"));set(f.client,"ui",ui);
        java.util.Map<String,Object> state=new java.util.LinkedHashMap<String,Object>();
        state.put("worldKey","world");state.put("episode","episode");state.put("playerUuid",PLAYER);state.put("dimension",0);
        TaskRuntimeHost host=(TaskRuntimeHost)allocate(TaskRuntimeHost.class);
        put(host,"walkLock",new java.util.concurrent.locks.ReentrantLock());put(host,"published",state);put(host,"publishedEpisode","episode");
        Class<?> type=Class.forName("org.betterautosteve.client.TaskRuntimeHost$ConfigurationLease");
        java.lang.reflect.Constructor<?> constructor=type.getDeclaredConstructor(String.class,String.class);constructor.setAccessible(true);
        Object lease=constructor.newInstance("episode","world");put(host,"configurationLease",lease);
        Field tokenField=field(type,"token");final String token=(String)tokenField.get(lease);
        set(f.client,"host",host);
        ConfigurationSession session=new ConfigurationSession(new ConfigurationSession.Ports(){
            public String begin(){return token;}public boolean ready(String value){return token.equals(value);}
            public Object openCamera(){return new Object();}public boolean validCamera(Object camera){return true;}
            public void closeCamera(Object camera){}public void end(String value){}
        });session.open("world","episode",PLAYER,0);session.tick("world","episode",PLAYER,0);set(f.client,"session",session);
        set(f.client,"tree",allocate(NeiTreeBridge.class));set(f.client,"graphScreen",screen);
        set(f.client,"graphBindings",f.saved);set(f.client,"graphWidth",1100);set(f.client,"graphHeight",750);set(f.client,"graphScale",2);
        set(f.client,"graphLayout",ConfigurationGraphLayout.create(f.graph,1100,750,2));
        set(f.client,"graphDraftKind",LogisticsConfigurationGraph.Kind.STORAGE);
        set(f.client,"graphPicking",true);set(f.client,"objectPurposeChosen",true);
        for(Object value:Class.forName("org.betterautosteve.client.ConfigurationClient$Page").getEnumConstants()){
            if("STORAGE".equals(value.toString())){put(f.client,"page",value);}
        }
        TreeConfigurationFlow flow=(TreeConfigurationFlow)get(f.client,"treeFlow");put(get(f.client,"tree"),"screen",flowScreen(flow));flow.world();flow.returned();flow.select();
        ConfigurationRead.Request request=new ConfigurationRead.Request(token,"world","episode",PLAYER,f.plan.snapshotId,0,
                f.box.x,f.box.y,f.box.z,f.saved.revision,ConfigurationRead.Kind.INVENTORY,4,null,false,true);
        set(f.client,"readRequest",request);set(f.client,"treeReadGeneration",flow.generation());flow.reading();
        ConfigurationRead.Result result=failure?ConfigurationRead.Result.failed(request,failureReason)
                :ConfigurationRead.capture(request,new ConfigurationRead.Access(){
                    public java.util.List<org.betterautosteve.inventory.NearbyInventoryAdapter.Observation> chest(Endpoint e){throw new AssertionError();}
                    public void workbench(Endpoint e){throw new AssertionError();}
                    public org.betterautosteve.inventory.FurnaceReader.Observation furnace(Endpoint e){throw new AssertionError();}
                    public ConfigurationRead.InventoryLayout inventoryAutomatic(Endpoint e){
                        java.util.List<org.betterautosteve.task.TaskRuntime.Slot> slots=new java.util.ArrayList<org.betterautosteve.task.TaskRuntime.Slot>();
                        java.util.List<Integer> accessible=new java.util.ArrayList<Integer>();
                        for(int i=0;i<54;i++){accessible.add(i);slots.add(new org.betterautosteve.task.TaskRuntime.Slot(Endpoint.inventory("world",0,1,4,2,54,i,4),null,0,64,64));}
                        return new ConfigurationRead.InventoryLayout(slots,accessible,Collections.singletonMap(4,accessible));
                    }
                });put(host,"configurationReadResult",result);
        Path stations=null;
        if(structure){
            java.util.List<Endpoint> endpoints=new java.util.ArrayList<Endpoint>();java.util.List<Integer> accessible=new java.util.ArrayList<Integer>();
            for(int i=0;i<54;i++){endpoints.add(Endpoint.inventory("world",0,1,4,2,54,i,4));accessible.add(i);}
            result=ConfigurationRead.Result.structure(request,endpoints,accessible,Collections.singletonMap(4,accessible));
            put(host,"configurationReadResult",result);set(f.client,"saveAfterRead",save);
            if(save){
                set(f.client,"files",new java.util.concurrent.ThreadPoolExecutor(1,1,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.LinkedBlockingQueue<Runnable>()));
                Path instance=java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("build"),"structure-save-");
                stations=attachSave(host,instance);
                set(f.client,"directory",instance.resolve("config/gtnhwalking/positions"));
            }
        }
        check(host.configurationRead(token)==result,"测试请求属于当前只读租约");
        check(Boolean.TRUE.equals(call(f.client,"readMatches",new Class<?>[]{ConfigurationRead.Request.class},request)),"测试请求匹配当前端点/节点/修订");
        check(flow.readMatches(flowScreen(flow),flow.generation()),"测试读取代次属于当前树");
        call(f.client,"observeRead",new Class<?>[0]);
        if(save){
            @SuppressWarnings("unchecked") java.util.concurrent.Future<java.nio.file.Path> writing=(java.util.concurrent.Future<java.nio.file.Path>)get(f.client,"bindingSaving");
            try{
                java.nio.file.Path file=writing.get(5,java.util.concurrent.TimeUnit.SECONDS);
                check(file.toAbsolutePath().startsWith(stations.toAbsolutePath()),"共享仓储只能写入当前存档目录");
                StationBindings actual=(StationBindings)get(f.client,"bindings");
                check(java.nio.file.Files.isRegularFile(file)&&actual!=f.saved,"结构读取完成可真实保存配置");
                check(actual.sharedStorage&&actual.storageContainers.size()==1,"来源结构读取可保存共享仓储");
                check(actual.receivingRange(0,f.box).selected.equals(Arrays.asList(1,53)),"保存来源结构保留历史固定槽位记录");
                check(!((java.util.List<?>)actual.toData().get("inventoryLayouts")).isEmpty()
                        &&!((java.util.List<?>)actual.toData().get("automaticAccess")).isEmpty(),"布局和自动面随正式配置保存");
            }finally{((java.util.concurrent.ExecutorService)get(f.client,"files")).shutdownNow();}
            return;
        }
        check(get(f.client,"bindings")==f.saved&&get(f.client,"bindingSaving")==null,"共享仓储只读结果不自动保存或改绑定");
        if(failure){
            check(flow.phase()==TreeConfigurationFlow.Phase.GRAPH&&game.screen==screen,"失败按确认形式返回原图，不停在世界点选");
            String feedback=get(f.client,"graphFailure").toString();
            check(game.thePlayer.messages.isEmpty()&&feedback.contains(failureReason)
                    &&feedback.contains("先前配置保留"),"读取失败在图弹窗说明并保持聊天静默");
            if(failureReason.contains("预算超限")){
                check(feedback.contains("无需为此靠近")&&feedback.contains("50ms"),"预算超限明确说明耗时，不误导玩家靠近");
            }
            call(f.client,"observeRead",new Class<?>[0]);check(game.thePlayer.messages.isEmpty(),"无新请求时也不写入聊天");
            check(get(f.client,"graphFailure").toString().contains(failureReason)&&get(f.client,"graphDraftKind")==null,"失败原因留给图弹窗且清未保存草稿");
            ConfigurationGraphLayout layout=(ConfigurationGraphLayout)get(f.client,"graphLayout");
            double zoom=layout.zoom();call(f.client,"dispatchGraphMouse",new Class<?>[]{double.class,double.class,int.class,boolean.class,int.class},40.0,40.0,-1,false,-120);
            check(layout.zoom()==zoom&&Integer.valueOf(1).equals(get(f.client,"graphFailureScroll")),"弹窗滚轮只滚动原因，不缩放背后关系图");
            check(get(f.client,"graphDraftKind")==null&&get(f.client,"bindings")==f.saved,"旧读取结果不能复活失败草稿或改保存");
            call(f.client,"dispatchGraphMouse",new Class<?>[]{double.class,double.class,int.class,boolean.class,int.class},40.0,40.0,0,true,0);
            check(!get(f.client,"graphFailure").toString().isEmpty()&&get(f.client,"bindings")==f.saved,"弹窗外点击不穿透修改配置");
            ConfigurationGraphLayout.Rect close=ConfigurationGraphPanel.failureCloseRect(layout);
            call(f.client,"dispatchGraphMouse",new Class<?>[]{double.class,double.class,int.class,boolean.class,int.class},close.x+1,close.y+1,0,true,0);
            check(get(f.client,"graphFailure").toString().isEmpty()&&get(f.client,"bindings")==f.saved,"关闭提示只关弹窗，保留原配置");
        }else{
            @SuppressWarnings("unchecked") java.util.List<String> backgroundLines=(java.util.List<String>)call(f.client,"bindingLines",new Class<?>[0]);
            if(structure){check(backgroundLines.toString().contains("库存与容量将在执行时就近核验"),"共享仓储提示说明仅核验了槽位结构");}
            check(flow.phase()==TreeConfigurationFlow.Phase.GRAPH&&game.screen==screen,"实际observeRead成功后恢复原关系图："+flow.phase()+"/"+(game.screen==screen)+"/"+get(f.client,"readResult")+"/"+get(f.client,"notice"));
            check(view(f.client).controls.stream().anyMatch(control->control.id==13&&control.enabled),"只读回图可取消仓储草稿");
            check(game.thePlayer.messages.isEmpty(),"成功只读回图不报失败");
        }
    }
    public static final class FakeScreen {public int width=1100,height=750;}
    public static final class FakePlayer {final java.util.List<String> messages=new java.util.ArrayList<String>();public void message(String value){messages.add(value);}}
    public static final class FakeGame {public Object screen;public int width=2200,height=1500;public FakePlayer thePlayer=new FakePlayer();public void display(Object value){screen=value;}}
    public static final class FakeResolution {public FakeResolution(FakeGame game,int width,int height){}public int scale(){return 2;}}
    private static Object flowScreen(TreeConfigurationFlow flow)throws Exception{return field(TreeConfigurationFlow.class,"screen").get(flow);}
    private static Object allocate(Class<?> type)throws Exception{Class<?> unsafe=Class.forName("sun.misc.Unsafe");return unsafe.getMethod("allocateInstance",Class.class).invoke(field(unsafe,"theUnsafe").get(null),type);}
    private static void put(Object value,String name,Object data)throws Exception{field(value.getClass(),name).set(value,data);}
    private static final class Fixture {
        final ExecutionPlan plan=ExecutionPlan.compile("graph-editing",Collections.singletonList(new ExecutionPlan.Node(0,"recipe","product",1,1,
                Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        final Endpoint box=Endpoint.inventory("world",0,1,4,2,54,0,4);
        final StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).replaceSlots(0,Role.DEPOSIT,box,54,Arrays.asList(1,53));
        final LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(saved);
        final ConfigurationClient client;
        Fixture(){
            try{
                Class<?> unsafe=Class.forName("sun.misc.Unsafe");Object singleton=field(unsafe,"theUnsafe").get(null);
                client=(ConfigurationClient)unsafe.getMethod("allocateInstance",Class.class).invoke(singleton,ConfigurationClient.class);
                set(client,"log",org.apache.logging.log4j.LogManager.getLogger("ConfigurationGraphEditingTest"));
                set(client,"serialSaveError","");set(client,"serialDestination","");set(client,"serialAfterSave","");
                set(client,"bindings",saved);set(client,"bindingBaseline",saved);set(client,"draft",ConfigurationDraft.empty("world","episode",PLAYER,0));
                set(client,"selectedSlots",new LinkedHashSet<Integer>());set(client,"graph",graph);set(client,"graphDraftRecipe",-1);
                set(client,"workbenchChoices",Collections.emptyList());set(client,"machineChoices",Collections.emptyList());set(client,"furnaceChoices",Collections.emptyList());
                TreeConfigurationFlow flow=new TreeConfigurationFlow();flow.open(new Object());flow.ready();flow.graph(new Object());set(client,"treeFlow",flow);
            }catch(Exception error){throw new AssertionError("纯状态壳初始化失败",error);}
        }
    }
    private static ConfigurationGraphPanel.View view(ConfigurationClient client)throws Exception{return (ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);}
    private static Object call(ConfigurationClient client,String name,Class<?>[] types,Object... args)throws Exception {
        Method method=ConfigurationClient.class.getDeclaredMethod(name,types);method.setAccessible(true);
        try{return method.invoke(client,args);}catch(InvocationTargetException wrapper){Throwable cause=wrapper.getCause();if(cause instanceof Exception){throw (Exception)cause;}if(cause instanceof Error){throw (Error)cause;}throw wrapper;}
    }
    private static Object get(ConfigurationClient client,String name)throws Exception{return field(ConfigurationClient.class,name).get(client);}
    private static void set(ConfigurationClient client,String name,Object value)throws Exception{field(ConfigurationClient.class,name).set(client,value);}
    private static Field field(Class<?> type,String name)throws Exception{Field result=type.getDeclaredField(name);result.setAccessible(true);return result;}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
