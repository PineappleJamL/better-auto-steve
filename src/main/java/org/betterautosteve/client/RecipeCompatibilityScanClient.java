package org.betterautosteve.client;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import org.apache.logging.log4j.Logger;

/** 聊天命令控制的配方扫描；扫描对象始终由客户端线程读取。 */
public final class RecipeCompatibilityScanClient {
    private final Path reportDirectory;
    private final Logger log;
    private RecipeCompatibilityScan scan;
    private RecipeCompatibilityScan.Report report;
    private String message = "";
    private boolean reportOutcomeLogged;

    public RecipeCompatibilityScanClient(Path instance, Logger log) {
        if (instance == null || log == null) { throw new IllegalArgumentException("配方扫描入口参数缺失"); }
        reportDirectory = instance.resolve("config").resolve("gtnhwalking").resolve("recipe-reports");
        this.log = log;
    }

    public void registerCommand() throws ReflectiveOperationException {
        Class<?> handlerType = Class.forName("net.minecraftforge.client.ClientCommandHandler");
        Class<?> commandType = Class.forName("net.minecraft.command.ICommand");
        Object handler = handlerType.getField("instance").get(null);
        Object command = Proxy.newProxyInstance(commandType.getClassLoader(), new Class<?>[]{commandType},
                new ScanCommand(this));
        Method register = null;
        for (Method method : handlerType.getMethods()) {
            if (method.getParameterTypes().length == 1 && method.getParameterTypes()[0] == commandType
                    && ("registerCommand".equals(method.getName()) || "func_71560_a".equals(method.getName())
                    || "a".equals(method.getName()))) { register = method;break; }
        }
        if (register == null) { throw new NoSuchMethodException("ClientCommandHandler.registerCommand(ICommand)"); }
        register.invoke(handler, command);
        log.info("配方扫描聊天命令已注册：/betterautosteve-scan start|cancel|status");
    }

    @SubscribeEvent public void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || scan == null) { return; }
        RecipeCompatibilityScan.State state = scan.state();
        if (state == RecipeCompatibilityScan.State.RUNNING || state == RecipeCompatibilityScan.State.CANCELLING) {
            scan.tick();state = scan.state();
        }
        updateReportStatus();
    }

    void updateReportStatus() {
        if (scan == null) { return; }
        RecipeCompatibilityScan.State state = scan.state();
        if (state == RecipeCompatibilityScan.State.COMPLETE || state == RecipeCompatibilityScan.State.CANCELLED) {
            message = state == RecipeCompatibilityScan.State.COMPLETE ? "扫描完成" : "扫描已取消";
        } else if (state == RecipeCompatibilityScan.State.FAILED) {
            message = "扫描失败：" + scan.error();
        }
        if (report != null) {
            String failure = report.failure();
            if (!failure.isEmpty()) { message = "报告写入失败：" + failure; }
            if (terminal(state) && report.closed() && !reportOutcomeLogged) {
                if (failure.isEmpty()) {
                    log.info("配方兼容扫描结束 status={} scanned={} report={}", state, scan.scanned(), report.path());
                } else {
                    log.error("配方兼容扫描报告未完整写入 status={} scanned={} report={} reason={}",
                            state, scan.scanned(), report.path(), failure);
                }
                reportOutcomeLogged = true;
            }
        }
    }

    String execute(String[] arguments) {
        if (arguments == null || arguments.length != 1) { return "用法：/betterautosteve-scan start|cancel|status"; }
        String action = arguments[0];
        try {
            if ("start".equalsIgnoreCase(action)) {
                if (scan != null && (scan.state() == RecipeCompatibilityScan.State.RUNNING
                        || scan.state() == RecipeCompatibilityScan.State.CANCELLING)) { return "配方扫描已在运行。"; }
                return start();
            }
            if ("cancel".equalsIgnoreCase(action)) {
                if (scan == null || scan.state() != RecipeCompatibilityScan.State.RUNNING) { return "当前没有运行中的扫描。"; }
                scan.cancel();message = "正在安全停止并完成报告";return message;
            }
            if ("status".equalsIgnoreCase(action)) { return status(); }
            return "用法：/betterautosteve-scan start|cancel|status";
        } catch (Exception | LinkageError error) {
            message = "扫描失败：" + error.getClass().getSimpleName() + "：" + String.valueOf(error.getMessage());
            log.warn("无法启动手动配方兼容扫描", error);
            return message;
        }
    }

    private String start() throws Exception {
        JsonLinesRecipeReport nextReport = new JsonLinesRecipeReport(reportDirectory);
        scan = new RecipeCompatibilityScan(new NeiRecipeCompatibilitySource(), nextReport, 48, 2_000_000L);
        report = null;
        reportOutcomeLogged = false;
        if (!scan.start()) {
            log.error("配方兼容扫描启动失败 reason={}", scan.error());
            updateReportStatus();
            return message;
        }
        report = nextReport;
        message = "扫描中";
        log.info("手动配方兼容扫描已启动 total={} report={}", scan.total(), report.path());
        return "配方扫描已启动。总量 " + scan.total() + "。报告：" + report.path();
    }

    private String status() {
        if (scan == null) { return "尚未启动配方扫描。"; }
        RecipeCompatibilityScan.State state = scan.state();
        if (state == RecipeCompatibilityScan.State.RUNNING || state == RecipeCompatibilityScan.State.CANCELLING) {
            long workDone = scan.workDone(), workTotal = scan.workTotal();
            return message + "，进度 " + (workDone < 0 ? scan.scanned() : workDone) + "/"
                    + (workTotal < 0 ? scan.total() : workTotal) + "，记录 " + scan.scanned() + "/" + scan.total();
        }
        if (report == null) { return message; }
        String writing = report.closed() ? "" : "（报告写入中）";
        Path path = report.path();
        return message + writing + (path == null ? "" : "，报告 " + path);
    }

    private static boolean terminal(RecipeCompatibilityScan.State state) {
        return state == RecipeCompatibilityScan.State.COMPLETE || state == RecipeCompatibilityScan.State.CANCELLED
                || state == RecipeCompatibilityScan.State.FAILED;
    }

    private static Field field(Class<?> owner, String... names) throws NoSuchFieldException {
        for (String name : names) {
            for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
                try { Field value = type.getDeclaredField(name);value.setAccessible(true);return value; }
                catch (NoSuchFieldException absent) { /* 当前发行 MCP/SRG 名称候选。 */ }
            }
        }
        throw new NoSuchFieldException(names[0]);
    }

    private static final class ScanCommand implements InvocationHandler {
        private final RecipeCompatibilityScanClient owner;
        ScanCommand(RecipeCompatibilityScanClient owner) { this.owner=owner; }
        @Override public Object invoke(Object proxy,Method method,Object[] arguments) throws Throwable {
            String name=method.getName();
            if (matches(name,"getCommandName","func_71517_b") || "b".equals(name) && (arguments == null || arguments.length == 0)) {
                return "betterautosteve-scan";
            }
            if (matches(name,"getCommandUsage","func_71518_a","a")) { return "/betterautosteve-scan start|cancel|status"; }
            if (matches(name,"getCommandAliases","func_71514_a")) { return java.util.Collections.singletonList("gtnhwalking-scan"); }
            if (matches(name,"canCommandSenderUseCommand","func_71519_b")) { return Boolean.TRUE; }
            if (matches(name,"isUsernameIndex","func_82358_a")) { return Boolean.FALSE; }
            if (matches(name,"addTabCompletionOptions","func_71516_a")) { return java.util.Collections.emptyList(); }
            if ("compareTo".equals(name)) { return Integer.valueOf(0); }
            if ("toString".equals(name)) { return "GTNH recipe scan command"; }
            if ("hashCode".equals(name)) { return Integer.valueOf(System.identityHashCode(proxy)); }
            if ("equals".equals(name)) { return Boolean.valueOf(proxy == arguments[0]); }
            if (matches(name,"processCommand","func_71515_b") || "b".equals(name) && arguments != null && arguments.length == 2) {
                ScreenNotice.show(owner.execute((String[])arguments[1]));
                return null;
            }
            return null;
        }
        private static boolean matches(String actual,String... candidates) {
            for (String candidate : candidates) { if (candidate.equals(actual)) { return true; } }
            return false;
        }
    }
}
