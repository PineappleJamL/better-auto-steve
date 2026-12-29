package org.betterautosteve.client;

public final class ConfigurationSessionTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Fake io=new Fake(); ConfigurationSession session=new ConfigurationSession(io);
        session.open("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.WAITING,"先等暂停与释放确认");
        session.tick("world","episode","player",0);check(io.opens==0,"没有ACK不切镜头");
        io.ready=true;session.tick("world","episode","player",0);
        check(io.opens==1&&session.phase()==ConfigurationSession.Phase.CAMERA,"同身份确认才切镜头");
        session.usePlayer();
        check(session.phase()==ConfigurationSession.Phase.PLAYER&&session.editing()&&session.camera()==null&&io.closes==1&&io.ends==0,"本体选点归还自有镜头并保留配置租约");
        session.suspendCamera();
        check(session.phase()==ConfigurationSession.Phase.CONTAINER&&io.closes==1,"本体选点直接交接原生容器");
        session.resumeCamera();
        check(session.phase()==ConfigurationSession.Phase.PLAYER&&io.opens==1,"原生容器关闭后恢复本体视角");
        session.useCamera();
        check(session.phase()==ConfigurationSession.Phase.CAMERA&&io.opens==2,"旧世界选点可按需恢复配置镜头");
        session.tick("other","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSED&&io.closes==2&&io.ends==1,"切世界撤销所有权");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0,false);
        session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.WAITING&&io.opens==0,"直接本体也需等暂停ACK");
        io.ready=true;session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.PLAYER&&session.editing()&&io.opens==0,"关系图直接使用身体，不启用配置镜头");
        io.ready=false;session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSED&&io.ends==1,"本体模式丢失配置租约时停止");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        io.ready=true;session.tick("world","episode","player",0);io.valid=false;
        session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSED,"第三方镜头替换停止配置");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        for(int i=0;i<101;i++){session.tick("world","episode","player",0);}
        check(session.phase()==ConfigurationSession.Phase.WAITING&&io.opens==0&&io.ends==0,"原身份下暂停ACK迟到时继续等待原token，零镜头动作");
        io.ready=true;session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CAMERA&&io.opens==1,"迟到的原ACK成功后仅启用一次镜头");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        for(int i=0;i<150;i++){session.tick("world","episode","player",0);}
        session.close();io.ready=true;session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSED&&io.opens==0&&io.ends==1,"长等待后Esc取消，迟到ACK不能重新打开镜头");
        io=new Fake();io.deny=true;session=new ConfigurationSession(io);
        session.open("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSED&&io.opens==0,"门闩拒绝不启镜头");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        io.ready=true;io.fail=true;session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSED&&io.ends==1,"镜头启用失败释放自己的门闩");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        session.close();session.close();check(io.ends==1,"退出幂等且无恢复动作");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        io.ready=true;session.tick("world","episode","player",0);io.closeFail=true;session.close();
        check(session.phase()==ConfigurationSession.Phase.CLOSING&&session.camera()!=null&&io.ends==0,"镜头关闭失败保留句柄和停止门闩");
        io.closeFail=false;session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSED&&io.closes==2&&io.ends==1,"下一tick重试恢复成功后才释放门闩");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        io.ready=true;session.tick("world","episode","player",0);io.closeFail=true;session.close();
        for(int i=0;i<20;i++){session.close();session.tick("world","episode","player",0);}
        check(io.closes==3&&io.ends==0&&session.phase()==ConfigurationSession.Phase.CLOSING,"重复错误不重置有界清理且门闩仍保留");
        io.closeFail=false;
        for(int i=0;i<40&&session.phase()==ConfigurationSession.Phase.CLOSING;i++){session.tick("world","episode","player",0);}
        check(session.phase()==ConfigurationSession.Phase.CLOSED&&io.ends==1&&io.closes==4,"原处镜头恢复后有界复查解除清理门，不要求标题或重启、不自动开新镜头");
        io=new Fake();session=new ConfigurationSession(io);session.open("world","episode","player",0);
        io.ready=true;io.fail=true;io.partial=true;io.closeFail=true;session.tick("world","episode","player",0);
        check(session.phase()==ConfigurationSession.Phase.CLOSING&&io.ends==0&&session.camera()!=null,"启用部分成功后状态未知也保留清理句柄和门闩");
        System.out.println("ConfigurationSessionTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements ConfigurationSession.Ports {
        boolean ready,valid=true,deny,fail,closeFail,partial;int opens,closes,ends;
        public String begin(){return deny?null:"token";}
        public boolean ready(String token){return ready;}
        public Object openCamera(){opens++;if(fail){throw new IllegalStateException("拒绝外部镜头");}return new Object();}
        public Object failedCamera(){return partial?new Object():null;}
        public boolean validCamera(Object camera){return valid;}
        public void closeCamera(Object camera){closes++;if(closeFail){throw new IllegalStateException("disable失败");}}
        public void end(String token){ends++;}
    }
}
