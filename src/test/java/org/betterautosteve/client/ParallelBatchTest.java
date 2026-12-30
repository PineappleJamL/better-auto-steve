package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.*;

/** 真实调度与两个独立写前文件。首台机器延迟出货，另一台不得因切换丢失批次。 */
public final class ParallelBatchTest {
    public static void main(String[] args)throws Exception{
        run("missingSide");run("missingOwner");
        run("independent");run("shared");run("busy");run("unknown");run("changed");run("unknownReceipt");
        run("generic");run("genericShared");run("startup");run("residual");run("parent");run("ownerChanged");run("rotate");run("earlyStop");
        run("many");run("consumeFirst");run("spaceBusy");run("spaceBoth");run("spacePartial");run("spaceStop");
        System.out.println("ParallelBatchTest passed");
    }
    private static void run(String mode)throws Exception{
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        FakeAccess a=new FakeAccess(),b=new FakeAccess();
        for(FakeAccess access:Arrays.asList(a,b)){access.autoProduce=false;access.recipeProduction=true;}
        boolean many=mode.equals("many");
        int count=many?65:mode.equals("parent")?3:2;
        List<Integer> roots=new ArrayList<>();
        for(int i=0;i<count;i++){
            roots.add(i);
            String raw=many?"common":"raw"+i,out="product"+i;
            String inputId="raw"+i;
            Endpoint input=Endpoint.inventory("world",0,20+i,4,0,64,1,1);
            Endpoint output=Endpoint.inventory("world",0,20+i,4,0,64,2,2);
            recipes.add(new ExecutionPlan.Node(i,"recipe"+i,out,mode.equals("consumeFirst")&&i==1?2:1,1,Collections.singletonMap(raw,1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true));
            nodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,raw,1,input,null));
            nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,out,1,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(input,raw),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(output,out),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(i,"recipe"+i,Arrays.asList(inputId,out),caps,
                    Collections.singletonMap(out,1L),Collections.emptyMap()));
            if(!many){a.bag.set(i,new Stack(raw,1,64,64));}
            for(FakeAccess access:Arrays.asList(a,b)){
                access.recipeOutputs.put(input.physicalSlotId(),new FakeAccess.Produced(out,output));
            }
        }
        ExecutionPlan plan=ExecutionPlan.compile("parallel",recipes,roots);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(groups,Collections.emptyList()));
        SerialRouteWorldPort first=new SerialRouteWorldPort(a,()->a.sequence,route,plan,"episode",null);
        SerialRouteRun run=new SerialRouteRun(route,first);
        if(many){
            a.bag.set(0,new Stack("common",64,64,64));a.bag.set(1,new Stack("common",1,64,64));
            first.guard=new MachineGuard("many",(r,parts,ownership,selectedRecipe)->new MachineIsolation.Result(
                    Collections.singleton(parts.get(0).item.x==84?"B":"A"),false,false,false,""));
            for(int i=0;i<500&&!first.canYield();i++){
                a.sequence++;run.tick();
                a.values.remove(nodes.get(1).item.physicalSlotId());
            }
            if(!first.offerBatch()||first.independentRecipe()!=-1){throw new AssertionError("前 64 项均与首机冲突 "+run.status());}
            a.sequence+=80;
            if(!first.offerBatch()||first.independentRecipe()!=64){throw new AssertionError("后续核查必须查到第 65 项");}
            SerialRouteWorldPort extra=new SerialRouteWorldPort(b,()->b.sequence,route,plan,"episode",null);
            extra.guard=new MachineGuard("many",(r,parts,ownership,selectedRecipe)->new MachineIsolation.Result(
                    Collections.singleton("B"),false,false,false,""));
            extra.borrowBatch(first,64);
            extra.discard();run.pause();first.discard();
            return;
        }
        if(mode.equals("consumeFirst")){
            first.manageSpace(new BackpackLedger());
            first.guard=new MachineGuard("space",(r,parts,ownership,selectedRecipe)->new MachineIsolation.Result(
                    Collections.singleton(parts.get(0).identity),false,false,false,""));
            a.bag.set(0,new Stack("raw0",2,64,64));
            a.bag.set(2,new Stack("product1",1,64,64));
            for(int i=3;i<36;i++){a.bag.set(i,new Stack("private"+i,1,64,64));}
            for(int i=0;i<450&&run.running();i++){a.sequence++;run.tick();}
            if(!"COMPLETED".equals(run.status().get("phase"))||!a.feedItems.equals(Arrays.asList("raw1","raw0"))
                    ||a.actions.contains("DEPOSIT")){throw new AssertionError("应优先消耗可释放整格的原料 "+a.actions+run.status());}
            return;
        }
        if(mode.startsWith("space")){
            capacity(mode,first,run,a,b,route,plan);
            return;
        }
        if(mode.equals("parent")){
            a.bag.set(0,new Stack("ore",1,64,64));
            a.bag.set(1,new Stack("raw1",2,64,64));
            for(int i=0;i<100&&run.missing()==null;i++){a.sequence++;run.tick();}
            if(run.missing()==null||!run.missing().identity.equals("raw0")){throw new AssertionError(run.status());}
            if(first.readyParentRecipe(Collections.emptyList())!=1||first.readyParentRecipe(Collections.singletonList(recipes.get(1)))!=2){
                throw new AssertionError("父任务只可派发不依赖链接且已有实物的独立配方");
            }
            // 链接机先投矿石，父树只在等待 raw0 时借出另一台机器上的 raw1 批次。
            Endpoint in=Endpoint.inventory("world",0,30,4,0,2,0,1),out=in.inventorySlot(2,1,1);
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"linked","raw0",1,1,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan linkedPlan=ExecutionPlan.compile("linked",Collections.singletonList(recipe),Collections.singletonList(0));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(in,"ore"),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(out,"raw0"),SerialRecipeConfiguration.Capacity.item(64,64));
            SerialRoute linkedRoute=new SerialRoute("world",route.playerUuid,0,Arrays.asList(
                    new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"ore",1,in,null),
                    new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"raw0",1,out,null)))
                    .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                            0,"linked",Arrays.asList("in","out"),caps,Collections.singletonMap("raw0",1L),Collections.emptyMap()))));
            FakeAccess c=new FakeAccess();copy(a,c);c.recipeProduction=true;c.autoProduce=false;
            c.recipeOutputs.put(in.physicalSlotId(),new FakeAccess.Produced("raw0",out));
            MachineGuard.Probe byPosition=(r,parts,ownership,selectedRecipe)->new MachineIsolation.Result(
                    Collections.singleton("machine"+parts.get(0).item.x),false,false,false,"");
            Set<MachineGuard> active=new LinkedHashSet<>();
            first.guard=new MachineGuard("parent",active,byPosition);
            SerialRouteWorldPort linked=new SerialRouteWorldPort(c,()->c.sequence,linkedRoute,linkedPlan,"episode",null,run.missing());
            linked.guard=new MachineGuard("parent",active,byPosition);
            linked.inheritSupplyStock(first);
            SerialRouteRun supplier=new SerialRouteRun(linkedRoute,linked);
            Stack delayed=null;
            for(int i=0;i<100&&supplier.running()&&!linked.canYield();i++){
                c.sequence++;supplier.tick();
                if(delayed==null&&!c.actions.isEmpty()){delayed=c.values.remove(out.physicalSlotId());}
            }
            if(delayed==null||!linked.offerBatch()||!c.actions.equals(Collections.singletonList("FEED"))){
                throw new AssertionError("补料未进入待收货 "+supplier.status());
            }
            copy(c,b);
            SerialRouteWorldPort extra=new SerialRouteWorldPort(b,()->b.sequence,route,plan,"episode",null);
            extra.guard=new MachineGuard("parent",active,byPosition);
            int id=first.readyParentRecipe(Collections.singletonList(recipe));
            if(id!=1){throw new AssertionError("错误的独立批次 "+id);}
            extra.prepareParent(first,linked,id);
            b.checkBackpackCurrent=true;
            b.goalSnapshotChange=()->b.bag.set(35,new Stack("external",1,64,64));
            ParallelBatch batch=new ParallelBatch(supplier,linked,extra,null,false,c.sequence);
            for(int i=0;i<75&&!extra.canYield();i++){
                b.sequence=++c.sequence;
                if(batch.tick(b.sequence,true)){throw new AssertionError("第一台父树机器应仍在等待");}
                if(b.actions.size()==1){b.values.remove(nodes.get(3).item.physicalSlotId());}
            }
            int other=first.readyParentRecipe(batch.foreign(),candidate->extra.guard.available(route,first.groupNodes(candidate)));
            if(other!=2){throw new AssertionError("祖先的第二个独立叶批被在途叶批误挡 "+other);}
            FakeAccess e=new FakeAccess();copy(b,e);e.autoProduce=false;e.recipeProduction=true;
            e.recipeOutputs.putAll(b.recipeOutputs);
            SerialRouteWorldPort third=new SerialRouteWorldPort(e,()->e.sequence,route,plan,"episode",null);
            third.guard=new MachineGuard("parent",active,byPosition);
            third.prepareParent(first,extra,other);
            batch.add(third,null,false,c.sequence);
            if(batch.size()!=3){throw new AssertionError("链接与两个父树独立叶批应同时在途");}
            boolean done=false;
            for(int i=0;i<75&&!done;i++){
                e.sequence=b.sequence=++c.sequence;
                FakeAccess working=batch.currentPort()==third?e:b;
                done=batch.tick(b.sequence,true);
                if(working==e&&e.actions.size()==2){e.values.put(nodes.get(3).item.physicalSlotId(),new Stack("product1",1,64,64));}
                copy(working,working==e?b:e);
            }
            if(!e.actions.equals(Arrays.asList("FEED","COLLECT"))||!e.feedItems.equals(Collections.singletonList("raw2"))){
                throw new AssertionError("第二个父树叶批未独立结算 "+e.actions);
            }
            if(!done||!b.actions.equals(Arrays.asList("FEED","COLLECT"))||!b.feedItems.equals(Collections.singletonList("raw1"))
                    ||first.readyParentRecipe(Collections.singletonList(recipe))>=0||run.missing()==null
                    ||!supplier.running()||c.actions.size()!=1||b.file.equals(c.file)){
                throw new AssertionError("已借出批次必须只执行一次并等待原补料 "+b.actions+" "+batch.currentRun().status());
            }
            batch.close();copy(b,c);linked.resumeReads();
            c.values.put(out.physicalSlotId(),delayed);
            for(int i=0;i<100&&supplier.running();i++){c.sequence++;supplier.tick();}
            if(!"COMPLETED".equals(supplier.status().get("phase"))||!c.actions.equals(Arrays.asList("FEED","COLLECT"))){
                throw new AssertionError(supplier.status());
            }
            linked.discard();copy(c,a);first.refreshMissingInput();run.retryMissing();
            for(int i=0;i<150&&run.running()&&run.missing()==null;i++){a.sequence++;run.tick();}
            if(!"COMPLETED".equals(run.status().get("phase"))||!a.actions.equals(Arrays.asList("FEED","COLLECT"))
                    ||!a.feedItems.equals(Collections.singletonList("raw0"))||!active.isEmpty()
                    ||a.bag.stream().filter(stack->"product1".equals(stack.item)).mapToInt(stack->stack.count).sum()!=1
                    ||a.bag.stream().filter(stack->"raw1".equals(stack.item)).mapToInt(stack->stack.count).sum()!=1){
                throw new AssertionError("父树重盘后不得再做已收齐的 product1 "+a.feedItems+" "+run.status());
            }
            return;
        }
        MachineGuard.Probe probe=(r,parts,ownership,selectedRecipe)->{
            boolean second=parts.get(0).identity.equals("raw1");
            if(mode.startsWith("generic")){return new MachineIsolation.Result(Collections.singleton(second&&!mode.equals("genericShared")?"generic2":"generic1"),true,false,false,"普通机器");}
            if(mode.equals("startup")&&!second&&a.sequence<65){
                return new MachineIsolation.Result(Collections.emptySet(),false,false,false,"多方块结构尚未稳定");
            }
            boolean busy=!second&&(mode.equals("busy")||mode.equals("missingOwner"))&&a.sequence<100;
            boolean residue=!second&&mode.equals("residual")&&a.sequence<100;
            boolean unknown=second&&mode.equals("unknown")&&a.sequence<120;
            boolean changed=second&&(mode.equals("changed")&&b.durable!=null
                    ||mode.equals("ownerChanged")&&!b.actions.isEmpty()&&a.sequence>70);
            String station=second&&!mode.equals("shared")&&!changed?"B":"A";
            return new MachineIsolation.Result(unknown?Collections.emptySet():Collections.singleton(station),
                    false,busy,false,unknown?"未知":busy?"加工中":residue?"电路未清除":"");
        };
        first.guard=new MachineGuard("test",probe);
        List<String> events=new ArrayList<>();
        Stack held=null,secondHeld=null;
        boolean attempted=false,failed=false;
        b.failFeedAfterMutation=mode.equals("unknownReceipt");
        ParallelBatch overlap=null;
        for(int tick=0;tick<550&&run.running();tick++){
            a.sequence++;b.sequence=a.sequence;
            if(overlap!=null){
                FakeAccess current=overlap.servicingOwner?a:b;
                int before=current.actions.size();
                try{
                    if(overlap.tick(tick,true)){
                        overlap.close();first.resumeReads();overlap=null;
                    }
                }catch(IllegalStateException ex){
                    if(mode.startsWith("missing")){
                        Map<String,Object> detail=overlap.currentRun().status();
                        int recipe=mode.equals("missingSide")?1:0;
                        List<?> items=(List<?>)detail.get("reasonItems");
                        if(!"BLOCKED".equals(detail.get("phase"))||!"NONE".equals(detail.get("batchFeedState"))
                                ||!"CONFIRMED".equals(detail.get("feedState"))||!Integer.valueOf(recipe).equals(detail.get("failureRecipe"))
                                ||!"缺少材料".equals(TaskMonitorView.status(detail,true,false,false))
                                ||!ex.getMessage().equals(detail.get("reason"))||!ex.getMessage().contains("1 件")
                                ||items.size()!=1||!("raw"+recipe).equals(((Map<?,?>)items.get(0)).get("identity"))
                                ||!Long.valueOf(1).equals(((Map<?,?>)items.get(0)).get("amount"))
                                ||a.actions.size()+b.actions.size()!=1){
                            throw new AssertionError("并行缺料应保留本批未投、全轮已投和实际缺口 "+mode+" "+detail+" "+ex.getMessage());
                        }
                        overlap.close();run.pause();return;
                    }
                    if(!mode.equals("changed")&&!mode.equals("unknownReceipt")&&!mode.equals("ownerChanged")){throw ex;}
                    failed=true;overlap.close();run.pause();break;
                }
                if(current.actions.size()>before){events.add(current.actions.get(before));}
                if(mode.equals("rotate")&&tick==155&&!run.checkingGoal()){
                    throw new AssertionError("主批已收齐，不能卡在等待副批结算 "+run.status());
                }
                if((mode.equals("rotate")||mode.equals("ownerChanged")||mode.equals("earlyStop")||mode.equals("missingOwner"))
                        &&b.actions.size()==1&&secondHeld==null){
                    secondHeld=b.values.remove(nodes.get(3).item.physicalSlotId());
                    if(mode.equals("earlyStop")){
                        overlap.close();run.pause();first.discard();
                        for(int i=0;i<10;i++){run.tick();overlap.currentRun().tick();}
                        if(a.actions.size()!=1||b.actions.size()!=1){throw new AssertionError("停止后仍派发");}
                        return;
                    }
                }
                copy(current,current==a?b:a);
            }else{
                int before=a.actions.size();
                run.tick();
                if(mode.equals("startup")&&a.sequence<65&&(!a.actions.isEmpty()||!b.actions.isEmpty())){
                    throw new AssertionError("结构未稳定前派发");
                }
                if(a.actions.size()>before){events.add(a.actions.get(before));}
                if(!mode.equals("busy")&&!mode.equals("residual")&&held==null&&a.actions.size()==1){
                    held=a.values.remove(nodes.get(1).item.physicalSlotId());
                }
                if(first.offerBatch()){
                    int candidate=first.independentRecipe();
                    if(candidate>=0){
                        if(attempted||candidate!=1){throw new AssertionError("重复或错误候选");}
                        attempted=true;
                        copy(a,b);
                        if(mode.startsWith("missing")){b.bag.set(mode.equals("missingSide")?1:0,new Stack(null,0,64,64));}
                        SerialRouteWorldPort child=new SerialRouteWorldPort(b,()->b.sequence,route,plan,"episode",null);
                        child.guard=new MachineGuard("test",probe);
                        child.borrowBatch(first,candidate);
                        overlap=new ParallelBatch(run,first,child,null,true,tick);
                    }
                }
            }
            if(tick==(mode.equals("rotate")?55:120)&&held!=null){
                for(FakeAccess access:Arrays.asList(a,b)){access.values.put(nodes.get(1).item.physicalSlotId(),held);}
            }
            if(tick==180&&secondHeld!=null){b.values.put(nodes.get(3).item.physicalSlotId(),secondHeld);}
        }
        if(mode.equals("changed")||mode.equals("unknownReceipt")||mode.equals("ownerChanged")){
            if(!failed||b.actions.size()!=(mode.equals("changed")?0:1)||a.actions.size()!=1){
                throw new AssertionError("归属变化或未知回执仍继续 "+mode+events+" "+b.actions);
            }
            return;
        }
        if(mode.equals("rotate")&&a.actions.size()!=2){throw new AssertionError("未轮流收货");}
        if(mode.equals("genericShared")){
            if(!"BLOCKED".equals(run.status().get("phase"))||!events.equals(Arrays.asList("FEED","COLLECT"))||attempted){
                throw new AssertionError("未验证普通机器不得切换配方 "+events+run.status());
            }
            return;
        }
        boolean independent=mode.equals("independent")||mode.equals("rotate")||mode.equals("startup");
        List<String> expected=independent?Arrays.asList("FEED","FEED","COLLECT","COLLECT"):
                Arrays.asList("FEED","COLLECT","FEED","COLLECT");
        if(!"COMPLETED".equals(run.status().get("phase"))||!events.equals(expected)
                ||attempted!=(independent||mode.equals("busy")||mode.equals("residual"))||(mode.equals("busy")||mode.equals("residual"))&&!b.feedItems.equals(Collections.singletonList("raw1"))){
            throw new AssertionError(mode+" "+events+" "+run.status());
        }
    }
    /** 投料之后外界占满空槽。副批不能丢弃，主批解除机器冲突后仍可通过投料腾出一格。 */
    private static void capacity(String mode,SerialRouteWorldPort first,SerialRouteRun run,
            FakeAccess a,FakeAccess b,SerialRoute route,ExecutionPlan plan)throws Exception{
        boolean busy=mode.equals("spaceBusy");
        boolean partial=mode.equals("spacePartial");
        if(partial){b.recipeOutputCount=2;}
        boolean[] locked={busy};
        MachineGuard.Probe probe=(r,parts,ownership,selectedRecipe)->{
            boolean primary="raw0".equals(parts.get(0).identity);
            boolean waiting=primary&&locked[0];
            return new MachineIsolation.Result(Collections.singleton(primary?"A":"B"),
                    false,waiting,false,waiting?"电路冲突":"");
        };
        a.checkBackpackCurrent=true;b.checkBackpackCurrent=true;
        first.guard=new MachineGuard("space",probe);
        first.manageSpace(new BackpackLedger());
        String output=route.nodes.get(1).item.physicalSlotId();
        Stack held=null;
        for(int i=0;i<100&&!first.canYield()&&run.running();i++){
            a.sequence++;run.tick();
            if(a.actions.size()==1&&held==null){held=a.values.remove(output);}
        }
        if(!first.offerBatch()||first.independentRecipe()!=1||first.guard.waiting()!=busy){
            throw new AssertionError(mode+" 主批无法让出 "+run.status());
        }
        copy(a,b);
        SerialRouteWorldPort child=new SerialRouteWorldPort(b,()->b.sequence,route,plan,"episode",null);
        child.guard=new MachineGuard("space",probe);
        child.borrowBatch(first,1);
        ParallelBatch batch=new ParallelBatch(run,first,child,null,true,a.sequence);
        boolean full=false,returned=false;
        int blocked=-1,revisited=-1,secondBlocked=-1;
        for(int i=0;i<600&&!returned;i++){
            a.sequence++;b.sequence=a.sequence;
            boolean owner=batch.servicingOwner;
            boolean released=blocked>=0&&i-blocked>=6;
            if(released){locked[0]=false;}
            if(owner&&revisited<0){revisited=i;}
            returned=batch.tick(a.sequence,released);
            if(!released&&(returned||batch.servicingOwner)){throw new AssertionError("操作权尚未释放就切换批次");}
            FakeAccess current=owner?a:b;
            if(!full&&!b.actions.isEmpty()){
                for(int slot=0;slot<b.bag.size();slot++){
                    if(b.bag.get(slot).count==0){b.bag.set(slot,new Stack("player"+slot,64,64,64));}
                }
                if(partial){b.bag.set(3,new Stack("product1",63,64,64));}
                if(!busy){b.values.put(output,held);}
                full=true;
            }
            if(child.spaceWaiting()&&blocked<0){blocked=i;}
            if(owner&&first.spaceWaiting()&&secondBlocked<0){secondBlocked=i;}
            if(owner&&busy&&held==null&&a.actions.size()==1){held=a.values.remove(output);}
            if(secondBlocked>=0&&i-secondBlocked==90){
                if(!a.actions.equals(Collections.singletonList("FEED"))
                        ||!b.actions.equals(partial?Arrays.asList("FEED","COLLECT"):Collections.singletonList("FEED"))){
                    throw new AssertionError("双端等待时重复投料 "+a.actions+" / "+b.actions);
                }
                if(mode.equals("spaceStop")){
                    batch.close();run.pause();first.discard();
                    for(int j=0;j<20;j++){run.tick();batch.currentRun().tick();}
                    if(a.transferAttempts!=1||b.transferAttempts!=1){throw new AssertionError("停止后不能发起收货");}
                    return;
                }
                current.bag.set(30,new Stack(null,0,64,64));current.bag.set(31,new Stack(null,0,64,64));
            }
            copy(current,owner?b:a);
        }
        if(!returned||blocked<0||revisited<blocked+6||revisited>blocked+30||(!busy&&secondBlocked<0)
                ||!b.actions.equals(partial?Arrays.asList("FEED","COLLECT","COLLECT"):Arrays.asList("FEED","COLLECT"))
                ||busy&&a.actions.size()!=1){
            throw new AssertionError(mode+" 容量交接失败 "+blocked+"/"+revisited+"/"+secondBlocked+" "+a.actions+" / "+b.actions+" "+run.status()+" "+batch.currentRun().status());
        }
        batch.close();first.resumeReads();
        if(busy){a.bag.set(30,new Stack(null,0,64,64));a.values.put(output,held);}
        for(int i=0;i<200&&run.running();i++){a.sequence++;run.tick();}
        if(!"COMPLETED".equals(run.status().get("phase"))||!a.actions.equals(Arrays.asList("FEED","COLLECT"))
                ||a.transferAttempts!=2||b.transferAttempts!=(partial?3:2)
                ||a.bag.stream().filter(stack->"product1".equals(stack.item)).mapToInt(stack->stack.count).sum()!=(partial?65:1)){
            throw new AssertionError(mode+" 恢复后应分别只投收一次 "+a.actions+" / "+b.actions+" "+run.status());
        }
    }
    private static void copy(FakeAccess from,FakeAccess to){
        to.bag.clear();to.bag.addAll(from.bag);
        to.values.clear();to.values.putAll(from.values);
    }
}
