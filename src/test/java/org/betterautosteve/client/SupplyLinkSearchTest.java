package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SupplyLink;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SupplyLinkSearchTest {
    private static final String WATER="5:water:null",OIL="9:lubricant:null";
    private static final String SCOPE="nei-group:00000000-0000-0000-0000-000000000001";
    private static int checks;

    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node oil=node(0,OIL,50);
        ExecutionPlan plan=ExecutionPlan.compile("oil",Collections.singletonList(oil),Collections.singletonList(0));
        check(SupplyLinkSearch.roots(plan).equals(Collections.singletonList(oil)),"最终目标可识别");
        check(SupplyLinkSearch.roots(plan.withUnavailableRecipes(Collections.singletonMap(0,"不可用"))).isEmpty(),
                "未解析配方不能作为自动补料来源");
        check(SupplyLinkSearch.roots(plan.asConfigurationOnly(String.join("",Collections.nCopies(64,"0")))).isEmpty(),
                "配置投影不授予生产权限");
        ExecutionPlan multi=ExecutionPlan.compile("mixed",Arrays.asList(oil,node(1,WATER,100)),Arrays.asList(0,1));
        check(SupplyLinkSearch.roots(multi).size()==2,"不同产物的多目标树可分别补料");
        ExecutionPlan repeated=ExecutionPlan.compile("duplicate",Arrays.asList(oil,node(1,OIL,0),node(2,WATER,100)),
                Arrays.asList(0,1,2));
        check(SupplyLinkSearch.roots(repeated).size()==1&&SupplyLinkSearch.roots(repeated).get(0).id==2,
                "相同身份和单位的两个根不能互相代替，仅排除重复目标");
        ExecutionPlan idle=ExecutionPlan.compile("idle",Collections.singletonList(node(3,OIL,0)),Collections.singletonList(3));
        check(SupplyLinkSearch.roots(idle).isEmpty(),"零目标组不额外授权生产");
        Map<String,Long> outputs=new LinkedHashMap<>();
        outputs.put(WATER,100L);
        outputs.put(OIL,50L);
        SupplyMaterial choice=new SupplyMaterial(WATER,true,-1,100,outputs,false);
        SupplyMaterial exact=new SupplyMaterial(WATER,true,-1,100,Collections.singletonMap(WATER,100L),false);
        SupplyMaterial configured=new SupplyMaterial(OIL,true,1,50,Collections.singletonMap(OIL,50L),true);
        SupplyLink selected=new SupplyLink(true,WATER,OIL,SCOPE,oil.recipeKey);
        check(selected.equals(SupplyLinkSearch.link(choice,oil,SCOPE)),"合法替代建立材料到目标树及原配方的链接");
        check(SupplyLinkSearch.link(exact,oil,SCOPE)==null,"未声明替代的槽不能借用另一槽候选");
        check(SupplyLinkSearch.link(configured,oil,SCOPE)!=null,"已配节点仍可展示供确认切换的选项");
        List<SupplyMaterial> rows=Arrays.asList(choice,exact,configured);
        Map<String,List<SupplyMaterial>> indexed=SupplyLinkSearch.byOutput(rows);
        check(indexed.get(OIL).equals(Arrays.asList(choice,configured))&&indexed.get(WATER).equals(Arrays.asList(choice,exact)),
                "多候选按产物反查仍保留原材料顺序及已配置槽");
        check(SupplyLinkSearch.byOutput(Collections.singletonList(exact)).get(OIL)==null,
                "新一轮已移除的候选不能继承旧索引");
        check(SupplyLinkSearch.options(rows,Collections.emptyList(),Collections.emptyList()).isEmpty(),"没有检索结果时不虚构链接");
        try{
            SupplyLinkSearch.options(rows,Collections.emptyList(),Collections.singletonList(oil));
            throw new AssertionError("候选和核准产物错位时不得发布");
        }catch(IllegalArgumentException expected){checks++;}
        SupplyLinkSearch empty=new SupplyLinkSearch(null,null,plan,null,"episode",SCOPE,Collections.emptyList());
        check(empty.poll().isEmpty(),"无材料时无需构造 NEI 反射环境或扫描书签");
        empty.cancel();
        check(empty.poll()==null,"关闭后不再接受任何检索结果");
        System.out.println("SupplyLinkSearchTest: "+checks+" checks passed");
    }

    private static ExecutionPlan.Node node(int id,String identity,long amount){
        Map<String,Long> none=Collections.emptyMap();
        return new ExecutionPlan.Node(id,"recipe-"+id,identity,amount,50,none,none,none,
                Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
    }
    private static void check(boolean value,String message){
        if(!value){throw new AssertionError(message);}
        checks++;
    }
}
