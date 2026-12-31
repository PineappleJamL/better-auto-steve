package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 双端原生窗口应沿用单人的配方用量、预装抵扣和收齐后取回规则。 */
public final class RemoteBenchParityTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String SCOPE="nei-group:00000000-0000-0000-0000-000000000001";
    private static Stack stack(String id,int n){return new Stack(n==0?null:id,n,64,64);}
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}}
    private static RemoteOp.Result receipt(long moved,Map<Integer,Stack> slots,Stack... bag){
        return new RemoteOp.Result(Arrays.asList(bag),slots,Collections.emptyMap(),Collections.emptyMap(),moved,null);
    }
    private static RemoteOp next(RemoteSchedule schedule,Kind kind){
        RemoteOp op=schedule.next();
        check(op!=null&&op.kind==kind,"预期 "+kind+" 实际 "+(op==null?"空":op.kind));
        return op;
    }
    private static void catalyst(int installed,int carried){
        Endpoint slot=Endpoint.inventory("world",0,8,4,0,3,0,1),input=slot.inventorySlot(3,1,1),out=slot.inventorySlot(3,2,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","made",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",4L),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("made"),Collections.emptyMap());
        Map<String,Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(input,"raw"),Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,"made"),Capacity.item(64,64));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"press",Arrays.asList("setup","in","out"),limits);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"raw",1,input,null),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"made",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(
                        0,"press",Collections.singletonMap("mold",slot),"setup")));
        ExecutionPlan plan=ExecutionPlan.compile("machine",Collections.singletonList(recipe),Collections.singletonList(0));
        Job job=new Job(SCOPE,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),Collections.emptyMap());
        Map<Integer,Stack> slots=new LinkedHashMap<>();
        slots.put(0,stack("mold",installed));slots.put(2,stack(null,0));
        next(schedule,Kind.BAG);schedule.accept(receipt(0,Collections.emptyMap()));
        next(schedule,Kind.READ);schedule.accept(receipt(0,slots));
        Stack raw=stack("raw",1),made=stack("made",1);
        next(schedule,Kind.BAG);schedule.accept(receipt(0,Collections.emptyMap(),raw,stack("mold",carried)));
        ChainPreflight.Scan report=schedule.reportStock().poll(job,new ChainStock(),0);
        if(installed+carried<4){
            check(report.needs.size()==1&&report.needs.get(0).row.catalyst&&report.needs.get(0).row.amount==4-installed-carried,
                    "缺料面板只报扣除预装和背包后的差额");
            return;
        }
        check(report.needs.isEmpty(),"合法预装催化剂抵扣本槽所需量");
        if(installed<4){
            RemoteOp install=next(schedule,Kind.INSTALL);
            check(install.amount==4-installed&&install.installed==installed,"只补足缺量");
            if(install.amount>1){
                schedule.accept(receipt(1,Collections.singletonMap(0,stack("mold",installed+1)),raw,stack("mold",carried-1)));
                install=next(schedule,Kind.INSTALL);
                check(install.amount==3-installed&&install.installed==installed+1,"按已确认的部分安装更新预期数量");
            }
            schedule.accept(receipt(install.amount,Collections.singletonMap(0,stack("mold",4)),raw));
        }
        next(schedule,Kind.READ);schedule.accept(receipt(0,Collections.singletonMap(0,stack("mold",Math.max(installed,4))),raw));
        next(schedule,Kind.FEED);schedule.accept(receipt(1,Collections.emptyMap()));
        next(schedule,Kind.COLLECT);schedule.accept(receipt(1,Collections.emptyMap(),made));
        check(next(schedule,Kind.RETURN).amount==4,"取回配方所需量，超额留在机器");
        schedule.accept(receipt(4,Collections.singletonMap(0,stack("mold",Math.max(0,installed-4))),made,stack("mold",4)));
        check(schedule.next()==null&&schedule.done(),"取回后结束，不重复调度");
    }
    private static void workbench()throws Exception {
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        List<WorkbenchSelection> benches=new ArrayList<>();
        for(int i=0;i<2;i++){
            String id="table"+i;
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(i,id,"made"+i,1,1,Collections.singletonMap("iron",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            recipes.add(recipe);
            Endpoint at=Endpoint.block("world",0,5+i,4,0,"minecraft-workbench",1,0,-1);
            nodes.add(SerialRoute.Node.craft(id,i,1,at));
            groups.add(new SerialRecipeConfiguration.Group(i,id,Collections.singletonList(id),Collections.emptyMap()));
            List<String> grid=new ArrayList<>(Collections.nCopies(9,null));grid.set(0,"iron");
            List<Set<String>> legal=new ArrayList<>(Collections.nCopies(9,null));
            legal.set(0,i==0?new LinkedHashSet<>(Arrays.asList("iron","wrought")):Collections.singleton("iron"));
            benches.add(WorkbenchSelection.select(recipe,grid,Collections.singletonList(new WorkbenchSelection.Material(
                    "iron",Collections.singletonList("iron"),"iron",legal.get(0),false)),legal));
        }
        ExecutionPlan plan=ExecutionPlan.compile("benches",recipes,Arrays.asList(0,1));
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes).withRecipes(new SerialRecipeConfiguration(groups));
        Endpoint store=Endpoint.inventory("world",0,10,4,0,2,0,1);
        StationBindings stations=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(store,2,Collections.singletonList(0));
        Job job=new Job(SCOPE,plan,route,null,stations,null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),
                Collections.singletonMap(SCOPE,benches));
        Stack iron=stack("iron",1),wrought=stack("wrought",1);
        next(schedule,Kind.BAG);schedule.accept(receipt(0,Collections.emptyMap(),iron));
        next(schedule,Kind.READ);schedule.accept(receipt(0,Collections.singletonMap(0,wrought)));
        next(schedule,Kind.BAG);schedule.accept(receipt(0,Collections.emptyMap(),iron));
        RemoteOp take=next(schedule,Kind.TAKE);
        check("wrought".equals(take.identity),"宽格从仓库补另一种候选，不能消耗背包中窄格唯一材料");
        schedule.accept(receipt(1,Collections.singletonMap(0,stack(null,0)),iron,wrought));
        RemoteOp craft=next(schedule,Kind.CRAFT);
        check(craft.recipe==benches.get(0),"先执行已分配替代材料的工作台");
        try{new RemoteActions(null).poll(craft);throw new AssertionError("无连接不能派发合成");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("会话"),"优先向服务端请求后台合成");}
        Path log=Files.createTempFile("remote-craft",".jsonl");
        try{
            RemoteDispatch.append(log,craft,1,"INTENT",0);
            check(Files.readAllLines(log).get(0).contains("\"grid\":[\"wrought\""),"写前记录保留本批实际材料");
        }finally{Files.deleteIfExists(log);}
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,stack(null,0)));
        bag.set(0,iron);bag.set(1,wrought);
        check(craft.craft.sources(bag).get(0)==1,"开窗后二次定位不得抢用另一配方的铁");
        bag.set(1,stack(null,0));
        check(craft.craft.sources(bag).get(0)<0,"已分配实物丢失时不允许换用其它分支候选");
        schedule.accept(new RemoteOp.Result(Arrays.asList(iron,stack("made0",1)),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),1,null,null,craft.craft.grid));
        RemoteOp last=next(schedule,Kind.CRAFT);
        check(last.recipe==benches.get(1)&&"iron".equals(last.craft.grid.get(0)),"保留的材料可执行窄格");
        schedule.accept(new RemoteOp.Result(Arrays.asList(stack("made0",1),stack("made1",1)),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),1,null,null,last.craft.grid));
        check(schedule.next()==null&&schedule.done(),"两份工作台合成已收齐");
    }
    private static RemoteOp.Result mismatch(RemoteOp action,List<Stack> bag)throws Exception {
        ByteBuf data=Unpooled.buffer();
        RemoteProtocol.Snapshot reply=new RemoteProtocol.Snapshot();
        try{
            data.writeLong(33).writeLong(4).writeByte(RemoteProtocol.CRAFT_MISMATCH).writeBoolean(false);
            data.writeInt(1).writeByte('x').writeInt(bag.size());
            for(int i=0;i<bag.size();i++){
                Stack stack=bag.get(i);
                data.writeInt(i).writeBoolean(stack.item!=null);
                if(stack.item!=null){
                    byte[] name=stack.item.getBytes(StandardCharsets.UTF_8);
                    data.writeInt(name.length).writeBytes(name);
                }
                data.writeInt(stack.count).writeInt(stack.stackLimit).writeInt(stack.slotLimit).writeBoolean(false).writeBoolean(false);
            }
            data.writeInt(0);reply.fromBytes(data);
        }finally{data.release();}
        for(int status:new int[]{0,1,4,RemoteProtocol.NO_SPACE}){
            reply.status=status;
            try{RemoteActions.rejectedGrid(action,reply);throw new AssertionError("非错配状态不得换摆法");}
            catch(IllegalStateException expected){/* 不得消费候选。 */}
        }
        reply.status=RemoteProtocol.CRAFT_MISMATCH;
        RemoteProtocol.Row last=reply.rows.remove(35);
        try{RemoteActions.rejectedGrid(action,reply);throw new AssertionError("缺少背包行不得换摆法");}
        catch(IllegalStateException expected){/* 必须完整核对背包。 */}
        reply.rows.add(last);
        List<String> states=new ArrayList<>();
        CompletableFuture<Void> durable=new CompletableFuture<>();
        RemoteDispatch dispatch=new RemoteDispatch(action,new RemoteDispatch.IO(){
            public Future<?> record(String state,long moved){
                states.add(state);
                return states.size()==1?CompletableFuture.completedFuture(null):durable;
            }
            public boolean dispatched(){return false;}
            public RemoteOp.Result poll(){return RemoteActions.rejectedGrid(action,reply);}
        });
        check(dispatch.tick()==null&&dispatch.tick()==null&&dispatch.tick()==null
                &&states.equals(Arrays.asList("INTENT","CRAFT_MISMATCH")),"错配未落盘不能重排，不可作为合成成功");
        durable.complete(null);
        return dispatch.tick();
    }
    private static void variant(boolean allMismatch)throws Exception {
        String a="16:minecraft:planks:0:null",b="16:minecraft:planks:1:compound{finish=i2;}";
        Map<String,Long> inputs=new LinkedHashMap<>();
        inputs.put(a,1L);inputs.put(b,1L);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"variant","stick",1,1,inputs,Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("variant",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint at=Endpoint.block("world",0,5,4,0,"minecraft-workbench",1,0,-1);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(SerialRoute.Node.craft("craft",0,1,at)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,"variant",Collections.singletonList("craft"),Collections.emptyMap()))));
        List<String> grid=new ArrayList<>(Collections.nCopies(9,null));grid.set(0,a);grid.set(1,b);
        Set<String> options=new LinkedHashSet<>(Arrays.asList(a,b,"other"));
        List<Set<String>> legal=new ArrayList<>(Collections.nCopies(9,null));legal.set(0,options);legal.set(1,options);
        WorkbenchSelection choice=WorkbenchSelection.select(recipe,grid,Arrays.asList(
                new WorkbenchSelection.Material(a,Collections.singletonList(a),a,options,false),
                new WorkbenchSelection.Material(b,Collections.singletonList(b),b,options,false)),legal);
        Job job=new Job(SCOPE,plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),null);
        RemoteSchedule schedule=new RemoteSchedule(Collections.singletonList(job),Collections.emptyMap(),
                Collections.singletonMap(SCOPE,Collections.singletonList(choice)));
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,stack(null,0)));
        bag.set(0,stack(a,1));bag.set(1,stack(b,1));bag.set(2,stack("other",1));
        next(schedule,Kind.BAG);schedule.accept(receipt(0,Collections.emptyMap(),bag.toArray(new Stack[0])));
        RemoteOp first=next(schedule,Kind.CRAFT);
        check(first.craft.grid.equals(choice.grid),"首次按冻结用量定位 "+first.craft.grid);
        RemoteOp.Result rejected=mismatch(first,bag);
        schedule.accept(rejected);
        RemoteOp second=next(schedule,Kind.CRAFT);
        check(!second.craft.mismatch(rejected)&&rejected.grid.equals(choice.grid),"不沿用首次错配回执或改写旧九格");
        List<String> swapped=new ArrayList<>(choice.grid);Collections.swap(swapped,choice.grid.indexOf(a),choice.grid.indexOf(b));
        check(second.craft.grid.equals(swapped),"错配后应尝试已分配的两件原料对调");
        if(allMismatch){
            try{
                schedule.accept(mismatch(second,bag));
                throw new AssertionError("全部错配不能重复派发或扩大预算");
            }catch(IllegalStateException failure){check(failure.getMessage().contains("合法摆法")&&schedule.next()==null&&!schedule.done(),"无可用摆法时终止");}
            return;
        }
        bag.set(0,stack("stick",1));bag.set(1,stack(null,0));
        schedule.accept(new RemoteOp.Result(bag,Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap(),
                1,null,null,second.craft.grid));
        check(schedule.next()==null&&schedule.done(),"只实做通过原生核验的组合");
    }
    private static void tools()throws Exception {
        String saw="23:gregtech:gt.metatool.01:10:compound{wear=i0;}";
        String worn="23:gregtech:gt.metatool.01:10:compound{wear=i100;}";
        String blade="17:ggfab:gt.ggfab.d1:7:null";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"saw","made",2,1,Collections.singletonMap(saw,1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        List<String> grid=new ArrayList<>(Collections.nCopies(9,null));grid.set(0,saw);
        List<Set<String>> legal=new ArrayList<>(Collections.nCopies(9,null));
        legal.set(0,new LinkedHashSet<>(Arrays.asList(saw,blade)));
        WorkbenchSelection bench=WorkbenchSelection.select(recipe,grid,Collections.singletonList(
                new WorkbenchSelection.Material(saw,Collections.singletonList(saw),saw,Collections.singleton(saw),true)),legal);
        Map<String,Long> items=new LinkedHashMap<>();items.put(saw,1L);items.put(blade,1L);
        RemoteCraft craft=new RemoteCraft(bench,2,Collections.emptyMap(),items,items);
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,stack(null,0)));
        bag.set(0,stack(blade,1));bag.set(1,new Stack(saw,1,1,64));
        check(craft.sources(bag).get(0)==1,"一次性工具不可抢占其它配方额度");
        check(!craft.canFinishAfter(bag,craft.sources(bag),Collections.emptyList()),"工具必损且无备用时停止");
        check(craft.canFinishAfter(bag,craft.sources(bag),Collections.singletonList(new Stack(worn,1,1,64))),"正常磨损工具仍可复用");
        items.put(worn,1L);
        RemoteCraft spare=new RemoteCraft(bench,2,Collections.emptyMap(),items,items);
        check(spare.canFinishAfter(bag,spare.sources(bag),Collections.emptyList()),"还有同类实物可接替损坏工具");
        RemoteCraft last=new RemoteCraft(bench,1,Collections.emptyMap(),items,items);
        check(last.canFinishAfter(bag,last.sources(bag),Collections.emptyList()),"最后一份允许工具正常用尽");
    }
    private static void move(){
        Stack from=stack("mold",6),to=stack("mold",1);
        check(RemoteActions.movedExactly(from,to,4,stack("mold",2),stack("mold",5)),"取走配方量，源槽留超额");
        check(!RemoteActions.movedExactly(from,to,4,stack("mold",1),stack("mold",5)),"不能只核实目标而漏掉源槽损耗");
        check(!RemoteActions.movedExactly(from,to,4,stack("mold",2),stack("mold",6)),"多出的物品不可确认");
        check(!RemoteActions.movedExactly(from,to,4,stack("mold",2),new Stack("mold",5,16,64)),"堆叠上限改变不可确认");
    }
    public static void main(String[] args)throws Exception {
        workbench();tools();move();variant(false);variant(true);
        catalyst(2,1);catalyst(2,2);catalyst(4,0);catalyst(6,0);
        System.out.println("RemoteBenchParityTest OK");
    }
}
