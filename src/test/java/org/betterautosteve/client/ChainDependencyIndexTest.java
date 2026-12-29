package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SupplyLink;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 在正式预检中计数授权列表读取次数。只提供逐层缺口，不模拟投料。 */
public final class ChainDependencyIndexTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final class Links extends AbstractList<SupplyLink> {
        final List<SupplyLink> values=new ArrayList<>();
        int reads;
        @Override public SupplyLink get(int index){reads++;return values.get(index);}
        @Override public int size(){return values.size();}
    }

    public static void main(String[] args)throws Exception {
        cycleReason();
        boolean bounded=true;
        for(int count:new int[]{100,500,1000}){bounded&=measure(count);}
        if(!bounded){throw new AssertionError("同层多个缺口不得分别遍历完整链接列表");}
    }

    private static void cycleReason()throws Exception {
        String scope="nei-group:"+PLAYER,other="nei-group:00000000-0000-0000-0000-000000000002";
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"press","plate",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("plate",Collections.singletonList(node),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList());
        ChainPreflight.Job root=new ChainPreflight.Job(scope,plan,route,null,null,null);
        SupplyLink cycle=new SupplyLink(false,"plate","plate",other,"press");
        SupplyLink stale=new SupplyLink(false,"plate","plate",other,"removed");
        ChainPreflight.Access access=new ChainPreflight.Access(){
            @Override public ChainPreflight.Scan poll(ChainPreflight.Job job,ChainStock stock,long demand){
                if(job!=root){throw new AssertionError("同树不同书签不得通过循环检查");}
                return new ChainPreflight.Scan(Collections.singletonList(need("plate",0)),Collections.emptyList(),0);
            }
            @Override public Map<SupplyLink,ChainPreflight.Job> search(ChainPreflight.Job job,List<SupplyMaterial> rows){
                return Collections.singletonMap(cycle,new ChainPreflight.Job(other,plan,route,null,null,node));
            }
        };
        for(SupplyLink chosen:new SupplyLink[]{cycle,stale}){
            ChainPreflight check=new ChainPreflight(root,access,Collections.singletonMap(scope,Collections.singletonList(chosen)));
            for(int tick=0;tick<5&&!check.done();tick++){check.tick();}
            if(!check.done()||check.ready()||check.report().problems.size()!=1
                    ||check.report().problems.get(0).reason.contains("循环")!=(chosen==cycle)){
                throw new AssertionError("仅玩家已选的循环链接可报告循环，旧配方链接仍须报告失效");
            }
        }
    }

    private static boolean measure(int count)throws Exception {
        Map<String,List<SupplyLink>> selected=new LinkedHashMap<>();
        Map<String,ChainPreflight.Scan> scans=new LinkedHashMap<>();
        Map<SupplyLink,ChainPreflight.Job> jobs=new LinkedHashMap<>();
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.emptyList());
        ChainPreflight.Job root=null;
        for(int depth=2;depth>=0;depth--){
            String scope="nei-group:00000000-0000-0000-0000-00000000000"+depth;
            ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe"+depth,"part"+depth,1,1,
                    Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);
            ExecutionPlan plan=ExecutionPlan.compile("snapshot"+depth,Collections.singletonList(node),Collections.singletonList(0));
            Links links=new Links();
            for(int i=0;i<count-1;i++){links.values.add(new SupplyLink(false,"other"+i,"other"+i,scope,node.recipeKey));}
            List<ChainPreflight.Need> needs=new ArrayList<>();
            for(int i=0;i<32;i++){needs.add(need("raw"+i,i));}
            if(root!=null){
                String output=root.target.output;
                SupplyLink link=new SupplyLink(false,output,output,root.scope,root.target.recipeKey);
                links.values.add(link);
                needs.add(need(output,32));
                jobs.put(link,root);
            }else{
                // 同名流体不应给缺少的物品授权。
                links.values.add(new SupplyLink(true,"raw0","raw0",scope,node.recipeKey));
            }
            selected.put(scope,links);
            scans.put(scope,new ChainPreflight.Scan(needs,Collections.emptyList(),0));
            root=new ChainPreflight.Job(scope,plan,route,null,null,depth==0?null:node);
        }
        List<Long> demands=new ArrayList<>();
        ChainPreflight check=new ChainPreflight(root,new ChainPreflight.Access(){
            @Override public ChainPreflight.Scan poll(ChainPreflight.Job job,ChainStock stock,long demand){
                demands.add(demand);
                return scans.get(job.scope);
            }
            @Override public Map<SupplyLink,ChainPreflight.Job> search(ChainPreflight.Job job,List<SupplyMaterial> rows){
                return jobs;
            }
        },selected);
        for(int i=0;i<30&&!check.done();i++){check.tick();}
        if(!check.done()||!demands.equals(java.util.Arrays.asList(0L,33L,33L))||check.report().totals.size()!=32
                ||check.report().totals.get(0).amount!=3||!check.report().problems.isEmpty()){
            throw new AssertionError("候选优先级、逐层需求、流体隔离或缺口合并变化");
        }
        int reads=0;
        for(List<SupplyLink> links:selected.values()){reads+=((Links)links).reads;}
        System.out.println("ChainDependencyIndex depth=3 linksPerLayer="+count+" selectedReads="+reads);
        return reads<=3*count*3;
    }

    private static ChainPreflight.Need need(String identity,int i){
        long amount=i+1;
        return new ChainPreflight.Need(SerialRouteRun.Missing.preflightDetails(identity,false,amount,amount,i,
                Collections.emptyList()),new SupplyMaterial(identity,false,-1,amount,Collections.singletonMap(identity,amount),false));
    }
}
