package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteRun.Missing;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 补料树各有自己的写前记录。切换时只同步同一个玩家和世界的实物，不共享运行游标。 */
public final class ParallelLinkExecutionTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String ROOT=scope(0),FIRST=scope(1),SECOND=scope(2);
    private static String scope(int id){return "nei-group:00000000-0000-0000-0000-00000000000"+id;}
    private static void check(boolean ok,Object message){if(!ok){throw new AssertionError(message);}}

    private static ChainPreflight.Job job(int id,String output,Map<String,Long> inputs,SupplyLink... links){
        String key="recipe"+id;
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,key,output,id==0?1:200,1,inputs,
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile(key,Collections.singletonList(recipe),Collections.singletonList(0));
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<String> ids=new ArrayList<>();
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        Map<String,Long> steps=new LinkedHashMap<>(inputs);steps.put(output,1L);
        for(Map.Entry<String,Long> step:steps.entrySet()){
            String item=step.getKey();
            Endpoint at=Endpoint.inventory("world",0,10+id,4,0,3,nodes.size(),1);
            ids.add(item);
            SerialRoute.Kind kind=item.equals(output)?SerialRoute.Kind.ITEM_OUTPUT:SerialRoute.Kind.ITEM_INPUT;
            nodes.add(new SerialRoute.Node(item,kind,item,step.getValue(),at,null));
            limits.put(SerialRecipeConfiguration.itemKey(at,item),SerialRecipeConfiguration.Capacity.item(64,64));
        }
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,key,ids,limits,
                Collections.singletonMap(output,1L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group))).withSupplyLinks(Arrays.asList(links));
        return new ChainPreflight.Job(scope(id),plan,route,null,null,id==0?null:recipe);
    }
    private static SerialRouteWorldPort port(FakeAccess access,ChainPreflight.Job job,Missing need,Set<MachineGuard> occupied){
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,job.route,job.plan,"episode",null,need);
        port.guard=new MachineGuard("test",occupied,(route,nodes,ownership,selectedRecipe)->new MachineIsolation.Result(
                Collections.singleton("machine"+nodes.get(0).item.x),false,false,false,""));
        if(need!=null){
            access.recipeOutputs.put(job.route.nodes.get(0).item.physicalSlotId(),
                    new FakeAccess.Produced(job.target.output,job.route.nodes.get(1).item));
        }
        return port;
    }
    private static void copy(FakeAccess from,FakeAccess to){
        to.bag.clear();to.bag.addAll(from.bag);
        to.values.clear();to.values.putAll(from.values);
    }
    private static long amount(FakeAccess access,String item){
        return access.bag.stream().filter(s->item.equals(s.item)).mapToLong(s->s.count).sum();
    }

    private static void execute(String mode)throws Exception{
        FakeAccess a=new FakeAccess(),b=new FakeAccess();
        for(FakeAccess access:Arrays.asList(a,b)){
            access.autoProduce=false;access.recipeProduction=true;access.checkBackpackCurrent=true;
        }
        b.failFeedAfterMutation=mode.equals("unknown");
        a.failCollectAfterMutation=mode.equals("ownerUnknown");
        boolean space=mode.equals("space");
        boolean bothDelayed=mode.equals("revisit")||mode.equals("ownerUnknown")||mode.equals("slowRelease");
        a.bag.set(0,new Stack("iron",2,64,64));a.bag.set(1,new Stack("copper",2,64,64));
        a.bag.set(2,new Stack("wire",1,64,64));
        SupplyLink plate=new SupplyLink(false,"plate","plate",FIRST,"recipe1");
        SupplyLink wire=new SupplyLink(false,"wire","wire",SECOND,"recipe2");
        Map<String,Long> inputs=new LinkedHashMap<>();inputs.put("plate",1L);inputs.put("wire",2L);
        ChainPreflight.Job root=job(0,"motor",inputs,plate,wire);
        ChainPreflight.Job first=job(1,"plate",Collections.singletonMap("iron",1L));
        ChainPreflight.Job second=job(2,"wire",Collections.singletonMap("copper",1L));
        Map<String,ChainPreflight.Job> jobs=new LinkedHashMap<>();
        for(ChainPreflight.Job job:Arrays.asList(root,first,second)){jobs.put(job.scope,job);}
        Set<MachineGuard> occupied=new LinkedHashSet<>();
        SerialRouteWorldPort parent=port(a,root,null,occupied);
        if(space){parent.manageSpace(new BackpackLedger());}
        SerialRouteRun main=new SerialRouteRun(root.route,parent);
        for(int tick=0;tick<100&&main.running()&&main.missing()==null;tick++){a.sequence++;main.tick();}
        Missing current=main.missing();
        check(current!=null&&current.identity.equals("plate")&&current.reasonItems.size()==2,main.status());
        Map<String,SupplyLink> choices=new LinkedHashMap<>();
        String path=ChainPreflight.key(ROOT,current);
        choices.put(path,plate);
        choices.put(ChainPreflight.key(ROOT,Missing.preflightDetails("wire",false,1,2,1,Collections.emptyList())),wire);
        SerialRouteWorldPort primary=port(a,first,current,occupied);
        primary.inheritSupplyStock(parent);
        SerialRouteRun run=new SerialRouteRun(first.route,primary);
        String outputA=first.route.nodes.get(1).item.physicalSlotId();
        String outputB=second.route.nodes.get(1).item.physicalSlotId();
        Stack heldA=null,heldB=null;
        ParallelBatch overlap=null;
        SerialRouteWorldPort sibling=null;
        boolean started=false,returned=false,revisited=false,failed=false,filled=false;
        int startedAt=-1,blockedAt=-1,receivedAt=-1;
        for(int tick=0;tick<600&&run.running();tick++){
            a.sequence++;b.sequence=a.sequence;
            if(started&&tick-startedAt==40&&bothDelayed){a.values.put(outputA,heldA);copy(a,b);}
            if(started&&!space&&tick-startedAt==160){
                if(bothDelayed){b.values.put(outputB,heldB);copy(b,a);}
                else{a.values.put(outputA,heldA);copy(a,b);}
            }
            if(overlap==null){
                run.tick();
                if(heldA==null&&a.actions.size()==1){heldA=a.values.remove(outputA);}
                if(!primary.offerBatch()){continue;}
                check(heldA!=null&&a.feedItems.equals(Collections.singletonList("iron")),run.status());
                Set<String> dispatched=new LinkedHashSet<>(Collections.singleton(path));
                if(started){dispatched.add(ChainPreflight.key(ROOT,Missing.preflightDetails("wire",false,1,2,1,Collections.emptyList())));}
                ParallelLinks.Pick pick=ParallelLinks.next(ROOT,"",main.missing(),parent::supplyMaterials,root.route.supplyLinks,
                        choices,jobs,new LinkedHashSet<>(Arrays.asList(ROOT,FIRST)),dispatched);
                if(started){check(pick==null,"重新寻找机会时不能重复开已派发的链接");continue;}
                check(pick!=null&&pick.job==second&&pick.goal.amount==1,current.reasonItems);
                check(primary.guard.available(second.route,second.route.nodes),"独立机器应可交接");
                if(mode.equals("missing")){a.bag.set(1,new Stack(null,0,64,64));}
                if(mode.equals("arrived")){a.bag.set(2,new Stack("wire",2,64,64));}
                copy(a,b);
                SerialRouteWorldPort other=port(b,pick.job,pick.goal,occupied);
                if(mode.equals("busy")){
                    // 初次归属核验后，第二台机器在实际开批前变忙。
                    other.guard=new MachineGuard("test",occupied,(route,nodes,ownership,selectedRecipe)->new MachineIsolation.Result(
                            Collections.singleton("machine12"),false,true,false,"加工中"));
                }
                sibling=other;
                other.limitToBatch(primary);other.inheritSupplyStock(parent);
                overlap=new ParallelBatch(run,primary,other,null,false,tick);
                started=true;startedAt=tick;
            }else{
                boolean owner=overlap.servicingOwner;
                revisited|=owner;
                boolean done;
                boolean released=!mode.equals("slowRelease")||!owner||tick-startedAt>120;
                if(mode.equals("otherRelease")&&b.actions.size()==2&&tick-startedAt<70){released=false;}
                if((mode.equals("missing")||mode.equals("busy"))&&tick-startedAt<60){released=false;}
                try{done=overlap.tick(tick,released);}
                catch(IllegalStateException failure){
                    if(!mode.equals("unknown")&&!mode.equals("ownerUnknown")){throw failure;}
                    failed=true;overlap.close();run.pause();primary.discard();main.pause();break;
                }
                if(!owner&&heldB==null&&b.actions.size()==1&&bothDelayed){heldB=b.values.remove(outputB);}
                if(space){
                    if(!owner&&b.actions.size()==1&&!filled){
                        // 满包中剩余的 wire 所在槽也没有余量。外部只给主端腾出一个槽。
                        b.bag.set(2,new Stack("wire",64,64,64));
                        for(int slot=3;slot<b.bag.size();slot++){b.bag.set(slot,new Stack("private"+slot,64,64,64));}
                        filled=true;
                    }
                    if(blockedAt<0&&sibling.spaceWaiting()){
                        blockedAt=tick;b.bag.set(30,new Stack(null,0,64,64));b.values.put(outputA,heldA);
                    }
                    if(run.confirmingRound()&&receivedAt<0){receivedAt=tick;}
                    if(receivedAt>=0){
                        check((run.confirmingRound()||run.checkingGoal())&&main.missing()==current,"兄弟批未收齐前不得唤醒父树");
                        if(tick-receivedAt==50){(owner?a:b).bag.set(31,new Stack(null,0,64,64));}
                    }
                }
                if(owner){copy(a,b);}else{copy(b,a);}
                if(!done){continue;}
                check(released,"玩家操作权尚未释放就退回上一分支");
                check(main.missing()==current,"兄弟分支不能替原链接唤醒父树");
                if(mode.equals("missing")){check(overlap.currentRun().missing()!=null,"缺原料时应退回原分支");}
                else if(mode.equals("busy")){check(overlap.currentPort().guard.waiting(),"兄弟机器变忙时应退回原分支");}
                else{check("COMPLETED".equals(overlap.currentRun().status().get("phase")),overlap.currentRun().status());}
                overlap.close();primary.resumeReads();overlap=null;returned=true;
            }
        }
        if(mode.equals("ownerUnknown")){
            check(failed&&revisited&&!returned&&a.actions.equals(Arrays.asList("FEED","COLLECT"))
                    &&b.actions.equals(Collections.singletonList("FEED")),a.actions+" / "+b.actions);
            check(SerialRuntimeJournal.needsReview(a.file,"world")&&a.transferAttempts==2,"主批回访时未知收货不能再次执行");
            check(!run.running()&&!main.running()&&occupied.isEmpty(),"回访异常后所有端口释放");
            return;
        }
        if(mode.equals("unknown")){
            check(failed&&!returned&&a.actions.equals(Collections.singletonList("FEED"))
                    &&b.actions.equals(Collections.singletonList("FEED")),a.actions+" / "+b.actions);
            check(SerialRuntimeJournal.needsReview(b.file,"world")&&b.transferAttempts==1,"未知回执必须保留，不能重发");
            check(!run.running()&&!main.running()&&occupied.isEmpty(),"异常后所有端口释放");
            return;
        }
        check(started&&returned&&"COMPLETED".equals(run.status().get("phase")),mode+" "+run.status());
        check(revisited==(bothDelayed||space),"主批回访错误 "+mode);
        if(space){check(blockedAt>=0&&receivedAt>blockedAt&&receivedAt-blockedAt<70,
                "副批待收时应优先回访主端 "+blockedAt+"/"+receivedAt);}
        check(a.actions.equals(Arrays.asList("FEED","COLLECT")),a.actions);
        boolean deferred=mode.equals("missing")||mode.equals("busy");
        if(deferred||mode.equals("arrived")){check(b.actions.isEmpty(),b.actions);}
        else{
            check(b.actions.equals(Arrays.asList("FEED","COLLECT"))&&b.recipeFeeds.equals(Collections.singletonList(1)),b.actions);
            check(!a.file.equals(b.file)&&b.feedItems.equals(Collections.singletonList("copper")),"交接污染写前记录或材料");
        }
        check(occupied.isEmpty()&&amount(a,"plate")==1&&amount(a,"wire")== (space?65:deferred?1:2),"实收数量或机器释放异常");
        primary.discard();parent.refreshMissingInput();main.retryMissing();
        for(int i=0;i<100&&main.running()&&main.checkingGoal();i++){a.sequence++;main.tick();}
        if(deferred){
            check(main.missing()!=null&&main.missing().identity.equals("wire")&&main.missing().amount==1,main.status());
        }else{check("NODE".equals(main.status().get("phase"))&&main.missing()==null,main.status());}
        main.pause();parent.discard();
    }
    public static void main(String[] args)throws Exception{
        for(String mode:Arrays.asList("independent","revisit","arrived","missing","unknown","ownerUnknown",
                "otherRelease","slowRelease","busy","space")){execute(mode);}
        System.out.println("ParallelLinkExecutionTest passed: 10 scenarios");
    }
}
