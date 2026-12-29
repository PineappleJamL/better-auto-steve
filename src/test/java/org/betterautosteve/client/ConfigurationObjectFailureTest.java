package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/** 直接调用生产对象页构建；只注入纯配置状态，不创建Minecraft、窗口或世界对象。 */
public final class ConfigurationObjectFailureTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] args)throws Exception {
        failedObjectPage(false);
        failedObjectPage(true);
        storageAndDeposit();
        escapeDuringWrite();
        System.out.println("ConfigurationObjectFailureTest: "+checks+" checks passed");
    }
    private static void failedObjectPage(boolean fluid)throws Exception {
        ExecutionPlan plan=plan(fluid);StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0);
        ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,3);
        ConfigurationClient client=bare(saved,marker);
        ConfigurationRead.Request capabilities=request(saved,marker,ConfigurationRead.Kind.CAPABILITIES);
        set(client,"objectCapabilities",ConfigurationRead.Result.capabilities(capabilities,
                fluid?Arrays.asList("inventory","fluid"):Collections.singletonList("inventory"),
                fluid?Collections.<String,String>emptyMap():Collections.singletonMap("fluid","不支持流体")));
        set(client,"capabilitiesMarker",marker);
        set(client,"readResult",ConfigurationRead.Result.failed(request(saved,marker,ConfigurationRead.Kind.INVENTORY),"原始访问面冲突"));
        set(client,"notice","本次用途未保存：原始访问面冲突；对象和编辑保留");
        WorldConfigurationPanel.View view=view(client);
        check(Collections.frequency(view.actions,WorldConfigurationPanel.Action.RECHECK)==1,"错误页只提供一个重新检查入口");
        check(view.actions.size()<=8&&view.enabled.contains(WorldConfigurationPanel.Action.RECHECK),"全用途对象错误态不超按钮预算且能重查");
        check(view.actions.contains(WorldConfigurationPanel.Action.CLOSE)&&view.notice.contains("原始访问面冲突"),"原始失败可见且能结束，不被二次面板异常遮住");
        check(get(client,"bindings")==saved&&((ConfigurationDraft)get(client,"draft")).markers.get(0)==marker,"失败页构建保留同一配置、对象与编辑");
    }
    private static void storageAndDeposit()throws Exception {
        ExecutionPlan plan=plan(false);
        TaskConfiguration.Endpoint station=TaskConfiguration.Endpoint.block("world",0,7,4,2,"minecraft-furnace",1,0,-1);
        TaskConfiguration.Endpoint west=TaskConfiguration.Endpoint.inventory("world",0,1,4,2,27,0,4);
        StationBindings saved=StationBindings.empty(plan,"world","episode",PLAYER,0).putFurnaceConfiguration(
                FurnaceSelection.fromCapturedPlan(plan),station,MachineInputConfiguration.empty(plan,0).assign(0,"raw"),Collections.singleton(2))
                .replaceSlots(0,TaskConfiguration.Role.DEPOSIT,west,27,Collections.singletonList(1));
        String before=saved.toData().toString();
        StationBindings separate=saved.putStorageContainer(TaskConfiguration.Endpoint.inventory("world",0,1,4,2,27,0,3),27);
        check(separate.storageContainers.get(0).side==3&&separate.bindings.get(0).endpoint.side==4,"已确认各用途独立面；新来源南面保旧接收西面，不要求绕面重选");
        check(before.equals(saved.toData().toString())&&saved.bindings.size()==1&&saved.storageContainers.isEmpty(),"编辑新用途不改原不可变绑定或扩大旧接收范围");
        StationBindings ready=saved.putStorageContainer(west,27);
        check(ready.executionBindings().logisticsConfiguration().bindingsFor(0,TaskConfiguration.Role.SOURCE).size()==27
                &&ready.bindings.size()==1&&ready.machineInput(0).materials.get(0).equals("raw"),"同箱同面加入共享来源后完整可执行且保收货/投入");
        try{saved.executionBindings();throw new AssertionError("空仓储不能执行");}
        catch(IllegalArgumentException rejected){check(rejected.getMessage().contains("共享仓储"),"开始禁用直接指出缺共享仓储");}
    }
    private static ConfigurationRead.Request request(StationBindings saved,ConfigurationDraft.Marker at,ConfigurationRead.Kind kind){return new ConfigurationRead.Request("lease",saved.worldKey,saved.episode,PLAYER,saved.plan.snapshotId,0,at.x,at.y,at.z,saved.revision,kind,at.side);}
    private static void escapeDuringWrite()throws Exception {
        StationBindings saved=StationBindings.empty(plan(false),"world","episode",PLAYER,0);
        ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,4);
        ConfigurationClient client=bare(saved,marker);Object menu=new Object();FakeGame game=new FakeGame();
        ConfigurationClient.NativeUi ui=(ConfigurationClient.NativeUi)allocate(ConfigurationClient.NativeUi.class);
        field(ConfigurationClient.NativeUi.class,"minecraft").set(ui,game);
        field(ConfigurationClient.NativeUi.class,"currentScreen").set(ui,FakeGame.class.getField("screen"));
        field(ConfigurationClient.NativeUi.class,"display").set(ui,FakeGame.class.getMethod("display",Object.class));
        TreeConfigurationFlow flow=new TreeConfigurationFlow();flow.open(new Object());flow.ready();flow.object();
        ConfigurationSession session=new ConfigurationSession(new ConfigurationSession.Ports(){
            public String begin(){return "lease";}public boolean ready(String token){return true;}public Object openCamera(){return new Object();}
            public boolean validCamera(Object camera){return true;}public void closeCamera(Object camera){throw new IllegalStateException("测试关闭未确认");}public void end(String token){ }
        });
        session.open("world","episode",PLAYER,0);session.tick("world","episode",PLAYER,0);set(client,"session",session);
        set(client,"ui",ui);set(client,"treeFlow",flow);set(client,"menu",menu);set(client,"objectMenuBindings",saved);
        set(client,"objectMenuMarker",marker);set(client,"objectMenuGeneration",flow.generation());set(client,"objectMenuNode",0);
        java.util.concurrent.FutureTask<java.nio.file.Path> writing=new java.util.concurrent.FutureTask<java.nio.file.Path>(()->java.nio.file.Paths.get("not-written"));
        set(client,"bindingSaving",writing);Method recover=ConfigurationClient.class.getDeclaredMethod("recoverClosedObjectPanel");recover.setAccessible(true);
        check(Boolean.TRUE.equals(recover.invoke(client))&&game.screen==menu,"保存Future未结束时Esc重开原页，保留回执归属");
        check(get(client,"bindingSaving")==writing&&!writing.isDone()&&get(client,"notice").toString().contains("等待"),"不取消、不重发写入，反馈明确等待");
        game.screen=new Object();check(!Boolean.TRUE.equals(recover.invoke(client)),"另一真实界面不被原对象页抢回");
        game.screen=null;set(client,"bindingSaving",null);set(client,"persistenceFailed",true);
        check(Boolean.TRUE.equals(recover.invoke(client))&&game.screen==menu&&get(client,"notice").toString().contains("取消未保存"),"保存失败Esc保留重试/取消入口，不伪称已保存");
        game.screen=null;session.close();
        check(session.phase()==ConfigurationSession.Phase.CLOSING&&!Boolean.TRUE.equals(recover.invoke(client))&&game.screen==null,"镜头关闭未确认的CLOSING状态不重开旧对象页");
    }
    public static final class FakeGame {public Object screen;public void display(Object value){screen=value;}}
    private static ExecutionPlan plan(boolean fluid){return ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",1,1,
            Collections.singletonMap("raw",1L),Collections.<String,Long>emptyMap(),fluid?Collections.singletonMap("water",1000L):Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));}
    private static ConfigurationClient bare(StationBindings saved,ConfigurationDraft.Marker marker)throws Exception {
        // 客户端正式构造器依赖Minecraft；仅测试分配纯状态壳后执行原生产objectView，不替代其逻辑。
        ConfigurationClient client=(ConfigurationClient)allocate(ConfigurationClient.class);
        set(client,"bindings",saved);set(client,"draft",ConfigurationDraft.empty("world","episode",PLAYER,0).mark(marker));
        set(client,"selectedSlots",new LinkedHashSet<Integer>());set(client,"workbenchChoices",Collections.emptyList());set(client,"furnaceChoices",Collections.emptyList());
        set(client,"machineChoices",Collections.singletonList(GenericMachineSelection.fromCapturedNode(saved.plan,0)));set(client,"selectedObjectLabel","箱子");
        Field page=ConfigurationClient.class.getDeclaredField("page");page.setAccessible(true);for(Object value:page.getType().getEnumConstants()){if(value.toString().equals("STORAGE")){page.set(client,value);}}
        set(client,"objectPurposeChosen",true);return client;
    }
    private static WorldConfigurationPanel.View view(ConfigurationClient client)throws Exception {Method method=ConfigurationClient.class.getDeclaredMethod("objectView");method.setAccessible(true);try{return (WorldConfigurationPanel.View)method.invoke(client);}catch(InvocationTargetException failure){throw (Exception)failure.getCause();}}
    private static Object get(Object target,String name)throws Exception {Field field=ConfigurationClient.class.getDeclaredField(name);field.setAccessible(true);return field.get(target);}
    private static void set(Object target,String name,Object value)throws Exception {Field field=ConfigurationClient.class.getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static Field field(Class<?> type,String name)throws Exception {Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}
    private static Object allocate(Class<?> wanted)throws Exception {Class<?> type=Class.forName("sun.misc.Unsafe");Field singleton=field(type,"theUnsafe");return type.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),wanted);}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
