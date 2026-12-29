package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun.Missing;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只验证候选解析，真实允许投料仍由库存、机器和运行器共同决定。 */
public final class ParallelLinksTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static String scope(int index){return "nei-group:00000000-0000-0000-0000-00000000000"+index;}
    private static Map<String,Long> one(String key){return Collections.singletonMap(key,1L);}
    private static ExecutionPlan.Node node(int id,String output,String input){
        return new ExecutionPlan.Node(id,"recipe"+id,output,20,1,one(input),Collections.emptyMap(),Collections.emptyList(),true);
    }
    private static ChainPreflight.Job job(int index,ExecutionPlan.Node target,SupplyLink... links){
        ExecutionPlan plan=ExecutionPlan.compile("p"+index,Collections.singletonList(target),Collections.singletonList(target.id));
        List<SerialRoute.Node> nodes=new ArrayList<>();
        List<String> ids=new ArrayList<>();
        for(String item:target.inputsPerRun.keySet()){
            String name="step"+nodes.size();
            ids.add(name);
            nodes.add(new SerialRoute.Node(name,SerialRoute.Kind.ITEM_INPUT,item,1,
                    Endpoint.inventory("world",0,index,64,0,3,nodes.size(),1),null));
        }
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(target.id,target.recipeKey,ids,
                Collections.emptyMap(),one(target.output),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group))).withSupplyLinks(Arrays.asList(links));
        return new ChainPreflight.Job(scope(index),plan,route,null,null,index==0?null:target);
    }
    private static Map<String,Object> row(String item,int index,long amount){
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("identity",item);row.put("nodeIndex",index);row.put("fluid",false);row.put("amount",amount);
        return row;
    }
    private static final class Fixture implements ChainPreflight.Access {
        final SupplyLink a=new SupplyLink(false,"A","A",scope(1),"recipe1");
        final SupplyLink b=new SupplyLink(false,"B","B",scope(2),"recipe2");
        final ChainPreflight.Job root,child=job(1,node(1,"A","copper")),other=job(2,node(2,"B","silver"));
        final Set<String> active=new HashSet<>(Arrays.asList(scope(0),scope(1))),started=new HashSet<>();
        final Map<String,ChainPreflight.Job> jobs;
        final Map<String,SupplyLink> choices;
        final String path=ChainPreflight.key(scope(0),Missing.preflightDetails("B",false,10,10,1,Collections.emptyList()));
        final List<SupplyLink> selected=new ArrayList<>(Arrays.asList(a,b));
        Missing live=Missing.preflightDetails("A",false,4,4,0,Arrays.asList(row("A",0,4),row("B",1,7)));
        Fixture()throws Exception{
            Map<String,Long> inputs=new LinkedHashMap<>(one("A"));inputs.put("B",1L);
            root=job(0,new ExecutionPlan.Node(0,"root","product",1,1,inputs,Collections.emptyMap(),Collections.emptyList(),true),a,b);
            ChainPreflight check=new ChainPreflight(root,this,Collections.emptyMap());
            check(ParallelLinks.jobs(check,scope(0)).isEmpty(),"尚未完成预检不能给出候选");
            for(int i=0;i<50&&!check.done();i++){check.tick();}
            check(check.ready(),"完成两个子树的预检");
            jobs=new LinkedHashMap<>(ParallelLinks.jobs(check,scope(0)));
            choices=new LinkedHashMap<>(check.decisions());
        }
        @Override public ChainPreflight.Scan poll(ChainPreflight.Job source,ChainStock stock,long demand){
            List<ChainPreflight.Need> needs=new ArrayList<>();
            if(source==root){
                for(String id:Arrays.asList("A","B")){
                    Missing need=Missing.preflightDetails(id,false,10,10,needs.size(),Collections.emptyList());
                    needs.add(new ChainPreflight.Need(need,material(need).get(0)));
                }
            }
            return new ChainPreflight.Scan(needs,Collections.emptyList(),0);
        }
        @Override public Map<SupplyLink,ChainPreflight.Job> search(ChainPreflight.Job source,List<SupplyMaterial> rows){
            Map<SupplyLink,ChainPreflight.Job> result=new LinkedHashMap<>();result.put(a,child);result.put(b,other);return result;
        }
        List<SupplyMaterial> material(Missing need){return SupplyMaterial.missing(root.plan,root.route,need);}
        ParallelLinks.Pick pick(){
            return ParallelLinks.next(scope(0),"",live,this::material,selected,choices,jobs,active,started);
        }
    }
    private static void nestedAndAlternative()throws Exception{
        Fixture f=new Fixture();
        String parent=scope(3);
        ChainPreflight.Job rootParent=new ChainPreflight.Job(parent,f.root.plan,f.root.route,null,null,f.root.plan.treeSteps.get(0).node);
        f.jobs.put(parent,rootParent);
        f.jobs.put(scope(0),job(0,node(0,"motor","product")));
        f.active.add(parent);
        String prefix=ChainPreflight.key(scope(0),Missing.preflight("product",false,1,1));
        Map<String,SupplyLink> decisions=new LinkedHashMap<>();
        decisions.put(prefix,new SupplyLink(false,"product","product",parent,"root"));
        decisions.put(prefix+ChainPreflight.key(parent,f.live),f.a);
        Missing sibling=Missing.preflightDetails("B",false,7,10,1,Collections.emptyList());
        String path=prefix+ChainPreflight.key(parent,sibling);
        SupplyLink alt=new SupplyLink(false,"B","B2",scope(2),"recipe2");
        decisions.put(path,alt);
        f.jobs.put(scope(2),job(2,node(2,"B2","silver")));
        f.selected.add(alt);
        List<SupplyMaterial> units=Collections.singletonList(new SupplyMaterial("B",false,-1,7,Collections.singletonMap("B2",4L),false));
        ParallelLinks.Pick pick=ParallelLinks.next(parent,prefix,f.live,n->units,f.selected,decisions,f.jobs,f.active,f.started);
        check(pick!=null&&pick.path.equals(path)&&pick.need.amount==7&&pick.goal.amount==4&&pick.goal.identity.equals("B2"),
                "多层路径按当前槽候选的真实缺量补料");
        check(ParallelLinks.next(parent,prefix,f.live,f::material,f.selected,decisions,f.jobs,f.active,f.started)==null,
                "已失效的候选不能靠预检获准");
        check(ParallelLinks.next(parent,"",f.live,n->units,f.selected,decisions,f.jobs,f.active,f.started)==null,
                "子链已选来源不能跨路径复用");
        f.jobs.put(scope(0),job(0,node(2,"B2","silver")));
        check(ParallelLinks.next(parent,prefix,f.live,n->units,f.selected,decisions,f.jobs,f.active,f.started)==null,
                "不同书签组的相同祖先树仍然构成循环");
    }
    private static void mixed()throws Exception{
        Fixture f=new Fixture();
        ExecutionPlan.Node fluid=new ExecutionPlan.Node(2,"recipe2","water",1000,1000,one("ice"),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        f.jobs.put(scope(2),job(2,fluid));
        SupplyLink link=new SupplyLink(true,"water","water",scope(2),"recipe2");
        f.selected.add(link);
        Missing need=Missing.preflightDetails("water",true,144,288,1,Collections.emptyList());
        String path=ChainPreflight.key(scope(0),need);
        f.choices.put(path,link);
        Map<String,Object> detail=row("water",1,144);detail.put("required",288L);detail.put("fluid",true);
        f.live=Missing.preflightDetails("A",false,4,4,0,Arrays.asList(row("A",0,4),detail));
        check(f.pick()==null,"物品节点不允许冒充同名流体缺口");
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"root","product",1,1,one("A"),Collections.emptyMap(),one("water"),
                Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("mixed",Collections.singletonList(root),Collections.singletonList(0));
        SerialRoute.Node input=new SerialRoute.Node("step1",SerialRoute.Kind.FLUID_INPUT,"water",1,null,
                new GenericFluidPort.Address("world",0,0,64,0,2));
        SerialRoute route=f.root.route.withNodes(Arrays.asList(f.root.route.nodes.get(0),input)).withSupplyLinks(f.selected);
        f.jobs.put(scope(0),new ChainPreflight.Job(scope(0),plan,route,null,null,null));
        ParallelLinks.Pick pick=ParallelLinks.next(scope(0),"",f.live,n->SupplyMaterial.missing(plan,route,n),
                f.selected,f.choices,f.jobs,f.active,f.started);
        check(pick!=null&&pick.goal.fluid&&pick.need.remaining==288&&pick.goal.amount==144,
                "首缺物品后续缺液，保留所需总量，只补真实 mB 缺量");
    }
    public static void main(String[] args)throws Exception {
        nestedAndAlternative();mixed();
        Fixture f=new Fixture();
        ParallelLinks.Pick pick=f.pick();
        check(pick!=null&&pick.job==f.other&&pick.link.equals(f.b)&&f.path.equals(pick.path),"精确路径、树与已选链接");
        check(pick.need.nodeIndex==1&&pick.need.amount==7&&pick.goal.amount==7&&pick.goal.identity.equals("B"),
                "只用当前父缺口，不能沿用预检时的 10 件");
        f.started.add(f.path);check(f.pick()==null,"已经派发的兄弟不能再启动");f.started.clear();
        f.active.add(scope(2));check(f.pick()==null,"不能启动栈中的同树");f.active.remove(scope(2));
        f.selected.remove(f.b);check(f.pick()==null,"预检通过后移除的链接不能再授权");f.selected.add(f.b);
        f.choices.remove(f.path);check(f.pick()==null,"新缺口没有预检通过的关联");f.choices.put(f.path,f.b);
        f.jobs.put(scope(2),job(2,node(2,"B","copper")));check(f.pick()==null,"共享投入跨树不放行");
        f.jobs.put(scope(2),job(2,node(2,"B","A")));check(f.pick()==null,"不能等待当前树尚未收到的产物");
        f.jobs.put(scope(2),job(2,node(2,"C","silver")));check(f.pick()==null,"相同 scope 切换目标时拒绝");
        f.jobs.put(scope(2),f.other);
        f.jobs.put(scope(3),job(3,node(3,"relay","silver")));f.active.add(scope(3));
        check(f.pick()==null,"另一活跃分支与候选有相同原料时禁止并行");f.active.remove(scope(3));
        f.live=Missing.preflightDetails("A",false,4,4,0,Arrays.asList(row("A",0,4),row("B",1,7),row("B",1,1)));
        check(f.pick()==null,"重复槽缺口不合并、不重复派发");
        f.live=Missing.preflightDetails("A",false,4,4,0,Collections.singletonList(row("A",0,4)));
        check(f.pick()==null,"库存补足后旧预检明细无效");
        f.live=Missing.preflightDetails("A",false,4,4,0,Arrays.asList(row("A",0,4),row("B",1,7)));
        f.started.add("oldBranch");
        f.choices.put("oldBranch",f.b);
        check(f.pick()==null,"其它路径已经处理的同目标分支不重复提前分派");
        f.choices.put("oldBranch",new SupplyLink(false,"B","B",scope(5),"recipe5"));
        check(f.pick()==null,"其它路径已有相同产物时不能换书签重复分派");
        ExecutionPlan.Node a=node(1,"A","copper"),b=node(2,"B","copper");
        check(ParallelLinks.independent(a,b),"同树允许已经分配足额的普通原料");
        check(!ParallelLinks.independent(a,node(2,"B","A")),"直接物料依赖不可重叠");
        check(!ParallelLinks.independent(a,node(2,"A","iron")),"产物重复不能归属");
        check(!ParallelLinks.independent(a,new ExecutionPlan.Node(2,"r","B",2,1,one("ore"),one("copper"),
                Collections.emptyList(),true)),"返还材料影响另一批次");
        check(!ParallelLinks.independent(a,new ExecutionPlan.Node(2,"r","B",2,1,one("ore"),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,one("copper"))),
                "一方的催化剂与另一方普通投入相交");
        check(!ParallelLinks.independent(a,new ExecutionPlan.Node(2,"r","B",2,1,one("ore"),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),
                1,false,Collections.singletonMap("ore",Arrays.asList("ore","A")))),"候选投入依赖对方的产物");
        check(!ParallelLinks.independent(a,new ExecutionPlan.Node(2,"r","B",2,1,one("ore"),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,true)),
                "无法确认副产物时不能判为独立");
        System.out.println("ParallelLinksTest "+checks+" checks");
    }
}
