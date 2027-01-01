package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** 仅供已核实的执行批次读取。界面的默认编号缺失既可能表示无电路，也可能是书签解析失败。 */
enum CircuitRequirement {
    NONE, REQUIRED, UNKNOWN;

    static CircuitRequirement of(ExecutionPlan.Node node){
        if(node==null){return UNKNOWN;}
        // NEI 2.8.175 的 RecipeId.toJsonObject() 保存原生输入槽，包括不进入消耗表的零数量条件。
        // 主树和链接树使用各自的完整键，不按节点号、机器名称或材料表推断。
        try{
            JsonElement raw=JsonParser.parseString(node.recipeKey);
            if(!raw.isJsonObject()){return UNKNOWN;}
            JsonObject key=raw.getAsJsonObject();
            String handler=string(key.get("handlerName"));
            boolean workbench=NeiPlanAdapter.isWorkbenchHandler(handler);
            if(key.size()!=3||(!workbench&&!handler.matches("gt[.]recipe[.][A-Za-z0-9_.-]+"))
                    ||!key.has("ingredients")||!key.get("ingredients").isJsonArray()){return UNKNOWN;}
            String output=identity(key.get("result"),true);
            if(output==null||!node.verifiedOutputAlternatives.contains(output)&&!node.output.equals(output)
                    &&!node.outputItemsPerRun.containsKey(output)&&!node.outputFluidsMbPerRun.containsKey(output)){return UNKNOWN;}
            if(workbench&&(!node.output.equals(output)||!key.getAsJsonObject("result").has("strId"))){return UNKNOWN;}
            JsonArray inputs=key.getAsJsonArray("ingredients");
            if(inputs.size()==0||inputs.size()>(workbench?9:4096)){return UNKNOWN;}
            boolean required=false;
            for(JsonElement input:inputs){
                String identity=identity(input,false);
                if(identity==null){return UNKNOWN;}
                // 已配置由机器加工的标准工作台配方也有完整原生键，单件实物槽无虚拟电路。
                if(workbench&&(!input.getAsJsonObject().has("strId")
                        ||input.getAsJsonObject().get("Count").getAsInt()!=1)){return UNKNOWN;}
                // 正数量的实体电路是投入材料，不是虚拟电路条件。
                if(NeiPlanAdapter.isCircuitItem(identity)&&input.getAsJsonObject().get("Count").getAsLong()==0){
                    if(required||!NeiPlanAdapter.isVirtualCircuitIdentity(identity)){return UNKNOWN;}
                    required=true;
                }
            }
            // 原键由 JsonObject.toString() 直接生成。拒绝重复字段被覆盖、宽松 JSON 等非原生形态。
            if(!node.recipeKey.equals(key.toString())){return UNKNOWN;}
            return required?REQUIRED:NONE;
        }catch(RuntimeException invalid){
            return UNKNOWN;
        }
    }

    private static String identity(JsonElement value,boolean result){
        if(value==null||!value.isJsonObject()){return null;}
        JsonObject stack=value.getAsJsonObject();
        JsonElement count=stack.get("Count");
        if(stack.has("neiFluidName")){
            String fluid=string(stack.get("neiFluidName")),amount=string(count);
            if(stack.size()!=2||fluid.isEmpty()||!amount.matches(result?"0L":"[1-9][0-9]*L")
                    ||Long.parseLong(amount.substring(0,amount.length()-1))>Integer.MAX_VALUE){return null;}
            return fluid.length()+":"+fluid+":null";
        }
        String item=string(stack.get("strId"));
        if(stack.size()!=3||item.indexOf(':')<=0||item.endsWith(":")||!integer(count)||result&&count.getAsInt()!=0
                ||!integer(stack.get("Damage"))){return null;}
        return item.length()+":"+item+":"+stack.get("Damage").getAsInt()+":null";
    }
    private static String string(JsonElement value){
        return value!=null&&value.isJsonPrimitive()&&value.getAsJsonPrimitive().isString()?value.getAsString():"";
    }
    private static boolean integer(JsonElement value){
        return value!=null&&value.isJsonPrimitive()&&value.getAsJsonPrimitive().isNumber()
                &&value.getAsString().matches("0|[1-9][0-9]*")&&Integer.parseInt(value.getAsString())>=0;
    }
}
