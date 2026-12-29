package org.betterautosteve.client;

public final class TreeCaptureDiagnosticsTest {
    public static void main(String[] args) {
        TreeCaptureDiagnostics diagnostics = new TreeCaptureDiagnostics();
        String tag = "{privateText:example}";
        String identity = TreeCaptureDiagnostics.identity("16:minecraft:planks:5:" + tag);
        check(identity.contains("minecraft:planks@5") && !identity.contains(tag), "记录物品与元数据，省略原始标签");
        check(!identity.equals(TreeCaptureDiagnostics.identity("16:minecraft:planks:5:{different:1}")), "不同标签保留可区分摘要");
        ReflectiveOperationException failure = TreeCaptureDiagnostics.rejection("原提示", "slot=7 item=" + identity);
        check("原提示".equals(failure.getMessage()), "保留原玩家提示");
        String report = diagnostics.report("任务预览", false, 10, "first", failure, 0);
        check(report.contains("group=10") && report.contains("capture=first") && report.contains("slot=7"), "日志包含失败上下文");
        ReflectiveOperationException mapping=TreeCaptureDiagnostics.rejection("原料映射失败",
                "scope=gt-native-consumable-inputs slotMap=[slot0={need=4}]");
        ReflectiveOperationException wrapped=TreeCaptureDiagnostics.rejection("原料映射失败","stage=recipe-source",mapping);
        String nested=diagnostics.report("打开配置",true,12,"slot-map",wrapped,4);
        check(nested.contains("stage=recipe-source")&&nested.contains("scope=gt-native-consumable-inputs")
                &&nested.contains("slot0="),"来源捕获日志保留原料槽候选映射细节");
        ReflectiveOperationException emptyInput=TreeCaptureDiagnostics.rejection("原生机器配方含空量或展示原料",
                "stage=machine-recipe-declared-input node=18 handler=gt.recipe.example slot=2 item=example:item@0 count=0");
        String emptyInputReport=diagnostics.report("打开配置",true,4,"empty-input",emptyInput,5);
        check(emptyInputReport.contains("node=18")&&emptyInputReport.contains("handler=gt.recipe.example")
                &&emptyInputReport.contains("slot=2")&&emptyInputReport.contains("count=0"),
                "零数量原生输入拒绝日志保留节点、处理器、槽位和数量");
        check(diagnostics.report("恢复配置", false, 10, "second", failure, 1) == null, "合并同一失败的后台重试");
        check(diagnostics.report("打开配置", true, 10, "third", failure, 2) != null, "玩家主动尝试有独立诊断");
        check(diagnostics.report("任务预览", false, 7, "fourth", failure, 3) != null, "另一书签组独立记录");
        check(diagnostics.report("任务预览", false, 7, "fifth", failure, 11_000_000_000L) != null, "重复失败限频后可重新记录");
        check(diagnostics.report("任务预览", false, 7, "sixth", new ReflectiveOperationException("unrelated"), 0) == null, "只记录提供过诊断字段的拒绝");
    }

    private static void check(boolean condition, String message) {
        if (!condition) { throw new AssertionError(message); }
    }
}
