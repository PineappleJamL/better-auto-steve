package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 各子任务只提供缺口，禁止假装服务器已生产或搬运。 */
public final class ChainPreflightTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private static String scope(int i){return "nei-group:00000000-0000-0000-0000-00000000000"+i;}
    private static SupplyLink link(int i,String output){
        return new SupplyLink(false,output,output,scope(i),"recipe"+i);
    }
    private static ChainPreflight.Job job(int i,String output,SupplyLink... links){
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"recipe"+i,output,50,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("p"+i,Collections.singletonList(root),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList()).withSupplyLinks(Arrays.asList(links));
        return new ChainPreflight.Job(scope(i),plan,route,null,null,i==0?null:root);
    }
    private static ChainPreflight.Need need(String identity,long amount,boolean fluid,int index){
        return new ChainPreflight.Need(SerialRouteRun.Missing.preflightDetails(identity,fluid,amount,amount,index,
                Collections.emptyList()),new SupplyMaterial(identity,fluid,-1,amount,Collections.singletonMap(identity,amount),false));
    }
    private static final class Fixture implements ChainPreflight.Access {
        final Map<String,ChainPreflight.Scan> scans=new LinkedHashMap<>();
        final Map<SupplyLink,ChainPreflight.Job> choices=new LinkedHashMap<>();
        final List<String> calls=new ArrayList<>();
        String inaccessible;
        String claimsIron;
        String shared;
        void add(ChainPreflight.Job job,ChainPreflight.Need... needs){
            scans.put(job.scope,new ChainPreflight.Scan(Arrays.asList(needs),Collections.emptyList(),0));
            if(job.target!=null){choices.put(new SupplyLink(false,job.target.output,job.target.output,job.scope,job.target.recipeKey),job);}
        }
        public ChainPreflight.Scan poll(ChainPreflight.Job job,ChainStock stock,long demand){
            calls.add(job.scope+"="+demand);
            if(job.scope.equals(inaccessible)){throw new IllegalStateException("仓储超出范围");}
            if(job.scope.equals(shared)){
                ChainStock.View view=new ChainStock.View(stock);
                view.item(stock,"shared","iron",1,null);
                view.tank(stock,"tank","water",1000);
                verify(view.reserve(stock,"iron",false,1)==0&&view.reserve(stock,"water",true,400)==0,"父任务占用共享库存");
            }
            if(job.scope.equals(claimsIron)){
                ChainStock.View view=new ChainStock.View(stock);
                view.backpack(stock,"slot","iron",1,null);
                verify(view.reserve(stock,"iron",false,1)==0,"后续分支可独占一件背包实物");
            }
            return scans.get(job.scope);
        }
        public Map<SupplyLink,ChainPreflight.Job> search(ChainPreflight.Job job,List<SupplyMaterial> rows){
            return choices;
        }
        ChainPreflight run(ChainPreflight.Job root)throws Exception {
            ChainPreflight check=new ChainPreflight(root,this,Collections.emptyMap());
            for(int i=0;i<300&&!check.done();i++){check.tick();}
            verify(check.done(),"有界结束");return check;
        }
    }
    private static void verify(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}checks++;}
    private static void skippedStorage()throws Exception{
        String item="物品仓储 (25,8,3) · 该位置已为空";
        String tank="流体仓储 (24,8,3) · 已失去流体接口";
        ChainPreflight.Job root=job(0,"motor",link(1,"board")),child=job(1,"board");
        Fixture fixture=new Fixture();
        fixture.add(root,need("board",1,false,0));
        fixture.add(child,need("water",500,true,0));
        fixture.scans.get(root.scope).skippedStores.add(item);
        fixture.scans.get(child.scope).skippedStores.addAll(Arrays.asList(item,tank));
        ChainPreflight check=fixture.run(root);
        ChainReport report=check.report().withUsages(check.report().groups);
        verify(!check.ready()&&report.problems.isEmpty()&&report.totals.size()==1
                &&report.totals.get(0).fluid&&report.totals.get(0).amount==500,
                "跳过仓储后仅按可用实物报告子树缺口，不得降为未知库存");
        ChainReportDialog dialog=new ChainReportDialog("storage",report);
        List<ChainReportDialog.Row> rows=dialog.rows();
        verify(rows.get(0).text.contains("确定缺料")&&rows.get(1).material==report.totals.get(0)
                &&rows.stream().anyMatch(r->r.text.contains("已跳过失效仓储（2）"))
                &&rows.stream().filter(r->r.text.contains(item)).count()==1
                &&rows.stream().filter(r->r.text.contains(tank)).count()==1
                &&rows.stream().noneMatch(r->r.text.contains("无法核实")),
                "原缺料界面保留主树及补料树的失效位置与原因，共享仓储仅显示一次");
        fixture.add(child);
        fixture.scans.get(child.scope).skippedStores.add(tank);
        verify(fixture.run(root).ready(),"补料可完成时，失效仓储不阻碍执行");
        ChainReport.Problem machine=root.problem(-1,"机器输出未加载",true,Collections.emptyList());
        ChainPreflight.Scan blocked=new ChainPreflight.Scan(Collections.emptyList(),Collections.singletonList(machine),0);
        blocked.skippedStores.add(item);
        fixture.scans.put(root.scope,blocked);
        List<ChainReportDialog.Row> problems=new ChainReportDialog("machine",fixture.run(root).report()).rows();
        verify(problems.stream().anyMatch(r->r.text.contains("机器输出未加载"))
                &&problems.stream().noneMatch(r->r.text.contains("失效仓储")||r.text.contains(item)),
                "独立机器问题仍拦截，未确定缺料时不附加仓储提示");
        fixture.add(root,need("wire",2,false,0));
        ChainReportDialog fresh=new ChainReportDialog("next",fixture.run(root).report());
        verify(fresh.rows().stream().noneMatch(r->r.text.contains("失效仓储")||r.text.contains(item)||r.text.contains(tank)),
                "再次启动只显示本轮仓储状态");
    }
    private static void blockedLinkedBranch()throws Exception{
        SupplyLink link=link(2,"plate");
        ChainPreflight.Job main=job(0,"product",link),child=job(2,"plate");
        Fixture fixture=new Fixture();
        fixture.add(main,need("water",500,true,0),need("plate",3,false,1));
        ChainReport.Problem unknown=main.problem(-1,"独立输出槽未加载",true,Collections.emptyList());
        fixture.scans.put(main.scope,new ChainPreflight.Scan(fixture.scans.get(main.scope).needs,
                Collections.singletonList(unknown),0));
        SupplyMaterial mold=new SupplyMaterial("mold",false,0,1,Collections.emptyMap(),true,1,true);
        fixture.add(child,new ChainPreflight.Need(SerialRouteRun.Missing.preflight("mold",false,1,1),mold));
        ChainPreflight check=fixture.run(main);
        ChainReport report=check.report();
        verify(!check.ready()&&report.problems.contains(unknown)&&report.totals.size()==2,
                "主任务未核实仍应查完独立缺料和链接任务，禁止开工");
        verify(report.totals.get(0).fluid&&report.totals.get(0).amount==500&&report.totals.get(1).catalyst,
                "中间件有可执行的补料路线，只报水和子树催化剂");
        ChainPreflight incomplete=new ChainPreflight(main,fixture,Collections.emptyMap());
        incomplete.unverifiedStorage(Collections.singletonList("共享来源检索未完成"));
        for(int i=0;i<40&&!incomplete.done();i++){incomplete.tick();}
        verify(incomplete.done()&&!incomplete.ready()&&incomplete.report().totals.isEmpty()
                &&incomplete.report().problems.stream().anyMatch(p->p.reason.contains("共享来源")),
                "共享来源未知仅显示未核实，不能把暂时未见数量当作确定缺口");
    }
    private static void firstBatch()throws Exception{
        Map<String,Long> inputs=new LinkedHashMap<>(),outputs=new LinkedHashMap<>();
        inputs.put("dust",32L);inputs.put("salt",1L);
        outputs.put("product",1L);outputs.put("dust",4L);
        ExecutionPlan.Node node=new ExecutionPlan.Node(51,"seed","product",1,1,inputs,Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("seed",Collections.singletonList(node),Collections.singletonList(51));
        List<SerialRoute.Node> steps=new ArrayList<>();
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        List<String> ids=new ArrayList<>();
        for(boolean input:new boolean[]{true,false}){
            for(Map.Entry<String,Long> entry:(input?inputs:outputs).entrySet()){
                Endpoint at=Endpoint.inventory("world",0,1,4,1,4,steps.size(),1);
                String id="slot"+steps.size();
                ids.add(id);
                steps.add(new SerialRoute.Node(id,input?SerialRoute.Kind.ITEM_INPUT:SerialRoute.Kind.ITEM_OUTPUT,
                        entry.getKey(),entry.getValue(),at,null));
                capacities.put(SerialRecipeConfiguration.itemKey(at,entry.getKey()),SerialRecipeConfiguration.Capacity.item(64,64));
            }
        }
        SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(51,"seed",ids,capacities,outputs,Collections.emptyMap()))));
        ChainPreflight.Job root=new ChainPreflight.Job(scope(0),plan,route,null,null,null);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,Collections.singletonMap("dust",28L),Collections.emptyMap());
        Fixture f=new Fixture();
        f.scans.put(root.scope,ChainPreflight.Scan.read(root,port,result));
        ChainReport report=f.run(root).report();
        verify(report.totals.size()==1&&"salt".equals(report.totals.get(0).identity),"只把真实缺口纳入汇总");
        verify(report.problems.size()==1&&report.problems.get(0).pending&&"slot0".equals(report.problems.get(0).nodeId)
                &&report.problems.get(0).recipeId==51&&report.problems.get(0).reason.contains("顺序")
                &&access.actions.isEmpty(),"实际首批所需 32 件，返还的 4 件不能提前使用");
        ChainReport.Problem issue=report.problems.get(0);
        verify("dust".equals(issue.dependency.get("identity"))&&Long.valueOf(32).equals(issue.dependency.get("required"))
                &&Long.valueOf(28).equals(issue.dependency.get("available"))&&report.groups.get(0).problems.get(0)==issue,
                "合并任务报告后仍显示受阻时的实物用量");
        access.bag.set(0,new org.betterautosteve.task.WorkbenchTransaction.Stack("dust",28,64,64));
        access.bag.set(1,new org.betterautosteve.task.WorkbenchTransaction.Stack("salt",1,64,64));
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<100&&run.running()&&run.missing()==null;tick++){access.sequence++;run.tick();}
        Map<String,Object> status=run.status();
        TaskFailureFeedback feedback=TaskFailureFeedback.from(status);
        verify("BLOCKED".equals(status.get("phase"))&&"slot0".equals(status.get("reviewNodeId"))
                &&Integer.valueOf(51).equals(status.get("failureRecipe"))&&feedback.lines.toString().contains("可用 28 件")
                &&feedback.lines.get(0).contains(String.valueOf(status.get("failureProduct")))
                &&feedback.items.size()==1&&"dust".equals(feedback.items.get(0).identity)
                &&feedback.items.get(0).amount==32&&access.actions.isEmpty(),"执行时与预检定位同一材料和配方 "+status);
    }
    private static void slotShortageUsesLeafLink()throws Exception{
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"assembly","product",1,1,Collections.singletonMap("part",3L),
                Collections.emptyMap(),Collections.singletonList(1),true);
        Map<String,Long> partInputs=new LinkedHashMap<>();partInputs.put("plate",2L);partInputs.put("pin",1L);
        ExecutionPlan.Node part=new ExecutionPlan.Node(1,"forming","part",3,1,partInputs,
                Collections.emptyMap(),Collections.singletonList(2),true);
        ExecutionPlan.Node pin=new ExecutionPlan.Node(2,"drawing","pin",3,1,Collections.singletonMap("wire",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("slot-link",Arrays.asList(root,part,pin),Collections.singletonList(0));
        List<SerialRoute.Node> steps=new ArrayList<>();
        List<SerialRecipeConfiguration.Group> groups=new ArrayList<>();
        Endpoint rootInput=Endpoint.inventory("world",0,1,4,1,4,0,1);
        for(ExecutionPlan.Node recipe:Arrays.asList(part,pin,root)){
            List<String> nodes=new ArrayList<>();
            Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
            for(Map.Entry<String,Long> input:recipe.inputsPerRun.entrySet()){
                Endpoint in=Endpoint.inventory("world",0,1+recipe.id,4,1,4,nodes.size(),1);
                String id="input"+recipe.id+"-"+input.getKey();
                nodes.add(id);
                steps.add(new SerialRoute.Node(id,SerialRoute.Kind.ITEM_INPUT,input.getKey(),input.getValue(),in,null));
                limits.put(SerialRecipeConfiguration.itemKey(in,input.getKey()),SerialRecipeConfiguration.Capacity.item(64,64));
            }
            Endpoint out=Endpoint.inventory("world",0,1+recipe.id,4,1,4,nodes.size(),1);
            String output="output"+recipe.id;
            nodes.add(output);
            steps.add(new SerialRoute.Node(output,SerialRoute.Kind.ITEM_OUTPUT,recipe.output,1,out,null));
            limits.put(SerialRecipeConfiguration.itemKey(out,recipe.output),SerialRecipeConfiguration.Capacity.item(64,64));
            groups.add(new SerialRecipeConfiguration.Group(recipe.id,recipe.recipeKey,nodes,limits,
                    Collections.singletonMap(recipe.output,1L),Collections.emptyMap()));
        }
        SerialRecipeConfiguration.SlotCandidates slot=new SerialRecipeConfiguration.SlotCandidates(0,"input0-part",true,false,
                rootInput,null,Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"part",3,"PLAYER",true)));
        SerialRoute route=new SerialRoute("world",PLAYER,0,steps).withRecipes(new SerialRecipeConfiguration(groups,
                Collections.singletonList(slot))).withSupplyLinks(Collections.singletonList(link(2,"plate")));
        ChainPreflight.Job main=new ChainPreflight.Job(scope(0),plan,route,null,null,null);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"slot-link",null);
        Map<String,Long> items=new LinkedHashMap<>();items.put("part",1L);items.put("plate",3L);items.put("wire",2L);
        SerialRecipePlan.Result result=SerialRecipePlan.preflight(plan,route,items,Collections.emptyMap());
        Fixture fixture=new Fixture();
        fixture.scans.put(main.scope,ChainPreflight.Scan.read(main,port,result));
        fixture.add(job(2,"plate"),need("ore",2,false,0));
        ChainReport report=fixture.run(main).report();
        verify(fixture.calls.equals(Arrays.asList(scope(0)+"=0",scope(2)+"=1"))&&report.problems.isEmpty()
                &&report.totals.size()==1&&"ore".equals(report.totals.get(0).identity)&&report.totals.get(0).amount==2,
                "先扣一件中间件和三张板，只向链接请求一张板，报告仅剩两份矿 "+fixture.calls+" "+report.problems);
        access.bag.set(0,new org.betterautosteve.task.WorkbenchTransaction.Stack("part",1,64,64));
        access.bag.set(1,new org.betterautosteve.task.WorkbenchTransaction.Stack("plate",3,64,64));
        access.bag.set(2,new org.betterautosteve.task.WorkbenchTransaction.Stack("wire",2,64,64));
        SerialRouteRun run=new SerialRouteRun(route,port);
        for(int tick=0;tick<200&&run.running()&&run.missing()==null;tick++){access.sequence++;run.tick();}
        verify(run.missing()!=null&&"plate".equals(run.missing().identity)&&run.missing().nodeIndex==0
                &&run.missing().amount==1&&result.shortageProjection.contains(pin.id)
                &&port.readyParentRecipe(Collections.emptyList())<0&&access.actions.isEmpty(),
                "执行重算定位到同一个补料槽，即使背包铜线足够也不得借出仅用于缺料推演的针脚批次 "+run.status());
    }
    private static void groupedShortages()throws Exception{
        Fixture fixture=new Fixture();
        ChainPreflight.Job root=job(0,"motor",link(1,"board")),board=job(1,"board",link(2,"chip")),chip=job(2,"chip");
        ChainPreflight.Need[] rows=new ChainPreflight.Need[33];
        for(int i=0;i<32;i++){rows[i]=need("raw"+i,1,false,i);}
        rows[32]=need("board",2,false,32);
        fixture.add(root,rows.clone());
        rows[32]=need("chip",3,false,32);
        fixture.add(board,rows);
        fixture.add(chip,Arrays.copyOf(rows,32));
        ChainPreflight check=new ChainPreflight(root,fixture,Collections.emptyMap());
        int ticks=0;
        while(!check.done()&&ticks<140){
            int before=fixture.calls.size();
            check.tick();ticks++;
            verify(fixture.calls.size()-before<=1,"每刻至多访问一棵树");
        }
        verify(check.done()&&fixture.calls.equals(Arrays.asList(root.scope+"=0",board.scope+"=2",chip.scope+"=3")),
                "纯缺料不能跳过后续链接或调整其目标数量");
        ChainReport report=check.report();
        verify(report.groups.size()==3&&report.totals.size()==32,"三层缺料均须汇总");
        for(int i=0;i<32;i++){
            verify(report.totals.get(i).identity.equals("raw"+i)&&report.totals.get(i).amount==3,
                    "按原顺序累计每一层缺口");
        }
        System.out.println("ChainPreflight depth=3 missingRows=96 ticks="+ticks+" polls="+fixture.calls.size());
        verify(ticks<=15&&ticks>=9,"无链接的纯缺料行应分片汇总，不能每行等待一刻或一次扫完整树");
    }
    public static void main(String[] args)throws Exception{
        SupplyLink link=link(1,"wire");
        ChainPreflight.Job main=job(0,"product",link),child=job(1,"wire");
        Fixture cases=new Fixture();
        cases.add(main,need("wire",2,false,0));cases.add(child);
        ChainPreflight checking=new ChainPreflight(main,cases,Collections.emptyMap());
        for(int i=0;i<10&&!checking.done()&&checking.currentJob()!=child;i++){checking.tick();}
        verify(!checking.done()&&checking.currentJob()==child&&checking.currentJob().title().contains("补料"),
                "物品栏复核失败需定位当前补料分支，不能一律归到主任务");
        checking.cancel();
        firstBatch();
        skippedStorage();
        slotShortageUsesLeafLink();
        blockedLinkedBranch();
        TaskMonitor monitor=new TaskMonitor();
        monitor.shortage("a",false,1);monitor.shortage("b",false,3);monitor.shortage("c",false,4);
        monitor.covered(Arrays.asList(need("a",1,false,0).row,need("b",3,false,1).row,need("c",4,false,2).row),
                Arrays.asList(link(1,"a"),link(2,"b")));
        verify(monitor.snapshot().rows.stream().allMatch(row->row.missing==("c".equals(row.identity)?4:0)),
                "已核对链接的多个缺口不应同时标红，无来源缺口保留");
        monitor.shortage("b",false,3);
        verify(monitor.snapshot().rows.stream().anyMatch(row->row.identity.equals("b")&&row.missing==3),"实际补料失败后恢复本项缺料");
        SupplyLink first=link(1,"board"),second=link(2,"board"),third=link(3,"acid");
        ChainPreflight.Job root=job(0,"motor",first,second);
        ChainPreflight.Job a=job(1,"board",third),b=job(2,"board"),c=job(3,"acid");
        Fixture f=new Fixture();
        f.add(root,need("copper",10,false,0),need("board",5,false,1));
        f.add(a,need("copper",20,false,0),need("acid",1,false,1));
        f.add(c,need("water",5000,true,0));
        f.add(b,need("iron",5,false,0));
        ChainPreflight test=f.run(root);
        ChainReport report=test.report();
        verify(report.totals.size()==2&&report.totals.get(0).amount==30&&report.totals.get(1).amount==5000,
                "汇总父子净缺料，排除已展开中间产物和备用路线");
        List<String> lines=new ArrayList<>();
        test.logShortages("run-1",lines::add);
        verify(lines.stream().filter(line->line.startsWith("event=chain_preflight_shortage ")).count()==2
                &&lines.stream().anyMatch(line->line.contains("required=30 missing=30")&&line.contains("sources=2"))
                &&lines.stream().anyMatch(line->line.contains("required=5000 missing=5000")&&line.contains("physical=unknown")),
                "最终缺料日志按选中方案合并，不能拼凑未知实物或统计备用分支 "+lines);
        verify(report.groups.stream().anyMatch(group->group.alternative&&group.scope.equals(b.scope)),"展开备用方案");
        verify(f.calls.contains(a.scope+"=5")&&f.calls.contains(c.scope+"=1"),"按缺口递归，不使用来源树原目标");
        f.add(b);
        test=f.run(root);
        verify(test.report().totals.size()==1&&test.report().totals.get(0).amount==10,"齐套的第二路线不继承首路线的缺料");
        lines.clear();
        test.logShortages("run-2",lines::add);
        verify(lines.size()==1&&lines.get(0).contains("run=run-2")&&lines.get(0).contains("required=10 missing=10"),
                "选择齐套备用方案后，日志不能继续显示原方案缺料");
        verify(test.report().groups.stream().anyMatch(group->group.scope.equals(a.scope)&&group.alternative),
                "选中齐套路线后，已核实但缺料的前序路线仍可展开");
        verify(second.equals(test.preferred(root.scope,need("board",5,false,1).missing)),"执行首选须为已预检齐套的第二路线");
        f.add(root,need("board",5,false,1));
        verify(f.run(root).ready(),"只剩可自动生产的缺口时允许运行");
        f.inaccessible=a.scope;
        verify(f.run(root).ready(),"首选仓储不可核实时继续核实已授权备用");
        f.inaccessible=null;
        f.add(root);
        f.calls.clear();
        verify(f.run(root).ready()&&f.calls.size()==1,"现货足够不访问子树");
        f.add(root,need("board",5,false,1));
        f.choices.clear();
        verify(f.run(root).report().totals.get(0).identity.equals("board"),"失效链接显示原缺口");
        f.add(job(1,"board",first),need("board",1,false,0));
        verify(!f.run(root).ready(),"循环不可放行");
        f.add(a);
        f.scans.put(a.scope,new ChainPreflight.Scan(Collections.emptyList(),Collections.emptyList(),4));
        f.add(root,need("board",1,false,0),need("board",3,false,1));
        f.calls.clear();
        verify(f.run(root).ready()&&f.calls.size()==2,"一份确定产率的余量能覆盖同一来源后续缺口");
        f.add(root,need("metal",3,false,0),need("metal",100,true,1));
        verify(f.run(root).report().totals.size()==2,"同名物品流体分开");
        SupplyLink alt=new SupplyLink(false,"board","board2",scope(4),"recipe4");
        Map<SupplyLink,NeiSupplyCatalog.Candidate> options=new LinkedHashMap<>();
        options.put(first,null);options.put(alt,null);
        List<SupplyMaterial> rows=Arrays.asList(need("board",1,false,0).row,
                new SupplyMaterial("board",false,1,2,Collections.singletonMap("board2",2L),false));
        ChainReport selection=new ChainReport(Collections.emptyList(),Collections.singletonList(
                new ChainReport.Group(root.scope,"主任务",false,rows,Collections.singletonList(third),options)),Collections.emptyList());
        List<SupplyLink> draft=Arrays.asList(third,alt,first);
        verify(ChainPreflight.merge(selection,root.scope,Collections.emptyList(),Collections.singletonList(third),draft)
                .equals(Arrays.asList(alt,first)),"合并两个同名槽的候选，永久保存不带上别的临时选择");
        boolean rejected=false;
        try{ChainPreflight.merge(selection,root.scope,Collections.emptyList(),Collections.emptyList(),Collections.singletonList(second));}
        catch(IllegalArgumentException expected){rejected=true;}
        verify(rejected,"没有授权的来源不能注入");
        Fixture siblings=new Fixture();
        ChainPreflight.Job two=job(0,"motor",first,third);
        ChainPreflight.Need board=need("board",1,false,0),acid=need("acid",1,false,1);
        siblings.add(two,board,acid);siblings.add(a);siblings.add(c);siblings.claimsIron=c.scope;
        ChainPreflight both=siblings.run(two);
        verify(both.ready()&&both.reservations().get(ChainPreflight.key(two.scope,board.missing)).items.get("iron")==1
                &&!both.reservations().containsKey(ChainPreflight.key(two.scope,acid.missing)),
                "较早执行的子任务须保留后续兄弟任务需要的铁，后者不能重复预留");
        siblings.shared=two.scope;
        both=siblings.run(two);
        ChainStock.Bag reserved=both.reservations().get(ChainPreflight.key(two.scope,acid.missing));
        verify(reserved!=null&&reserved.heldFluid("tank")==400&&reserved.heldItem("shared","iron")==1
                &&reserved.heldItem("shared","other")==0&&reserved.items.isEmpty(),"每个子任务均须让出父任务占用的仓储槽和液量");
        groupedShortages();
        System.out.println("ChainPreflightTest: "+checks+" checks passed");
    }
}
