package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.betterautosteve.task.SerialRoute.Kind.*;
import static org.betterautosteve.task.SerialRouteRun.Progress.*;

public final class SerialRouteTest {
    private static final String PLAYER = "00000000-0000-0000-0000-000000000001";
    private static final TaskConfiguration.Endpoint SLOT = TaskConfiguration.Endpoint.inventory("world", 0, 1, 4, 0, 8, 2, 1);
    private static int checks;

    public static void main(String[] args) throws Exception {
        waitingReportsCurrentNode();
        preflightMissingRetainsAllResources();
        batchFailureKeepsRecipeNodeLocation();
        shortageResumesOnlyTheCurrentRun();
        craftCountsAndPersistence();
        craftContainerReturnPreservesBinding();
        SerialRoute.Node feed = new SerialRoute.Node("feed", ITEM_INPUT, "raw", 2, SLOT, null);
        SerialRoute.Node collect = new SerialRoute.Node("collect", ITEM_OUTPUT, "product", 0, SLOT, null);
        SerialRoute.Node fill = new SerialRoute.Node("fill", FLUID_INPUT, "5:water:null", 1000, null,
                new GenericFluidPort.Address("world", 0, 1, 4, 0, 3));
        SerialRoute route = new SerialRoute("world", PLAYER, 0, Arrays.asList(feed, fill, collect))
                .withReceiver(SLOT, Arrays.asList(2, 3));
        TestPorts ports = new TestPorts();
        SerialRouteRun run = new SerialRouteRun(route, ports);
        run.tick();
        check(ports.steps == 0 && "GOAL".equals(run.status().get("phase")), "等待当次目标读取期间不接触节点");
        for (int i = 0; i < 6; i++) { run.tick(); }
        check("collect".equals(run.status().get("nodeId")) && ports.deposits == 0, "同方块多个投入节点逐个完成才能等产物");
        for (int i = 0; i < 1000; i++) { run.tick(); }
        check(run.running() && ports.deposits == 0, "产物等待没有超时");
        ports.available = true;
        for (int i = 0; i < 20; i++) { run.tick(); }
        check(!run.running() && "COMPLETED".equals(run.status().get("phase")) && ports.stock == 8
                && ports.deposits == 2 && ports.goalReads == 4, "每轮存入全部实际产出并重读目标库存，允许超出");
        int actions = ports.steps;
        SerialRouteRun satisfied = new SerialRouteRun(route, ports);
        satisfied.tick();
        check(!satisfied.running() && ports.steps == actions, "重新开始的现场库存已满足时没有节点动作");
        ports.stock = 0;
        ports.available = false;
        SerialRouteRun paused = new SerialRouteRun(route, ports);
        paused.tick();
        paused.tick();
        check(Long.valueOf(1).equals(paused.status().get("remaining")), "确认部分投入后保留精确剩余量");
        actions = ports.steps;
        paused.pause();
        check("feed".equals(paused.status().get("reviewNodeId"))&&Integer.valueOf(0).equals(paused.status().get("reviewIndex")),
                "停止后只读定位原节点，执行进度仍清空不能续跑");
        paused.tick();
        check(ports.steps == actions && "PAUSED".equals(paused.status().get("phase")), "暂停后不派发节点");
        check(!paused.resume() && Long.valueOf(0).equals(paused.status().get("remaining")), "暂停清除执行进度，旧轮次不可续跑");
        SerialRouteRun restarted = new SerialRouteRun(route, ports);
        restarted.tick();
        check("feed".equals(restarted.status().get("nodeId")), "再次开始从首个节点重新执行");
        TestPorts untouched = new TestPorts();
        SerialRoute invalid = route.withNodes(Arrays.asList(feed, fill,
                new SerialRoute.Node("incomplete", ITEM_OUTPUT, "product", 1, null, null)));
        SerialRouteRun refused = new SerialRouteRun(invalid, untouched);
        refused.tick();
        check(!refused.running() && untouched.steps == 0 && untouched.goalReads == 0
                && refused.status().get("reason").toString().contains("第 3 个节点")
                && refused.status().get("reason").toString().contains("槽"), "全路线静态检查在任何读取或投料之前指出第三节点缺槽");
        SerialRoute missing = route.withNodes(Collections.singletonList(new SerialRoute.Node("missing", ITEM_INPUT, null, 0, null, null)));
        check(missing.configurationProblem().contains("未选择物品") && missing.configurationProblem().contains("未选择容器和槽位")
                && missing.configurationProblem().contains("未填写投入数量"), "同一节点提示具体缺少的物品、槽位和数量");
        final int[] order = new int[3];
        SerialRouteRun completeRound = new SerialRouteRun(route.withNodes(Arrays.asList(collect, feed)), new SerialRouteRun.Ports() {
            public Boolean goalMet() { order[0]++; return order[1] > 0; }
            public SerialRouteRun.Progress step(SerialRoute.Node node, long remaining) {
                if (node.kind.input()) { order[2]++; return verified(remaining); }
                order[1]++; return verified(8);
            }
            public SerialRouteRun.Progress finishRound() { return done(); }
        });
        for (int i = 0; i < 10; i++) { completeRound.tick(); }
        check(!completeRound.running() && order[0] == 2 && order[1] == 1 && order[2] == 1,
                "中途收货已够目标也先走完玩家排序整轮，再重读目标");
        check(Long.valueOf(0).equals(completeRound.status().get("remaining")) && completeRound.status().get("nodeId") == null,
                "完成任务清除本轮执行进度");

        Path directory = Files.createTempDirectory(Paths.get("build"), "serial-route-test-");
        ExecutionPlan plan = plan("old", "recipe", 4);
        check(SerialRouteStore.read(directory, plan, "world", PLAYER, 0) == null, "无配置时可保留旧入口");
        SerialRouteStore.write(directory, plan, route);
        SerialRoute restored = SerialRouteStore.read(directory, plan("new", "recipe", 8), "world", PLAYER, 0);
        check(restored.nodes.size() == 3 && restored.nodes.get(0).amount == 2 && restored.nodes.get(1).fluid.side == 3
                && restored.nodes.get(2).item.toData().equals(SLOT.toData()), "目标与快照变化仍保持顺序、槽位和固定数量");
        check(restored.receiver.toData().equals(SLOT.toData()) && restored.receivingSlots.equals(Arrays.asList(2, 3)),
                "成品容器的槽位范围与路线一起保存");
        check(restored.nodes.get(2).amount == 0 && restored.nodes.get(2).pickupThreshold() == 1, "旧输出节点的 0 仍按达到 1 件收取");
        SerialRoute.Node collectItems = new SerialRoute.Node("items", ITEM_OUTPUT, "product", 6, SLOT, null);
        SerialRoute.Node collectFluid = new SerialRoute.Node("fluid", FLUID_OUTPUT, "5:water:null", 750, null, fill.fluid);
        SerialRouteStore.write(directory, plan, route.withNodes(Arrays.asList(collectItems, collectFluid)));
        SerialRoute current = SerialRouteStore.read(directory, plan, "world", PLAYER, 0);
        check(current.nodes.get(0).pickupThreshold() == 6 && current.nodes.get(1).pickupThreshold() == 750,
                "在同一保存格式内往返物品和流体收取门槛");
        check(SerialRouteStore.read(directory, plan("new", "other-recipe", 8), "world", PLAYER, 0) == null, "配方改变使用另一路线");
        SerialRouteStore.write(directory, plan, route.withNodes(Collections.emptyList()));
        check(SerialRouteStore.read(directory, plan, "world", PLAYER, 0).nodes.isEmpty(), "明确删除全部节点后不会恢复旧节点");
        System.out.println("SerialRouteTest: " + checks + " checks passed");
    }

    private static void preflightMissingRetainsAllResources(){
        java.util.List<SerialRecipePlan.Missing> missing=Arrays.asList(
                new SerialRecipePlan.Missing("iron",false,3,3),new SerialRecipePlan.Missing("5:water:null",true,500,500));
        SerialRouteRun.Missing detail=SerialRouteRun.Missing.preflight("iron",false,3,3,0,missing);
        SerialRouteRun run=new SerialRouteRun(new SerialRoute("world",PLAYER,0,Collections.singletonList(
                new SerialRoute.Node("feed",ITEM_INPUT,"iron",3,SLOT,null))),new SerialRouteRun.Ports(){
                    public Boolean goalMet(){return false;}
                    public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){return done();}
                    public SerialRouteRun.Progress finishRound(){return done();}
                    public SerialRouteRun.Missing preflightMissing(){return detail;}
                    public boolean stockOnlyItem(String identity){return "iron".equals(identity);}
                });
        run.tick();Map<?,?> status=run.status();java.util.List<?> rows=(java.util.List<?>)status.get("reasonItems");
        check(rows.size()==2&&Boolean.TRUE.equals(((Map<?,?>)rows.get(1)).get("fluid"))
                &&Integer.valueOf(0).equals(status.get("reviewIndex"))&&"feed".equals(status.get("reviewNodeId"))
                &&"BLOCKED".equals(status.get("phase")),
                "stock-only 首项受阻时仍显示全部物品流体缺项并定位输入节点");
    }

    private static void batchFailureKeepsRecipeNodeLocation(){
        SerialRoute.Node node=new SerialRoute.Node("problem-feed",ITEM_INPUT,"iron",1,SLOT,null);
        SerialRouteRun run=new SerialRouteRun(new SerialRoute("world",PLAYER,0,Collections.singletonList(node)),new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Progress step(SerialRoute.Node current,long remaining)throws Exception{throw new SerialRouteRun.NodeFailure(15,new IllegalArgumentException("槽位绑定缺失"));}
            public SerialRouteRun.Progress finishRound(){return done();}
            public String reviewNodeId(int recipeId){return recipeId==15?"problem-feed":null;}
            public int reviewNodeIndex(int recipeId){return recipeId==15?0:-1;}
        });
        run.tick();run.tick();
        check("problem-feed".equals(run.status().get("reviewNodeId"))&&Integer.valueOf(0).equals(run.status().get("reviewIndex")),
                "配方批次配置错误保留准确节点以打开对应修复配置");
    }

    private static void waitingReportsCurrentNode() {
        SerialRoute.Node first = new SerialRoute.Node("first-output", ITEM_OUTPUT, "powder", 1, SLOT, null);
        SerialRoute.Node last = new SerialRoute.Node("last-output", ITEM_OUTPUT, "dough", 3, SLOT, null);
        final boolean[] collecting = {false};
        SerialRouteRun run = new SerialRouteRun(new SerialRoute("world", PLAYER, 0, Arrays.asList(first, last)),
                new SerialRouteRun.Ports() {
                    public Boolean goalMet() { return false; }
                    public SerialRouteRun.Progress step(SerialRoute.Node node, long remaining) {
                        return node == first ? done() : collecting[0] ? busy() : waiting();
                    }
                    public SerialRouteRun.Progress finishRound() { return done(); }
                });
        run.tick(); run.tick(); run.tick();
        java.util.Map<String, Object> waiting = run.status();
        check(Integer.valueOf(1).equals(waiting.get("index"))
                && "last-output".equals(waiting.get("nodeId")), "第二个输出等待时已离开首个输出");
        check(Integer.valueOf(2).equals(waiting.get("nodeCount"))
                && "ITEM_OUTPUT".equals(waiting.get("nodeKind"))
                && "dough".equals(waiting.get("nodeIdentity"))
                && Long.valueOf(3).equals(waiting.get("nodeAmount"))
                && Boolean.TRUE.equals(waiting.get("waiting")), "等待快照须指出当前节点资源、门槛和总节点数");
        collecting[0] = true; run.tick();
        check(Boolean.FALSE.equals(run.status().get("waiting")) && "正在检查产物".equals(run.status().get("reason")),
                "出料后执行搬运确认时不继续显示上一帧的等待提示");
        run.pause();
        check(run.status().get("nodeIdentity") == null && !Boolean.TRUE.equals(run.status().get("waiting")),
                "终止后不再发布上个节点为当前等待目标");
        check("dough".equals(waiting.get("nodeIdentity")), "已发布的等待快照不随暂停改变");
    }

    private static void shortageResumesOnlyTheCurrentRun(){
        SerialRoute.Node input=new SerialRoute.Node("input",ITEM_INPUT,"raw",1000,SLOT,null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(input));
        java.util.List<Long> dispatched=new java.util.ArrayList<>();
        SerialRouteRun.Ports port=new SerialRouteRun.Ports(){
            public Boolean goalMet(){return false;}
            public SerialRouteRun.Progress step(SerialRoute.Node node,long remaining){
                dispatched.add(remaining);
                if(dispatched.size()==1){return verified(600);}
                return dispatched.size()==2?shortage(400):verified(remaining);
            }
            public SerialRouteRun.Progress finishRound(){return done();}
        };
        SerialRouteRun run=new SerialRouteRun(route,port);
        run.tick();run.tick();run.tick();run.tick();
        check(dispatched.equals(Arrays.asList(1000L,400L))&&run.missing().remaining==400L,
                "等待时不再投料，已确认的600只记一次");
        run.retryMissing();run.tick();
        check(dispatched.equals(Arrays.asList(1000L,400L,400L))&&run.missing()==null,
                "补料之后只重做当前节点剩余400");
        run.pause();
        SerialRouteRun restarted=new SerialRouteRun(route,port);
        restarted.tick();restarted.tick();
        check(!run.resume()&&dispatched.get(3)==1000L,"中断后新轮恢复配置量，旧部分投料不作执行依据");
    }

    private static void craftCountsAndPersistence() throws Exception {
        TaskConfiguration.Endpoint table = TaskConfiguration.Endpoint.block("world", 0, 1, 4, 0,
                "minecraft-workbench", 1, 0, -1);
        SerialRoute.Node craft = SerialRoute.Node.craft("craft", 0, 2, table);
        SerialRoute.Node next = new SerialRoute.Node("next", ITEM_OUTPUT, "product", 1, SLOT, null);
        SerialRoute route = new SerialRoute("world", PLAYER, 0, Arrays.asList(craft, next));
        java.util.List<String> calls = new java.util.ArrayList<>();
        SerialRouteRun run = new SerialRouteRun(route, new SerialRouteRun.Ports() {
            public Boolean goalMet() { return false; }
            public SerialRouteRun.Progress step(SerialRoute.Node node, long remaining) {
                calls.add(node.id + ":" + remaining);
                return node == craft ? verified(1) : waiting();
            }
            public SerialRouteRun.Progress finishRound() { return done(); }
        });
        for (int i = 0; i < 4; i++) { run.tick(); }
        check(calls.equals(Arrays.asList("craft:2", "craft:1", "next:0")), "两次真实确认后才进入后续节点");
        check(!SerialRoute.Node.craft("draft", null, 0, table).ready(), "未绑定配方的草稿不能执行");
        Path folder = Files.createTempDirectory(Paths.get("build"), "serial-craft-");
        ExecutionPlan plan = plan("start", "recipe", 4);
        Path saved = SerialRouteStore.write(folder, plan, route);
        SerialRoute.Node restored = SerialRouteStore.read(folder, plan("later", "recipe", 40), "world", PLAYER, 0).nodes.get(0);
        check(restored.craftRecipeNodeId() == 0 && restored.amount == 2 && restored.item.toData().equals(table.toData()),
                "同结构树数量变化仍保留玩家填写的合成次数和工作台");
        Files.delete(saved);
        Files.delete(folder);
    }

    private static ExecutionPlan plan(String snapshot, String recipe, long target) {
        return ExecutionPlan.compile(snapshot, Collections.singletonList(new ExecutionPlan.Node(0, recipe, "product",
                target, 1L, Collections.singletonMap("raw", 1L), Collections.emptyMap(), Collections.emptyList(), true)),
                Collections.singletonList(0));
    }

    private static void craftContainerReturnPreservesBinding() throws Exception {
        String recipe="{\"handlerName\":\"codechicken.nei.recipe.ShapelessRecipeHandler\","
                +"\"ingredients\":[{\"Count\":1,\"Damage\":0,\"strId\":\"minecraft:water_bucket\"},"
                +"{\"Count\":1,\"Damage\":0,\"strId\":\"minecraft:wheat\"}],"
                +"\"result\":{\"Count\":0,\"Damage\":0,\"strId\":\"fixture:dough\"}}";
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put("22:minecraft:water_bucket:0:null",1L);
        inputs.put("15:minecraft:wheat:0:null",1L);
        Map<String,Long> returns=Collections.singletonMap("16:minecraft:bucket:0:null",1L);
        ExecutionPlan legacy=containerCraftPlan("before-return-proof",recipe,inputs,Collections.emptyMap());
        ExecutionPlan upgraded=containerCraftPlan("after-return-proof",recipe,inputs,returns);
        TaskConfiguration.Endpoint table=TaskConfiguration.Endpoint.block("world",0,7,4,3,"minecraft-workbench",1,0,-1);
        SerialRoute.Node original=SerialRoute.Node.craft("dough-at-table",17,6,table);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(original));
        Path folder=Files.createTempDirectory(Paths.get("build"),"serial-craft-container-");
        Path saved=SerialRouteStore.write(folder,legacy,route);
        try {
            String oldFile=new String(Files.readAllBytes(saved),StandardCharsets.UTF_8);
            check(JsonParser.parseString(oldFile).getAsJsonObject().get("schema").getAsInt()==4,"沿用旧合成节点配置格式");
            SerialRoute restored=SerialRouteStore.read(folder,upgraded,"world",PLAYER,0);
            check(restored!=null&&restored.nodes.size()==1,"增加原生空桶返还证明后原路线仍可读取");
            SerialRoute.Node node=restored.nodes.get(0);
            check(node.kind==CRAFT&&node.id.equals(original.id)&&node.craftRecipeNodeId()==17&&node.amount==6
                    &&node.item.toData().equals(table.toData()),"原合成节点编号、次数与工作台位置保持一致");
            ExecutionPlan changed=containerCraftPlan("different-recipe",
                    recipe.replace("minecraft:wheat","minecraft:potato"),inputs,returns);
            check(SerialRouteStore.read(folder,changed,"world",PLAYER,0)==null,"不同原生配方不能借用旧工作台绑定");
        } finally {
            Files.delete(saved);
            Files.delete(folder);
        }
    }

    private static ExecutionPlan containerCraftPlan(String snapshot,String recipe,Map<String,Long> inputs,Map<String,Long> returns){
        ExecutionPlan.Node node=new ExecutionPlan.Node(17,recipe,"13:fixture:dough:0:null",12,2,inputs,returns,Collections.emptyList(),true);
        return ExecutionPlan.compile(snapshot,Collections.singletonList(node),Collections.singletonList(node.id));
    }

    private static final class TestPorts implements SerialRouteRun.Ports {
        int goalReads, steps, deposits, stock, cargo;
        boolean available;

        public Boolean goalMet() {
            return ++goalReads == 1 ? null : stock >= 5;
        }

        public SerialRouteRun.Progress step(SerialRoute.Node node, long remaining) {
            steps++;
            if (node.kind == ITEM_INPUT) { return verified(1); }
            if (node.kind == FLUID_INPUT) { return verified(remaining); }
            if (!available) { return waiting(); }
            cargo += 4;
            return verified(4);
        }

        public SerialRouteRun.Progress finishRound() {
            stock += cargo;
            cargo = 0;
            deposits++;
            return done();
        }
    }

    private static void check(boolean condition, String reason) {
        if (!condition) { throw new AssertionError(reason); }
        checks++;
    }
}
