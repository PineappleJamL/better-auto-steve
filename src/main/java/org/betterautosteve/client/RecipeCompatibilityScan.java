package org.betterautosteve.client;

import java.util.LinkedHashMap;
import java.util.Map;
import java.nio.file.Path;

/** 配方扫描状态机；Source 只能在调用 tick 的客户端线程读取游戏对象。 */
final class RecipeCompatibilityScan {
    enum State { IDLE, RUNNING, CANCELLING, COMPLETE, CANCELLED, FAILED }

    interface Source {
        /** -1 表示来源不能预先给出总量。 */
        long total() throws Exception;
        /** 只描述本次实际可枚举来源和明确的覆盖缺口。 */
        default String coverageJson() { return "{}"; }
        default long workTotal() throws Exception { return total(); }
        default long workDone() { return -1; }
        /** 返回 null 表示枚举完成。实现必须自行限制每条记录的原始证据大小。 */
        Record next() throws Exception;
    }

    interface Report {
        void begin(long total, String coverageJson) throws Exception;
        /** 只接收已脱离游戏对象的不可变 JSON 行。 */
        /** false 表示有界写入队列已满，扫描器会保留当前行并在后续帧重试。 */
        boolean append(Record record) throws Exception;
        void finish(String status, long scanned, long total, String error,
                Map<String,Long> categoryCounts, Map<String,Long> supportCounts) throws Exception;
        default String failure() { return ""; }
        default boolean closed() { return true; }
        default Path path() { return null; }
    }

    static final class Record {
        static final int MAX_CHARS = 1024 * 1024;
        static final int MAX_BYTES = 1024 * 1024;
        final String jsonLine;
        final String category,support;
        Record(String jsonLine) {
            this(jsonLine,null,null);
        }
        Record(String jsonLine,String category,String support) {
            if (jsonLine == null || jsonLine.length() > MAX_CHARS || utf8Length(jsonLine) > MAX_BYTES) {
                throw new IllegalArgumentException("配方报告记录缺失或超过1MiB");
            }
            this.jsonLine = jsonLine;this.category=category;this.support=support;
        }
        private Record() { jsonLine = null;category=null;support=null; }
        static Record progress() { return new Record(); }
        boolean isProgress() { return jsonLine == null; }

        static int utf8Length(String value) {
            long bytes = 0;
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c <= 0x7F) { bytes++; }
                else if (c <= 0x7FF) { bytes += 2; }
                else if (Character.isHighSurrogate(c) && i + 1 < value.length()
                        && Character.isLowSurrogate(value.charAt(i + 1))) { bytes += 4;i++; }
                else { bytes += 3; }
                if (bytes > MAX_BYTES) { return MAX_BYTES + 1; }
            }
            return (int) bytes;
        }
    }

    private final Source source;
    private final Report report;
    private final int maxRecordsPerTick;
    private final long budgetNanos;
    private final Map<String,Long> categoryCounts = new LinkedHashMap<String,Long>();
    private final Map<String,Long> supportCounts = new LinkedHashMap<String,Long>();
    private State state = State.IDLE;
    private long total = -1;
    private long scanned;
    private boolean cancelRequested;
    private String error = "";
    private Record pendingRecord;

    RecipeCompatibilityScan(Source source, Report report, int maxRecordsPerTick, long budgetNanos) {
        if (source == null || report == null || maxRecordsPerTick < 1 || budgetNanos < 1) {
            throw new IllegalArgumentException("配方扫描参数无效");
        }
        this.source = source;this.report = report;
        this.maxRecordsPerTick = maxRecordsPerTick;this.budgetNanos = budgetNanos;
    }

    boolean start() {
        if (state != State.IDLE) { return false; }
        try {
            total = source.total();
            if (total < -1) { throw new IllegalStateException("配方总数无效"); }
            report.begin(total, source.coverageJson());
            state = State.RUNNING;
            return true;
        } catch (Exception | LinkageError failure) {
            fail(failure);
            return false;
        }
    }

    int tick() {
        if (state == State.CANCELLING || cancelRequested) {
            finish(State.CANCELLED, "用户取消");
            return 0;
        }
        if (state != State.RUNNING) { return 0; }
        if (!report.failure().isEmpty()) { fail(new IllegalStateException(report.failure()));return 0; }
        long started = System.nanoTime();
        int processed = 0;
        try {
            while (processed < maxRecordsPerTick && (processed == 0 || System.nanoTime() - started < budgetNanos)) {
                if (cancelRequested) { state = State.CANCELLING;break; }
                Record record = pendingRecord == null ? source.next() : pendingRecord;
                if (record == null) { finish(State.COMPLETE, "");break; }
                if (record.isProgress()) { processed++;continue; }
                if (!report.append(record)) { pendingRecord = record;break; }
                pendingRecord = null;
                scanned++;processed++;increment(categoryCounts,record.category);increment(supportCounts,record.support);
            }
        } catch (Exception | LinkageError failure) {
            fail(failure);
        }
        return processed;
    }

    void cancel() {
        if (state == State.RUNNING) { cancelRequested = true;state = State.CANCELLING; }
    }

    private void fail(Throwable failure) {
        error = failure.getClass().getSimpleName() + ": " + String.valueOf(failure.getMessage());
        finish(State.FAILED, error);
    }

    private void finish(State terminal, String detail) {
        if (state == State.COMPLETE || state == State.CANCELLED || state == State.FAILED) { return; }
        state = terminal;
        try { report.finish(terminal.name(), scanned, total, detail,
                new LinkedHashMap<String,Long>(categoryCounts), new LinkedHashMap<String,Long>(supportCounts)); }
        catch (Exception | LinkageError reportFailure) {
            state = State.FAILED;
            error = "报告写入失败：" + reportFailure.getClass().getSimpleName() + ": " + String.valueOf(reportFailure.getMessage());
        }
    }

    State state() { return state; }
    long scanned() { return scanned; }
    long total() { return total; }
    long workDone() { return source.workDone(); }
    long workTotal() {
        try { return source.workTotal(); }
        catch (Exception failure) { return -1; }
    }
    String error() { return error; }

    private static void increment(Map<String,Long> counts,String key) {
        if (key != null) { counts.put(key, counts.getOrDefault(key, 0L) + 1L); }
    }
}
