package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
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
import java.util.function.Predicate;

/** 同层三项缺口，第一项正在补料，第二项机器不可用，第三项仍可独立开工。 */
public final class ParallelLinkScanTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static Job job(int index,String output,String... inputs){
        Map<String,Long> amounts=new LinkedHashMap<>();
        List<SerialRoute.Node> nodes=new ArrayList<>();
        for(String input:inputs){
            amounts.put(input,1L);
            nodes.add(new SerialRoute.Node(input,SerialRoute.Kind.ITEM_INPUT,input,1,
                    Endpoint.inventory("world",0,index,64,0,4,nodes.size(),1),null));
        }
        ExecutionPlan.Node target=new ExecutionPlan.Node(index,"r"+index,output,1,1,amounts,Collections.emptyMap(),
                Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("p"+index,Collections.singletonList(target),Collections.singletonList(index));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(index,target.recipeKey,Arrays.asList(inputs),
                Collections.emptyMap(),Collections.singletonMap(output,1L),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,nodes)
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        return new Job("nei-group:00000000-0000-0000-0000-00000000000"+index,plan,route,null,null,index==0?null:target);
    }
    private static SupplyLink link(Job job){
        return new SupplyLink(false,job.target.output,job.target.output,job.scope,job.target.recipeKey);
    }
    private static String key(Job parent,String item,int index){
        return ChainPreflight.key(parent.scope,Missing.preflightDetails(item,false,1,1,index,Collections.emptyList()));
    }
    private static Map<String,Object> row(String item,int index){
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("identity",item);row.put("nodeIndex",index);row.put("fluid",false);row.put("amount",1L);
        return row;
    }
    private final Job root=job(0,"device","base"),base=job(1,"base","motor"),motor=job(2,"motor","A","B","C"),
            a=job(3,"A","iron"),b=job(4,"B","copper"),c=job(5,"C","silver");
    private final String first=key(root,"base",0),prefix=first+key(base,"motor",0),path=prefix+key(motor,"C",2);
    private final Missing missing=Missing.preflightDetails("A",false,1,1,0,Arrays.asList(row("A",0),row("B",1),row("C",2)));
    private final Map<String,Job> jobs=new LinkedHashMap<>();
    private final Map<String,SupplyLink> choices=new LinkedHashMap<>();
    private final Set<String> active=new HashSet<>(Arrays.asList(root.scope,base.scope,motor.scope,a.scope));
    private final Set<String> started=new HashSet<>();
    private final List<SupplyLink> selected=new ArrayList<>(Arrays.asList(link(a),link(b),link(c)));
    private final List<Job> probes=new ArrayList<>();
    private ParallelLinkScanTest(){
        for(Job value:Arrays.asList(root,base,motor,a,b,c)){jobs.put(value.scope,value);}
        choices.put(first,link(base));choices.put(prefix,link(motor));
        choices.put(prefix+key(motor,"A",0),link(a));choices.put(prefix+key(motor,"B",1),link(b));
        choices.put(path,link(c));
    }
    private ParallelLinks.Pick pick(String parentPath){
        probes.clear();
        Predicate<Job> available=job->{probes.add(job);return job==c;};
        return ParallelLinks.next(motor.scope,parentPath,missing,
                n->SupplyMaterial.missing(motor.plan,motor.route,n),selected,choices,jobs,active,started,available);
    }
    private void scan(){
        ParallelLinks.Pick result=pick(prefix);
        if(result==null||result.job!=c||!result.path.equals(path)||!probes.equals(Arrays.asList(b,c))){
            throw new AssertionError("跳过忙机后应选择同级下一项，实际核机次数 "+probes.size());
        }
        started.add(path);
        if(pick(prefix)!=null||!probes.equals(Collections.singletonList(b))){throw new AssertionError("重复派已开工链接");}
        started.clear();selected.remove(link(b));
        if(pick(prefix)==null||!probes.equals(Collections.singletonList(c))){throw new AssertionError("探查未选链接");}
        if(pick(first)!=null||!probes.isEmpty()){throw new AssertionError("跨层借用其它路径的选择");}
        active.add(c.scope);
        if(pick(prefix)!=null||!probes.isEmpty()){throw new AssertionError("重复派已活跃分支");}
    }
    private void isolation(){
        if(!ParallelLinks.independent(c,new ParallelLinks.Materials(Arrays.asList(a.target,b.target)))){throw new AssertionError("独立材料未放行");}
        ExecutionPlan.Node catalyst=new ExecutionPlan.Node(6,"mold","result",1,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.singletonMap("silver",1L));
        for(ExecutionPlan.Node conflict:Arrays.asList(job(6,"silver","ore").target,job(6,"other","silver").target,
                job(6,"other","C").target,job(6,"C","ore").target,catalyst)){
            if(ParallelLinks.independent(c,new ParallelLinks.Materials(Arrays.asList(a.target,b.target,conflict)))){
                throw new AssertionError("第三批的未收齐产物、用料或催化剂冲突未被阻止 "+conflict.recipeKey);
            }
        }
        Job upstream=job(7,"silver","A");
        ExecutionPlan.Node product=new ExecutionPlan.Node(8,"final","finished",1,1,Collections.singletonMap("silver",1L),
                Collections.emptyMap(),Collections.singletonList(7),true);
        ExecutionPlan full=ExecutionPlan.compile("full",Arrays.asList(upstream.target,product),Collections.singletonList(8));
        Job multi=new Job(upstream.scope,full,upstream.route,null,null,product);
        if(ParallelLinks.independent(multi,new ParallelLinks.Materials(Collections.singletonList(a.target)))){throw new AssertionError("漏查候选上游");}
    }
    public static void main(String[] args){
        ParallelLinkScanTest fixture=new ParallelLinkScanTest();
        fixture.scan();fixture.isolation();
        System.out.println("ParallelLinkScanTest passed");
    }
}
