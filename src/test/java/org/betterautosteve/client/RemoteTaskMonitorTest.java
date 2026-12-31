package org.betterautosteve.client;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 仅凭本轮已核实的计划和回执显示预计、待收和完成，不用操作次数代替合成次数。 */
public final class RemoteTaskMonitorTest {
    private static Job job(){
        Endpoint in=Endpoint.inventory("world",0,2,4,0,3,0,1),out=in.inventorySlot(3,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",2,1,Collections.singletonMap("iron",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("plan",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(in,"iron"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,"plate"),Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("in","out"),limits);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"iron",1,in,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        return new Job("scope",plan,route,null,null,null);
    }
    private static TaskMonitor.Row row(RemoteTaskMonitor monitor,String id){
        return monitor.snapshot().rows.stream().filter(value->value.identity.equals(id)).findFirst().get();
    }
    private static void confirm(RemoteSchedule schedule,RemoteOp.Kind kind,long moved,String id,int count){
        RemoteOp op=schedule.next();
        for(int tick=0;op==null&&tick<20;tick++){op=schedule.next();}
        assert op!=null&&op.kind==kind;
        schedule.accept(new RemoteOp.Result(Collections.singletonList(new Stack(id,count,64,64)),
                kind==RemoteOp.Kind.READ?Collections.singletonMap(1,new Stack(null,0,64,64)):Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),moved,null));
    }
    public static void main(String[] args){
        Job root=job();
        RemoteTaskMonitor monitor=new RemoteTaskMonitor(root.plan);
        assert row(monitor,"plate").stock==-1&&monitor.snapshot().total==0;
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(root),Collections.emptyMap(),Collections.emptyMap());
        schedule.monitor(monitor);
        confirm(schedule,RemoteOp.Kind.BAG,0,"iron",2);
        confirm(schedule,RemoteOp.Kind.READ,0,"iron",2);
        confirm(schedule,RemoteOp.Kind.BAG,0,"iron",2);
        confirm(schedule,RemoteOp.Kind.FEED,1,"iron",1);
        assert !schedule.status().contains("plate"):"监控动作不能直接拼上配方内部标识";
        assert monitor.snapshot().total==2&&row(monitor,"plate").planned==2&&row(monitor,"iron").stock==2;
        assert row(monitor,"plate").waiting==0:"部分投料不能记为整批待收";
        confirm(schedule,RemoteOp.Kind.FEED,1,null,0);
        assert row(monitor,"plate").waiting==2&&row(monitor,"plate").planned==0;
        confirm(schedule,RemoteOp.Kind.COLLECT,0,null,0);
        assert row(monitor,"plate").waiting==2&&monitor.snapshot().completed==0:"空回执不能计入进度";
        confirm(schedule,RemoteOp.Kind.COLLECT,1,"plate",1);
        assert row(monitor,"plate").waiting==1&&row(monitor,"plate").done==1&&monitor.snapshot().completed==0;
        confirm(schedule,RemoteOp.Kind.COLLECT,1,"plate",2);
        assert schedule.next()==null&&schedule.done()&&row(monitor,"plate").done==2&&monitor.snapshot().completed==2;
        assert row(monitor,"plate").stock==2&&row(monitor,"plate").waiting==0;
        RemoteTaskMonitor next=new RemoteTaskMonitor(root.plan);
        assert next.snapshot().completed==0&&row(next,"plate").done==0;
        SupplyMaterial need=new SupplyMaterial("iron",false,0,7,Collections.emptyMap(),false,8,false);
        next.report(new ChainReport(Collections.singletonList(need),Collections.emptyList(),Collections.emptyList()));
        assert row(next,"iron").missing==7&&row(next,"iron").stock==1;
        next.shortage("water",true,500);
        assert row(next,"water").fluid&&row(next,"water").missing==500&&row(next,"water").stock==-1;
        RemoteTaskMonitor existing=new RemoteTaskMonitor(root.plan);
        schedule=new RemoteSchedule(Collections.singletonList(root),Collections.emptyMap(),Collections.emptyMap());
        schedule.monitor(existing);
        confirm(schedule,RemoteOp.Kind.BAG,0,"plate",2);
        assert schedule.done()&&existing.snapshot().total==0&&row(existing,"plate").stock==2&&row(existing,"plate").done==0;
    }
}
