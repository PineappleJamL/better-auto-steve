package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class FurnacePermitTest {
    private static int checks;
    private FurnacePermitTest() {}
    public static void main(String[] args) {
        Fixture valid = new Fixture(); FurnacePermit permit = valid.permit();
        permit.verify(valid.plan, valid.config(), "episode"); checks++;
        check(permit.snapshotId.equals("snapshot") && permit.bindingRevision == 7 && permit.nodeId == 0, "保留当前捕获快照和绑定修订");
        check(permit.station.side == -1 && permit.input.side == 1 && permit.output.side == 0, "只读整炉与两个动作面分离");
        check(permit.input.physicalInventoryId().equals(permit.output.physicalInventoryId()), "输入输出同物理炉");
        check(valid.config().endpoints().size() == 39, "同箱来源去向物理去重，不为燃料伪造动作角色");
        check(Boolean.FALSE.equals(permit.toData().get("executable")), "许可配置不能执行");
        reject(() -> permit.verify(valid.plan, valid.config(), "new-episode"));
        reject(() -> permit.verify(plan("new-snapshot", 0, "FurnaceRecipeHandler", 1, 1, 1, false), valid.config(), "episode"));
        reject(() -> permit.verify(plan("snapshot", 0, "FurnaceRecipeHandler", 2, 1, 1, false), valid.config(), "episode"));
        reject(() -> permit.verify(plan("snapshot", 0, "FurnaceRecipeHandler", 1, 2, 1, false), valid.config(), "episode"));
        reject(() -> permit.verify(valid.plan, new TaskConfiguration("world",8,valid.bindings), "episode"));
        reject(() -> permit.verify(valid.plan, null, "episode"));
        reject(() -> new FurnacePermit(null,0,valid.config(),"episode",valid.station,valid.input,valid.output));
        reject(() -> new FurnacePermit(valid.plan,1,valid.config(),"episode",valid.station,valid.input,valid.output));
        reject(() -> new FurnacePermit(valid.plan,0,valid.config(),"",valid.station,valid.input,valid.output));
        Fixture wrong = new Fixture(); wrong.station = furnace(2,-1); reject(wrong::permit);
        wrong = new Fixture(); wrong.input = furnace(0,-1); reject(wrong::permit);
        wrong = new Fixture(); wrong.output = furnace(2,-1); reject(wrong::permit);
        wrong = new Fixture(); wrong.output = furnace(1,0); reject(wrong::permit);
        wrong = new Fixture(); wrong.station = TaskConfiguration.Endpoint.block("world",0,9,4,3,"minecraft-furnace",1,0,-1); reject(wrong::permit);
        wrong = new Fixture(); wrong.station = TaskConfiguration.Endpoint.block("world",0,1,4,3,"minecraft-furnace",2,0,-1); reject(wrong::permit);
        wrong = new Fixture(); wrong.station = TaskConfiguration.Endpoint.block("world",0,1,4,3,"minecraft-chest",1,0,-1); reject(wrong::permit);
        Fixture altered = new Fixture(); altered.bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,furnace(1,2))); reject(altered::permit);
        altered = new Fixture(); altered.bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,furnace(0,2))); reject(altered::permit);
        altered = new Fixture(); altered.bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.RETURN,furnace(1,0))); reject(altered::permit);
        altered = new Fixture(); altered.bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,furnace(1,2))); reject(altered::permit);
        altered = new Fixture(); altered.bindings.remove(2); reject(altered::permit);
        altered = new Fixture(); altered.bindings.remove(3); reject(altered::permit);
        altered = new Fixture(); altered.bindings.remove(4); reject(altered::permit);
        altered = new Fixture(); altered.bindings.set(4,new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,
                TaskConfiguration.Endpoint.player("world",0,"00000000-0000-0000-0000-000000000002","player-main",1,0))); reject(altered::permit);
        altered = new Fixture(); altered.bindings.set(2,new TaskConfiguration.Binding(1,TaskConfiguration.Role.SOURCE,chest(0,0))); reject(altered::permit);
        altered = new Fixture(); altered.bindings.set(2,new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,chest(1,0))); reject(altered::permit);
        altered = new Fixture(); altered.bindings.set(2,new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,chest(0,27))); reject(altered::permit);
        for(String handler:new String[]{"ShapedRecipeHandler","FurnaceRecipeHandler$Other"}) {
            altered = new Fixture(); altered.plan = plan("snapshot",0,handler,1,1,1,false); reject(altered::permit);
        }
        altered = new Fixture(); altered.plan=plan("snapshot",0,"FurnaceRecipeHandler",1,1,2,false); reject(altered::permit);
        altered = new Fixture(); altered.plan=plan("snapshot",0,"FurnaceRecipeHandler",1,1,1,true); reject(altered::permit);
        altered = new Fixture(); altered.plan=plan("snapshot",0,"FurnaceRecipeHandler",0,1,1,false); reject(altered::permit);
        Fixture changedRange = new Fixture(); changedRange.bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,chest(0,1)));
        reject(() -> permit.verify(valid.plan, changedRange.config(), "episode"));
        try { permit.toData().put("executable",true); throw new AssertionError("可变配置"); }
        catch(UnsupportedOperationException expected) { checks++; }
        Map<String,Object> stored = permit.toData(); valid.bindings.clear();
        check(stored.equals(permit.toData()), "外部列表不能改已冻结配置");
        System.out.println("FurnacePermitTest: " + checks + " checks passed");
    }
    private static final class Fixture {
        ExecutionPlan plan=plan("snapshot",0,"FurnaceRecipeHandler",1,1,1,false);
        TaskConfiguration.Endpoint station=furnace(0,-1), input=furnace(0,1), output=furnace(2,0);
        final List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>();
        Fixture() {
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,input));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.OUTPUT,output));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,chest(0,0)));
            bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,chest(0,0)));
            for(int slot=0;slot<36;slot++) { bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,
                    TaskConfiguration.Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot))); }
        }
        TaskConfiguration config() { return new TaskConfiguration("world",7,bindings); }
        FurnacePermit permit() { return new FurnacePermit(plan,0,config(),"episode",station,input,output); }
    }
    private static ExecutionPlan plan(String snapshot,int id,String handler,long target,long yield,long amount,boolean returns) {
        ExecutionPlan.Node node=new ExecutionPlan.Node(id,"{\"handlerName\":\"codechicken.nei.recipe."+handler+"\"}","cooked",target,yield,
                Collections.singletonMap("raw",amount),returns?Collections.singletonMap("container",1L):Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        return ExecutionPlan.compile(snapshot,Collections.singletonList(node),Collections.singletonList(id));
    }
    private static TaskConfiguration.Endpoint chest(int dim,int slot) {
        return TaskConfiguration.Endpoint.block("world",dim,2,4,3,"minecraft-chest",1,slot,-1);
    }
    private static TaskConfiguration.Endpoint furnace(int slot,int side) {
        return TaskConfiguration.Endpoint.block("world",0,1,4,3,"minecraft-furnace",1,slot,side);
    }
    private static void reject(Runnable action) {
        try { action.run(); throw new AssertionError("不完整或过期熔炉配置被接受"); }
        catch(IllegalArgumentException expected) { checks++; }
    }
    private static void check(boolean condition,String message) { if(!condition){throw new AssertionError(message);} checks++; }
}
