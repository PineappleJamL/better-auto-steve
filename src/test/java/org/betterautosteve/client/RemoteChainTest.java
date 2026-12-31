package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 联机开工前冻结全部已选来源，仓库走访不能依赖第一处缺口。 */
public final class RemoteChainTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private RemoteChainTest(){}
    private static void check(boolean condition,String message){
        if(!condition){throw new AssertionError(message);}
        checks++;
    }
    private static String scope(int id){
        return String.format(java.util.Locale.ROOT,"nei-group:00000000-0000-0000-0000-%012d",id);
    }
    private static SupplyLink link(int id,String output){
        return new SupplyLink(false,output,output,scope(id),"recipe"+id);
    }
    private static Job job(int id,String output,SupplyLink... links){
        Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
        for(SupplyLink link:links){(link.fluid?fluids:items).put(link.material,1L);}
        if(items.isEmpty()){items.put("raw",1L);}
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe"+id,output,1,1,items,Collections.emptyMap(),fluids,
                Collections.emptyList(),true,"water".equals(output)?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("p"+id,Collections.singletonList(node),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList())).withSupplyLinks(Arrays.asList(links));
        return new Job(scope(id),plan,route,null,StationBindings.empty(plan,"world","episode",PLAYER,0),id==0?null:node);
    }
    private static final class Catalog implements RemoteChain.Catalog {
        final Map<SupplyLink,Job> found=new LinkedHashMap<>();
        int polls;
        boolean cancelled;
        List<SupplyLink> requested;
        ReflectiveOperationException failure;
        @Override public Map<SupplyLink,Job> discover(Job job,List<SupplyMaterial> rows,List<SupplyLink> links)throws Exception {
            requested=links;
            return search(job,rows);
        }
        @Override public Map<SupplyLink,Job> search(Job job,List<SupplyMaterial> rows)throws Exception {
            if(failure!=null){throw failure;}
            return ++polls%2==1?null:found;
        }
        @Override public void cancel(){cancelled=true;}
    }
    private static void run(RemoteChain chain,Catalog catalog)throws Exception {
        for(int i=0;i<100;i++){
            int before=catalog.polls;
            boolean done=chain.tick();
            check(catalog.polls-before<=1,"每刻至多轮询一批书签");
            if(done){return;}
        }
        throw new AssertionError("任务链未有界完成");
    }
    private static void nested()throws Exception {
        SupplyLink item=link(1,"part"),other=link(2,"part"),extra=link(4,"part");
        SupplyLink water=new SupplyLink(true,"water","water",scope(3),"recipe3");
        Job main=job(0,"product",other,item),a=job(1,"part",water),b=job(2,"part",water);
        Job c=job(3,"water",link(0,"product"));
        Catalog catalog=new Catalog();
        catalog.found.put(item,a);catalog.found.put(extra,job(4,"part"));
        catalog.found.put(other,b);catalog.found.put(water,c);
        RemoteChain chain=new RemoteChain(main,Collections.emptyList(),catalog);
        run(chain,catalog);
        check(chain.jobs().equals(Arrays.asList(main,b,a,c)),"主任务在前，按已选顺序遍历，重复仓储树只出现一次");
        check(new ArrayList<>(chain.links().get(main.scope).keySet()).equals(Arrays.asList(other,item)),"链接保留优先顺序，不引入同产物其它树");
        check(chain.links().get(a.scope).get(water)==c&&chain.links().get(b.scope).get(water)==c,"菱形第二条路径仍有可用目标");
        check(chain.links().get(c.scope).isEmpty(),"不允许回到主任务");
        check(chain.choices().keySet().equals(chain.links().keySet()),"工作台选择按任务隔离");
        check(catalog.polls==4,"复用同一目标的核验结果");
        try{chain.links().get(main.scope).clear();throw new AssertionError("可篡改来源");}
        catch(UnsupportedOperationException expected){checks++;}
    }
    private static void reportAndSelections()throws Exception {
        SupplyLink saved=link(1,"part"),once=link(2,"part"),alternative=link(3,"part"),nested=link(4,"raw");
        Job main=job(0,"goal",saved),child=job(2,"part",nested);
        Catalog catalog=new Catalog();
        catalog.found.put(saved,job(1,"part"));catalog.found.put(once,child);
        catalog.found.put(alternative,job(3,"part"));catalog.found.put(nested,job(4,"raw"));
        Map<String,List<SupplyLink>> selections=new LinkedHashMap<>();
        selections.put(main.scope,new ArrayList<>(Collections.singletonList(once)));
        selections.put(child.scope,Collections.emptyList());
        RemoteChain chain=new RemoteChain(main,Collections.emptyList(),catalog,selections);
        selections.get(main.scope).clear();selections.clear();
        List<SupplyMaterial> rows=SupplyMaterial.all(main.plan,main.route);
        try{chain.search(main,rows);throw new AssertionError("未核验即检索报告");}
        catch(IllegalStateException expected){checks++;}
        run(chain,catalog);
        check(catalog.requested.equals(Collections.singletonList(once)),"仓储核验只检索本次选择的书签");
        check(chain.jobs().equals(Arrays.asList(main,child)),"本次替换和下级取消选择均冻结，不读取旧仓储");
        check(chain.links().get(main.scope).equals(Collections.singletonMap(once,child))&&chain.links().get(child.scope).isEmpty(),
                "本次仅授权核实过的选中项");
        check(main.route.supplyLinks.equals(Collections.singletonList(saved))&&child.route.supplyLinks.equals(Collections.singletonList(nested)),
                "原路线保留，供按原值安全保存");
        check(chain.search(main,Collections.emptyList()).isEmpty(),"空缺料不启动目录搜索");
        check(chain.search(main,rows)==null,"报告分刻等候检索");
        Map<SupplyLink,Job> choices=chain.search(main,rows);
        check(new ArrayList<>(choices.keySet()).equals(Arrays.asList(saved,once,alternative)),"缺料报告可选未链接书签，排除无关材料");
        check(chain.jobs().size()==2&&chain.links().get(main.scope).size()==1,"报告查候选不扩展仓储和执行权限");
        SupplyMaterial configured=new SupplyMaterial("part",false,0,1,Collections.singletonMap("part",1L),true);
        List<SupplyMaterial> mixed=Arrays.asList(configured,new SupplyMaterial("raw",false,0,1,Collections.singletonMap("raw",1L),false));
        check(chain.search(main,mixed)==null&&chain.search(main,mixed).keySet().equals(Collections.singleton(nested)),
                "已配置生产节点不能改用备选");
        catalog.failure=new ReflectiveOperationException("检索期间 NEI 书签变化");
        try{chain.search(main,rows);throw new AssertionError("接受变化中的目录");}
        catch(IllegalStateException expected){
            check(ChainStorageSearch.localDiscoveryFailure(expected)&&catalog.cancelled,"检索变化清空本批，交给单人预检处理");
        }
        RemoteChain incomplete=new RemoteChain(main,Collections.emptyList(),catalog);
        run(incomplete,catalog);
        check(!incomplete.problems().isEmpty()&&incomplete.links().get(main.scope).isEmpty(),
                "检索期间书签变化应产生预检问题，不能授权下级");
        catalog.failure=null;
        catalog.found.put(once,new Job(child.scope,child.plan,child.route.withSupplyLinks(Collections.emptyList()),
                child.source,child.stations,child.target));
        check(chain.search(main,rows)==null,"重新核验下级配置");
        try{chain.search(main,rows);throw new AssertionError("允许本轮已选书签更换授权");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("已变化"),"已核实的路线不能在报告中被替换");}
        catalog.found.put(once,child);
        catalog.found.put(alternative,stations(job(3,"part"),StationBindings.empty(child.plan,"other","episode",PLAYER,0)));
        check(chain.search(main,rows)==null,"重查目录不沿用上次结果");
        try{chain.search(main,rows);throw new AssertionError("可选异服来源");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("服务器"),"报告仍核对服务器身份");}
        check(chain.search(main,rows)==null,"报告检索等待中可取消");
        catalog.cancelled=false;
        chain.cancel();
        check(catalog.cancelled,"取消同时终止目录检索");
        try{chain.search(main,rows);throw new AssertionError("取消后仍能检索报告");}
        catch(IllegalStateException expected){checks++;}
    }
    private static void multipleRoots()throws Exception {
        Job x=job(1,"part"),y=job(2,"board");
        ExecutionPlan.Node board=new ExecutionPlan.Node(1,"recipe2","board",1,1,y.target.inputsPerRun,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("multi",Arrays.asList(x.target,board),Arrays.asList(0,1));
        StationBindings stations=StationBindings.empty(plan,"world","episode",PLAYER,0);
        SupplyLink a=link(1,"part"),b=new SupplyLink(false,"board","board",scope(1),"recipe2");
        Job main=job(0,"goal",a,b);
        Catalog catalog=new Catalog();
        catalog.found.put(a,new Job(scope(1),plan,x.route,null,stations,x.target));
        catalog.found.put(b,new Job(scope(1),plan,x.route,null,stations,board));
        RemoteChain chain=new RemoteChain(main,Collections.emptyList(),catalog);
        run(chain,catalog);
        check(chain.jobs().size()==2&&chain.links().get(main.scope).get(b).target==board,"多根书签共用站点，按链接精确选择产物");
    }
    private static void cancellation()throws Exception {
        Catalog catalog=new Catalog();
        RemoteChain chain=new RemoteChain(job(0,"goal",link(1,"part")),Collections.emptyList(),catalog);
        check(!chain.tick(),"文件核验未完成前不得发布");
        chain.cancel();
        check(catalog.cancelled&&!chain.tick()&&catalog.polls==1,"取消后不能继续检索");
        try{chain.jobs();throw new AssertionError("取消后仍发布");}catch(IllegalStateException expected){checks++;}
    }
    private static Job stations(Job job,StationBindings saved){
        return new Job(job.scope,job.plan,job.route,job.source,saved,job.target);
    }
    private static void optionalStorage()throws Exception {
        SupplyLink link=link(1,"part");
        Job main=job(0,"goal",link),child=job(1,"part");
        for(boolean mainHasStorage:new boolean[]{false,true}){
            for(boolean childHasStorage:new boolean[]{false,true}){
                Catalog catalog=new Catalog();
                catalog.found.put(link,childHasStorage?child:stations(child,null));
                RemoteChain chain=new RemoteChain(mainHasStorage?main:stations(main,null),Collections.emptyList(),catalog);
                run(chain,catalog);
                RemoteScheduleStock stock=new RemoteScheduleStock(chain.jobs());
                check(chain.jobs().size()==2&&stock.visits.size()==1&&stock.visits.peek().kind==RemoteOp.Kind.BAG,
                        "无仓储绑定的书签可核对背包，不能增加其他访问许可");
            }
        }
        Job other=stations(child,StationBindings.empty(child.plan,"elsewhere","episode",PLAYER,0));
        Catalog catalog=new Catalog();
        catalog.found.put(link,other);
        try{run(new RemoteChain(stations(main,null),Collections.emptyList(),catalog),catalog);throw new AssertionError("误用异服仓储");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("服务器"),"缺少主仓储仍须核对下级仓储身份");}
    }
    private static void wrongAccount()throws Exception {
        SupplyLink link=link(1,"part");
        Job child=job(1,"part");
        SerialRoute wrong=new SerialRoute("world","00000000-0000-0000-0000-000000000002",0,Collections.emptyList());
        Catalog catalog=new Catalog();
        catalog.found.put(link,new Job(child.scope,child.plan,wrong,null,null,child.target));
        RemoteChain chain=new RemoteChain(job(0,"goal",link),Collections.emptyList(),catalog);
        try{run(chain,catalog);throw new AssertionError("误用其他账号的来源");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("账号"),"跨账号明确中止");}
    }
    public static void main(String[] args)throws Exception {
        nested();reportAndSelections();multipleRoots();cancellation();wrongAccount();optionalStorage();
        System.out.println("RemoteChainTest: "+checks+" checks passed");
    }
}
