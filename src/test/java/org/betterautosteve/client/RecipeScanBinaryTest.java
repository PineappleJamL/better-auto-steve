package org.betterautosteve.client;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import javax.tools.ToolProvider;

/** 用发行 NEI 的真实类执行扫描器查找，不初始化游戏静态字段。 */
public final class RecipeScanBinaryTest {
    public static void main(String[] args) throws Exception {
        Path nei = Paths.get(System.getProperty("gtnh.neiJar")).toRealPath();
        Path root = Files.createTempDirectory("recipe-scan-binary");
        Path stub = root.resolve("GuiContainer.java");
        try {
            // 客户端原版 JAR 是混淆的。只补 NEI 的 GUI 父类，不替换任何 NEI 类型。
            Files.write(stub, "package net.minecraft.client.gui.inventory; public class GuiContainer {}"
                    .getBytes(StandardCharsets.UTF_8));
            int exit = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-proc:none",
                    "-d", root.toString(), stub.toString());
            if (exit != 0) { throw new AssertionError("GuiContainer 测试父类编译失败"); }
            URL jar = nei.toUri().toURL();
            try (URLClassLoader loader = new URLClassLoader(new URL[]{jar, root.toUri().toURL()}, null)) {
                for (String name : new String[]{"GuiCraftingRecipe", "IRecipeHandler", "GuiRecipeTab",
                        "Recipe$RecipeId", "Recipe"}) {
                    Class<?> type = NeiRecipeCompatibilitySource.loadNeiClass(name, loader);
                    if (!jar.equals(type.getProtectionDomain().getCodeSource().getLocation())
                            || !type.getName().equals("codechicken.nei.recipe." + name)) {
                        throw new AssertionError("扫描类来源错误：" + type);
                    }
                }
            }
            System.out.println("RecipeScanBinaryTest: 5 real classes loaded from " + nei);
        } finally {
            Files.deleteIfExists(stub);
            Path file = root.resolve("net/minecraft/client/gui/inventory/GuiContainer.class");
            while (!file.equals(root)) { Files.deleteIfExists(file);file = file.getParent(); }
            Files.deleteIfExists(root);
        }
    }
}
