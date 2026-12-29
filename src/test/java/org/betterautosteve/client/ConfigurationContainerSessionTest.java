package org.betterautosteve.client;

public final class ConfigurationContainerSessionTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Fake ports = new Fake(); ConfigurationSession session = new ConfigurationSession(ports);
        session.open("w", "e", "p", 0); session.tick("w", "e", "p", 0);
        session.suspendCamera();
        check(session.phase() == ConfigurationSession.Phase.CONTAINER && session.camera() == null, "原生窗口前正规归还镜头");
        check(ports.closes == 1 && ports.ends == 0 && "token".equals(session.token()), "开窗保留配置租约");
        session.tick("w", "e", "p", 0);
        check(session.phase() == ConfigurationSession.Phase.CONTAINER && ports.opens == 1, "容器期间不重启镜头");
        session.resumeCamera();
        check(session.phase() == ConfigurationSession.Phase.CAMERA && ports.opens == 2, "双端关闭后可显式恢复镜头");
        ports.closeFail = true;
        try { session.suspendCamera(); throw new AssertionError("应拒关闭失败"); } catch (IllegalStateException expected) { checks++; }
        check(session.phase() == ConfigurationSession.Phase.CLOSING && session.camera() != null && ports.ends == 0, "失败保留清理句柄和租约");
        ports.closeFail = false; session.tick("w", "e", "p", 0);
        check(session.phase() == ConfigurationSession.Phase.CLOSED && ports.ends == 1, "恢复清理后释放租约");
        ports = new Fake(); session = new ConfigurationSession(ports);
        session.open("w", "e", "p", 0); session.tick("w", "e", "p", 0); session.suspendCamera();
        session.tick("w", "other", "p", 0);
        check(session.phase() == ConfigurationSession.Phase.CLOSED && ports.opens == 1, "窗口期间世界变化不恢复镜头");
        System.out.println("ConfigurationContainerSessionTest: " + checks + " checks");
    }
    private static void check(boolean value, String reason) { checks++; if (!value) { throw new AssertionError(reason); } }
    private static final class Fake implements ConfigurationSession.Ports {
        int opens, closes, ends; boolean closeFail;
        public String begin() { return "token"; }
        public boolean ready(String token) { return true; }
        public Object openCamera() { opens++; return new Object(); }
        public boolean validCamera(Object camera) { return true; }
        public void closeCamera(Object camera) { closes++; if (closeFail) { throw new IllegalStateException("关闭未知"); } }
        public void end(String token) { ends++; }
    }
}
