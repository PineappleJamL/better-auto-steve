package org.betterautosteve.client;

import com.google.gson.Gson;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 单线程流式写配方报告；客户端只做有界 offer，不执行磁盘写入。 */
final class JsonLinesRecipeReport implements RecipeCompatibilityScan.Report {
    private static final int QUEUE_CAPACITY = 16;
    private static final Gson JSON = new Gson();
    private final Path path;
    private final ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<String>(QUEUE_CAPACITY);
    private volatile String terminalLine;
    private volatile String failure = "";
    private volatile boolean closed;
    private long total = -1;
    private boolean begun;
    private String coverageJson = "{}";

    JsonLinesRecipeReport(Path directory) {
        if (directory == null) { throw new IllegalArgumentException("配方报告目录缺失"); }
        path = directory.resolve("recipe-compatibility-" + Instant.now().toString().replace(':', '-')
                + "-" + UUID.randomUUID().toString() + ".jsonl");
    }

    @Override public void begin(long total, String coverageJson) {
        if (begun || total < -1) { throw new IllegalStateException("配方报告已启动或总数无效"); }
        if (coverageJson == null || coverageJson.length() > 1024 * 1024) { throw new IllegalArgumentException("扫描覆盖说明缺失或超限"); }
        begun = true;this.total = total;this.coverageJson = coverageJson;
        Thread writer = new Thread(this::writeLoop, "betterautosteve-recipe-report");
        writer.setDaemon(true);
        writer.start();
    }

    @Override public boolean append(RecipeCompatibilityScan.Record record) {
        String jsonLine = record == null ? null : record.jsonLine;
        if (closed || !failure.isEmpty() || terminalLine != null || jsonLine == null
                || jsonLine.length() > RecipeCompatibilityScan.Record.MAX_CHARS) {
            return false;
        }
        return queue.offer(jsonLine);
    }

    @Override public void finish(String status, long scanned, long total, String error,
            Map<String,Long> categoryCounts, Map<String,Long> supportCounts) {
        if (terminalLine != null) { return; }
        terminalLine = "{\"type\":\"summary\",\"status\":\"" + escape(status) + "\",\"scanned\":" + scanned
                + ",\"total\":" + total + ",\"categoryCounts\":" + JSON.toJson(categoryCounts)
                + ",\"supportCounts\":" + JSON.toJson(supportCounts)
                + ",\"error\":\"" + escape(error == null ? "" : error) + "\"}";
    }

    @Override public Path path() { return path; }
    @Override public String failure() { return failure; }
    @Override public boolean closed() { return closed; }

    private void writeLoop() {
        try {
            Path parent = path.getParent();
            if (parent != null) { Files.createDirectories(parent); }
            try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                writer.write("{\"type\":\"header\",\"schema\":1,\"createdUtc\":\"" + escape(Instant.now().toString())
                        + "\",\"total\":" + total + ",\"coverage\":" + coverageJson + "}");writer.newLine();
                writer.flush();
                while (true) {
                    String line = queue.poll(100, TimeUnit.MILLISECONDS);
                    if (line != null) { writer.write(line);writer.newLine(); }
                    String end = terminalLine;
                    if (end != null && queue.isEmpty()) {
                        writer.write(end);writer.newLine();writer.flush();break;
                    }
                    if (line != null && queue.isEmpty()) { writer.flush(); }
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();failure = "报告写入线程被中断";
        } catch (IOException | RuntimeException error) {
            failure = error.getClass().getSimpleName() + ": " + String.valueOf(error.getMessage());
        } finally { closed = true; }
    }

    private static String escape(String value) {
        StringBuilder escaped = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '"') { escaped.append('\\').append(c); }
            else if (c == '\n') { escaped.append("\\n"); }
            else if (c == '\r') { escaped.append("\\r"); }
            else if (c == '\t') { escaped.append("\\t"); }
            else if (c < 0x20) { escaped.append(String.format("\\u%04x", (int)c)); }
            else { escaped.append(c); }
        }
        return escaped.toString();
    }
}
