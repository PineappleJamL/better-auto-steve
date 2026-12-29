package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 用导出中的简单 GT 物品配方驱动正式离线算量和串行批次规划。 */
public final class RecipeCorpusFlowTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final TaskConfiguration.Endpoint INPUT=TaskConfiguration.Endpoint.inventory("recipe-corpus",0,1,4,0,8,2,1);
    private static final TaskConfiguration.Endpoint OUTPUT=INPUT.inventorySlot(8,3,1);
    private static final int MAX_PER_HANDLER=2;
    private static int checks,selected;

    private RecipeCorpusFlowTest() { }

    public static void main(String[] args)throws Exception {
        String configured=System.getenv("GTNHWALKING_RECIPE_CORPUS");
        if(configured==null||configured.trim().isEmpty()){
            Path conventional=Paths.get("build/test-instance-30d30e8b/dumps/recipes.jsonl");
            if(Files.isRegularFile(conventional)){configured=conventional.toString();}
            else{System.out.println("RecipeCorpusFlowTest: skipped (语料路径未配置且默认隔离实例不存在)");return;}
        }
        Path corpus=Paths.get(configured).toAbsolutePath().normalize();
        if(!Files.isRegularFile(corpus)){throw new AssertionError("配方语料文件不存在: "+corpus);}
        Map<String,Integer> perHandler=new LinkedHashMap<>();
        int rows=0,gtRows=0,eligible=0;
        try(BufferedReader reader=Files.newBufferedReader(corpus,StandardCharsets.UTF_8)){
            String line;
            while((line=reader.readLine())!=null){
                rows++;
                JsonObject recipe=JsonParser.parseString(line).getAsJsonObject();
                String handler=string(recipe,"handler");
                if(handler.startsWith("gt.recipe.")){gtRows++;}
                Sample sample=sample(recipe,handler);
                if(sample==null){continue;}
                eligible++;
                if(!handler.startsWith("gt.recipe.")){continue;}
                int count=perHandler.getOrDefault(handler,0);
                if(count>=MAX_PER_HANDLER){continue;}
                perHandler.put(handler,count+1);
                verifyFlow(sample);
                selected++;
            }
        }
        check(rows>0,"语料至少含一条配方记录");
        check(gtRows>0,"语料至少含 GT 配方");
        check(eligible>0,"语料至少含一条可映射的简单物品配方");
        check(selected>=20,"GT 样本覆盖不足，实际 "+selected);
        System.out.println("RecipeCorpusFlowTest: "+checks+" checks passed; rows="+rows+
                ", gtRows="+gtRows+", simpleItems="+eligible+", flowed="+selected+
", handlers="+perHandler.size());
    }

    private static Sample sample(JsonObject recipe,String handler){
        if(!recipe.has("ingredients")||!recipe.has("results")||!recipe.get("ingredients").isJsonArray()
                ||!recipe.get("results").isJsonArray()){return null;}
        JsonArray inputs=recipe.getAsJsonArray("ingredients"),outputs=recipe.getAsJsonArray("results");
        if(inputs.size()!=1||outputs.size()!=1||recipe.has("chance")||recipe.has("probability")){return null;}
        JsonObject input=inputs.get(0).getAsJsonObject(),output=outputs.get(0).getAsJsonObject();
        if(!simpleItem(input)||!simpleItem(output)){return null;}
        long inputCount=input.get("Count").getAsLong(),outputCount=output.get("Count").getAsLong();
        if(inputCount<1||inputCount>32||outputCount<1||outputCount>32){return null;}
        String in=identity(input),out=identity(output);
        if(in.equals(out)){return null;}
        return new Sample(handler,in,out,inputCount,outputCount);
    }

    private static boolean simpleItem(JsonObject item){
        for(Map.Entry<String,JsonElement> field:item.entrySet()){
            if(!Arrays.asList("strId","Damage","Count","name").contains(field.getKey())){return false;}
        }
        return item.has("strId")&&item.get("strId").isJsonPrimitive()&&!item.get("strId").getAsString().isEmpty()
                &&item.has("Damage")&&item.get("Damage").isJsonPrimitive()&&item.get("Damage").getAsLong()>=0
                &&item.has("Count")&&item.get("Count").isJsonPrimitive()&&item.get("Count").getAsLong()>0
                &&!item.has("tag")&&!item.has("nbt")&&!item.has("anyOf")&&!item.has("Fluid")&&!item.has("fluid");
    }

    private static String identity(JsonObject item){return item.get("strId").getAsString()+"@"+item.get("Damage").getAsLong();}

    private static String string(JsonObject object,String key){
        JsonElement value=object.get(key);
        if(value==null||!value.isJsonPrimitive()){throw new IllegalArgumentException("配方字段无效: "+key);}
        return value.getAsString();
    }

    private static void verifyFlow(Sample sample){
        String recipeKey=sample.handler+"|"+sample.input+"|"+sample.output;
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,recipeKey,sample.output,
                Math.multiplyExact(sample.outputCount,2),sample.outputCount,
                Collections.singletonMap(sample.input,sample.inputCount),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("recipe-corpus-"+selected,Collections.singletonList(node),Collections.singletonList(0));
        String inputId="input",outputId="output";
        SerialRoute route=new SerialRoute("recipe-corpus",PLAYER,0,Arrays.asList(
                new SerialRoute.Node(inputId,SerialRoute.Kind.ITEM_INPUT,sample.input,sample.inputCount,INPUT,null),
                new SerialRoute.Node(outputId,SerialRoute.Kind.ITEM_OUTPUT,sample.output,sample.outputCount,OUTPUT,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,recipeKey,Arrays.asList(inputId,outputId),capacities(sample)))));

        SerialRecipePlan.Result ready=SerialRecipePlan.calculate(plan,route,
                Collections.singletonMap(sample.input,Math.multiplyExact(sample.inputCount,2)),Collections.emptyMap());
        check(ready.missing.isEmpty(),sample.handler+" 足量现货应通过缺料规划");
        check(ready.runs.getOrDefault(0,0L)==2,sample.handler+" 目标应换算为两次配方运行");
        check(ready.batches.size()==1&&ready.batches.get(0).runs==2,sample.handler+" 应生成完整串行批次");
        check(ready.batches.get(0).nodes.stream().anyMatch(n->n.kind==SerialRoute.Kind.ITEM_INPUT
                        &&sample.input.equals(n.identity)&&n.amount==Math.multiplyExact(sample.inputCount,2)),
                sample.handler+" 批次投入应等于原料每次用量乘运行次数");

        SerialRecipePlan.Result absent=SerialRecipePlan.calculate(plan,route,Collections.emptyMap(),Collections.emptyMap());
        check(!absent.missing.isEmpty(),sample.handler+" 缺料必须阻断正式流程");
        check(absent.missing.stream().anyMatch(m->!m.fluid&&sample.input.equals(m.identity)
                        &&m.amount==Math.multiplyExact(sample.inputCount,2)),
                sample.handler+" 缺料应报告精确物品身份和数量");
    }

    private static Map<String,SerialRecipeConfiguration.Capacity> capacities(Sample sample){
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(INPUT,sample.input),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(OUTPUT,sample.output),SerialRecipeConfiguration.Capacity.item(64,64));
        return capacities;
    }

    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}

    private static final class Sample {
        final String handler,input,output;final long inputCount,outputCount;
        Sample(String handler,String input,String output,long inputCount,long outputCount){
            this.handler=handler;this.input=input;this.output=output;this.inputCount=inputCount;this.outputCount=outputCount;
        }
    }
}
