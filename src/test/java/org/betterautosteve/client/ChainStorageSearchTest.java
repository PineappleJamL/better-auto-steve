package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** 只读来源核验可跨帧；发现仓储不允许启动任何补料或依赖缺料盘点。 */
public final class ChainStorageSearchTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;

    private ChainStorageSearchTest(){}
    public static void main(String[] args)throws Exception {
        updateCoveredTask();
        usageDirectory();
        batchCycles();
        outsideCycles();
        nested();
        localFailure();
        diamond();
        mixedCycles();
        layered();
        candidates();
        configured();
        bounded();
        System.out.println("ChainStorageSearchTest: "+checks+" checks passed");
    }

    private static String scope(int i){return String.format(java.util.Locale.ROOT,"nei-group:00000000-0000-0000-0000-%012d",i);}
    private static SupplyLink link(int i,String id){return new SupplyLink(false,id,id,scope(i),"recipe"+i);}
    private static Job job(int id,String output,SupplyLink... links){
        Map<String,Long> items=new LinkedHashMap<>(),fluids=new LinkedHashMap<>();
        for(SupplyLink link:links){(link.fluid?fluids:items).put(link.material,1L);}
        if(items.isEmpty()){items.put("raw",1L);}
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe"+id,output,1,1,items,Collections.emptyMap(),fluids,
                Collections.emptyList(),true,output.equals("water")?ExecutionPlan.OutputKind.FLUID_MB:ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("p"+id,Collections.singletonList(node),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList())).withSupplyLinks(Arrays.asList(links));
        StationBindings stations=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(Endpoint.inventory("world",0,id,4,0,2,0,1),2);
        return new Job(scope(id),plan,route,null,stations,node);
    }
    private static final class Catalog implements ChainPreflight.Access {
        final Map<SupplyLink,Job> available=new LinkedHashMap<>();
        final List<String> lookedUp=new ArrayList<>();
        boolean all;
        String failed;
        IllegalStateException failure;
        Job waiting;
        List<SupplyMaterial> pending;
        int polls;
        @Override public ChainPreflight.Scan poll(Job job,ChainStock stock,long demand){
            throw new AssertionError("共享发现不能盘点或执行子任务");
        }
        @Override public Map<SupplyLink,Job> search(Job job,List<SupplyMaterial> rows){
            polls++;
            if(waiting==null){waiting=job;pending=rows;return null;}
            check(waiting==job&&pending==rows,"跨帧保持同一来源请求");
            lookedUp.add(job.scope);
            pending=null;waiting=null;
            if(job.scope.equals(failed)){throw failure;}
            if(all){return available;}
            Map<SupplyLink,Job> found=new LinkedHashMap<>();
            for(Job child:available.values()){
                for(SupplyMaterial row:rows){
                    SupplyLink link=SupplyLinkSearch.link(row,child.target,child.scope);
                    if(link!=null){found.put(link,child);}
                }
            }
            return found;
        }
        List<StationBindings> run(ChainStorageSearch search)throws Exception {
            for(int i=0;i<1000;i++){
                int before=polls;
                boolean ready=search.tick(this);
                check(polls-before<=1,"每刻只推进一个来源检索");
                if(ready){check(waiting==null,"不能半途发布");return search.stations();}
            }
            throw new AssertionError("检索未有界结束");
        }
    }
    private static void usageDirectory()throws Exception {
        SupplyLink a=link(1,"board"),b=link(2,"motor"),water=new SupplyLink(true,"water","water",scope(5),"old");
        SupplyLink source=new SupplyLink(true,"water","water",scope(7),"recipe7");
        Job start=job(0,"product",a,b,water),root=new Job(start.scope,start.plan,start.route,null,start.stations,null);
        Job board=job(1,"board",water),motor=job(2,"motor",water),liquid=job(7,"water");
        Catalog catalog=new Catalog();
        catalog.available.put(a,board);catalog.available.put(b,motor);catalog.available.put(source,liquid);
        ChainStorageSearch discovery=new ChainStorageSearch(root,Collections.emptyMap());
        catalog.run(discovery);
        check(discovery.jobs().size()==3,"只把当前链接已核实名单加到用途，候选供应树不能成为使用方");
        ChainUsageIndex index=new ChainUsageIndex(root,Collections.emptyMap(),Collections.emptyList());
        index.include(discovery.jobs());
        ChainPreflight.Access access=new ChainPreflight.Access(){
            @Override public ChainPreflight.Scan poll(Job job,ChainStock stock,long demand){
                List<ChainPreflight.Need> needs=new ArrayList<>();
                if(job==root){
                    for(long count:new long[]{144,864}){
                        Map<String,Long> options=new LinkedHashMap<>();
                        options.put("water",count);options.put("onlyAtMissingSlot",count);
                        SupplyMaterial row=new SupplyMaterial("water",true,-1,count,options,false);
                        needs.add(new ChainPreflight.Need(org.betterautosteve.task.SerialRouteRun.Missing.preflight("water",true,count,count),row));
                    }
                }
                return new ChainPreflight.Scan(needs,Collections.emptyList(),0);
            }
            @Override public Map<SupplyLink,Job> search(Job job,List<SupplyMaterial> rows){
                Map<SupplyLink,Job> found=Collections.singletonMap(source,liquid);
                index.remember(rows,found);return found;
            }
        };
        ChainPreflight check=new ChainPreflight(root,access,Collections.emptyMap());
        for(int i=0;i<20&&!check.done();i++){check.tick();}
        check(check.done()&&!check.ready(),"原有链接失效应保留本轮缺口");
        int polls=catalog.polls;
        ChainReport report=index.poll(check,catalog);
        check(report!=null&&report.usages.size()==3&&catalog.polls==polls,"复用已核验候选，一次列出主任务和两个库存足够的下级");
        check(report.totals.size()==1&&report.totals.get(0).amount==1008&&report.groups.get(0).materials.size()==2,
                "目录不能修改实际缺口汇总或逐处数据");
        for(ChainReport.Group group:report.usages){
            check(group.materials.size()==1&&group.materials.get(0).amount==(group.scope.equals(root.scope)?1008:0),
                    "同一任务相同材料只展示一次，已够用料不虚构缺口");
            check(group.available.containsKey(source)&&group.output!=null,"已覆盖的任务可复用同种合法供料");
            check(!group.materials.get(0).outputs.containsKey("onlyAtMissingSlot"),"已测缺口不能遮掉同任务其他消费位置的约束");
        }
        List<SupplyLink> changed=ChainPreflight.merge(report,board.scope,board.route.supplyLinks,board.route.supplyLinks,
                Collections.singletonList(source));
        check(changed.equals(Collections.singletonList(source))&&motor.route.supplyLinks.equals(Collections.singletonList(water)),
                "只替换选中的任务");
        index.verify(Collections.singletonMap(board.scope,changed));

        ChainUsageIndex extra=new ChainUsageIndex(root,Collections.emptyMap(),Collections.emptyList());
        extra.include(discovery.jobs());
        check(extra.poll(check,catalog)==null,"补查全部用途要等待完整来源检索");
        ChainReport completed=extra.poll(check,catalog);
        check(catalog.polls==polls+2&&completed.usages.size()==3
                &&completed.usages.stream().allMatch(group->group.available.containsKey(source)),
                "整轮只合并补查一次同一来源，库存已够的树也可更换");

        ChainUsageIndex failed=new ChainUsageIndex(root,Collections.emptyMap(),Collections.emptyList());
        failed.include(discovery.jobs());catalog.failed=root.scope;
        catalog.failure=new IllegalStateException("无法检索 NEI 合成树：ReflectiveOperationException: 检索期间 NEI 合成树分组变化");
        check(failed.poll(check,catalog)==null,"等待补查结果");
        ChainReport partial=failed.poll(check,catalog);
        check(partial.totals.equals(report.totals)&&partial.usages.stream().allMatch(group->group.available.isEmpty()),
                "补查失败不改变缺料或提供未核实来源");
    }
    private static void batchCycles(){
        SupplyLink a=link(2,"motor"),b=link(1,"board");
        SupplyLink stale=new SupplyLink(false,"board","board",scope(1),"oldRecipe");
        Job board=job(1,"board",link(8,"motor")),motor=job(2,"motor",stale);
        ChainUsageIndex index=new ChainUsageIndex(board,Collections.emptyMap(),Collections.emptyList());
        Map<String,Job> visited=new LinkedHashMap<>();
        visited.put(board.scope,board);visited.put(motor.scope,motor);index.include(visited);
        index.remember(SupplyMaterial.all(board.plan,board.route),Collections.singletonMap(a,motor));
        index.remember(SupplyMaterial.all(motor.plan,motor.route),Collections.singletonMap(b,board));
        Map<String,List<SupplyLink>> changes=new LinkedHashMap<>();
        changes.put(board.scope,Collections.singletonList(a));
        index.verify(changes);
        changes.put(motor.scope,Collections.singletonList(b));
        try{index.verify(changes);throw new AssertionError("批量更改无法同时互相依赖");}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void outsideCycles()throws Exception {
        SupplyLink motorLink=link(2,"motor"),wireLink=link(3,"wire"),boardLink=link(1,"board");
        Job board=job(1,"board",link(8,"motor")),motor=job(2,"motor",wireLink);
        for(boolean stale:new boolean[]{false,true}){
            Job wire=job(3,"wire",stale?new SupplyLink(false,"board","board",scope(1),"oldRecipe"):boardLink);
            ChainUsageIndex index=new ChainUsageIndex(board,Collections.emptyMap(),Collections.emptyList());
            index.include(Collections.singletonMap(board.scope,board));
            ChainPreflight.Access access=new ChainPreflight.Access(){
                @Override public ChainPreflight.Scan poll(Job current,ChainStock stock,long demand){
                    SupplyMaterial row=SupplyMaterial.all(board.plan,board.route).get(0);
                    return new ChainPreflight.Scan(Collections.singletonList(new ChainPreflight.Need(
                            org.betterautosteve.task.SerialRouteRun.Missing.preflight("motor",false,1,1),row)),
                            Collections.emptyList(),0);
                }
                @Override public Map<SupplyLink,Job> search(Job current,List<SupplyMaterial> rows){
                    Map<SupplyLink,Job> found=Collections.singletonMap(motorLink,motor);
                    if(!stale){index.remember(rows,found);}
                    return found;
                }
            };
            ChainPreflight check=new ChainPreflight(board,access,Collections.emptyMap());
            for(int i=0;i<20&&!check.done();i++){check.tick();}
            Catalog catalog=new Catalog();
            catalog.available.put(motorLink,motor);catalog.available.put(wireLink,wire);catalog.available.put(boardLink,board);
            ChainReport report=null;
            for(int i=0;i<20&&report==null;i++){
                int before=catalog.polls;
                report=index.poll(check,catalog);
                check(catalog.polls-before<=1,"每刻最多推进一次链外检索");
            }
            check(report!=null&&report.usages.size()==1&&index.job(wire.scope)==null,
                    "链外核验不能扩大用料目录或编辑范围");
            check(report.usages.get(0).available.containsKey(motorLink)==stale,"只拒绝经链外任务有效回指的候选");
            Map<String,List<SupplyLink>> changed=Collections.singletonMap(board.scope,Collections.singletonList(motorLink));
            if(stale){index.verify(changed);continue;}
            try{index.verify(changed);throw new AssertionError("提交时也必须阻止链外间接回指");}
            catch(IllegalArgumentException expected){checks++;}
        }
    }
    private static void updateCoveredTask(){
        SupplyLink obsolete=new SupplyLink(true,"water","stale",scope(9),"old");
        SupplyLink unrelated=link(8,"iron"),fresh=new SupplyLink(true,"water","water",scope(7),"recipe7");
        List<SupplyLink> before=Arrays.asList(obsolete,unrelated);
        SupplyMaterial row=new SupplyMaterial("water",true,-1,0,Collections.singletonMap("water",144L),false);
        ChainReport.Group covered=new ChainReport.Group(scope(2),"motor",false,Collections.singletonList(row),before,
                Collections.singletonMap(fresh,null));
        ChainReport report=new ChainReport(Collections.emptyList(),Collections.emptyList(),Collections.emptyList())
                .withUsages(Collections.singletonList(covered));
        check(ChainPreflight.merge(report,scope(2),before,before,Arrays.asList(unrelated,fresh))
                .equals(Arrays.asList(unrelated,fresh)),"本轮有料时也能替换同材料旧候选失效链接，保留其他材料");
        SupplyLink temporary=link(11,"iron");
        check(ChainPreflight.merge(report,scope(2),before,Arrays.asList(obsolete,temporary),Arrays.asList(temporary,fresh))
                .equals(Arrays.asList(unrelated,fresh)),"持久化不能连带保存其他材料的临时选择");
        try{ChainPreflight.merge(report,scope(2),before,before,Arrays.asList(temporary,fresh));
            throw new AssertionError("拒绝修改未授权材料");}
        catch(IllegalArgumentException expected){checks++;}
        try{ChainPreflight.merge(report,scope(2),before,before,Arrays.asList(unrelated,link(6,"water")));
            throw new AssertionError("拒绝用同名物品替换流体");}
        catch(IllegalArgumentException expected){checks++;}
    }
    private static void localFailure()throws Exception {
        SupplyLink a=link(1,"board"),b=link(2,"motor"),x=link(3,"wire"),y=link(4,"plate");
        Job root=job(0,"tool",a,b),board=job(1,"board",x),motor=job(2,"motor",y),wire=job(3,"wire"),plate=job(4,"plate");
        Catalog catalog=new Catalog();
        catalog.available.put(a,board);catalog.available.put(b,motor);catalog.available.put(x,wire);catalog.available.put(y,plate);
        String prefix="无法检索 NEI 合成树：ReflectiveOperationException: ";
        catalog.failed=board.scope;
        catalog.failure=new IllegalStateException(prefix+"检索期间 NEI 合成树分组变化");
        ChainStorageSearch search=new ChainStorageSearch(root,Collections.emptyMap());
        check(catalog.run(search).equals(Arrays.asList(root.stations,board.stations,motor.stations,plate.stations)),
                "单个来源搜索失败不授予该来源的仓储，继续检查已授权兄弟任务");
        check(search.tick(catalog)&&catalog.lookedUp.equals(Arrays.asList(root.scope,board.scope,motor.scope)),
                "失败分支只能检索一次，完成后不能重查");
        check(search.problems().size()==1&&search.problems().get(0).contains("检索期间 NEI 合成树分组变化"),
                "保存问题供本轮阻断，不能把无法检索当作零库存");
        try{search.problems().clear();throw new AssertionError("不能从外部清除失败记录");}
        catch(UnsupportedOperationException expected){check(!search.problems().isEmpty(),"只读失败记录");}
        catalog.failed=null;
        ChainStorageSearch retry=new ChainStorageSearch(root,Collections.emptyMap());
        check(catalog.run(retry).contains(wire.stations)&&retry.problems().isEmpty(),"新一轮独立重查，不继承失败记录");
        catalog.failed=board.scope;
        for(String reason:Arrays.asList("检索期间 NEI 书签来源变化","NEI 书签命名空间超限","NEI 书签条目过多",
                "补料合成树书签过多，无法完整检索","读取预算已用尽","本轮任务未授权","真实玩家、世界或维度已改变",
                "分片库存上下文或权限变化","未知错误")){
            catalog.failure=new IllegalStateException(prefix+reason);
            try{catalog.run(new ChainStorageSearch(root,Collections.emptyMap()));throw new AssertionError("不应恢复 "+reason);}
            catch(IllegalStateException error){check(error==catalog.failure,"应原样保留整轮中止原因");}
        }
    }

    private static void nested()throws Exception {
        SupplyLink b=link(1,"board"),c=link(2,"motor"),d=link(3,"wire");
        Job root=job(0,"tool",b,c),board=job(1,"board",d),motor=job(2,"motor",d),wire=job(3,"wire");
        Catalog catalog=new Catalog();
        catalog.available.put(c,motor);catalog.available.put(d,wire);catalog.available.put(b,board);
        catalog.available.put(link(4,"motor"),job(4,"motor"));
        check(catalog.run(new ChainStorageSearch(root,Collections.emptyMap()))
                .equals(Arrays.asList(root.stations,board.stations,motor.stations,wire.stations)),"未执行的兄弟分支也共享，重复下级只访问一次，未选择的同产物任务排除");
        check(catalog.lookedUp.equals(Arrays.asList(root.scope,board.scope)),"无链接和下级已验证的树不再重复搜索");
        check(catalog.run(new ChainStorageSearch(board,Collections.emptyMap())).equals(Arrays.asList(board.stations,wire.stations)),
                "直接启动子树不能反向共享上级或兄弟任务");
        check(catalog.run(new ChainStorageSearch(root,Collections.singletonMap(root.scope,Collections.emptyList())))
                .equals(Collections.singletonList(root.stations)),"取消后新一轮不继承");
        check(catalog.run(new ChainStorageSearch(root,Collections.singletonMap(root.scope,Collections.singletonList(c))))
                .equals(Arrays.asList(root.stations,motor.stations,wire.stations)),"以本轮临时选择为准");
        catalog.available.put(b,new Job(board.scope,board.plan,board.route,null,null,board.target));
        catalog.available.remove(c);
        check(catalog.run(new ChainStorageSearch(new Job(root.scope,root.plan,root.route,null,null,null),Collections.emptyMap()))
                .equals(Collections.singletonList(wire.stations)),"未保存仓储的根和中间任务仍应发现更深的有效来源，失效链接不扩大授权");
        Job circular=job(3,"wire",link(1,"board"));
        catalog.available.put(d,circular);
        check(catalog.run(new ChainStorageSearch(board,Collections.emptyMap())).equals(Arrays.asList(board.stations,circular.stations)),
                "子树反链不重复访问");
        check(root.route.supplyLinks.equals(Arrays.asList(b,c)),"不回写原配置");
    }
    private static void diamond()throws Exception {
        SupplyLink a=link(1,"board"),b=link(2,"motor"),x=link(3,"wire");
        SupplyLink y=new SupplyLink(false,"board","board",scope(4),"recipe1");
        Job root=job(0,"tool",a,b),board=job(1,"board",x),motor=job(2,"motor",x),wire=job(3,"wire",y);
        StationBindings separate=StationBindings.empty(board.plan,"world","episode",PLAYER,0)
                .putStorageContainer(Endpoint.inventory("world",0,14,4,0,2,0,1),2);
        Job duplicate=new Job(scope(4),board.plan,board.route,null,separate,board.target);
        Catalog catalog=new Catalog();
        catalog.available.put(a,board);catalog.available.put(b,motor);
        catalog.available.put(x,wire);catalog.available.put(y,duplicate);
        check(catalog.run(new ChainStorageSearch(root,Collections.singletonMap(root.scope,Collections.singletonList(a))))
                .equals(Arrays.asList(root.stations,board.stations,wire.stations)),"仅经过 A 时不能借同配方 Y 的仓储");
        catalog.lookedUp.clear();
        check(catalog.run(new ChainStorageSearch(root,Collections.emptyMap())).equals(Arrays.asList(
                root.stations,board.stations,motor.stations,wire.stations,separate)),"A→X→Y 成环，但 B→X→Y 仍须发现 Y");
        check(catalog.lookedUp.equals(Arrays.asList(root.scope,board.scope,wire.scope)),"同一 X 的邻接关系只能检索一次");
        check(catalog.run(new ChainStorageSearch(root,Collections.singletonMap(root.scope,Arrays.asList(b,a))))
                .equals(Arrays.asList(root.stations,motor.stations,board.stations,wire.stations,separate)),"调换分支顺序不影响可达范围");
    }
    private static void mixedCycles()throws Exception {
        SupplyLink a=link(1,"board"),b=link(2,"motor"),x=link(3,"wire");
        SupplyLink y=new SupplyLink(false,"board","board",scope(4),"recipe1");
        SupplyLink z=new SupplyLink(false,"motor","motor",scope(5),"recipe2");
        Job root=job(0,"tool",a,b),board=job(1,"board",x,z),motor=job(2,"motor",x),wire=job(3,"wire",y);
        Catalog catalog=new Catalog();
        catalog.available.put(a,board);catalog.available.put(b,motor);catalog.available.put(x,wire);
        Job altBoard=new Job(scope(4),board.plan,board.route.withSupplyLinks(Collections.singletonList(z)),null,
                StationBindings.empty(board.plan,"world","episode",PLAYER,0),board.target);
        Job altMotor=new Job(scope(5),motor.plan,motor.route,null,
                StationBindings.empty(motor.plan,"world","episode",PLAYER,0),motor.target);
        catalog.available.put(y,altBoard);catalog.available.put(z,altMotor);
        check(catalog.run(new ChainStorageSearch(root,Collections.singletonMap(board.scope,Collections.singletonList(x))))
                .equals(Arrays.asList(root.stations,board.stations,motor.stations,wire.stations,altBoard.stations)),
                "只有经 B 到 X 时可以连接 Y，但 Y 的下级 Z 与 B 同配方，不能拼接两条不同路径的许可");
    }
    private static void layered()throws Exception {
        Catalog catalog=new Catalog();
        SupplyLink[] next={};
        for(int layer=16;layer>0;layer--){
            SupplyLink[] level=new SupplyLink[4];
            for(int i=0;i<level.length;i++){
                int id=layer*10+i;
                level[i]=link(id,"part"+layer);
                catalog.available.put(level[i],job(id,"part"+layer,next));
            }
            next=level;
        }
        check(catalog.run(new ChainStorageSearch(job(0,"main",next),Collections.emptyMap())).size()==65,
                "16 层菱形图各书签仅计一次，不能按路径数展开");
        check(catalog.lookedUp.size()==16,"同级其它父树的下级已核实，不再重复检索");
    }
    private static void candidates()throws Exception {
        SupplyLink wood=new SupplyLink(false,"oak","birch",scope(1),"recipe1");
        SupplyLink oil=new SupplyLink(true,"water","water",scope(2),"recipe2");
        SupplyLink bad=new SupplyLink(false,"oak","spruce",scope(3),"recipe3");
        SupplyLink changed=new SupplyLink(false,"oak","birch",scope(4),"old");
        Job root=job(0,"drawer",wood,oil,bad,changed);
        WorkbenchSelection.Material material=new WorkbenchSelection.Material("oak",Arrays.asList("oak","birch","spruce"),"oak");
        WorkbenchSelection grid=WorkbenchSelection.select(root.target,Arrays.asList("oak",null,null,null,null,null,null,null,null),
                Collections.singletonList(material),Collections.nCopies(9,new LinkedHashSet<>(Arrays.asList("oak","birch"))));
        Job birch=job(1,"birch"),water=job(2,"water");
        Catalog catalog=new Catalog();
        catalog.available.put(wood,birch);catalog.available.put(oil,water);
        catalog.available.put(bad,job(3,"spruce"));catalog.available.put(changed,job(4,"birch"));
        check(catalog.run(new ChainStorageSearch(root,Collections.emptyMap(),Collections.singletonList(grid)))
                .equals(Arrays.asList(root.stations,birch.stations,water.stations)),"只接受当前工作台候选、流体单位和匹配配方身份");
        check(catalog.run(new ChainStorageSearch(root,Collections.emptyMap())).equals(Arrays.asList(root.stations,water.stations)),
                "失去候选授权不得保留其仓储");
        catalog.all=true;
        check(catalog.run(new ChainStorageSearch(root,Collections.emptyMap(),Collections.singletonList(grid)))
                .equals(Arrays.asList(root.stations,birch.stations,water.stations)),"整批目录多返回的非法候选和旧配方不得加入共享池");
    }
    private static void configured()throws Exception {
        ExecutionPlan.Node first=new ExecutionPlan.Node(0,"tool","tool",1,1,Collections.singletonMap("wire",1L),
                Collections.emptyMap(),Collections.singletonList(1),true);
        ExecutionPlan.Node second=new ExecutionPlan.Node(1,"wire","wire",1,1,Collections.singletonMap("metal",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("local",Arrays.asList(first,second),Collections.singletonList(0));
        SupplyLink old=link(1,"wire");
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,
                "wire",1,Endpoint.inventory("world",0,3,4,0,2,1,1),null))).withSupplyLinks(Collections.singletonList(old))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        1,"wire",Collections.singletonList("out"),Collections.emptyMap()))));
        Catalog catalog=new Catalog();catalog.available.put(old,job(1,"wire"));
        check(catalog.run(new ChainStorageSearch(new Job(scope(0),plan,route,null,null,null),Collections.emptyMap())).isEmpty()
                &&catalog.polls==0,"已配置节点不允许旧链接借用仓储");
    }
    private static void bounded()throws Exception {
        Catalog catalog=new Catalog();
        Job first=job(0,"out0",link(1,"out1"));
        for(int i=1;i<=17;i++){catalog.available.put(link(i,"out"+i),job(i,"out"+i,link(i+1,"out"+(i+1))));}
        expectLimit(catalog,first);
        catalog=new Catalog();
        SupplyLink[] links=new SupplyLink[129];
        for(int i=1;i<=links.length;i++){
            links[i-1]=link(i,"shared");
            catalog.available.put(links[i-1],job(i,"shared"));
        }
        expectLimit(catalog,job(0,"main",links));
    }
    private static void expectLimit(Catalog catalog,Job root)throws Exception {
        try{catalog.run(new ChainStorageSearch(root,Collections.emptyMap()));throw new AssertionError("链接上限必须阻止不完整发布");}
        catch(IllegalStateException expected){check(expected.getMessage().contains("上限"),"提示链接上限");}
    }
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}checks++;}
}
