package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;

/** 物流层只拿到真实物品端点和容量，不需要机器类、配方表或类别注册表。 */
public final class GtRecipeCategoryBindingTest {
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"foreign-handler","dust",14,6,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),
                true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),7,true);
        ExecutionPlan plan=ExecutionPlan.compile("generic-chance",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint input=Endpoint.inventory("world",0,1,4,0,2,0,1),output=input.inventorySlot(2,1,1);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(
                new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"ore",1,input,null),
                new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"dust",6,output,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,recipe.recipeKey,Arrays.asList("input","output"),Collections.emptyMap()))));
        final int[] reads={0};
        SerialRecipeCapacity.Access access=new SerialRecipeCapacity.Access(){
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){
                if(point!=input&&point!=output){throw new AssertionError("读取了未绑定的物品槽");}
                reads[0]++;
                return SerialRecipeConfiguration.Capacity.item(64,point==input?1:12);
            }
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address point,String identity,boolean direction){
                throw new AssertionError("物品路线不应检查流体接口");
            }
        };
        SerialRecipeCapacity cursor=new SerialRecipeCapacity(plan,route,access);
        SerialRoute saved=null;
        for(int i=0;i<8&&saved==null;i++){saved=cursor.poll();}
        if(saved==null||reads[0]!=2||saved.recipes.group(0).capacities.size()!=2){throw new AssertionError("须认证两个物品端点");}
        SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,saved,0,3,14);
        if(batch.runs!=1||batch.guaranteedPrimaryItems!=6||batch.maximumPrimaryItems!=7){throw new AssertionError("概率收货仍须保留上下界和投入容量");}
        SerialRoute.Node mode=new SerialRoute.Node("mode",SerialRoute.Kind.SET_CIRCUIT,null,3,
                Endpoint.block("world",0,1,4,0,org.betterautosteve.inventory.GtVirtualCircuit.ADAPTER,1,0,-1),null);
        SerialRoute edit=SerialRecipeEditor.associate(plan,SerialRouteGraph.replace(saved,null,mode),0,Collections.singletonList(mode.id));
        SerialRoute configured=SerialRecipeCapacity.forEdit(plan,saved,edit,0).poll(access);
        if(configured==null||reads[0]!=2){throw new AssertionError("保存电路不能重读原仓位");}
        if(!SerialRecipePlan.calculate(plan,configured,Collections.singletonMap("dust",14L),Collections.emptyMap()).runs.isEmpty()){
            throw new AssertionError("保底产物现货充足时无需运行该机器");
        }
        SerialRecipePlan.Batch circuitBatch=SerialRecipePlan.calculate(plan,configured,Collections.singletonMap("ore",3L),
                Collections.emptyMap()).batches.get(0);
        if(circuitBatch.nodes.get(0).kind!=SerialRoute.Kind.SET_CIRCUIT||circuitBatch.nodes.get(0).amount!=3
                ||circuitBatch.runs!=1||circuitBatch.guaranteedPrimaryItems!=6){
            throw new AssertionError("同机保底批次须先执行已保存的电路，并保留容量与保底");
        }
        SerialRoute.Node elsewhere=new SerialRoute.Node(mode.id,mode.kind,null,3,
                Endpoint.block("world",0,2,4,0,org.betterautosteve.inventory.GtVirtualCircuit.ADAPTER,1,0,-1),null);
        SerialRoute wrongMachine=SerialRouteGraph.replace(configured,circuitBatch.nodes.get(0),elsewhere);
        try{
            SerialRecipePlan.calculate(plan,wrongMachine,Collections.singletonMap("ore",3L),Collections.emptyMap());
            throw new AssertionError("不同机器的编程电路须在首批投料前报告");
        }catch(SerialRecipePlan.BindingFailure expected){
            if(expected.recipeNodeId!=0||!expected.getMessage().contains("保底")){throw expected;}
        }
        System.out.println("GtRecipeCategoryBindingTest: 6 checks");
    }
}
