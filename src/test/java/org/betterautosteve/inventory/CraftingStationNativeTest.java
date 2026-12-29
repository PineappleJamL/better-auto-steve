package org.betterautosteve.inventory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;

/** 从正式发行包读取字节码，核验匠魂合成站的实体槽、原生容器和收取协议，不加载游戏。 */
public final class CraftingStationNativeTest {
    private static int checks;
    private CraftingStationNativeTest() { }

    public static void main(String[] args) throws Exception {
        String configured=System.getProperty("gtnhwalking.test.tconstructJar");
        Path jar=(configured==null?Paths.get(System.getProperty("gtnh.neiJar"))
                .resolveSibling("TConstruct-1.14.124-GTNH.jar"):Paths.get(configured)).toRealPath();
        Path javap=Paths.get(System.getProperty("java.home"),"bin",
                java.io.File.separatorChar=='\\'?"javap.exe":"javap");
        Process process=new ProcessBuilder(javap.toString(),"-classpath",jar.toString(),"-p","-constants","-c",
                "tconstruct.tools.TinkerTools","tconstruct.tools.logic.CraftingStationLogic",
                "tconstruct.tools.inventory.CraftingStationContainer","tconstruct.tools.inventory.InventoryCraftingStation",
                "tconstruct.tools.inventory.InventoryCraftingStationResult","tconstruct.tools.inventory.SlotCraftingStation")
                .redirectErrorStream(true).start();
        StringBuilder output=new StringBuilder();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8))){
            String line;
            while((line=reader.readLine())!=null){output.append(line).append('\n');}
        }
        if(process.waitFor()!=0){throw new AssertionError("匠魂合成站字节码读取失败 "+jar);}
        // 不依赖行号或常量池编号，检查实际槽位算式和操作顺序。
        String code=output.toString().replaceAll("(?m)^ +[0-9]+: +","").replaceAll("\\s+"," ");
        String blocks=type(code,"tconstruct.tools.TinkerTools");
        String logic=type(code,"tconstruct.tools.logic.CraftingStationLogic");
        String container=type(code,"tconstruct.tools.inventory.CraftingStationContainer");
        String grid=type(code,"tconstruct.tools.inventory.InventoryCraftingStation");
        String result=type(code,"tconstruct.tools.inventory.InventoryCraftingStationResult");
        String slot=type(code,"tconstruct.tools.inventory.SlotCraftingStation");
        ordered(blocks,"public static net.minecraft.block.Block craftingStationWood;",
                "public static net.minecraft.block.Block craftingSlabWood;");
        ordered(logic,"CRAFTING_GRID_FIRST_SLOT = 1;","CRAFTING_GRID_SIZE = 9;",
                "CraftingStationLogic(); Code: aload_0 bipush 10 invokespecial");
        ordered(container,"CRAFTING_RESULT_SLOT = 0;","CRAFTING_GRID_FIRST_SLOT = 1;","CRAFTING_GRID_END_SLOT = 10;",
                "PLAYER_INVENTORY_FIRST_SLOT = 10;","SIDE_INVENTORY_FIRST_SLOT = 46;");
        ordered(container,"CraftingStationContainer(net.minecraft.entity.player.InventoryPlayer, "
                +"tconstruct.tools.logic.CraftingStationLogic, int, int, int);",
                "class tconstruct/tools/inventory/InventoryCraftingStation ","iconst_3 iconst_3 aload_2",
                "class tconstruct/tools/inventory/InventoryCraftingStationResult ",
                "class tconstruct/tools/inventory/SlotCraftingStation ","Field craftResult:",
                "iconst_0","Method tconstruct/tools/inventory/SlotCraftingStation.");
        ordered(method(container,"func_75145_c(net.minecraft.entity.player.EntityPlayer)"),
                "TinkerTools.craftingStationWood:","TinkerTools.craftingSlabWood:","CraftingStationLogic.func_70300_a:");
        ordered(grid,"func_70302_i_(); Code: bipush 9 ireturn");
        ordered(method(grid,"func_70301_a(int)"),"iload_1 iconst_1 iadd invokevirtual","InventoryLogic.func_70301_a:");
        ordered(method(grid,"func_70299_a(int, net.minecraft.item.ItemStack)"),"iload_1 iconst_1 iadd aload_2 invokevirtual",
                "InventoryLogic.func_70299_a:","Container.func_75130_a:");
        ordered(method(result,"func_70301_a(int)"),"iconst_0 invokevirtual","CraftingStationLogic.func_70301_a:");
        ordered(method(result,"func_70299_a(int, net.minecraft.item.ItemStack)"),
                "iconst_0 aload_2 invokevirtual","CraftingStationLogic.func_70299_a:");
        ordered(slot,"extends net.minecraft.inventory.SlotCrafting ","func_82870_a(",
                "CraftingStationContainer.beginBatchCraftingUpdate:","Method consumeIngredients:",
                "CraftingStationContainer.endBatchCraftingUpdate:","net/minecraft/inventory/SlotCrafting.func_82870_a:");
        System.out.println("CraftingStationNativeTest: "+checks+" checks passed, "+jar);
    }

    private static String type(String source,String name){
        int start=source.indexOf("public class "+name+" ");
        if(start<0){throw new AssertionError("缺少原生类 "+name);}
        int end=source.indexOf("public class ",start+1);
        return source.substring(start,end<0?source.length():end);
    }
    private static String method(String source,String signature){
        int start=source.indexOf(signature+";");
        if(start<0){throw new AssertionError("缺少原生方法 "+signature);}
        int end=source.indexOf(" public ",start);
        return source.substring(start,end<0?source.length():end);
    }
    private static void ordered(String source,String... parts){
        int cursor=0;
        for(String part:parts){
            int found=source.indexOf(part,cursor);
            if(found<0){throw new AssertionError("合成站发行协议不符 "+part);}
            cursor=found+part.length();
            checks++;
        }
    }
}
