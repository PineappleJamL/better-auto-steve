package org.betterautosteve.task;

import java.util.Map;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 写前日志意图；期望值仅用于核对，不能作为实际转移回执。 */
public final class TransferIntent {
    public final String taskId;
    public final String snapshotId;
    public final long generation;
    public final String actionId;
    public final long bindingRevision;
    public final String episode;
    public final long serverSequence;
    public final TaskSession.Kind kind;
    public final String item;
    /** 投料目标允许的同槽归一化身份；普通物品转移仅含 item。 */
    public final List<String> acceptedTargetItems;
    public final long count;
    public final Endpoint source;
    public final Endpoint target;
    public final long sourceBefore;
    public final long targetBefore;
    public final long sourceLimit;
    public final long targetLimit;
    public final long sourceReserved;
    public final long targetReserved;
    public final long sourceExpectedAfter;
    public final long targetExpectedAfter;

    public TransferIntent(String taskId, String snapshotId, long generation, String actionId, long bindingRevision,
            String episode, long serverSequence, TaskSession.Kind kind, String item, long count,
            Endpoint source, Endpoint target, long sourceBefore, long targetBefore, long sourceLimit, long targetLimit,
            long sourceReserved, long targetReserved) {
        this(taskId,snapshotId,generation,actionId,bindingRevision,episode,serverSequence,kind,item,count,source,target,
                sourceBefore,targetBefore,sourceLimit,targetLimit,sourceReserved,targetReserved,Collections.singletonList(item));
    }
    public TransferIntent(String taskId, String snapshotId, long generation, String actionId, long bindingRevision,
            String episode, long serverSequence, TaskSession.Kind kind, String item, long count,
            Endpoint source, Endpoint target, long sourceBefore, long targetBefore, long sourceLimit, long targetLimit,
            long sourceReserved, long targetReserved,List<String> acceptedTargetItems) {
        text(taskId); text(snapshotId); text(actionId); text(episode); text(item);
        if (generation < 1 || bindingRevision < 0 || serverSequence < 0 || serverSequence == Long.MAX_VALUE
                || kind == null || kind == TaskSession.Kind.CRAFT || kind == TaskSession.Kind.FLUID_TAKE
                || kind == TaskSession.Kind.FLUID_FEED || source == null || target == null || count < 1
                || !source.worldKey.equals(target.worldKey) || source.dimension != target.dimension
                || source.physicalSlotId().equals(target.physicalSlotId())) { throw new IllegalArgumentException("转移身份或时序无效"); }
        if (sourceLimit < 1 || sourceLimit > Integer.MAX_VALUE || targetLimit < 1 || targetLimit > Integer.MAX_VALUE
                || sourceBefore < 0 || sourceBefore > sourceLimit || targetBefore < 0 || targetBefore > targetLimit
                || sourceReserved < 0 || sourceReserved > sourceBefore || targetReserved < 0
                || targetReserved > targetLimit - targetBefore || count > sourceBefore - sourceReserved
                || count > targetLimit - targetBefore - targetReserved) { throw new IllegalArgumentException("转移数量、槽上限或预留容量无效"); }
        if(acceptedTargetItems==null||acceptedTargetItems.isEmpty()||acceptedTargetItems.size()>64
                ||!acceptedTargetItems.contains(item)||kind!=TaskSession.Kind.FEED&&acceptedTargetItems.size()!=1){
            throw new IllegalArgumentException("目标身份候选仅允许投料使用");
        }
        Set<String> unique=new LinkedHashSet<String>();
        for(String accepted:acceptedTargetItems){text(accepted);if(!unique.add(accepted)){throw new IllegalArgumentException("投料目标身份候选重复");}}
        this.taskId = taskId; this.snapshotId = snapshotId; this.generation = generation; this.actionId = actionId;
        this.bindingRevision = bindingRevision; this.episode = episode; this.serverSequence = serverSequence;
        this.kind = kind; this.item = item; this.count = count; this.source = source; this.target = target;
        this.acceptedTargetItems=Collections.unmodifiableList(new ArrayList<String>(unique));
        this.sourceBefore = sourceBefore; this.targetBefore = targetBefore; this.sourceLimit = sourceLimit; this.targetLimit = targetLimit;
        this.sourceReserved = sourceReserved; this.targetReserved = targetReserved;
        sourceExpectedAfter = sourceBefore - count; targetExpectedAfter = targetBefore + count;
    }
    public Map<String, Object> toData() {
        Map<String,Object> result=new java.util.LinkedHashMap<String,Object>(data("taskId", taskId, "snapshotId", snapshotId, "generation", generation, "actionId", actionId,
                "bindingRevision", bindingRevision, "episode", episode, "serverSequence", serverSequence, "kind", kind.name(),
                "item", item, "count", count, "source", source.toData(), "target", target.toData(),
                "sourceBefore", sourceBefore, "targetBefore", targetBefore, "sourceLimit", sourceLimit, "targetLimit", targetLimit,
                "sourceReserved", sourceReserved, "targetReserved", targetReserved));
        if(acceptedTargetItems.size()>1){result.put("acceptedTargetItems",acceptedTargetItems);}
        return Collections.unmodifiableMap(result);
    }
    public static TransferIntent fromData(Map<String, Object> value) {
        boolean aliases=value!=null&&value.containsKey("acceptedTargetItems");
        if(aliases){fields(value, "taskId", "snapshotId", "generation", "actionId", "bindingRevision", "episode", "serverSequence", "kind", "item", "count",
                "source", "target", "sourceBefore", "targetBefore", "sourceLimit", "targetLimit", "sourceReserved", "targetReserved","acceptedTargetItems");}
        else{fields(value, "taskId", "snapshotId", "generation", "actionId", "bindingRevision", "episode", "serverSequence", "kind", "item", "count",
                "source", "target", "sourceBefore", "targetBefore", "sourceLimit", "targetLimit", "sourceReserved", "targetReserved");
        }
        List<String> accepted=new ArrayList<String>();
        if(aliases){Object raw=value.get("acceptedTargetItems");if(!(raw instanceof List<?>)){throw new IllegalArgumentException("投料目标身份候选列表无效");}
            for(Object entry:(List<?>)raw){if(!(entry instanceof String)){throw new IllegalArgumentException("投料目标身份候选必须为字符串");}accepted.add((String)entry);}}
        else{accepted.add(string(value,"item"));}
        return new TransferIntent(string(value, "taskId"), string(value, "snapshotId"), number(value, "generation"), string(value, "actionId"),
                number(value, "bindingRevision"), string(value, "episode"), number(value, "serverSequence"), enumeration(TaskSession.Kind.class, value, "kind"),
                string(value, "item"), number(value, "count"), Endpoint.fromData(map(value.get("source"))), Endpoint.fromData(map(value.get("target"))),
                number(value, "sourceBefore"), number(value, "targetBefore"), number(value, "sourceLimit"), number(value, "targetLimit"),
                number(value, "sourceReserved"), number(value, "targetReserved"),accepted);
    }
}
