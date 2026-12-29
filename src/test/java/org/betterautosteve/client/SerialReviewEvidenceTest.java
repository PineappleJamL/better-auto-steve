package org.betterautosteve.client;

import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 重启只加载历史证据，绝不恢复事务、清除记录或把请求量当实际量。 */
public final class SerialReviewEvidenceTest {
    private static int checks;
    private SerialReviewEvidenceTest() { }
    public static void main(String[] args)throws Exception {
        Map<String,Object> endpoint=data("dimension",0,"x",1,"y",4,"z",3,"side",2,"slot",11,"playerUuid",null);
        Map<String,Object> action=data("fluidIdentity","water","amountMb",1000,"address",endpoint,"direction","INTO_BLOCK");
        Map<String,Object> pending=record(action,null);
        Map<String,Object> summary=SerialRouteReview.summarize(pending,"serial-route-run-old.json",1);
        check(Boolean.TRUE.equals(summary.get("unknown")),"落盘请求无回执必须提示结果待核对");
        String text=String.valueOf(summary.get("lines"));
        check(text.contains("1000 mB")&&text.contains("实际结果未知")&&text.contains("(1,4,3)")&&text.contains("槽11"),"请求量、端点与槽完整保留");
        check(text.contains("old-node")&&text.contains("old-task"),"轮次和节点可定位");
        Map<String,Object> confirmed=record(null,data("request",action,"status","CONFIRMED","actualMb",1000));
        check(!Boolean.TRUE.equals(SerialRouteReview.summarize(confirmed,"done",2).get("unknown")),"完整回执不冒称未知");
        Map<String,Object> unknown=record(null,data("request",action,"status","UNKNOWN","actualMb",-1));
        check(Boolean.TRUE.equals(SerialRouteReview.summarize(unknown,"unknown",2).get("unknown")),"未知回执不能冒充已确认");
        Map<String,Object> partial=record(action,data("request",action,"status","UNKNOWN","actualMb",400,"reason","载体返还失败"));
        String partialText=String.valueOf(SerialRouteReview.summarize(partial,"partial",2).get("lines"));
        check(partialText.contains("原生接口回报：400 mB")&&partialText.contains("载体返还失败")
                &&partialText.contains("实际结果未知"),"保留接口回报量与具体原因，不能当作确认量");
        Map<String,Object> cancelled=record(null,null);
        check(String.valueOf(SerialRouteReview.summarize(cancelled,"cancel",2).get("lines")).contains("没有搬运回执"),"取消请求不冒称已搬运");
        Map<String,Object> rejected=SerialRouteReview.summarize(record(null,data("request",action,"confirmed",false)),"failed",2);
        check(Boolean.TRUE.equals(rejected.get("unknown"))&&String.valueOf(rejected.get("lines")).contains("实际结果未知"),"未确认布尔回执保守待核对，请求量不当实际量");
        check(Boolean.TRUE.equals(SerialRouteReview.summarize(record(null,data("request",action,"status","UNRECOGNIZED")),"other",2).get("unknown")),"未知回执状态不能冒称确认");
        Map<String,Object> notApplied=SerialRouteReview.summarize(record(null,data("request",action,"status","NOT_APPLIED")),"not-applied",2);
        check(!Boolean.TRUE.equals(notApplied.get("unknown"))&&String.valueOf(notApplied.get("lines")).contains("实际搬运：0 mB"),"未执行回执明确显示零搬运");
        check(Boolean.TRUE.equals(SerialRouteReview.summarize(record(null,data("request",action,"status","CONFIRMED","actualMb",-1)),"partial",2).get("unknown")),"缺有效实际量的流体回执待核对");
        confirmedReceiptForms();
        workbenchEvidence();
        workbenchStatus();
        conciseFailureFeedback();
        chanceStationRemainsReviewEvidence();
        check("old-node".equals(summary.get("nodeId")),"旧记录仍保存完整节点身份，不依赖入口详情页");
        Path root=Files.createTempDirectory(Paths.get("build"),"serial-review-");
        try{
            Path parent=Files.createDirectories(root.resolve("data/gtnhwalking")),journal=parent.resolve("serial-route-run-old.json");
            SerialRuntimeJournal.write(journal,"world",pending);byte[] bytes=Files.readAllBytes(journal);
            Class<?> type=Class.forName(TaskRuntimeHost.class.getName()+"$WorldFiles");
            Constructor<?> ctor=type.getDeclaredConstructor(Path.class,String.class);ctor.setAccessible(true);Object world=ctor.newInstance(root,"world");
            Method load=type.getDeclaredMethod("loadSerialEvidence");load.setAccessible(true);load.invoke(world);
            Field review=type.getDeclaredField("serialNeedsReview");review.setAccessible(true);
            Field rows=type.getDeclaredField("serialReviews");rows.setAccessible(true);
            check(Boolean.TRUE.equals(review.get(world)),"异步加载世界证据后发布真实待核对标志");
            check(((List<?>)rows.get(world)).size()==1,"加载独立旧轮记录");
            check(Arrays.equals(bytes,Files.readAllBytes(journal)),"只读核对保留旧WAL原字节");
            Path nextJournal=parent.resolve("serial-route-run-next.json");
            Map<String,Object> nextConfirmed=record(null,data("request",action,"status","CONFIRMED","actualMb",1000));
            SerialRuntimeJournal.write(nextJournal,"world",nextConfirmed);
            Method remember=type.getDeclaredMethod("rememberSerialEvidence",Path.class,Map.class);remember.setAccessible(true);
            remember.invoke(world,nextJournal,nextConfirmed);
            check(Boolean.TRUE.equals(review.get(world))&&((List<?>)rows.get(world)).size()==2,
                    "新轮确定结果不能覆盖或清除旧轮未知提示");
            check(Arrays.equals(bytes,Files.readAllBytes(journal)),"更新新轮摘要不改写旧轮pending");
            Files.delete(nextJournal);
            Files.write(parent.resolve("serial-route-run-broken.json"),Collections.singletonList("broken"));
            Object broken=ctor.newInstance(root,"world");load.invoke(broken);
            check(Boolean.TRUE.equals(review.get(broken))&&((List<?>)rows.get(broken)).size()==2,"损坏历史文件显式核对，不静默忽略");
            for(int i=0;i<257;i++){
                Files.copy(journal,parent.resolve("serial-route-count-"+i+".json"));
            }
            Object large=ctor.newInstance(root,"world");load.invoke(large);
            check(((List<?>)rows.get(large)).size()==259&&Boolean.TRUE.equals(review.get(large)),
                    "后台核对全部记录，超过256份也不遮住真实待核动作");
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(root)){
                List<Path> all=new ArrayList<Path>();paths.forEach(all::add);all.sort(Collections.reverseOrder());for(Path path:all){Files.delete(path);}
            }
        }
        System.out.println("SerialReviewEvidenceTest: "+checks+" checks");
    }
    private static void chanceStationRemainsReviewEvidence()throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"chance-review-");
        Path journal=root.resolve("data/gtnhwalking/serial-route-run-chance.json");
        Files.createDirectories(journal.getParent());
        try{
            Endpoint output=Endpoint.inventory("world",0,1,4,3,8,1,2);
            Endpoint input=Endpoint.inventory("world",0,1,4,3,8,4,3);
            Endpoint player=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,0);
            org.betterautosteve.task.TransferIntent feed=new org.betterautosteve.task.TransferIntent("old-task","snapshot",1,"feed",1,"episode",1,
                    org.betterautosteve.task.TaskSession.Kind.FEED,"log",1,player,input,4,0,64,64,0,0);
            Map<String,Object> confirmed=record(null,new org.betterautosteve.task.TransferReceipt(feed,"episode",2,"log",3,"log",1).toData());
            Map<String,Object> held=new LinkedHashMap<>(confirmed);
            held.put("chanceStation",output.toData());
            SerialRuntimeJournal.write(journal,"world",held);
            check(SerialRuntimeJournal.needsReview(journal,"world")&&Boolean.TRUE.equals(SerialRouteReview.summarize(held,"chance",1).get("unknown")),
                    "投料成功不等于已收齐，仍展示保底批次待核对");
            Class<?> type=Class.forName(TaskRuntimeHost.class.getName()+"$WorldFiles");
            Constructor<?> ctor=type.getDeclaredConstructor(Path.class,String.class);ctor.setAccessible(true);
            Object world=ctor.newInstance(root,"world");
            Method load=type.getDeclaredMethod("loadSerialEvidence");load.setAccessible(true);load.invoke(world);
            Field reviews=type.getDeclaredField("serialReviews");reviews.setAccessible(true);
            Map<?,?> row=(Map<?,?>)((List<?>)reviews.get(world)).get(0);
            Map<?,?> station=(Map<?,?>)row.get("chanceStation");
            check(station!=null&&output.worldKey.equals(station.get("worldKey"))
                            &&((Number)station.get("x")).intValue()==output.x&&((Number)station.get("y")).intValue()==output.y
                            &&((Number)station.get("z")).intValue()==output.z&&Boolean.TRUE.equals(row.get("unknown")),
                    "重进后旧保底批次仍可按机器位置追查");
            SerialRuntimeJournal.write(journal,"world",confirmed);
            load.invoke(world);row=(Map<?,?>)((List<?>)reviews.get(world)).get(0);
            check(row.get("chanceStation")==null&&!Boolean.TRUE.equals(row.get("unknown")),"已收尾的记录显示确认");
        }finally{
            Files.deleteIfExists(journal);Files.deleteIfExists(journal.getParent());Files.deleteIfExists(journal.getParent().getParent());Files.delete(root);
        }
    }
    private static void confirmedReceiptForms(){
        String player="00000000-0000-0000-0000-000000000001";
        org.betterautosteve.task.TaskConfiguration.Endpoint source=org.betterautosteve.task.TaskConfiguration.Endpoint.inventory("world",0,1,4,3,3,1,2);
        org.betterautosteve.task.TaskConfiguration.Endpoint target=org.betterautosteve.task.TaskConfiguration.Endpoint.player("world",0,player,"minecraft-player",1,0);
        org.betterautosteve.task.TransferIntent intent=new org.betterautosteve.task.TransferIntent("task","snapshot",1,"action",1,"episode",1,
                org.betterautosteve.task.TaskSession.Kind.TAKE,"ore",2,source,target,4,0,64,64,0,0);
        Map<String,Object> receipt=new org.betterautosteve.task.TransferReceipt(intent,"episode",2,"ore",2,"ore",2).toData();
        Map<String,Object> item=SerialRouteReview.summarize(record(null,receipt),"item",3);
        check(!Boolean.TRUE.equals(item.get("unknown"))&&String.valueOf(item.get("lines")).contains("实际搬运：2 件"),"完整物品守恒回执保留已确认实际量");
        Map<String,Object> broken=new LinkedHashMap<String,Object>(receipt);broken.put("targetAfter",3);
        check(Boolean.TRUE.equals(SerialRouteReview.summarize(record(null,broken),"broken-item",3).get("unknown")),"损坏物品守恒回执不会显示确认");
        Map<String,Object> circuit=data("request",data("kind","GT_VIRTUAL_CIRCUIT","endpoint",source.toData(),"setting",2),
                "confirmed",true,"before",data("setting",1),"after",data("setting",2));
        check(!Boolean.TRUE.equals(SerialRouteReview.summarize(record(null,circuit),"circuit",3).get("unknown")),"虚拟电路正向确认保持确定结果");
        Map<String,Object> merge=data("request",data("kind","EMPTY_FLUID_CARRIER_MERGE"),"confirmed",true,
                "before",Collections.emptyList(),"after",Collections.emptyList());
        check(!Boolean.TRUE.equals(SerialRouteReview.summarize(record(null,merge),"merge",3).get("unknown")),"空载体合并正向确认保持确定结果");
    }
    private static void workbenchEvidence() throws Exception {
        Endpoint station=Endpoint.block("world",0,1,4,3,"minecraft-workbench",1,0,-1);
        WorkbenchTransaction.Stack empty=new WorkbenchTransaction.Stack(null,0,64,64);
        WorkbenchTransaction.Stack log=new WorkbenchTransaction.Stack("log",1,64,64);
        WorkbenchTransaction.Stack boards=new WorkbenchTransaction.Stack("boards",4,64,64);
        List<WorkbenchTransaction.Stack> before=new ArrayList<>(Collections.nCopies(36,empty));
        before.set(0,log);
        WorkbenchTransaction.Intent intent=new WorkbenchTransaction.Intent("old-task","snapshot",1,"action",1,"episode",1,
                0,station,"recipe",Arrays.asList(0,-1,-1,-1,-1,-1,-1,-1,-1),before,Collections.nCopies(36,0),"boards",4);
        List<WorkbenchTransaction.Stack> after=new ArrayList<>(Collections.nCopies(36,empty));
        after.set(0,boards);
        WorkbenchTransaction.Receipt receipt=new WorkbenchTransaction.Receipt(intent,"episode",2,after,
                Collections.nCopies(9,empty),boards,"net.minecraft.inventory.SlotCrafting");
        Map<String,Object> pending=record(intent.toData(),null);
        Map<String,Object> confirmed=record(null,receipt.toData());
        Path file=Files.createTempFile(Paths.get("build"),"serial-craft-",".json");
        try {
            SerialRuntimeJournal.write(file,"world",pending);
            Map<String,Object> summary=SerialRouteReview.summarize(SerialRuntimeJournal.evidence(file,"world"),"pending",1);
            String pendingText=String.valueOf(summary.get("lines"));
            check(SerialRuntimeJournal.needsReview(file,"world")&&Boolean.TRUE.equals(summary.get("unknown"))
                    &&pendingText.contains("预计产物：4 件")&&pendingText.contains("实际结果未知")&&pendingText.contains("工作台")&&pendingText.contains("(1,4,3)"),
                    "已落盘的合成请求只展示预期结果、未知状态和真实工作台");
            SerialRuntimeJournal.write(file,"world",confirmed);
            summary=SerialRouteReview.summarize(SerialRuntimeJournal.evidence(file,"world"),"confirmed",2);
            check(!SerialRuntimeJournal.needsReview(file,"world")&&Boolean.FALSE.equals(summary.get("unknown"))
                    &&"boards".equals(summary.get("resourceIdentity"))&&String.valueOf(summary.get("lines")).contains("实际合成：4 件"),
                    "确认回执通过背包守恒复核，展示实际收货量");
            Map<String,Object> broken=new LinkedHashMap<>(receipt.toData());
            broken.put("after",Collections.nCopies(36,empty.toData()));
            check(Boolean.TRUE.equals(SerialRouteReview.summarize(record(null,broken),"broken",3).get("unknown")),
                    "缺少背包实物的回执不能确认合成");
            rejectWorkbenchRecord(file,record(null,broken));
            Map<String,Object> wrongTask=new LinkedHashMap<>(confirmed);
            wrongTask.put("task","unrelated-task");
            rejectWorkbenchRecord(file,wrongTask);
            Map<String,Object> wrongDimension=new LinkedHashMap<>(pending);
            wrongDimension.put("dimension",1);
            rejectWorkbenchRecord(file,wrongDimension);
            rejectWorkbenchRecord(file,record(intent.toData(),receipt.toData()));
        } finally {
            Files.delete(file);
        }
    }
    private static void rejectWorkbenchRecord(Path path,Map<String,Object> record) throws Exception {
        byte[] original=Files.readAllBytes(path);
        try {
            SerialRuntimeJournal.write(path,"world",record);
            throw new AssertionError("保存了不一致的工作台证据");
        } catch (java.io.IOException|IllegalArgumentException expected) {
            check(Arrays.equals(original,Files.readAllBytes(path)),"证据校验失败保留原始记录");
        }
    }
    private static void conciseFailureFeedback(){
        String identity="14:minecraft:wool:14:compound{test=i1;}";
        Map<String,Object> route=data("reason","节点 1：工作台合成缺料：minecraft:wool@14#nbt-aabbcc ×2",
                "reasonItems",java.util.Collections.singletonList(data("identity",identity,"amount",2L)));
        TaskFailureFeedback missing=TaskFailureFeedback.from(route);
        check(missing.items.size()==1&&identity.equals(missing.items.get(0).identity)&&missing.items.get(0).amount==2
                &&"缺少材料，请补料后重试。".equals(missing.reason),"弹窗保留完整身份和数量，用短话说明缺料");
        TaskFailureFeedback uncertain=TaskFailureFeedback.from(data("reason","节点 1：java.lang.Exception: 结果待核对"));
        check(uncertain.items.isEmpty()&&"结果待核对，请检查现场物品。".equals(uncertain.reason),
                "未知动作提示只要求核对，隐藏异常类名");
        TaskFailureFeedback noPath=TaskFailureFeedback.from(data("reason",
                "节点 1：真实步行停止：java.lang.IllegalStateException: 有界工作区内没有安全通路或可用电梯"));
        check("走不到绑定位置，请检查通路。".equals(noPath.reason),"正式日志里的步行失败不会降为通用提示");
        TaskFailureFeedback badStart=TaskFailureFeedback.from(data("reason","节点 1：真实步行停止：步行起点未加载或不安全"));
        check("脚下无法安全步行，请站到平地再试。".equals(badStart.reason),"起点不安全时指向脚下地面");
        TaskFailureFeedback manual=TaskFailureFeedback.from(data("reason","节点 1：真实步行停止：玩家手动改变视角，停止自动移动"));
        check("检测到手动转动视角，自动步行已停止。".equals(manual.reason),"手动接管不误报为通路问题");
        check(TaskRunInputLock.failureIconRow(10,10,2,20,47)==0
                &&TaskRunInputLock.failureIconRow(10,10,2,35,82)==1
                &&TaskRunInputLock.failureIconRow(10,10,2,36,47)==-1
                &&TaskRunInputLock.failureIconRow(10,10,2,20,64)==-1,
                "悬停和收藏只命中可见物品图标，不命中名称和行间空白");
    }

    private static void workbenchStatus() throws ReflectiveOperationException {
        Map<String,Object> active=data("running",true,"phase","NODE","nodeKind","CRAFT","nodeAmount",3L,
                "index",1,"nodeCount",2,"remaining",2L,"reason","正在备料或在工作台合成");
        List<String> lines=SerialRouteStatus.lines(active);
        check(lines.get(0).contains("2/2 个节点 · 合成")&&lines.get(1).equals("合成次数：已确认 1 / 3"),
                "合成状态用合成次数展示持久确认进度");
        Map<String,Object> stopped=data("running",false,"phase","BLOCKED","reviewNodeKind","CRAFT","reviewNodeAmount",3L,
                "reviewIndex",1,"nodeCount",2,"remaining",0L,"reason","缺少木板 2 件");
        lines=SerialRouteStatus.lines(stopped);
        check(lines.get(1).equals("合成次数：3")&&lines.get(2).equals("缺少木板 2 件"),
                "停止后只展示设置次数和原因，清空的剩余量不能冒充已完成");
        stopped.put("reason","节点 2：工作台合成缺料：minecraft:log@0 ×2；gregtech:gt.metaitem.01@27809 ×64。上游步骤需要独立配置");
        lines=SerialRouteStatus.lines(stopped);
        check(lines.subList(2,lines.size()).equals(java.util.Arrays.asList("缺料 minecraft:log@0 ×2",
                "缺料 gregtech:gt.metaitem.01@27809 ×64","上游步骤需要独立配置")),"现有任务详情逐项显示完整缺料");
        check(SerialRouteStatus.fitQuantity(lines.get(3),120,text->text.length()*6).endsWith("@27809 ×64"),
                "缺料标识较长时仍保留可容纳的物品元数据和确切数量");
    }
    private static Map<String,Object> record(Map<String,Object> action,Map<String,Object> receipt){
        return data("worldKey","world","player","player","dimension",0,"task","old-task","node","old-node",
                "action",action,"receipt",receipt,"fed",false,"cargo",Collections.emptyList());
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
    private static Map<String,Object> data(Object... values){
        Map<String,Object> result=new LinkedHashMap<String,Object>();for(int i=0;i<values.length;i+=2){result.put((String)values[i],values[i+1]);}return result;
    }
}
