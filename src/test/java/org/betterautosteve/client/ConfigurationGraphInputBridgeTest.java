package org.betterautosteve.client;

/** 独立关系图只向当前屏幕、当前线程分发输入；失效或异常始终吞事件。 */
public final class ConfigurationGraphInputBridgeTest {
    private static int checks;
    private ConfigurationGraphInputBridgeTest(){ }
    public static void main(String[] args)throws Exception {
        Object screen=new Object(),other=new Object();Fake first=new Fake();
        ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        check(first.mouse==0&&first.keys==0,"未绑定输入直接吞掉");
        reject(()->ConfigurationGraphInputBridge.attach(null,first));reject(()->ConfigurationGraphInputBridge.attach(screen,null));
        ConfigurationGraphInputBridge.attach(screen,first);
        ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        check(first.mouse==1&&first.keys==1&&first.validated==screen,"有效输入收到同一屏幕身份");
        ConfigurationGraphInputBridge.mouse(other);ConfigurationGraphInputBridge.keyboard(other);
        check(first.mouse==1&&first.keys==1&&first.failures==0,"未知屏幕不触发任何GUI回调");
        first.valid=false;ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        check(first.mouse==1&&first.keys==1&&first.failures==2,"失效屏幕只反馈失败，不继续解码");
        first.valid=true;first.failInput=true;ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        check(first.failures==4,"输入异常反馈并吞掉");
        first.failInput=false;first.linkage=true;ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        check(first.failures==6,"链接异常反馈并吞掉");
        first.failCallback=true;ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        check(first.failures==8,"失败回调再异常仍保输入屏障");
        first.linkage=false;first.failCallback=false;
        final boolean[] denied={false};
        Thread foreign=new Thread(()->{
            ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
            ConfigurationGraphInputBridge.detach(screen);
            try{ConfigurationGraphInputBridge.attach(other,new Fake());}catch(IllegalStateException expected){denied[0]=true;}
        });foreign.start();foreign.join();
        check(denied[0]&&first.mouse==1&&first.keys==1&&first.failures==8,"非owner线程不能分发、替换或解除会话");
        ConfigurationGraphInputBridge.mouse(screen);check(first.mouse==2,"外线程detach不解除当前屏幕");
        Fake next=new Fake();ConfigurationGraphInputBridge.attach(other,next);
        ConfigurationGraphInputBridge.detach(screen);ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        ConfigurationGraphInputBridge.mouse(other);ConfigurationGraphInputBridge.keyboard(other);
        check(first.mouse==2&&first.keys==1&&next.mouse==1&&next.keys==1,"换屏后迟到事件及旧屏detach均不影响新会话");
        ConfigurationGraphInputBridge.detach(other);ConfigurationGraphInputBridge.mouse(other);ConfigurationGraphInputBridge.keyboard(other);
        check(next.mouse==1&&next.keys==1,"关闭后输入继续吞掉");
        Fake tail=new Fake();ConfigurationGraphInputBridge.attach(screen,tail);
        tail.leaveOnMouse=true;ConfigurationGraphInputBridge.mouse(screen);
        ConfigurationGraphInputBridge.mouse(screen);ConfigurationGraphInputBridge.keyboard(screen);
        check(tail.mouse==1&&tail.keys==0&&tail.failures==0,"正常离图后旧窗口队列尾事件不能关闭新流程");
        tail.current=true;tail.valid=true;tail.leaveOnMouse=false;ConfigurationGraphInputBridge.mouse(screen);
        check(tail.mouse==2,"回到当前图后输入恢复");
        tail.valid=false;ConfigurationGraphInputBridge.mouse(screen);
        check(tail.failures==1,"当前窗口真实身份失效仍报告错误");ConfigurationGraphInputBridge.detach(screen);
        System.out.println("ConfigurationGraphInputBridgeTest: "+checks+" checks passed");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private interface Action{void run();}
    private static void reject(Action action){try{action.run();throw new AssertionError("空会话应拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static final class Fake implements ConfigurationGraphInputBridge.Handler {
        boolean valid=true,failInput,linkage,failCallback,current=true,leaveOnMouse;Object validated;int mouse,keys,failures;
        public boolean accepts(Object screen){return current;}
        public boolean valid(Object screen){validated=screen;return valid;}
        public void mouse(){if(failInput){throw new IllegalStateException("mouse");}if(linkage){throw new LinkageError("mouse");}mouse++;if(leaveOnMouse){current=false;valid=false;}}
        public void keyboard(){if(failInput){throw new IllegalStateException("key");}if(linkage){throw new LinkageError("key");}keys++;}
        public void failed(Throwable error){failures++;if(failCallback){throw new IllegalStateException("close");}}
    }
}
