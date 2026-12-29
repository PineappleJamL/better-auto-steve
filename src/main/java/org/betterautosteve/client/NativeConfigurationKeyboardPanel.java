package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** MUI2 的 lwjgl3ify 直达键盘事件须由原屏幕中的官方顶层面板消费。 */
final class NativeConfigurationKeyboardPanel implements AutoCloseable {
    private static final String ROOT="com.cleanroommc.modularui.";
    private static final String PANEL="com/cleanroommc/modularui/screen/ModularPanel";
    private static final String GENERATED="org/betterautosteve/client/NativeConfigurationKeyboardPanelGenerated";
    private static final String KEY="me/eigenraven/lwjgl3ify/api/InputEvents$KeyEvent";
    private static final String TEXT="me/eigenraven/lwjgl3ify/api/InputEvents$TextEvent";
    private static final String PREFIX="gtnhwalking_configuration_keyboard_";
    private final Thread thread=Thread.currentThread();
    private final Object gui,screen,manager,main,container;
    private final Method guiScreen,screenManager,screenWrapper,screenContainer,screenActive,currentGui;
    private final Method managerScreen,managerMain,managerTop,hasPanel,panelScreen,panelOpen,closePanel;
    private Object panel;
    private boolean closed;

    static NativeConfigurationKeyboardPanel open(Object gui)throws ReflectiveOperationException {
        NativeConfigurationKeyboardPanel result=new NativeConfigurationKeyboardPanel(gui);
        try {result.install();return result;}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            try{result.close();}catch(RuntimeException cleanup){error.addSuppressed(cleanup);}throw error;
        }
    }

    private NativeConfigurationKeyboardPanel(Object gui)throws ReflectiveOperationException {
        if(gui==null){throw new IllegalArgumentException("MUI2键盘屏障缺少窗口");}
        this.gui=gui;
        ClassLoader loader=gui.getClass().getClassLoader();
        Class<?> wrapper=type(loader,ROOT+"screen.GuiContainerWrapper");
        if(gui.getClass()!=wrapper){throw new IllegalArgumentException("只支持精确MUI2原生容器窗口");}
        Class<?> screenType=type(loader,ROOT+"screen.ModularScreen"),managerType=type(loader,ROOT+"screen.PanelManager");
        Class<?> panelType=type(loader,PANEL.replace('/','.'));
        guiScreen=method(wrapper,"getScreen",screenType);
        screenManager=method(screenType,"getPanelManager",managerType);
        screenWrapper=method(screenType,"getScreenWrapper",type(loader,ROOT+"api.IMuiScreen"));
        screenContainer=method(screenType,"getContainer",type(loader,ROOT+"screen.ModularContainer"));
        screenActive=method(screenType,"isActive",boolean.class);
        currentGui=type(loader,ROOT+"screen.ClientScreenHandler").getMethod("getMCScreen");
        if(!Modifier.isStatic(currentGui.getModifiers())||currentGui.getReturnType()!=type(loader,"net.minecraft.client.gui.GuiScreen")){
            throw new IllegalArgumentException("MUI2当前窗口入口须为精确static协议");
        }
        managerScreen=method(managerType,"getScreen",screenType);managerMain=method(managerType,"getMainPanel",panelType);
        managerTop=method(managerType,"getTopMostPanel",panelType);hasPanel=method(managerType,"hasOpenPanel",boolean.class,panelType);
        panelScreen=method(panelType,"getScreen",screenType);panelOpen=method(panelType,"isOpen",boolean.class);
        closePanel=method(panelType,"closeIfOpen",void.class);
        screen=guiScreen.invoke(gui);manager=screen==null?null:screenManager.invoke(screen);
        main=manager==null?null:managerMain.invoke(manager);container=screen==null?null:screenContainer.invoke(screen);
        if(screen==null||manager==null||main==null||container==null||!sameWindow()){
            throw new IllegalStateException("MUI2原屏幕、主面板或容器身份不符");
        }
    }

    private void install()throws ReflectiveOperationException {
        ClassLoader loader=gui.getClass().getClassLoader();Class<?> panelType=type(loader,PANEL.replace('/','.'));
        Object open=method(manager.getClass(),"getOpenPanels",List.class).invoke(manager);
        if(!(open instanceof List<?>)||((List<?>)open).size()>64){throw new IllegalStateException("MUI2面板拓扑超出认证范围");}
        Method name=method(panelType,"getName",String.class);
        for(Object existing:(List<?>)open){
            if(!panelType.isInstance(existing)||String.valueOf(name.invoke(existing)).startsWith(PREFIX)){
                throw new IllegalStateException("MUI2已有配置键盘屏障或未知面板");
            }
        }
        panel=constructor(panelType,type(loader,KEY.replace('/','.')),type(loader,TEXT.replace('/','.')))
                .newInstance(PREFIX+UUID.randomUUID().toString());
        method(panelType,"fullScreenInvisible",panelType).invoke(panel);
        Class<?> handler=type(loader,ROOT+"api.IPanelHandler");
        method(manager.getClass(),"openPanel",void.class,panelType,handler).invoke(manager,panel,null);
        if(!active()){throw new IllegalStateException("MUI2配置键盘屏障未成为原屏幕顶层");}
    }

    boolean active(){
        if(closed||panel==null||Thread.currentThread()!=thread){return false;}
        try{return sameWindow()&&Boolean.TRUE.equals(hasPanel.invoke(manager,panel))
                &&Boolean.TRUE.equals(panelOpen.invoke(panel))&&panelScreen.invoke(panel)==screen&&managerTop.invoke(manager)==panel;}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){return false;}
    }

    /** 仅允许穿过助手自己的透明键盘层，原生弹窗和其他覆盖层仍阻止选槽。 */
    Object uncoveredMain(Object currentGui)throws ReflectiveOperationException {
        if(gui!=currentGui||!active()){return null;}
        Object open=manager.getClass().getMethod("getOpenPanels").invoke(manager);
        if(!(open instanceof List<?>)){return null;}
        List<?> layers=(List<?>)open;
        return layers.size()==2&&layers.get(0)==panel&&layers.get(1)==main?main:null;
    }

    private boolean sameWindow()throws ReflectiveOperationException {
        return currentGui.invoke(null)==gui&&guiScreen.invoke(gui)==screen&&screenWrapper.invoke(screen)==gui
                &&screenContainer.invoke(screen)==container&&screenManager.invoke(screen)==manager
                &&managerScreen.invoke(manager)==screen&&managerMain.invoke(manager)==main
                &&Boolean.TRUE.equals(screenActive.invoke(screen));
    }

    @Override public void close(){
        if(Thread.currentThread()!=thread){throw new IllegalStateException("MUI2键盘屏障须由原客户端线程关闭");}
        if(closed){return;}closed=true;
        if(panel==null){return;}
        try{
            // 原生窗口关闭会先销毁面板，此后 getScreen 会抛异常。先核原管理器是否仍持有面板。
            if(panel!=main&&screenManager.invoke(screen)==manager&&managerScreen.invoke(manager)==screen
                    &&Boolean.TRUE.equals(hasPanel.invoke(manager,panel))
                    &&panelScreen.invoke(panel)==screen&&managerMain.invoke(manager)!=panel){
                closePanel.invoke(panel);
                if(Boolean.TRUE.equals(hasPanel.invoke(manager,panel))){throw new IllegalStateException("MUI2配置键盘屏障仍未关闭");}
            }
        }catch(ReflectiveOperationException error){throw new IllegalStateException("MUI2配置键盘屏障关闭失败",error);}
    }

    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException {
        Class<?> value=Class.forName(name,false,loader);
        if(!Modifier.isPublic(value.getModifiers())){throw new IllegalArgumentException("MUI2协议类型须为public："+name);}
        return value;
    }
    private static Method method(Class<?> owner,String name,Class<?> result,Class<?>... parameters)throws NoSuchMethodException {
        Method value=owner.getMethod(name,parameters);
        if(value.getReturnType()!=result||!Modifier.isPublic(value.getModifiers())||Modifier.isStatic(value.getModifiers())){
            throw new IllegalArgumentException("MUI2入口协议不符："+name);
        }
        return value;
    }
    private static Constructor<?> constructor(Class<?> panelType,Class<?> keyType,Class<?> textType)
            throws ReflectiveOperationException {
        if(!PANEL.replace('/','.').equals(panelType.getName())||!KEY.replace('/','.').equals(keyType.getName())
                ||!TEXT.replace('/','.').equals(textType.getName())||Modifier.isFinal(panelType.getModifiers())||panelType.isInterface()){
            throw new IllegalArgumentException("仅允许精确MUI2普通面板及lwjgl3ify事件");
        }
        panelType.getConstructor(String.class);
        override(panelType,"onKeyEvent",keyType);override(panelType,"onTextEvent",textType);
        override(panelType,"disablePanelsBelow");override(panelType,"shouldAnimate");
        ClassLoader loader=panelType.getClassLoader();
        if(Class.forName(keyType.getName(),false,loader)!=keyType||Class.forName(textType.getName(),false,loader)!=textType){
            throw new IllegalArgumentException("MUI2面板及键盘事件加载身份不符");
        }
        Class<?> generated=new FixedLoader(loader).define();
        if(generated.getSuperclass()!=panelType){throw new IllegalArgumentException("MUI2生成面板父类身份不符");}
        return generated.getConstructor(String.class);
    }
    private static void override(Class<?> owner,String name,Class<?>... parameters)throws NoSuchMethodException {
        Method value=method(owner,name,boolean.class,parameters);int modifiers=value.getModifiers();
        if(Modifier.isStatic(modifiers)||Modifier.isFinal(modifiers)||Modifier.isAbstract(modifiers)){
            throw new IllegalArgumentException("MUI2面板入口不能安全覆盖："+name);
        }
    }

    /** 直达回调只消费；同一事件的旧队列仍由既有Pre屏障处理，避免重复字符或Esc。 */
    static byte[] bytes(){
        try{
            Pool pool=new Pool();int self=pool.type(GENERATED),parent=pool.type(PANEL),code=pool.utf("Code");
            int init=pool.member(10,parent,"<init>","(Ljava/lang/String;)V");
            Body[] bodies={
                new Body(pool,"<init>","(Ljava/lang/String;)V",2,2,0x2a,0x2b,0xb7,init>>>8,init,0xb1),
                new Body(pool,"onKeyEvent","(L"+KEY+";)Z",1,2,0x04,0xac),
                new Body(pool,"onTextEvent","(L"+TEXT+";)Z",1,2,0x04,0xac),
                // MUI2 会为禁用下层的面板绘制全屏遮罩，直接键盘回调已足以消费事件。
                new Body(pool,"disablePanelsBelow","()Z",1,1,0x03,0xac),
                new Body(pool,"shouldAnimate","()Z",1,1,0x03,0xac)
            };
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
            output.writeInt(0xcafebabe);output.writeShort(0);output.writeShort(52);pool.write(output);
            output.writeShort(0x31);output.writeShort(self);output.writeShort(parent);output.writeShort(0);output.writeShort(0);
            output.writeShort(bodies.length);for(Body body:bodies){body.write(output,code);}output.writeShort(0);
            output.flush();return buffer.toByteArray();
        }catch(IOException impossible){throw new AssertionError("MUI2固定面板模板编码失败",impossible);}
    }
    private static final class FixedLoader extends ClassLoader {
        FixedLoader(ClassLoader parent){super(parent);}
        Class<?> define(){byte[] value=bytes();return defineClass(GENERATED.replace('/','.'),value,0,value.length);}
    }
    private static final class Body {
        final int name,descriptor,stack,locals;final byte[] instructions;
        Body(Pool pool,String name,String descriptor,int stack,int locals,int... values)throws IOException {
            this.name=pool.utf(name);this.descriptor=pool.utf(descriptor);this.stack=stack;this.locals=locals;
            instructions=new byte[values.length];for(int i=0;i<values.length;i++){instructions[i]=(byte)values[i];}
        }
        void write(DataOutputStream output,int code)throws IOException {
            output.writeShort(1);output.writeShort(name);output.writeShort(descriptor);output.writeShort(1);output.writeShort(code);
            output.writeInt(12+instructions.length);output.writeShort(stack);output.writeShort(locals);
            output.writeInt(instructions.length);output.write(instructions);output.writeShort(0);output.writeShort(0);
        }
    }
    private static final class Pool {
        final List<byte[]> entries=new ArrayList<byte[]>();
        int utf(String value)throws IOException {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
            output.writeByte(1);output.writeUTF(value);entries.add(buffer.toByteArray());return entries.size();
        }
        int type(String value)throws IOException{return entry(7,utf(value));}
        int member(int tag,int owner,String name,String descriptor)throws IOException{return entry(tag,owner,entry(12,utf(name),utf(descriptor)));}
        int entry(int tag,int... values)throws IOException {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream output=new DataOutputStream(buffer);
            output.writeByte(tag);for(int value:values){output.writeShort(value);}entries.add(buffer.toByteArray());return entries.size();
        }
        void write(DataOutputStream output)throws IOException{output.writeShort(entries.size()+1);for(byte[] entry:entries){output.write(entry);}}
    }
}
