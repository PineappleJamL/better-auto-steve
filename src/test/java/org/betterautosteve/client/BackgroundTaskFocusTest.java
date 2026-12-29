package org.betterautosteve.client;

public final class BackgroundTaskFocusTest {
    private BackgroundTaskFocusTest() { }

    public static void main(String[] args)throws Exception {
        BackgroundTaskFocus focus=new BackgroundTaskFocus();
        NamedSettings first=new NamedSettings();
        focus.restore();
        check(first.pauseOnLostFocus,"空闲时不修改设置");
        focus.retain(first);
        focus.retain(first);
        check(!first.pauseOnLostFocus,"任务期间关闭失焦暂停");
        first.pauseOnLostFocus=true;
        focus.retain(first);
        check(!first.pauseOnLostFocus,"任务期间保留临时覆盖");
        MappedSettings second=new MappedSettings();
        focus.retain(second);
        check(first.pauseOnLostFocus&&!second.field_82881_y,"设置对象替换时恢复原对象");
        focus.restore();
        focus.restore();
        check(!second.field_82881_y,"任务结束恢复原本关闭的设置");
        focus.retain(first);
        focus.restore();
        check(first.pauseOnLostFocus,"任务暂停后恢复原本开启的设置");
        check(BackgroundTaskFocus.mayWalk(true,true,false,false,false,false),"失焦且缺少鼠标捕获的任务仍可步行");
        check(!BackgroundTaskFocus.mayWalk(true,false,false,false,false,false),"Esc 撤权后不能继续步行");
        check(!BackgroundTaskFocus.mayWalk(true,true,false,false,false,true),"实际暂停时不能继续步行");
        check(!BackgroundTaskFocus.mayWalk(false,true,false,false,true,false),"第三方界面不能借任务授权");
        check(!BackgroundTaskFocus.mayWalk(false,false,true,true,false,false),"配置导航仍检查前台焦点");
        check(BackgroundTaskFocus.mayWalk(false,false,true,true,true,false),"前台配置正常步行");
        System.out.println("BackgroundTaskFocusTest: 12 checks passed");
    }

    private static final class NamedSettings { boolean pauseOnLostFocus=true; }
    private static final class MappedSettings { boolean field_82881_y; }
    private static void check(boolean result,String reason){if(!result){throw new AssertionError(reason);}}
}
