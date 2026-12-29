package org.betterautosteve.client;

import java.util.Objects;

/** 消费自己的原生按下计数；不依赖可能已被其它事件处理器改变的Keyboard当前事件。 */
final class ConfigurationKeys {
    enum Action { NONE, CONFIGURE, MARK }
    interface Access {
        int code(Action action) throws ReflectiveOperationException;
        /** 一次读取并清空本助手该绑定的pressTime，不改任何其它绑定。 */
        int takePresses(Action action) throws ReflectiveOperationException;
        boolean down(Action action) throws ReflectiveOperationException;
    }
    private final Access access;
    private String identity;
    private boolean initialized,gui,configureHeld,markHeld;
    private int configureCode,markCode;

    ConfigurationKeys(Access access){this.access=Objects.requireNonNull(access);}

    Action tick(String currentIdentity,boolean currentGui) throws ReflectiveOperationException {
        try{return readTick(currentIdentity,currentGui);}
        catch(ReflectiveOperationException | RuntimeException | LinkageError error){invalidate();throw error;}
    }
    // 读取不完整或被外层故障门跳过后，恢复首tick只排空；按住的旧输入必须释放后重按。
    void invalidate(){initialized=false;configureHeld=true;markHeld=true;}

    private Action readTick(String currentIdentity,boolean currentGui) throws ReflectiveOperationException {
        int configure=access.code(Action.CONFIGURE),mark=access.code(Action.MARK);
        // 只处理两项固定绑定，计数一次取走；即使数值异常也不逐次循环或保留积压。
        int configurePresses=access.takePresses(Action.CONFIGURE),markPresses=access.takePresses(Action.MARK);
        boolean configureDown=access.down(Action.CONFIGURE),markDown=access.down(Action.MARK);
        if(!validCode(configure)||!validCode(mark)||!validCount(configurePresses)||!validCount(markPresses)){
            throw new IllegalStateException("配置键盘绑定或原生按下计数异常");
        }
        boolean changed=!initialized||!Objects.equals(identity,currentIdentity)||gui!=currentGui
                ||configureCode!=configure||markCode!=mark;
        identity=currentIdentity;gui=currentGui;configureCode=configure;markCode=mark;initialized=true;
        if(changed||currentGui||currentIdentity==null||currentIdentity.isEmpty()||configure!=0&&configure==mark){
            // GUI、世界及改键边界排空旧计数，并把已按住的键当作旧输入，须释放后再按。
            configureHeld=configureDown;markHeld=markDown;return Action.NONE;
        }
        boolean configuration=configure!=0&&!configureHeld&&configurePresses>0;
        boolean marking=mark!=0&&!markHeld&&markPresses>0;
        // 按住期间的系统repeat计数全部丢弃；释放这一tick也不重放按住尾部计数。
        configureHeld=configureDown;markHeld=markDown;
        if(configuration){return Action.CONFIGURE;}
        return marking?Action.MARK:Action.NONE;
    }
    private static boolean validCode(int value){return value>=0&&value<256;}
    private static boolean validCount(int value){return value>=0&&value<=1024;}
}
