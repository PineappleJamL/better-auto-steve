package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 候选产物配置必须完整保留 NEI 与原生来源核验出的身份向量。 */
public final class SerialCandidateOutputTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final TaskConfiguration.Endpoint OUTPUT=TaskConfiguration.Endpoint.inventory("world",0,1,4,0,8,2,1);
    private static int checks;

    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"candidate-recipe","candidate-a",4,2,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),2,false,Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList("candidate-a","candidate-b"));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-output",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node output=SerialRoute.Node.collection("out",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"candidate-b",2)),Collections.singletonList(OUTPUT),Collections.emptyList()));
        Map<String,Long> outputs=new LinkedHashMap<>();outputs.put("candidate-a",2L);outputs.put("candidate-b",2L);
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,"candidate-a"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,"candidate-b"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group complete=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Collections.singletonList("out"),capacities,outputs,Collections.emptyMap());
        SerialRoute route=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(complete)));
        plan.requireSerialOutputCompatibility(Collections.singleton(0),route);

        SerialRecipeConfiguration.normalize(plan,route).recipes.verify(plan,route);
        SerialRoute normalized=SerialRecipeConfiguration.normalize(plan,route);
        check(normalized.nodes.get(0).collection.resources.size()==1
                &&normalized.nodes.get(0).collection.resources.get(0).identity.equals("candidate-b"),
                "normalize preserves only explicit collection identities until shared-target accounting is connected");
        check(SerialRecipeConfiguration.output(complete,recipe,"candidate-a",false)==2
                &&SerialRecipeConfiguration.output(complete,recipe,"candidate-b",false)==2
                &&SerialRecipeConfiguration.output(complete,recipe,"unverified",false)==0,
                "only proven candidate identities map to the shared recipe yield");
        java.nio.file.Path directory=Files.createTempDirectory(Paths.get("build"),"candidate-output-route-");
        SerialRouteStore.write(directory,plan,route);
        SerialRoute restored=SerialRouteStore.read(directory,plan,"world",PLAYER,0);
        check(restored.recipes.group(0).itemOutputs.equals(outputs)
                &&restored.nodes.get(0).collection.resources.get(0).identity.equals("candidate-b"),
                "saved route preserves the full proven output vector and configured identity");

        Map<String,Long> missing=new LinkedHashMap<>();missing.put("candidate-a",2L);
        SerialRoute incomplete=new SerialRoute("world",PLAYER,0,Collections.singletonList(output)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                        Collections.singletonList("out"),Collections.emptyMap(),missing,Collections.emptyMap()))));
        reject(()->incomplete.recipes.verify(plan,incomplete),"candidate vector must include every proven identity");

        Map<String,Long> wrongCount=new LinkedHashMap<>(outputs);wrongCount.put("candidate-b",1L);
        SerialRoute mismatched=new SerialRoute("world",PLAYER,0,Collections.singletonList(output)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                        Collections.singletonList("out"),Collections.emptyMap(),wrongCount,Collections.emptyMap()))));
        reject(()->mismatched.recipes.verify(plan,mismatched),"candidate vector must preserve native yield");

        Map<String,Long> foreign=new LinkedHashMap<>(outputs);foreign.put("unverified",99L);
        SerialRoute extra=new SerialRoute("world",PLAYER,0,Collections.singletonList(output)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                        Collections.singletonList("out"),Collections.emptyMap(),foreign,Collections.emptyMap()))));
        reject(()->extra.recipes.verify(plan,extra),"candidate vector must reject identities outside the native proof");

        SerialRecipeConfiguration.Group noCapacity=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,
                Collections.singletonList("out"),Collections.emptyMap(),outputs,Collections.emptyMap());
        SerialRoute unmeasured=new SerialRoute("world",PLAYER,0,Collections.singletonList(output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(noCapacity)));
        reject(()->plan.requireSerialOutputCompatibility(Collections.singleton(0),unmeasured),
                "candidate route cannot run until every output identity has measured slot capacity");

        ExecutionPlan.Node consumer=new ExecutionPlan.Node(1,"uses-candidate","final",1,1,
                Collections.singletonMap("candidate-a",1L),Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList(0),true);
        ExecutionPlan dependentPlan=ExecutionPlan.compile("candidate-dependent",Arrays.asList(recipe,consumer),Collections.singletonList(1));
        TaskConfiguration.Endpoint input=OUTPUT.inventorySlot(8,4,1),finalOutput=OUTPUT.inventorySlot(8,5,1);
        SerialRoute.Node inputNode=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"candidate-a",1,input,null);
        SerialRoute.Node finalNode=new SerialRoute.Node("final-output",SerialRoute.Kind.ITEM_OUTPUT,"final",1,finalOutput,null);
        List<SerialRoute.Node> dependentNodes=Arrays.asList(output,inputNode,finalNode);
        Map<String,SerialRecipeConfiguration.Capacity> consumerCaps=new LinkedHashMap<>();
        consumerCaps.put(SerialRecipeConfiguration.itemKey(input,"candidate-a"),SerialRecipeConfiguration.Capacity.item(64,64));
        consumerCaps.put(SerialRecipeConfiguration.itemKey(finalOutput,"final"),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRecipeConfiguration.Group consumerGroup=new SerialRecipeConfiguration.Group(1,consumer.recipeKey,
                Arrays.asList("input","final-output"),consumerCaps);
        SerialRoute dependentRoute=new SerialRoute("world",PLAYER,0,dependentNodes)
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(complete,consumerGroup)));
        dependentPlan.requireSerialOutputCompatibility(new java.util.HashSet<>(Arrays.asList(0,1)),dependentRoute);
        check(true,"dependent recipe is allowed after candidate producer prefix is replanned from real stock");
        System.out.println("SerialCandidateOutputTest: "+checks+" checks passed");
    }

    private static void reject(Runnable operation,String label){
        boolean rejected=false;try{operation.run();}catch(IllegalArgumentException expected){rejected=true;}
        check(rejected,label);
    }
    private static void check(boolean condition,String label){checks++;if(!condition){throw new AssertionError(label);}}
}
