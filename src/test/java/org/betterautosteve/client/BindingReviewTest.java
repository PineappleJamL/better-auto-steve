package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 报告仅能打开原节点，重新核验不持有任务执行回调。 */
public final class BindingReviewTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    private static void check(boolean success){
        if(!success){throw new AssertionError("第 "+(checks+1)+" 项");}
        checks++;
    }
    private static Job job(String scope,int x){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(7,"recipe","sheet",1,1,Collections.singletonMap("material",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile(scope,Collections.singletonList(recipe),Collections.singletonList(7));
        SerialRoute.Node node=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"material",1,
                Endpoint.inventory("world",0,x,64,0,12,5,1),null);
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(node)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        7,"recipe",Collections.singletonList(node.id),Collections.emptyMap()))));
        return new Job(scope,plan,route,null,null,null);
    }
    public static void main(String[] args)throws Exception{
        Job root=job("main",1),other=job("other",2);
        BindingReview.Check scan=new BindingReview.Check("session",Arrays.asList(root,other));
        BindingScan.Probe probe=target->target.item.x==1?BindingScan.Finding.invalid("已拆除"):
                target.item.x==2?BindingScan.Finding.unknown("未加载"):null;
        BindingReview first=scan.poll(probe);
        check(first!=null&&first.invalid()&&first.issues.size()==2);
        Map<String,Object> ui=new LinkedHashMap<>();
        ui.put("bindingReview",first);ui.put("hostState","READY");ui.put("episode","session");
        ui.put("worldKey","world");ui.put("playerUuid",PLAYER);ui.put("dimension",0);ui.put("serialRouteRunning",false);
        Map<String,Object> selection=first.selection(0,ui);
        check(selection!=null&&"main".equals(selection.get("problemTreeScope")));
        check(ConfigurationClient.sameProblemReview("feed",selection,ui));
        check(!ConfigurationClient.sameProblemReview("wrong",selection,ui));
        check(first.selection(1,ui)==null&&first.selection(-1,ui)==null&&first.selection(2,ui)==null);
        for(String key:Arrays.asList("serialRouteRunning","playerUuid","dimension","episode","worldKey","bindingReview","hostState")){
            Object old=ui.put(key,true);
            check(first.selection(0,ui)==null);
            ui.put(key,old);
        }
        check(first.matchesRoute(0,"main",root.route)&&!first.matchesRoute(0,"main",other.route));
        check(!first.matchesRoute(0,"other",root.route));
        BindingReview next=first.afterSave(0,"main",job("main",3).route).poll(probe);
        check(!next.invalid()&&next.issues.size()==1&&next.issues.get(0).job==other);
        ui.put("bindingReview",next);
        check(!ConfigurationClient.sameProblemReview("feed",selection,ui));
        check(next.selection(0,ui)==null);
        BindingReview done=first.afterSave(0,"main",job("main",3).route).poll(t->null);
        check(done.issues.isEmpty()&&!done.invalid());
        SerialRecipeCapacity cursor=SerialRecipeCapacity.forEdit(root.plan,root.route,root.route,7);
        cursor.repairOnly(root.route);
        cursor.verifyRepairBase(root.route);
        try{cursor.verifyRepairBase(other.route);throw new AssertionError("覆盖其它版本");}
        catch(IllegalStateException expected){check(true);}
        check(cursor.synchronizeIdenticalRecipes(root.route)==root.route);
        System.out.println("BindingReviewTest "+checks);
    }
}
