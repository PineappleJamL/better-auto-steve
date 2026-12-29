package org.betterautosteve.client;

import java.lang.reflect.Field;

/** 仅在任务持有自己的非暂停界面时借用失焦设置，不保存到配置文件。 */
final class BackgroundTaskFocus {
    private Object settings;
    private Field pauseOnLostFocus;
    private boolean original;

    synchronized void retain(Object current)throws ReflectiveOperationException {
        if(settings!=current){
            restore();
            Field option=ConfigurationClient.NativeUi.field(current.getClass(),"pauseOnLostFocus","field_82881_y");
            original=option.getBoolean(current);
            option.setBoolean(current,false);
            settings=current;
            pauseOnLostFocus=option;
        }else if(pauseOnLostFocus.getBoolean(current)){
            pauseOnLostFocus.setBoolean(current,false);
        }
    }

    synchronized void restore()throws IllegalAccessException {
        if(settings==null){return;}
        pauseOnLostFocus.setBoolean(settings,original);
        settings=null;
        pauseOnLostFocus=null;
    }

    static boolean mayWalk(boolean ownedTaskScreen,boolean taskAuthorized,boolean configuring,
            boolean worldView,boolean foreground,boolean paused){
        if(paused){return false;}
        if(ownedTaskScreen){return taskAuthorized&&!configuring;}
        return worldView&&foreground;
    }
}
