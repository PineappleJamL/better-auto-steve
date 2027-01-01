package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Collections;

/** 原生键与链接计划往返；不能将未知电路默认值解释为清空授权。 */
public final class CircuitRequirementTest {
    private static final String INPUT="{\"Count\":1,\"Damage\":2037,\"strId\":\"gregtech:gt.metaitem.01\"}";
    private static final String OUTPUT="{\"Count\":0,\"Damage\":32190,\"strId\":\"gregtech:gt.metaitem.03\"}";
    private static final String CIRCUIT="{\"Count\":0,\"Damage\":10,\"strId\":\"gregtech:gt.integrated_circuit\"}";
    private static final String FLUID="{\"Count\":\"144L\",\"neiFluidName\":\"molten.plastic\"}";
    private static int checks;

    public static void main(String[] args){
        String plain=key(INPUT+","+INPUT.replace("2037","2039"));
        String programmed=key(CIRCUIT+","+INPUT);
        expect(CircuitRequirement.NONE,plain);
        expect(CircuitRequirement.REQUIRED,programmed);
        expect(CircuitRequirement.REQUIRED,programmed.replace(":10,",":24,"));
        expect(CircuitRequirement.REQUIRED,programmed.replace(":10,",":0,"));
        expect(CircuitRequirement.NONE,key(INPUT+","+FLUID));
        expect(CircuitRequirement.NONE,key(INPUT.replace("2037","12").replace(":1,",":0,")+","+FLUID));
        expect(CircuitRequirement.NONE,key(CIRCUIT.replace(":0,",":1,")));
        expect(CircuitRequirement.NONE,plain.replace("blastfurnace","circuitassembler"));
        // 现场书签第 2 号节点，标准有序工作台配方绑定 GT 机器。
        String panel="{\"Count\":1,\"Damage\":17019,\"strId\":\"gregtech:gt.metaitem.01\"}";
        String visible=key(String.join(",",panel,item("minecraft:dye",1),panel,item("Botania:dye",5),
                item("gregtech:gt.metaitem.01",17890),item("minecraft:glowstone_dust",0),panel,
                item("minecraft:dye",4),panel)).replace("gt.recipe.blastfurnace","codechicken.nei.recipe.ShapedRecipeHandler")
                .replace(OUTPUT,OUTPUT.replace("32190","32740").replace("metaitem.03","metaitem.01"));
        check(CircuitRequirement.NONE,new ExecutionPlan.Node(2,visible,"23:gregtech:gt.metaitem.01:32740:null",1,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true));
        String shaped=plain.replace("gt.recipe.blastfurnace","codechicken.nei.recipe.ShapedRecipeHandler");
        expect(CircuitRequirement.NONE,shaped.replace("ShapedRecipeHandler","ShapelessRecipeHandler"));
        expect(CircuitRequirement.NONE,shaped.replace(INPUT,CIRCUIT.replace(":0,",":1,")));
        expect(CircuitRequirement.UNKNOWN,shaped.replace(INPUT,CIRCUIT));
        expect(CircuitRequirement.UNKNOWN,shaped.replace(INPUT,FLUID));
        expect(CircuitRequirement.UNKNOWN,shaped.replace(INPUT,INPUT.replace(":1,",":2,")));
        expect(CircuitRequirement.UNKNOWN,key(String.join(",",Collections.nCopies(10,INPUT)))
                .replace("gt.recipe.blastfurnace","codechicken.nei.recipe.ShapedRecipeHandler"));
        for(String invalid:new String[]{"legacy","{}",plain.replace("gt.recipe.","other."),key(""),key("null"),
                key("{}"),key(INPUT+",null"),key(INPUT.replace("Count","amount")),key(INPUT.replace(":1,",":1.5,")),
                key(INPUT.replace(":1,",":-1,")),key(FLUID.replace("144L","x")),key(INPUT.replace("strId","id")),
                key(CIRCUIT+","+CIRCUIT),programmed.replace(":10,",":25,"),programmed.replace(":10,",":-1,"),
                programmed.replace(":10,",":10.5,"),programmed.replace(":10,",":10,\"tag\":{},"),
                programmed.replace("\"ingredients\":","\"ingredients\":[] ,\"ingredients\":"),
                plain.replace(OUTPUT,"null"),plain.replace("32190","32191"),plain.replace(",\"result\":"+OUTPUT,"")}){
            expect(CircuitRequirement.UNKNOWN,invalid);
        }
        ExecutionPlan.Node fluid=new ExecutionPlan.Node(10,key(INPUT).replace(OUTPUT,FLUID.replace("144L","0L")),
                "14:molten.plastic:null",144,144,Collections.singletonMap("raw",1L),Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        check(CircuitRequirement.NONE,fluid);
        // 同一节点号，主树和链接树的条件不同，保存重读后仍需以各自的配方键为准。
        for(String raw:new String[]{programmed,plain,programmed}){
            ExecutionPlan original=ExecutionPlan.compile("tree",Collections.singletonList(node(raw)),Collections.singletonList(10));
            ExecutionPlan copy=ExecutionPlan.fromData(original.toData());
            check(raw.equals(plain)?CircuitRequirement.NONE:CircuitRequirement.REQUIRED,copy.treeSteps.get(0).node);
        }
        System.out.println("CircuitRequirementTest: "+checks+" checks passed");
    }

    private static String item(String id,int damage){
        return "{\"Count\":1,\"Damage\":"+damage+",\"strId\":\""+id+"\"}";
    }
    private static String key(String inputs){
        return "{\"handlerName\":\"gt.recipe.blastfurnace\",\"ingredients\":["+inputs+"],\"result\":"+OUTPUT+"}";
    }
    private static ExecutionPlan.Node node(String key){
        return new ExecutionPlan.Node(10,key,"23:gregtech:gt.metaitem.03:32190:null",1,1,
                Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);
    }
    private static void expect(CircuitRequirement expected,String key){check(expected,node(key));}
    private static void check(CircuitRequirement expected,ExecutionPlan.Node node){
        CircuitRequirement actual=CircuitRequirement.of(node);
        if(actual!=expected){throw new AssertionError(expected+" != "+actual+"  "+node.recipeKey);}
        checks++;
    }
}
