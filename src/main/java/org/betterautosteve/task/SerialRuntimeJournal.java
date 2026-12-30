package org.betterautosteve.task;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 持久记录独立串行路线的真实在途事务。重启后只核对，不自动重放。 */
public final class SerialRuntimeJournal {
    private SerialRuntimeJournal() { }

    public static boolean needsReview(Path file,String worldKey)throws IOException {
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS)){return false;}
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){throw new IOException("串行路线记录不是普通文件");}
        Map<String,Object> value=TaskSessionStore.readValidated(file,entry->validate(entry,worldKey));
        return value.get("action")!=null||value.get("receipt") instanceof Map<?,?>&&"UNKNOWN".equals(((Map<?,?>)value.get("receipt")).get("status"))
                ||value.get("chanceStation")!=null||Boolean.TRUE.equals(value.get("fed"))||!((List<?>)value.get("cargo")).isEmpty();
    }

    public static void write(Path file,String worldKey,Map<String,Object> value)throws IOException {
        TaskSessionStore.writeValidated(file,value,512*1024,entry->validate(entry,worldKey));
    }

    /** 只读证据不能恢复成可派发动作；调用方只用来展示待核对端点。 */
    public static Map<String,Object> evidence(Path file,String worldKey)throws IOException {
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){throw new IOException("串行记录不是普通文件");}
        if(Files.size(file)>512*1024){throw new IOException("串行历史证据超过读取上限");}
        return java.util.Collections.unmodifiableMap(TaskSessionStore.readValidated(file,entry->validate(entry,worldKey)));
    }

    /** 用完整背包和原生结果槽物料守恒验证工作台证据。 */
    public static WorkbenchTransaction.Receipt confirmedWorkbench(Map<String,Object> entry) {
        Object rawReceipt = entry.get("receipt");
        if (rawReceipt == null) { return null; }
        Map<String,Object> receipt = map(rawReceipt);
        if (!receipt.containsKey("resultSlotClass") && !receipt.containsKey("gridAfter")
                && !workbenchRequest(receipt.get("intent"))) { return null; }
        if (entry.get("action") != null) { throw new IllegalArgumentException("工作台回执不能和在途动作并存"); }
        WorkbenchTransaction.Receipt confirmed = WorkbenchTransaction.Receipt.fromSerialData(receipt);
        requireWorkbenchContext(entry,confirmed.intent);
        return confirmed;
    }

    private static void validate(Map<String,Object> entry,String worldKey){
        if(entry.containsKey("chanceStation")){
            fields(entry,"worldKey","player","dimension","task","node","action","receipt","fed","cargo","chanceStation");
        }else{fields(entry,"worldKey","player","dimension","task","node","action","receipt","fed","cargo");}
        if(!worldKey.equals(entry.get("worldKey"))||!(entry.get("fed") instanceof Boolean)
                ||!(entry.get("cargo") instanceof List<?>)||((List<?>)entry.get("cargo")).size()>36){
            throw new IllegalArgumentException("串行路线事务与当前存档不一致");
        }
        text(string(entry,"player"));text(string(entry,"task"));integer(entry,"dimension");
        if(entry.get("chanceStation")!=null){
            Endpoint station=Endpoint.fromData(map(entry.get("chanceStation")));
            if(station.location!=Location.BLOCK||station.inventorySlots<1||!worldKey.equals(station.worldKey)
                    ||station.dimension!=integer(entry,"dimension")||station.y<0||station.y>255
                    ||Math.abs((long)station.x)>29999984||Math.abs((long)station.z)>29999984){
                throw new IllegalArgumentException("保底配方在途机器位置无效");
            }
        }
        if(entry.get("node")!=null){text(string(entry,"node"));}
        if (entry.get("action") != null) {
            Map<String,Object> action = map(entry.get("action"));
            if (workbenchRequest(action)) {
                requireWorkbenchContext(entry,WorkbenchTransaction.Intent.fromData(action));
            }
        }
        confirmedWorkbench(entry);
        workbenchNotApplied(entry);
    }

    /** 确认零扣料需要原工作台请求与持久记录的世界、节点和轮次相符。 */
    public static boolean workbenchNotApplied(Map<String,Object> entry) {
        if (!(entry.get("receipt") instanceof Map<?,?>)) { return false; }
        Map<String,Object> receipt=map(entry.get("receipt"));
        if (!"NOT_APPLIED".equals(receipt.get("status")) || !workbenchRequest(receipt.get("request"))) { return false; }
        fields(receipt,"status","request","reason");
        text(string(receipt,"reason"));
        if(entry.get("action")!=null){throw new IllegalArgumentException("未执行回执不能与在途动作并存");}
        requireWorkbenchContext(entry,WorkbenchTransaction.Intent.fromData(map(receipt.get("request"))));
        return true;
    }

    private static boolean workbenchRequest(Object value) {
        if (!(value instanceof Map<?,?>)) { return false; }
        Map<?,?> fields = (Map<?,?>) value;
        return fields.containsKey("recipeKey") || fields.containsKey("station") && fields.containsKey("grid");
    }

    private static void requireWorkbenchContext(Map<String,Object> entry,WorkbenchTransaction.Intent intent) {
        Endpoint station = intent.station;
        if (!intent.taskId.equals(entry.get("task")) || !station.worldKey.equals(entry.get("worldKey"))
                || station.dimension != integer(entry,"dimension") || !(entry.get("node") instanceof String)
                || station.y < 0 || station.y > 255 || Math.abs((long)station.x) > 29999984 || Math.abs((long)station.z) > 29999984) {
            throw new IllegalArgumentException("工作台证据与当前世界、维度、轮次或节点不符");
        }
    }
}
