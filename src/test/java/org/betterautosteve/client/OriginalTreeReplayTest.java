package org.betterautosteve.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class OriginalTreeReplayTest {
    private static final String GT="gregtech.nei.GTNEIDefaultHandler";
    private static final String ITEM="net.minecraft.item.Item";
    private static final String HANDLER="gt.recipe.assembler";
    private static final String KEY="{\"handlerName\":\"gt.recipe.assembler\"}";
    private OriginalTreeReplayTest(){ }

    public static void main(String[] args)throws Exception {
        if(System.getenv("GTNHWALKING_ORIGINAL_TREE_EVIDENCE")!=null){OriginalTreeReplay.main(args);return;}
        OriginalTreeReplay.run(fixture(false,false,false));
        reject(fixture(true,false,false),"普通GT配方的树选物品及数量与原生投入不符");
        reject(fixture(false,true,false),"录制逐槽物化与隐藏候选不一致");
        reject(fixture(false,false,true),"录制原生配方证据不完整");
        System.out.println("OriginalTreeReplayTest: 4 checks passed (synthetic only)");
    }

    private static void reject(JsonObject evidence,String reason)throws Exception {
        try{OriginalTreeReplay.run(evidence);throw new AssertionError("证据不完整时错误通过："+reason);}
        catch(ReflectiveOperationException rejected){if(!String.valueOf(rejected.getMessage()).contains(reason)){throw rejected;}}
    }

    private static JsonObject fixture(boolean wrongNativeItem,boolean wrongProjection,boolean missingRecipe){
        final int ore=0,display=1,hidden=2,fluid=3,gear=4,gearId=5;
        List<Object> stackRows=asList(item("fixture:ore",ITEM,2),item("fixture:display-only",ITEM,2),
                item("fixture:hidden",ITEM,2),map("identity","13:fixture:fluid:0:{neiFluidDisplayAmount:288L}","registryName","fixture:fluid",
                        "itemClass","codechicken.nei.item.ItemFluidDisplay","damage",0,"count",1,"tagSnbt","{neiFluidDisplayAmount:288L}",
                        "tagScalars",map("neiFluidDisplayAmount",288),"fluidIdentity","5:water:null","amountMb",288),
                item("fixture:gear",ITEM,1),item("fixture:gear",ITEM,0));
        Object water=map("registryName","water","amountMb",288,"tagSnbt",null);
        Object source=map("type","gregtech.api.util.GTRecipe","itemInputs",asList(wrongNativeItem?display:ore),
                "itemOutputs",asList(gear),"fluidInputs",asList(water),"fluidOutputs",asList(),"altFluidInputs",null,
                "specialValue",0,"fakeRecipe",false,"hasSpecialItems",false,"mInputChances",asList(10000),
                "mOutputChances",asList(10000),"mFluidInputChances",asList(10000),"mFluidOutputChances",asList(),
                "displayItemInputs",asList(wrongNativeItem?display:ore),"displayItemOutputs",asList(gear),
                "displayFluidInputs",asList(water),"displayFluidOutputs",asList());
        Object rawInput=placed(5,ore,asList(ore,display,hidden),asList(false,false,true));
        Object rawFluid=placed(15,fluid,asList(fluid),asList(false));
        Object rawOutput=placed(25,gear,asList(gear),asList(false));
        Object filteredInput=materialized(5,2,asList(ore,display));
        Object filteredFluid=materialized(15,288,asList(fluid));
        Object filteredOutput=materialized(25,1,asList(gear));
        Object id=map("handlerName",HANDLER,"ingredients",asList(ore,fluid),"result",gearId);
        Map<String,Object> candidate=map("handler",GT,"index",0,"gtSource",source,"materializedKey",KEY,"materializedId",id,
                "rawInputs",asList(rawInput,rawFluid),"rawOutputs",asList(rawOutput),
                "projectedInputs",asList(wrongProjection?materialized(5,2,asList(ore,display,hidden)):filteredInput,filteredFluid),
                "materializedInputs",asList(filteredInput,filteredFluid),"materializedOutputs",asList(filteredOutput));
        Map<String,Object> recipe=map("recipeKey",KEY,"handlerName",HANDLER,"declaredInputs",asList(ore,fluid),"declaredResult",gearId,
                "reference",candidate,"sameProjection",asList(map("registry","craftinghandlers","handler",GT,"candidateCount",1,"matches",asList(candidate))));
        if(missingRecipe){recipe.put("error","not recorded");}
        return new GsonBuilder().serializeNulls().create().toJsonTree(map("kind","original-nei-tree-recipe-evidence","schemaVersion",1,
                "groupId",18,"executable",false,"recipeEvidence",asList(recipe),"stackTable",stackRows,
                "bookmarkTable",asList(bookmark(gear,1),bookmark(ore,2),bookmark(fluid,288)),"recipeIngredients",asList(1,2),
                "recipeResults",asList(0),"roots",asList(0),"nodes",asList(node(0,null,asList(1,2),0,0,1,false),
                node(1,0,asList(),1,null,2,false),node(2,0,asList(),2,null,288,true)))).getAsJsonObject();
    }

    private static Map<String,Object> bookmark(int stack,int amount){
        return map("recipeKey",KEY,"stack",stack,"amount",amount,"stackCount",amount,"unitAmount",amount,
                "emptyFactor",false,"foreignBoundary",false,"hasContainer",false,"factor",amount,"chance",10000,"fluidCellAmount",1);
    }
    private static Map<String,Object> node(int index,Integer parent,List<Object> children,int ingr,Integer preferred,int quantity,boolean fluid){
        return map("index",index,"parentIndex",parent,"childIndices",children,"ingredientBookmark",ingr,"preferredBookmark",preferred,
                "requestedAmount",quantity,"producedAmount",quantity,"containerAmount",0,"ingeritRequestedAmount",0,
                "multiplier",1,"isFluidDisplay",fluid,"isContainerItem",false);
    }
    private static Map<String,Object> item(String registry,String itemClass,int count){
        return map("identity",registry.length()+":"+registry+":0:null","registryName",registry,"itemClass",itemClass,
                "damage",0,"count",count,"tagSnbt",null);
    }
    private static Map<String,Object> placed(int x,int selected,List<Object> stacks,List<Object> hidden){
        return map("relx",x,"rely",0,"width",16,"height",16,"chance",10000,"effectiveChance",10000,
                "selectedStack",selected,"items",stacks,"hidden",hidden);
    }
    private static Map<String,Object> materialized(int x,int amount,List<Object> stacks){
        return map("relx",x,"rely",0,"width",16,"height",16,"chance",10000,"activeIndex",0,"amount",amount,"items",stacks);
    }
    private static List<Object> asList(Object... values){return Arrays.asList(values);}
    private static Map<String,Object> map(Object... fields){
        Map<String,Object> result=new LinkedHashMap<>();
        for(int i=0;i<fields.length;i+=2){result.put((String)fields[i],fields[i+1]);}return result;
    }
}
