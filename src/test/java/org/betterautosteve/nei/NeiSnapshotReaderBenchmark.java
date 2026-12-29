package org.betterautosteve.nei;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** 手动运行的假树基准；没有墙钟断言，也不会加载 Minecraft。 */
public final class NeiSnapshotReaderBenchmark {
    private static final int WARMUPS = 3;
    private static final int SAMPLES = 10;
    private static volatile Object lastSnapshot;

    private NeiSnapshotReaderBenchmark() {}

    public static void main(String[] args) throws Exception {
        StringBuilder json = new StringBuilder();
        json.append("{\"benchmark\":\"NeiSnapshotReader.captureFields\",")
            .append("\"fixture\":\"materialized fake tree, one shared recipe, no Minecraft\",")
            .append("\"javaVersion\":").append(quote(System.getProperty("java.version"))).append(',')
            .append("\"vmName\":").append(quote(System.getProperty("java.vm.name"))).append(',')
            .append("\"javaVendor\":").append(quote(System.getProperty("java.vendor"))).append(',')
            .append("\"availableProcessors\":").append(Runtime.getRuntime().availableProcessors()).append(',')
            .append("\"warmupsPerSize\":").append(WARMUPS).append(',')
            .append("\"samplesPerSize\":").append(SAMPLES).append(',')
            .append("\"p95Method\":\"nearest rank; with ten samples p95 is the maximum\",")
            .append("\"results\":[");
        int[] sizes = { 64, 256, 512, 1024 };
        for (int i = 0; i < sizes.length; i++) {
            if (i > 0) {
                json.append(',');
            }
            if (sizes[i] <= 512) {
                measure(sizes[i], json);
            } else {
                measureRejection(sizes[i], json);
            }
        }
        json.append("]}");
        System.out.println(json.toString());
    }

    private static void measure(int size, StringBuilder output) throws Exception {
        NeiSnapshotReaderTest.FakeScreen screen = tree(size);
        NeiSnapshotReader reader = new NeiSnapshotReader(new NeiSnapshotReaderTest.FakeAccess());
        int warmupFailures = 0;
        for (int i = 0; i < WARMUPS; i++) {
            try {
                lastSnapshot = reader.captureFields(screen);
            } catch (ReflectiveOperationException failure) {
                warmupFailures++;
            }
        }
        long[] samples = new long[SAMPLES];
        List<String> failures = new ArrayList<String>();
        for (int i = 0; i < SAMPLES; i++) {
            long startedAt = System.nanoTime();
            try {
                lastSnapshot = reader.captureFields(screen);
            } catch (ReflectiveOperationException failure) {
                failures.add(failure.getMessage());
            } finally {
                samples[i] = System.nanoTime() - startedAt;
            }
        }
        long[] sorted = samples.clone();
        Arrays.sort(sorted);
        long medianNanos = (sorted[4] + sorted[5]) / 2L;
        output.append("{\"nodes\":").append(size).append(",\"status\":\"measured\"")
            .append(",\"medianNanos\":").append(medianNanos)
            .append(",\"p95Nanos\":").append(sorted[9])
            .append(",\"minNanos\":").append(sorted[0])
            .append(",\"warmupFailures\":").append(warmupFailures)
            .append(",\"captureFailures\":").append(failures.size())
            .append(",\"samplesNanos\":[");
        for (int i = 0; i < samples.length; i++) {
            if (i > 0) {
                output.append(',');
            }
            output.append(samples[i]);
        }
        output.append("],\"errors\":[");
        for (int i = 0; i < failures.size(); i++) {
            if (i > 0) {
                output.append(',');
            }
            output.append(quote(failures.get(i)));
        }
        output.append("]}");
    }

    private static void measureRejection(int size, StringBuilder output) throws Exception {
        NeiSnapshotReaderTest.FakeScreen screen = tree(size);
        NeiSnapshotReader reader = new NeiSnapshotReader(new NeiSnapshotReaderTest.FakeAccess());
        String reason = "";
        boolean rejected = false;
        long startedAt = System.nanoTime();
        try {
            lastSnapshot = reader.captureFields(screen);
        } catch (ReflectiveOperationException failure) {
            rejected = true;
            reason = failure.getMessage();
        }
        long elapsed = System.nanoTime() - startedAt;
        output.append("{\"nodes\":").append(size)
            .append(",\"status\":").append(quote(rejected ? "rejected" : "unexpectedly accepted"))
            .append(",\"elapsedNanos\":").append(elapsed)
            .append(",\"reason\":").append(quote(reason)).append('}');
    }

    @SuppressWarnings("unchecked")
    private static NeiSnapshotReaderTest.FakeScreen tree(int size) throws Exception {
        NeiSnapshotReaderTest.FakeScreen screen = new NeiSnapshotReaderTest.FakeScreen();
        Object math = field(screen, "math");
        List<NeiSnapshotReaderTest.FakeNode> nodes =
            (List<NeiSnapshotReaderTest.FakeNode>) field(math, "items");
        List<NeiSnapshotReaderTest.FakeNode> roots =
            (List<NeiSnapshotReaderTest.FakeNode>) field(math, "rootSlots");
        Map<NeiSnapshotReaderTest.FakeNode, NeiSnapshotReaderTest.FakeNode> parents =
            (Map<NeiSnapshotReaderTest.FakeNode, NeiSnapshotReaderTest.FakeNode>) field(math, "parentOf");
        Map<NeiSnapshotReaderTest.FakeNode, List<NeiSnapshotReaderTest.FakeNode>> children =
            (Map<NeiSnapshotReaderTest.FakeNode, List<NeiSnapshotReaderTest.FakeNode>>) field(math, "childrenOf");
        NeiSnapshotReaderTest.FakeRecipeId recipe = new NeiSnapshotReaderTest.FakeRecipeId();
        for (int i = 0; i < size; i++) {
            nodes.add(new NeiSnapshotReaderTest.FakeNode(new NeiSnapshotReaderTest.FakeBookmark(
                recipe, "filled-cell", 2000L, 2L, 1000)));
        }
        NeiSnapshotReaderTest.FakeNode root = nodes.get(0);
        roots.add(root);
        List<NeiSnapshotReaderTest.FakeNode> childNodes =
            new ArrayList<NeiSnapshotReaderTest.FakeNode>();
        for (int i = 1; i < size; i++) {
            parents.put(nodes.get(i), root);
            childNodes.add(nodes.get(i));
        }
        children.put(root, childNodes);
        return screen;
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static String quote(String text) {
        // 使用 ASCII JSON，避免 Windows 控制台编码损坏中文拒绝原因。
        StringBuilder quoted = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (value == '\\' || value == '"') {
                quoted.append('\\').append(value);
            } else if (value < 32 || value > 126) {
                String hex = Integer.toHexString(value);
                quoted.append("\\u");
                for (int padding = hex.length(); padding < 4; padding++) {
                    quoted.append('0');
                }
                quoted.append(hex);
            } else {
                quoted.append(value);
            }
        }
        return quoted.append('"').toString();
    }
}
