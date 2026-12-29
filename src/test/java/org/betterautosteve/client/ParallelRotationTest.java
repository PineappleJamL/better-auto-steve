package org.betterautosteve.client;

import org.betterautosteve.client.SerialRouteWorldPortTest.FakeAccess;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRuntimeJournal;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.*;

/** 第二批出料最慢。各端共享实物和机器占用，写前文件相互独立。 */
public final class ParallelRotationTest {
    private enum Scenario { INDEPENDENT, SHARED_MACHINE, PARTIAL, UNKNOWN, LIMIT }
    private final Scenario scenario;
    private final int[] delays;
    private final int[] feeds,receipts;
    private final Stack[] delayed;
    private final Map<SerialRouteWorldPort,FakeAccess> ports=new LinkedHashMap<>();
    private final Set<MachineGuard> occupied=new LinkedHashSet<>();
    private final SerialRoute route;
    private final ExecutionPlan plan;
    private final List<SerialRoute.Node> nodes=new ArrayList<>();

    public static void main(String[] args)throws Exception{
        for(Scenario scenario:Scenario.values()){new ParallelRotationTest(scenario).run();}
        System.out.println("ParallelRotationTest passed");
    }
    private ParallelRotationTest(Scenario scenario){
        this.scenario=scenario;
        delays=scenario==Scenario.LIMIT?new int[]{40,400,120,100,120,160,160,180,80}:new int[]{40,400,120,100};
        feeds=new int[delays.length];receipts=new int[delays.length];delayed=new Stack[delays.length];
        Arrays.fill(feeds,-1);Arrays.fill(receipts,-1);
        List<Integer> roots=new ArrayList<>();
        List<ExecutionPlan.Node> recipes=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        for(int i=0;i<delays.length;i++){
            roots.add(i);
            boolean downstream=scenario==Scenario.PARTIAL&&i==3;
            String inputId="raw"+i,raw=downstream?"product1":inputId,out="product"+i;
            long quantity=downstream?10:scenario==Scenario.PARTIAL&&i==1?54:1;
            Endpoint input=Endpoint.inventory("world",0,20+i,4,0,64,1,1);
            Endpoint output=Endpoint.inventory("world",0,20+i,4,0,64,2,2);
            recipes.add(new ExecutionPlan.Node(i,"recipe"+i,out,quantity,quantity,Collections.singletonMap(raw,quantity),
                    Collections.emptyMap(),Collections.emptyMap(),downstream?Collections.singletonList(1):Collections.emptyList(),true));
            nodes.add(new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,raw,quantity,input,null));
            nodes.add(new SerialRoute.Node(out,SerialRoute.Kind.ITEM_OUTPUT,out,quantity,output,null));
            Map<String,SerialRecipeConfiguration.Capacity> caps=new LinkedHashMap<>();
            caps.put(SerialRecipeConfiguration.itemKey(input,raw),SerialRecipeConfiguration.Capacity.item(64,64));
            caps.put(SerialRecipeConfiguration.itemKey(output,out),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(i,"recipe"+i,Arrays.asList(inputId,out),caps,
                    Collections.singletonMap(out,quantity),Collections.emptyMap()));
        }
        plan=ExecutionPlan.compile("parallel",recipes,scenario==Scenario.PARTIAL?Arrays.asList(0,3,2):roots);
        route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,nodes)
                .withRecipes(new SerialRecipeConfiguration(groups,Collections.emptyList()));
    }

    private SerialRouteWorldPort create(FakeAccess current)throws Exception{
        FakeAccess access=new FakeAccess();
        access.autoProduce=false;access.recipeProduction=true;access.checkBackpackCurrent=true;
        for(int i=0;i<delays.length;i++){
            if(current==null&&!(scenario==Scenario.PARTIAL&&i==3)){
                access.bag.set(i,new Stack("raw"+i,(int)nodes.get(i*2).amount,64,64));
            }
            access.recipeOutputs.put(nodes.get(i*2).item.physicalSlotId(),
                    new FakeAccess.Produced("product"+i,nodes.get(i*2+1).item));
        }
        if(current!=null){copy(current,access);}
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        port.guard=new MachineGuard("test",occupied,(r,parts,ownership,selectedRecipe)->{
            int x=parts.get(0).item.x;
            if(scenario==Scenario.SHARED_MACHINE&&x==23){x=20;}
            return new MachineIsolation.Result(Collections.singleton("machine"+x),false,false,false,"");
        });
        ports.put(port,access);
        return port;
    }
    private static void copy(FakeAccess from,FakeAccess to){
        to.bag.clear();to.bag.addAll(from.bag);
        to.values.clear();to.values.putAll(from.values);
    }
    private int attempts(){return ports.values().stream().mapToInt(p->p.transferAttempts).sum();}
    private void run()throws Exception{
        SerialRouteWorldPort first=create(null);
        SerialRouteRun run=new SerialRouteRun(route,first);
        ParallelBatch batch=null;
        int tick=0,peak=0,active=0,partial=-1;
        for(;tick<1500&&run.running();tick++){
            for(FakeAccess access:ports.values()){
                access.sequence=tick+1;
                for(int i=0;i<delays.length;i++){
                    if(scenario==Scenario.PARTIAL&&i==1&&feeds[i]>=0&&tick==feeds[i]+20){
                        access.values.put(nodes.get(i*2+1).item.physicalSlotId(),new Stack("product1",25,64,64));
                    }
                    if(feeds[i]>=0&&tick==feeds[i]+delays[i]){
                        access.values.put(nodes.get(i*2+1).item.physicalSlotId(),delayed[i]);
                    }
                }
            }
            FakeAccess current=ports.get(batch==null?first:batch.currentPort());
            int before=current.actions.size(),attemptsBefore=attempts();
            try{
                if(batch==null){run.tick();}
                else if(batch.tick(tick,true)){
                    batch.close();first.resumeReads();batch=null;
                }
            }catch(IllegalStateException failure){
                if(scenario!=Scenario.UNKNOWN||batch==null||!SerialRuntimeJournal.needsReview(current.file,"world")
                        ||!current.feedItems.equals(Collections.singletonList("raw2"))){throw failure;}
                batch.close();run.pause();first.discard();
                if(!occupied.isEmpty()||ports.size()!=3||ports.values().stream().anyMatch(p->p.transferAttempts!=1)){
                    throw new AssertionError("第三笔未知回执后仍派发、重投或未释放占用");
                }
                System.out.println("UNKNOWN stopped="+tick+" transfers="+attempts());
                return;
            }
            if(attempts()-attemptsBefore!=current.actions.size()-before||current.actions.size()-before>1){
                throw new AssertionError("只允许当前端每刻派发一笔操作");
            }
            if(current.actions.size()>before){
                if("FEED".equals(current.actions.get(before))){
                    int i=current.feedTargets.get(current.feedTargets.size()-1).x-20;
                    if(feeds[i]!=-1||!nodes.get(i*2).identity.equals(current.feedItems.get(current.feedItems.size()-1))){
                        throw new AssertionError("重投或串料 "+i);
                    }
                    feeds[i]=tick;
                    delayed[i]=current.values.remove(nodes.get(i*2+1).item.physicalSlotId());
                    if(scenario==Scenario.PARTIAL&&i==1){
                        if(delayed[i].count!=54){throw new AssertionError("上游批次应产出 54 件");}
                        delayed[i]=new Stack("product1",29,64,64);
                    }
                    peak=Math.max(peak,++active);
                }else{
                    int i=current.collectedSources.get(current.collectedSources.size()-1).x-20;
                    if(scenario==Scenario.PARTIAL&&i==1&&partial<0){
                        if(current.bag.stream().filter(s->"product1".equals(s.item)).mapToInt(s->s.count).sum()!=25){
                            throw new AssertionError("应先实收 25 件");
                        }
                        partial=tick;
                    }else{
                        if(receipts[i]!=-1||feeds[i]<0||tick<feeds[i]+delays[i]){throw new AssertionError("错误收货 "+i);}
                        receipts[i]=tick;active--;
                    }
                }
            }
            for(FakeAccess other:ports.values()){if(other!=current){copy(current,other);}}
            if(batch==null&&first.offerBatch()){
                int id=first.independentRecipe();
                if(id>=0){
                    SerialRouteWorldPort extra=create(current);
                    extra.borrowBatch(first,id);
                    batch=new ParallelBatch(run,first,extra,null,true,tick);
                }
            }else if(batch!=null&&batch.canOffer(tick)){
                int id=first.independentRecipe(batch.currentPort(),batch.foreign());
                if(id>=0){
                    SerialRouteWorldPort extra=create(current);
                    if(scenario==Scenario.UNKNOWN&&id==2){ports.get(extra).failFeedAfterMutation=true;}
                    extra.borrowBatch(first,id,batch.currentPort(),batch.foreign());
                    batch.add(extra,null,true,tick);
                }
            }
        }
        System.out.println(scenario+" ticks="+tick+" peak="+peak+" feed="+Arrays.toString(feeds)
                +" collect="+Arrays.toString(receipts)+" partial="+partial);
        if(!"COMPLETED".equals(run.status().get("phase"))||!occupied.isEmpty()||active!=0){
            throw new AssertionError(run.status()+" "+occupied.size());
        }
        for(int i=0;i<delays.length;i++){
            String product="product"+i;
            int expected=scenario==Scenario.PARTIAL?(i==1?44:i==3?10:1):1;
            if(receipts[i]<0||ports.get(first).bag.stream().filter(s->product.equals(s.item)).mapToInt(s->s.count).sum()!=expected){
                throw new AssertionError("收货数量错误 "+product);
            }
        }
        if(scenario==Scenario.UNKNOWN){throw new AssertionError("第三批投料回执未知却正常完成");}
        if(scenario==Scenario.LIMIT&&(peak!=8||feeds[8]<=receipts[0]||feeds[8]>=receipts[1])){
            throw new AssertionError("第九批必须等空位，不能等到最慢批结束");
        }
        if(peak<3||receipts[2]>=receipts[1]){throw new AssertionError("第三批未独立结算");}
        if(scenario==Scenario.PARTIAL){
            if(partial<0||partial>=receipts[1]||feeds[3]<=receipts[1]){
                throw new AssertionError("下游只需 10 件，也必须等上游 54 件收齐");
            }
        }else if(feeds[3]>=receipts[1]||receipts[3]>=receipts[1]){
            throw new AssertionError("慢批等待时未继续开工和收货");
        }else if(scenario==Scenario.SHARED_MACHINE&&feeds[3]<=receipts[0]){
            throw new AssertionError("同一机器的不同物理端口不得同时使用");
        }else if(scenario==Scenario.INDEPENDENT&&tick>=547){
            throw new AssertionError("不应慢于同一夹具下 r32 双批的 547 tick");
        }
    }
}
