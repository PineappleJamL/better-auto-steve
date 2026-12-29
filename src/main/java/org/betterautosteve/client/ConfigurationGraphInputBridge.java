package org.betterautosteve.client;

/** 关系图普通子类跨加载器的固定公共入口；未绑定及关闭后的输入也不回落原生处理。 */
public final class ConfigurationGraphInputBridge {
    interface Handler {
        default boolean accepts(Object screen)throws Exception{return true;}
        boolean valid(Object screen)throws Exception;
        void mouse()throws Exception;
        void keyboard()throws Exception;
        void failed(Throwable error);
    }
    private static volatile Binding current;
    private ConfigurationGraphInputBridge(){ }
    static void attach(Object screen,Handler handler){
        if(screen==null||handler==null){throw new IllegalArgumentException("缺少关系图输入会话");}
        Binding old=current;
        if(old!=null&&old.thread!=Thread.currentThread()){throw new IllegalStateException("关系图输入会话线程不符");}
        current=new Binding(screen,handler);
    }
    static void detach(Object screen){
        Binding value=current;
        if(value!=null&&value.screen==screen&&value.thread==Thread.currentThread()){current=null;}
    }
    public static void mouse(Object screen){dispatch(screen,true);}
    public static void keyboard(Object screen){dispatch(screen,false);}
    private static void dispatch(Object screen,boolean mouse){
        Binding value=current;
        if(value==null||value.screen!=screen||value.thread!=Thread.currentThread()){return;}
        try{
            if(!value.handler.accepts(screen)){return;}
            if(!value.handler.valid(screen)){throw new IllegalStateException("关系图窗口身份已失效");}
            if(mouse){value.handler.mouse();}else{value.handler.keyboard();}
        }catch(Exception|LinkageError error){
            try{value.handler.failed(error);}
            catch(RuntimeException|LinkageError ignored){/* 错误反馈失败也不恢复原生输入。 */}
        }
    }
    private static final class Binding {
        final Object screen;final Handler handler;final Thread thread=Thread.currentThread();
        Binding(Object screen,Handler handler){this.screen=screen;this.handler=handler;}
    }
}
