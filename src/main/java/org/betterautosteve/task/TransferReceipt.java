package org.betterautosteve.task;

import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 真实API后在正确线程读回的双端事实；构造只验证事实一致性，不执行库存操作。 */
public final class TransferReceipt {
    public final TransferIntent intent;
    public final String episode;
    public final long serverSequence;
    public final String sourceItemAfter;
    public final String targetItemAfter;
    public final long sourceAfter;
    public final long targetAfter;
    /** 仅本轮腾位账本使用。旧回执和非背包搬运不附带运行中的观察，不改变持久化格式。 */
    public final java.util.List<WorkbenchTransaction.Stack> operationBefore;
    public TransferReceipt(TransferIntent intent, String episode, long serverSequence,
            String sourceItemAfter, long sourceAfter, String targetItemAfter, long targetAfter) {
        this(intent,episode,serverSequence,sourceItemAfter,sourceAfter,targetItemAfter,targetAfter,null);
    }
    public TransferReceipt(TransferIntent intent, String episode, long serverSequence,
            String sourceItemAfter, long sourceAfter, String targetItemAfter, long targetAfter,
            java.util.List<WorkbenchTransaction.Stack> operationBefore) {
        this.operationBefore=operationBefore==null?null:java.util.Collections.unmodifiableList(new java.util.ArrayList<>(operationBefore));
        text(episode);
        if (intent == null || !episode.equals(intent.episode) || serverSequence <= intent.serverSequence
                || sourceAfter != intent.sourceExpectedAfter || targetAfter != intent.targetExpectedAfter
                || !identityMatches(intent.item, sourceItemAfter, sourceAfter)
                || !identityMatches(intent.acceptedTargetItems, targetItemAfter, targetAfter)) {
            throw new IllegalArgumentException("回执不属于当前运行或双端转移不守恒");
        }
        this.intent = intent; this.episode = episode; this.serverSequence = serverSequence;
        this.sourceAfter = sourceAfter; this.targetAfter = targetAfter;
        this.sourceItemAfter = sourceItemAfter; this.targetItemAfter = targetItemAfter;
    }
    public Map<String, Object> toData() {
        return data("intent", intent.toData(), "episode", episode, "serverSequence", serverSequence,
                "sourceItemAfter", sourceItemAfter, "sourceAfter", sourceAfter,
                "targetItemAfter", targetItemAfter, "targetAfter", targetAfter);
    }
    public static TransferReceipt fromData(Map<String, Object> value) {
        fields(value, "intent", "episode", "serverSequence", "sourceItemAfter", "sourceAfter", "targetItemAfter", "targetAfter");
        return new TransferReceipt(TransferIntent.fromData(map(value.get("intent"))), string(value, "episode"),
                number(value, "serverSequence"), nullableString(value, "sourceItemAfter"), number(value, "sourceAfter"),
                nullableString(value, "targetItemAfter"), number(value, "targetAfter"));
    }
    private static boolean identityMatches(String expected, String observed, long count) {
        return count == 0 ? observed == null : expected.equals(observed);
    }
    private static boolean identityMatches(java.util.List<String> expected,String observed,long count){
        return count==0?observed==null:expected.contains(observed);
    }
}
