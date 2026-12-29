package org.betterautosteve.client;

public final class ConfigurationKeysTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Fake io=new Fake();ConfigurationKeys keys=new ConfigurationKeys(io);
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.NONE,"首次观察只建立上下文");
        io.configurePresses=1;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.CONFIGURE,"同tick短按已释放仍消费原生计数");
        check(io.configurePresses==0&&keys.tick("world/episode",false)==ConfigurationKeys.Action.NONE,"自己的计数只消费一次");
        io.configureDown=true;io.configurePresses=1;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.CONFIGURE,"首次按下触发一次");
        for(int i=0;i<4;i++){io.configurePresses=3;check(keys.tick("world/episode",false)==ConfigurationKeys.Action.NONE,"按住重复计数不重入");}
        io.configureDown=false;io.configurePresses=2;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.NONE,"释放这一tick丢弃长按尾随计数");
        io.configurePresses=1;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.CONFIGURE,"释放后可再短按");
        io.markPresses=1;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.MARK,"独立标记键");
        io.markDown=true;io.markPresses=1;
        check(keys.tick("world/episode",true)==ConfigurationKeys.Action.NONE,"GUI内排空且种下按住闩");
        io.markPresses=2;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.NONE,"关闭GUI仍按住不触发");
        io.markDown=false;io.markPresses=1;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.NONE,"GUI遗留按住释放不重放");
        io.markPresses=1;
        check(keys.tick("world/episode",false)==ConfigurationKeys.Action.MARK,"GUI释放后新短按允许");
        io.configurePresses=1;io.markPresses=1;
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.NONE,"跨世界代次排空两个旧计数");
        check(io.configurePresses==0&&io.markPresses==0,"身份切换不保留旧计数");
        io.configurePresses=1;io.markPresses=1;
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.CONFIGURE,"两个键同时触发配置优先且不标记");
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.NONE,"被合并标记不会下一tick迟发");
        io.configureCode=io.markCode;io.configurePresses=1;io.markPresses=1;
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.NONE,"同键绑定拒绝");
        io.configurePresses=1;io.markPresses=1;
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.NONE,"同键持续拒绝且排空");
        io.configureCode=101;io.configureDown=true;io.configurePresses=1;
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.NONE,"改键时不接受积压或当前按住");
        io.configureDown=false;keys.tick("new/episode",false);io.configurePresses=1;
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.CONFIGURE,"改键释放后新短按可触发");
        io.configureCode=0;io.configurePresses=1;
        check(keys.tick("new/episode",false)==ConfigurationKeys.Action.NONE,"未绑定键不触发");
        io.configureCode=300;
        rejected(keys,io,"超出键盘范围拒绝");
        io.configureCode=101;keys.tick("new/episode",false);io.configurePresses=-1;
        rejected(keys,io,"负计数拒绝");
        keys.tick("new/episode",false);io.markPresses=1025;
        rejected(keys,io,"异常大计数拒绝");
        io.markPresses=1;
        check(keys.tick(null,false)==ConfigurationKeys.Action.NONE,"无有效身份不授权输入");
        io.markPresses=1;
        check(keys.tick(null,false)==ConfigurationKeys.Action.NONE,"无身份持续排空");
        for(int failure=1;failure<=3;failure++){
            for(int stage=1;stage<=6;stage++){recovery(failure,stage);}
        }
        externallySuppressed();
        System.out.println("ConfigurationKeysTest: "+checks+" checks");
    }
    private static void externallySuppressed()throws Exception {
        Fake io=new Fake();ConfigurationKeys keys=new ConfigurationKeys(io);
        keys.tick("same/episode",false);
        // 模拟外层在读取ui.code/screen时失败，以及同码故障门连续跳过输入。
        keys.invalidate();io.configurePresses=1;io.markPresses=1;keys.invalidate();
        check(keys.tick("same/episode",false)==ConfigurationKeys.Action.NONE,"外层跳过读取后同码恢复只排空");
        check(io.configurePresses==0&&io.markPresses==0,"外层恢复排空两个旧计数");
        io.configurePresses=1;
        check(keys.tick("same/episode",false)==ConfigurationKeys.Action.CONFIGURE,"外层恢复后新短按可用");
    }
    private static void recovery(int failure,int stage)throws Exception {
        Fake io=new Fake();ConfigurationKeys keys=new ConfigurationKeys(io);
        keys.tick("same/episode",false);
        io.configurePresses=1;io.markPresses=1;io.failure=failure;io.failureStage=stage;
        boolean failed=false;
        try{keys.tick("same/episode",false);}catch(ReflectiveOperationException | IllegalStateException | LinkageError expected){failed=true;}
        check(failed,"输入读取故障必须被报告，故障类型="+failure+"，读取阶段="+stage);
        io.failure=0;io.configurePresses=1;io.markPresses=1;io.configureDown=true;io.markDown=true;
        check(keys.tick("same/episode",false)==ConfigurationKeys.Action.NONE,"同码恢复首tick不能重放故障期间旧按键");
        check(io.configurePresses==0&&io.markPresses==0,"恢复首tick排空两个自有计数");
        io.configurePresses=1;io.markPresses=1;
        check(keys.tick("same/episode",false)==ConfigurationKeys.Action.NONE,"恢复后仍按住须先释放");
        io.configureDown=false;io.markDown=false;io.configurePresses=1;io.markPresses=1;
        check(keys.tick("same/episode",false)==ConfigurationKeys.Action.NONE,"恢复后的释放tick丢弃尾随计数");
        io.markPresses=1;
        check(keys.tick("same/episode",false)==ConfigurationKeys.Action.MARK,"恢复并释放后的新短按可用");
    }
    private static void rejected(ConfigurationKeys keys,Fake io,String message)throws Exception {
        boolean failed=false;try{keys.tick("new/episode",false);}catch(IllegalStateException expected){failed=true;}
        check(failed,message);check(io.configurePresses==0&&io.markPresses==0,"异常也排空自己的输入，不改其它键");
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fake implements ConfigurationKeys.Access {
        int configureCode=101,markCode=102,configurePresses,markPresses;
        int failure,failureStage;
        boolean configureDown,markDown;
        private void fault(int stage)throws ReflectiveOperationException {
            if(failureStage!=stage||failure==0){return;}
            if(failure==1){throw new ReflectiveOperationException("测试输入反射故障");}
            if(failure==2){throw new IllegalStateException("测试原生输入包装故障");}
            throw new LinkageError("测试输入链接故障");
        }
        public int code(ConfigurationKeys.Action action)throws ReflectiveOperationException {fault(action==ConfigurationKeys.Action.CONFIGURE?1:2);return action==ConfigurationKeys.Action.CONFIGURE?configureCode:markCode;}
        public int takePresses(ConfigurationKeys.Action action)throws ReflectiveOperationException {fault(action==ConfigurationKeys.Action.CONFIGURE?3:4);if(action==ConfigurationKeys.Action.CONFIGURE){int count=configurePresses;configurePresses=0;return count;}int count=markPresses;markPresses=0;return count;}
        public boolean down(ConfigurationKeys.Action action)throws ReflectiveOperationException {fault(action==ConfigurationKeys.Action.CONFIGURE?5:6);return action==ConfigurationKeys.Action.CONFIGURE?configureDown:markDown;}
    }
}
