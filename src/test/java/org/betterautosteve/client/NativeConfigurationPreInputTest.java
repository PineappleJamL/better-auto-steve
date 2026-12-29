package org.betterautosteve.client;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.IEventListener;
import cpw.mods.fml.common.eventhandler.ListenerList;

public final class NativeConfigurationPreInputTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        warmedSiblings();
        Object gui=new Object();Fake owner=new Fake(gui);
        NativeConfigurationPreInput barrier=new NativeConfigurationPreInput(Mouse.class,Keyboard.class,Input.class.getField("gui"),owner);
        ListenerList mouseList=new ListenerList(),keyboardList=new ListenerList();
        mouseList.getListeners(0);keyboardList.getListeners(0);
        Bus bus=new Bus();bus.observed=barrier;
        barrier.attach(bus,0,new Mouse(null,mouseList),new Keyboard(null,keyboardList));
        check(barrier.active()&&bus.posts==2&&!bus.activeDuringProbe,"两个真实列表probe前不active，全部成功后才激活");
        check(owner.inputs==0&&owner.failures==0,"已取消probe不执行编辑或失败回调");
        IEventListener high=event->{if(!event.isCanceled()){owner.nativeInputs++;}};
        mouseList.register(0,EventPriority.HIGH,high);keyboardList.register(0,EventPriority.HIGH,high);
        Mouse actualMouse=new Mouse(gui,mouseList);owner.observed=actualMouse;bus.post(actualMouse);
        Keyboard actualKey=new Keyboard(gui,keyboardList);owner.observed=actualKey;bus.post(actualKey);
        check(actualMouse.isCanceled()&&actualKey.isCanceled()&&owner.inputs==2&&owner.nativeInputs==0,
                "两叶列表实际HIGHEST派发均先取消，再解码；HIGH不能移动原槽");
        owner.inputs=0;
        Mouse mouse=new Mouse(gui);owner.observed=mouse;barrier.event(mouse);high(mouse,owner);
        check(mouse.isCanceled()&&owner.nativeInputs==0,"Pre必须先取消，MUI2 HIGH不能移动原槽");
        check(owner.inputs==1&&owner.sawCanceled,"助手只在取消后解码一次");
        barrier.event(mouse);check(owner.inputs==1&&owner.failures==1,"同一Pre重派发不重复编辑");
        Keyboard key=new Keyboard(gui);key.setCanceled(true);barrier.event(key);
        check(owner.inputs==1&&owner.failures==2,"上游已经取消的输入不产生配置动作");
        Keyboard other=new Keyboard(new Object());barrier.event(other);
        check(!other.isCanceled()&&owner.failures==2,"其他界面完全不介入");
        owner.throwInput=true;Keyboard bad=new Keyboard(gui);barrier.event(bad);high(bad,owner);
        check(bad.isCanceled()&&owner.failures==3&&owner.nativeInputs==0,"解码异常保留取消并请求正常关闭");
        owner.throwInput=false;MouseChild child=new MouseChild(gui);barrier.event(child);
        check(child.isCanceled()&&owner.inputs==1&&owner.failures==4,"未知Pre子类也吞输入但不给编辑权限");
        owner.throwFailure=true;barrier.event(new Keyboard(gui));
        check(owner.inputs==2,"正常按键只解码一次");
        owner.throwInput=true;barrier.event(new Mouse(gui));
        check(owner.failures==5,"关闭回调异常不能向事件总线抛出并放开输入");
        owner.throwInput=false;int before=owner.inputs;
        Thread foreign=new Thread(()->barrier.event(new Mouse(gui)));foreign.start();foreign.join();
        check(owner.inputs==before,"非owner线程不碰GUI与配置回调");
        IEventListener owned=null;
        for(IEventListener candidate:mouseList.getListeners(0)){
            if(!(candidate instanceof EventPriority)&&candidate!=high){check(owned==null,"叶列表只有一个自有监听");owned=candidate;}
        }
        check(owned!=null,"取得实际已注册的独占自有监听");
        // 额外直接注册只核unregisterAll的自有身份范围；不冒充Hodgepodge派生缓存行为。
        ListenerList extra=new ListenerList();extra.register(0,EventPriority.HIGHEST,owned);extra.register(0,EventPriority.HIGH,high);
        barrier.close();barrier.close();
        check(!barrier.active(),"关闭和重复关闭均保持inactive");
        int closedOwns=owner.ownsCalls,closedInputs=owner.inputs,closedFailures=owner.failures;
        Mouse lateMouse=new Mouse(gui);Keyboard lateKeyboard=new Keyboard(gui);lateKeyboard.setCanceled(true);
        MouseChild lateChild=new MouseChild(gui);lateChild.setCanceled(true);
        barrier.event(lateMouse);barrier.event(lateKeyboard);barrier.event(lateChild);
        check(owner.ownsCalls==closedOwns&&owner.inputs==closedInputs&&owner.failures==closedFailures,
                "关闭后直接晚引用不再查询owner或触发任何回调");
        check(!lateMouse.isCanceled()&&lateKeyboard.isCanceled()&&lateChild.isCanceled(),"关闭后不改写晚事件的取消状态");
        check(!contains(extra.getListeners(0),owned)&&contains(extra.getListeners(0),high),
                "全注销只清自有listener，额外列表中的外部HIGH保持");
        extra.unregister(0,high);
        try{barrier.attach(new Bus(),0,new Mouse(null,mouseList),new Keyboard(null,keyboardList));throw new AssertionError("关闭屏障不能重新attach");}
        catch(IllegalStateException expected){checks++;}
        Mouse releasedMouse=new Mouse(gui,mouseList);Keyboard releasedKey=new Keyboard(gui,keyboardList);
        bus.post(releasedMouse);bus.post(releasedKey);
        check(!releasedMouse.isCanceled()&&!releasedKey.isCanceled()&&owner.nativeInputs==2,
                "关闭只移除自有叶监听，两个外部HIGH监听仍在");
        mouseList.unregister(0,high);keyboardList.unregister(0,high);
        failedAttach(gui,owner);
        System.out.println("NativeConfigurationPreInputTest: "+checks+" checks");
    }
    private static void warmedSiblings(){
        ListenerList.resize(1);
        ListenerList root=new ListenerList(),mouse=new ListenerList(root),keyboard=new ListenerList(root);
        mouse.getListeners(0);keyboard.getListeners(0);
        IEventListener listener=event->{ };
        root.register(0,EventPriority.HIGHEST,listener);
        check(contains(mouse.getListeners(0),listener),"根注册必须到达预热鼠标列表");
        check(!contains(keyboard.getListeners(0),listener),"精确Forge根注册会遗漏已预热键盘兄弟，不能再依赖根订阅");
        root.unregister(0,listener);
    }
    private static void failedAttach(Object gui,Fake owner)throws Exception {
        for(String failure:new String[]{"drop-keyboard","throw-keyboard","uncancel-keyboard"}){
            ListenerList mouse=new ListenerList(),keyboard=new ListenerList();
            NativeConfigurationPreInput barrier=new NativeConfigurationPreInput(Mouse.class,Keyboard.class,Input.class.getField("gui"),owner);
            Bus bus=new Bus();bus.failure=failure;
            try{barrier.attach(bus,0,new Mouse(null,mouse),new Keyboard(null,keyboard));throw new AssertionError("第二probe失败必须拒绝");}
            catch(ReflectiveOperationException|IllegalStateException expected){checks++;}
            check(!barrier.active()&&mouse.getListeners(0).length==0&&keyboard.getListeners(0).length==0,
                    "任一第二probe失败均注销两叶监听，不留下部分许可："+failure);
        }
        ListenerList shared=new ListenerList();
        NativeConfigurationPreInput barrier=new NativeConfigurationPreInput(Mouse.class,Keyboard.class,Input.class.getField("gui"),owner);
        try{barrier.attach(new Bus(),0,new Mouse(null,shared),new Keyboard(null,shared));throw new AssertionError("共享叶列表必须拒绝");}
        catch(IllegalStateException expected){checks++;}
        check(!barrier.active()&&shared.getListeners(0).length==0,"共享列表拒绝不注册，不重复解码");
        ListenerList first=new ListenerList(),second=new ListenerList();first.resizeLists(2);
        barrier=new NativeConfigurationPreInput(Mouse.class,Keyboard.class,Input.class.getField("gui"),owner);
        try{barrier.attach(new Bus(),1,new Mouse(null,first),new Keyboard(null,second));throw new AssertionError("第二注册失败必须拒绝");}
        catch(IndexOutOfBoundsException expected){checks++;}
        check(!barrier.active()&&first.getListeners(1).length>0&&second.getListeners(0).length==0,
                "人为无效busID令全注销同样越界时保留残余标记且始终inactive");
        try{barrier.attach(new Bus(),0,new Mouse(null,first),new Keyboard(null,second));throw new AssertionError("清理异常后禁止叠加重开");}
        catch(IllegalStateException expected){checks++;}
        // 正常EventBus构造器会先全局resize；这里只有单列表resize制造注册和清理双失败。
        ListenerList.resize(2);barrier.close();
        check(first.getListeners(1).length==0,"测试恢复合法总线容量后仍可重试只注销原自有监听");
        ListenerList unknown=new ListenerList(){ };
        barrier=new NativeConfigurationPreInput(Mouse.class,Keyboard.class,Input.class.getField("gui"),owner);
        try{barrier.attach(new Bus(),0,new Mouse(null,unknown),new Keyboard(null,new ListenerList()));throw new AssertionError("未知监听列表必须拒绝");}
        catch(IllegalStateException expected){checks++;}
        check(!barrier.active()&&unknown.getListeners(0).length==0,"未知列表拒绝无注册效果");
    }
    private static boolean contains(IEventListener[] listeners,IEventListener expected){
        for(IEventListener listener:listeners){if(listener==expected){return true;}}return false;
    }
    private static void high(Event event,Fake owner){if(!event.isCanceled()){owner.nativeInputs++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    public static class Input extends Event {
        public final Object gui;
        private final ListenerList listeners;
        Input(Object gui){this(gui,null);}
        Input(Object gui,ListenerList listeners){this.gui=gui;this.listeners=listeners;}
        @Override public boolean isCancelable(){return true;}
        @Override public ListenerList getListenerList(){return listeners;}
    }
    public static class Mouse extends Input {Mouse(Object gui){super(gui);}Mouse(Object gui,ListenerList listeners){super(gui,listeners);}}
    public static final class MouseChild extends Mouse {MouseChild(Object gui){super(gui);}}
    public static final class Keyboard extends Input {Keyboard(Object gui){super(gui);}Keyboard(Object gui,ListenerList listeners){super(gui,listeners);}}
    public static final class Bus {
        NativeConfigurationPreInput observed;String failure="";int posts;boolean activeDuringProbe;
        public boolean post(Event event){
            posts++;if(observed!=null&&observed.active()){activeDuringProbe=true;}
            if(event instanceof Keyboard){
                if("drop-keyboard".equals(failure)){return event.isCanceled();}
                if("throw-keyboard".equals(failure)){throw new IllegalStateException("post");}
            }
            for(IEventListener listener:event.getListenerList().getListeners(0)){listener.invoke(event);}
            if(event instanceof Keyboard&&"uncancel-keyboard".equals(failure)){event.setCanceled(false);}
            return event.isCanceled();
        }
    }
    private static final class Fake implements NativeConfigurationPreInput.Owner {
        final Object gui;Event observed;int inputs,nativeInputs,failures,ownsCalls;boolean sawCanceled,throwInput,throwFailure;
        Fake(Object gui){this.gui=gui;}
        public boolean owns(Object candidate){ownsCalls++;return gui==candidate;}
        public void input(boolean mouse){if(throwInput){throw new IllegalStateException("input");}inputs++;sawCanceled=observed.isCanceled();}
        public void failed(Throwable error){failures++;if(throwFailure){throw new IllegalStateException("close");}}
    }
}
