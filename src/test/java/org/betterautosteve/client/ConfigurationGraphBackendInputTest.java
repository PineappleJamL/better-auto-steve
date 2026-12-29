package org.betterautosteve.client;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.betterautosteve.plan.ExecutionPlan;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/** 同一回调中旧facade可无异常返回空事件；图必须读当前已认证的lwjglx后端。 */
public final class ConfigurationGraphBackendInputTest {
    private static int checks;
    private ConfigurationGraphBackendInputTest(){ }
    public static void main(String[] args)throws Exception {
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports/graph-backend-input")),"isolated-");
        compile(directory);
        List<URL> urls=new ArrayList<URL>();urls.add(directory.toUri().toURL());
        for(String entry:System.getProperty("java.class.path").split(java.io.File.pathSeparator)){urls.add(Paths.get(entry).toUri().toURL());}
        try(Isolated loader=new Isolated(urls.toArray(new URL[urls.size()]))){
            Class<?> client=loader.loadClass(ConfigurationClient.class.getName());
            check(client!=ConfigurationClient.class,"生产Client独立加载，不污染主测试或真实输入类");
            Class<?> legacy=loader.loadClass("org.lwjgl.input.Keyboard"),actual=loader.loadClass("org.lwjglx.input.Keyboard");
            check(!((Boolean)legacy.getMethod("getEventKeyState").invoke(null))&&((Integer)legacy.getMethod("getEventKey").invoke(null))==0,
                    "旧facade同回调返回false和key0，不靠异常暴露问题");
            check((Boolean)actual.getMethod("getEventKeyState").invoke(null)&&((Integer)actual.getMethod("getEventKey").invoke(null))==1,"真实后端为Esc按下");
            Class<?> uiType=loader.loadClass(client.getName()+"$NativeUi");Object ui=allocate(uiType);FullscreenGame game=new FullscreenGame();
            set(ui,"minecraft",game);set(ui,"settings",FullscreenGame.class.getField("settings"));
            set(ui,"fullscreenBinding",FullscreenSettings.class.getField("key"));set(ui,"keyCode",FullscreenKey.class.getMethod("code"));
            set(ui,"toggleFullscreen",FullscreenGame.class.getMethod("toggle"));set(ui,"repeatEvent",actual.getMethod("isRepeatEvent"));
            Object failureDialog=allocate(client);field(client,"graphFailure").set(failureDialog,"读取失败");
            set(failureDialog,"ui",ui);
            invoke(client,failureDialog,"graphKeyboard");
            check("".equals(field(client,"graphFailure").get(failureDialog)),"Esc只关闭失败弹窗，不访问退出配置或保存分支");
            Object instance=allocate(client);Field adding=field(client,"graphAdding");adding.setBoolean(instance,true);
            set(instance,"ui",ui);
            invoke(client,instance,"graphKeyboard");
            check(!adding.getBoolean(instance),"生产graphKeyboard读取真实后端Esc，关闭新增弹窗；旧facade不能吞掉全部键盘");
            check(field(client,"bindingSaving").get(instance)==null&&field(client,"readRequest").get(instance)==null,"关闭弹窗不派保存或世界读取");
            adding.setBoolean(instance,true);actual.getField("down").setBoolean(null,false);invoke(client,instance,"graphKeyboard");
            check(adding.getBoolean(instance),"键释放不关闭弹窗，不伪造按下");
            actual.getField("down").setBoolean(null,true);actual.getField("key").setInt(null,30);invoke(client,instance,"graphKeyboard");
            check(adding.getBoolean(instance),"其他按键不能当Esc");
            actual.getField("key").setInt(null,87);invoke(client,instance,"graphKeyboard");
            check(game.toggles==1&&adding.getBoolean(instance),"F11使用原生窗口切换且保留新增菜单");
            actual.getField("repeat").setBoolean(null,true);invoke(client,instance,"graphKeyboard");
            check(game.toggles==1,"长按F11不反复切换");
            actual.getField("repeat").setBoolean(null,false);game.settings.key.value=30;invoke(client,instance,"graphKeyboard");
            actual.getField("key").setInt(null,30);invoke(client,instance,"graphKeyboard");
            check(game.toggles==2,"按游戏设置中重新绑定的全屏键切换");
            Method mouse=client.getDeclaredMethod("readGraphMouseInput");mouse.setAccessible(true);
            int[] decoded=(int[])mouse.invoke(null);
            check(Arrays.equals(decoded,new int[]{155,277,0,120,1}),"图鼠标读取同一真实后端的坐标/左键/滚轮/按下，不消费旧facade空值");
            Class<?> realMouse=loader.loadClass("org.lwjglx.input.Mouse");realMouse.getField("down").setBoolean(null,false);realMouse.getField("wheel").setInt(null,0);
            int[] released=(int[])mouse.invoke(null);
            check(Arrays.equals(released,new int[]{155,277,0,0,0}),"鼠标释放与滚轮零保持原始事实，不重放按下");
            check(decoded!=released&&decoded[4]==1,"每次解码独立，不用下一事件改写先前结果");
            check(actual.getField("nextCalls").getInt(null)==0&&realMouse.getField("nextCalls").getInt(null)==0,
                    "读取只消费当前回调，不推进Keyboard.next或Mouse.next队列");
        }
        graphDispatch();
        System.out.println("ConfigurationGraphBackendInputTest: "+checks+" checks passed");
    }
    private static void compile(Path directory)throws IOException {
        Path legacy=directory.resolve("source/org/lwjgl/input/Keyboard.java"),actual=directory.resolve("source/org/lwjglx/input/Keyboard.java"),
                legacyMouse=directory.resolve("source/org/lwjgl/input/Mouse.java"),actualMouse=directory.resolve("source/org/lwjglx/input/Mouse.java");
        Files.createDirectories(legacy.getParent());Files.createDirectories(actual.getParent());
        Files.write(legacy,Arrays.asList("package org.lwjgl.input; public final class Keyboard {public static boolean getEventKeyState(){return false;}public static int getEventKey(){return 0;}}"),StandardCharsets.UTF_8);
        Files.write(actual,Arrays.asList("package org.lwjglx.input; public final class Keyboard {public static int nextCalls;public static boolean down=true, repeat;public static int key=1;public static boolean getEventKeyState(){return down;}public static int getEventKey(){return key;}public static boolean isRepeatEvent(){return repeat;}public static boolean next(){nextCalls++;throw new AssertionError(\"must not advance queue\");}}"),StandardCharsets.UTF_8);
        Files.write(legacyMouse,Arrays.asList("package org.lwjgl.input; public final class Mouse {public static int getEventX(){return 0;}public static int getEventY(){return 1440;}public static int getEventButton(){return -1;}public static int getEventDWheel(){return 0;}public static boolean getEventButtonState(){return false;}}"),StandardCharsets.UTF_8);
        Files.write(actualMouse,Arrays.asList("package org.lwjglx.input; public final class Mouse {public static int nextCalls;public static boolean down=true;public static int wheel=120;public static int getEventX(){return 155;}public static int getEventY(){return 277;}public static int getEventButton(){return 0;}public static int getEventDWheel(){return wheel;}public static boolean getEventButtonState(){return down;}public static boolean next(){nextCalls++;throw new AssertionError(\"must not advance queue\");}}"),StandardCharsets.UTF_8);
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();if(compiler==null){throw new AssertionError("需要完整JDK编译有界输入夹具");}
        int result=compiler.run(null,null,null,"--release","8","-encoding","UTF-8","-Xlint:all,-options","-Werror","-classpath",directory.toString(),"-d",directory.toString(),legacy.toString(),actual.toString(),legacyMouse.toString(),actualMouse.toString());
        check(result==0,"双namespace输入夹具strict编译");
    }
    private static void graphDispatch()throws Exception {
        ConfigurationClient client=(ConfigurationClient)allocate(ConfigurationClient.class);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,java.util.Collections.singletonMap("raw",1L),
                java.util.Collections.<String,Long>emptyMap(),java.util.Collections.<Integer>emptyList(),true);
        StationBindings bindings=StationBindings.empty(ExecutionPlan.compile("input-test",java.util.Collections.singletonList(recipe),java.util.Collections.singletonList(0)),
                "world","episode","00000000-0000-0000-0000-000000000001",0);
        bindings=bindings.putMachineConfiguration(GenericMachineSelection.fromCapturedNode(bindings.plan,0),
                org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,7,4,2,3,0,2),3,
                java.util.Arrays.asList(0,2),org.betterautosteve.task.MachineInputConfiguration.empty(bindings.plan,0).assign(0,"raw"),
                java.util.Collections.singleton(2));
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(bindings);ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,1100,750,2);
        set(client,"bindings",bindings);set(client,"bindingBaseline",bindings);set(client,"graph",graph);set(client,"graphLayout",layout);set(client,"graphSelected","");
        set(client,"draft",ConfigurationDraft.empty("world","episode","00000000-0000-0000-0000-000000000001",0));set(client,"selectedSlots",new java.util.LinkedHashSet<Integer>());
        set(client,"workbenchChoices",java.util.Collections.emptyList());set(client,"machineChoices",java.util.Collections.emptyList());set(client,"furnaceChoices",java.util.Collections.emptyList());
        TreeConfigurationFlow flow=new TreeConfigurationFlow();flow.open(new Object());flow.ready();flow.graph(new Object());set(client,"treeFlow",flow);
        Method dispatch=ConfigurationClient.class.getDeclaredMethod("dispatchGraphMouse",double.class,double.class,int.class,boolean.class,int.class);dispatch.setAccessible(true);
        dispatch.invoke(client,layout.addRect.x+2,layout.addRect.y+2,0,true,0);
        check(field(ConfigurationClient.class,"graphAdding").getBoolean(client),"生产解码后的左键可打开新增弹窗");
        dispatch.invoke(client,layout.detailRect.x+2,layout.detailRect.y+2,0,true,0);
        check(!field(ConfigurationClient.class,"graphAdding").getBoolean(client),"弹窗外单击只收起弹窗");
        LogisticsConfigurationGraph.Node node=graph.node("recipe:0");ConfigurationGraphLayout.Rect before=layout.nodeRect(node);
        dispatch.invoke(client,before.x+before.width/2,before.y+before.height/2,0,true,0);
        dispatch.invoke(client,before.x+before.width/2,before.y+before.height/2,0,false,0);
        check("recipe:0".equals(field(ConfigurationClient.class,"graphSelected").get(client)),"生产鼠标派发可选择实际配方节点");
        double blankX=layout.graphRect.x+layout.graphRect.width-12,blankY=layout.graphRect.y+layout.graphRect.height-12;
        dispatch.invoke(client,blankX,blankY,0,true,0);
        check(field(ConfigurationClient.class,"graphDragging").getBoolean(client),"左键空白启动画布平移");
        dispatch.invoke(client,blankX-20,blankY-10,-1,false,0);
        ConfigurationGraphLayout.Rect moved=layout.nodeRect(node);
        check(Math.abs(moved.x-before.x+20)<.000001&&Math.abs(moved.y-before.y+10)<.000001,"移动事件按实际坐标差平移图");
        dispatch.invoke(client,blankX-20,blankY-10,0,false,0);
        check(!field(ConfigurationClient.class,"graphDragging").getBoolean(client),"左键释放停止拖动");
        ConfigurationGraphLayout.Rect fixed=layout.nodeRect(node);dispatch.invoke(client,blankX-30,blankY-20,-1,false,0);
        check(layout.nodeRect(node).x==fixed.x&&layout.nodeRect(node).y==fixed.y,"释放后鼠标移动不继续平移");
        double anchorX=fixed.x+fixed.width/2,anchorY=fixed.y+fixed.height/2;
        dispatch.invoke(client,anchorX,anchorY,-1,false,120);ConfigurationGraphLayout.Rect zoomed=layout.nodeRect(node);
        check(layout.zoom()>1&&Math.abs(zoomed.x+zoomed.width/2-anchorX)<.000001&&Math.abs(zoomed.y+zoomed.height/2-anchorY)<.000001,
                "生产滚轮在鼠标锚点缩放，节点锚点不漂移");
        ConfigurationGraphLayout compact=ConfigurationGraphLayout.create(graph,320,180,3);
        set(client,"graphLayout",compact);set(client,"graphSelected","");set(client,"graphDetail",false);
        ConfigurationGraphLayout.Rect compactNode=compact.nodeRect(node);
        double nodeX=compactNode.x+compactNode.width/2,nodeY=compactNode.y+compactNode.height/2;
        dispatch.invoke(client,nodeX,nodeY,0,true,0);
        dispatch.invoke(client,nodeX,nodeY,0,false,0);
        Method compactDetail=ConfigurationClient.class.getDeclaredMethod("compactGraphDetail");compactDetail.setAccessible(true);
        check(compact.compact&&Boolean.TRUE.equals(compactDetail.invoke(client)),"小窗口点击对象打开全宽详情");
        double previousZoom=compact.zoom();
        dispatch.invoke(client,nodeX,nodeY,-1,false,-120);
        check(compact.zoom()==previousZoom,"详情滚轮不缩放被遮住的图");
        dispatch.invoke(client,compact.returnRect.x+1,compact.returnRect.y+1,0,true,0);
        check(Boolean.FALSE.equals(compactDetail.invoke(client)),"详情返回只关闭详情并回到图");
        check(field(ConfigurationClient.class,"bindings").get(client)==bindings&&field(ConfigurationClient.class,"bindingSaving").get(client)==null,
                "新增弹窗、选节点、平移缩放不保存配置或启动任务");

        ConfigurationGraphLayout serialWide=ConfigurationGraphLayout.create(graph,1100,750,2,true);
        set(client,"graphLayout",serialWide);
        dispatch.invoke(client,serialWide.addRect.x+2,serialWide.addRect.y+2,0,true,0);
        check(field(ConfigurationClient.class,"graphAdding").getBoolean(client),"串行宽窗的新增步骤可打开菜单");
        dispatch.invoke(client,serialWide.detailRect.x+2,serialWide.detailRect.y+2,0,true,0);
        TaskRuntimeHost host=(TaskRuntimeHost)allocate(TaskRuntimeHost.class);
        set(host,"published",java.util.Collections.emptyMap());
        set(client,"host",host);
        dispatch.invoke(client,serialWide.receiverRect.x+2,serialWide.receiverRect.y+2,0,true,0);
        StationBindings withStorage=(StationBindings)field(ConfigurationClient.class,"bindings").get(client);
        check(withStorage==bindings,"添加仓储只请求下拉菜单，不能直接新建节点或在上下文失效时保存");
    }
    private static void set(Object target,String name,Object value)throws Exception {field(target.getClass(),name).set(target,value);}
    private static Object allocate(Class<?> type)throws Exception {
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field singleton=field(unsafe,"theUnsafe");
        Object value=unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type);
        if(type.getName().equals(ConfigurationClient.class.getName())){
            for(String name:new String[]{"serialSaveError","serialDestination","serialAfterSave"}){field(type,name).set(value,"");}
        }
        return value;
    }
    private static Field field(Class<?> type,String name)throws Exception {Field value=type.getDeclaredField(name);value.setAccessible(true);return value;}
    private static void invoke(Class<?> type,Object instance,String name)throws Exception {
        Method value=type.getDeclaredMethod(name);value.setAccessible(true);
        try{value.invoke(instance);}catch(InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof Exception){throw (Exception)cause;}if(cause instanceof Error){throw (Error)cause;}throw wrapped;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    public static final class FullscreenKey {int value=87;public int code(){return value;}}
    public static final class FullscreenSettings {public final FullscreenKey key=new FullscreenKey();}
    public static final class FullscreenGame {
        public final FullscreenSettings settings=new FullscreenSettings();
        int toggles;
        public void toggle(){toggles++;}
    }
    private static final class Isolated extends URLClassLoader {
        Isolated(URL[] urls){super(urls,ConfigurationGraphBackendInputTest.class.getClassLoader());}
        @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException {
            if(name.startsWith("org.betterautosteve.")||name.startsWith("org.lwjgl.input.")||name.startsWith("org.lwjglx.input.")){
                synchronized(getClassLoadingLock(name)){Class<?> loaded=findLoadedClass(name);if(loaded==null){loaded=findClass(name);}if(resolve){resolveClass(loaded);}return loaded;}
            }
            return super.loadClass(name,resolve);
        }
    }
}
