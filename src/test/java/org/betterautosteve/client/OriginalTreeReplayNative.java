package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/** 为生产反射校验恢复取证字段。离线只回放已录制的原生查询结果。 */
final class OriginalTreeReplayNative implements AutoCloseable {
    final Path root;
    final URLClassLoader loader;

    OriginalTreeReplayNative() throws IOException {this(false);}

    OriginalTreeReplayNative(boolean synthetic) throws IOException {
        root=Files.createTempDirectory("original-nei-tree-replay-");
        List<String> arguments=new ArrayList<>();
        java.util.Collections.addAll(arguments,"--release","8","-encoding","UTF-8","-proc:none","-d",root.toString());
        source(arguments,"cpw.mods.fml.common.registry.RegistryDelegate",
                "public interface RegistryDelegate { public static final class Delegate implements RegistryDelegate {"
                        +"private final Object referant; private final String name; private final Class<?> type;"
                        +"public Delegate(Object value,String name){referant=value;this.name=name;type=net.minecraft.item.Item.class;} }}");
        source(arguments,"net.minecraft.item.Item","public class Item { }");
        source(arguments,"codechicken.nei.item.ItemFluidDisplay","public final class ItemFluidDisplay extends net.minecraft.item.Item {}");
        source(arguments,"gregtech.common.items.ItemFluidDisplay","public final class ItemFluidDisplay extends net.minecraft.item.Item {}");
        source(arguments,"net.minecraft.nbt.NBTTagCompound","public final class NBTTagCompound { public final java.util.Map<String,Object> tagMap=new java.util.HashMap<>(); }");
        source(arguments,"net.minecraft.nbt.NBTTagLong","public final class NBTTagLong { public final long data; public NBTTagLong(long n){data=n;} }");
        source(arguments,"net.minecraft.nbt.NBTTagByte","public final class NBTTagByte { public final byte data; public NBTTagByte(byte n){data=n;} }");
        source(arguments,"net.minecraft.nbt.NBTTagString","public final class NBTTagString { public final String data; public NBTTagString(String n){data=n;} }");
        source(arguments,"net.minecraft.item.ItemStack",
                "public final class ItemStack { private final Item item; private final cpw.mods.fml.common.registry.RegistryDelegate delegate;"
                        +"private final int itemDamage; public int stackSize; public net.minecraft.nbt.NBTTagCompound stackTagCompound;"
                        +"public ItemStack(Item item,String name,int damage,int count){this.item=item;delegate=new cpw.mods.fml.common.registry.RegistryDelegate.Delegate(item,name);itemDamage=damage;stackSize=count;} }");
        source(arguments,"net.minecraftforge.fluids.Fluid","public final class Fluid { }");
        source(arguments,"net.minecraftforge.fluids.FluidRegistry",
                "public final class FluidRegistry { private static final java.util.HashMap<String,Fluid> fluids=new java.util.HashMap<>();"
                        +"public static String getFluidName(Fluid value){for(java.util.Map.Entry<String,Fluid> entry:fluids.entrySet()){if(entry.getValue()==value)return entry.getKey();}return null;}"
                        +"public static Fluid getFluid(String name){return fluids.get(name);} public static void register(String name){fluids.computeIfAbsent(name,k->new Fluid());}"
                        +"static final class FluidDelegate implements cpw.mods.fml.common.registry.RegistryDelegate { private final String name; private final Fluid fluid; FluidDelegate(String name){this.name=name;this.fluid=fluids.get(name);} public Fluid get(){return fluid;} } }");
        source(arguments,"net.minecraftforge.fluids.FluidStack",
                "public final class FluidStack { private final Fluid fluid; private final FluidRegistry.FluidDelegate fluidDelegate; public final int amount; public final net.minecraft.nbt.NBTTagCompound tag;"
                        +"public FluidStack(String name,int amount,net.minecraft.nbt.NBTTagCompound tag){FluidRegistry.register(name);fluid=FluidRegistry.getFluid(name);fluidDelegate=new FluidRegistry.FluidDelegate(name);this.amount=amount;this.tag=tag;}"
                        +"public Fluid getFluid(){return fluidDelegate.get();} }");
        // 仅独立合成测试使用。一个合成表索引对应一个栈，且两种测试物品没有矿辞或统一关系。
        // 历史采集未记录 GT 匹配器，禁止在现场回放中提供该模拟实现。
        if(synthetic){
            source(arguments,"gregtech.api.objects.ItemData","public final class ItemData {}");
            source(arguments,"gregtech.api.util.GTOreDictUnificator","public final class GTOreDictUnificator {"
                    +"public static gregtech.api.objects.ItemData getItemData(net.minecraft.item.ItemStack item){return null;} }");
        }
        source(arguments,"gregtech.api.util.GTRecipe",
                "public class GTRecipe { public net.minecraft.item.ItemStack[] mInputs,mOutputs; public net.minecraftforge.fluids.FluidStack[] mFluidInputs,mFluidOutputs;"
                        +"public net.minecraftforge.fluids.FluidStack[][] mAltFluidInputs; public int[] mInputChances,mOutputChances,mFluidInputChances,mFluidOutputChances;"
                        +"public Object mSpecialItems; public int mSpecialValue; public boolean mFakeRecipe;"
                        +"public int mEUt,mDuration; public boolean mEnabled,mNeedsEmptyOutput,isNBTSensitive,mCanBeBuffered;"
                        +"public Object recipeCategory,metadataStorage;"
                        +(synthetic?"private RecipeItemInput[] mergedInputCache; private net.minecraft.item.ItemStack[] inputsAtCacheTime;"
                                +"public RecipeItemInput[] getCachedCombinedItemInputs(){"
                                +"if(mInputs.length!=1)throw new IllegalStateException();"
                                +"if(mergedInputCache==null){inputsAtCacheTime=mInputs;mergedInputCache=new RecipeItemInput[]{new RecipeItemInput(mInputs[0])};}"
                                +"return mergedInputCache;} public static final class RecipeItemInput {"
                                +"public final net.minecraft.item.ItemStack unifiedStack; public final long inputAmount;"
                                +"public final boolean usesNbtMatching=false; public final int oreDictId=-1;"
                                +"public final net.minecraft.item.ItemStack[] alternativeStacks=null;"
                                +"RecipeItemInput(net.minecraft.item.ItemStack item){unifiedStack=item;inputAmount=item.stackSize;}"
                                +"public boolean matchesType(net.minecraft.item.ItemStack item){return item==unifiedStack;}"
                                +"public boolean matchesRecipe(gregtech.api.objects.ItemData data,net.minecraft.item.ItemStack item){return matchesType(item);} }":"")
                        +"public static final class GTRecipe_WithAlt extends GTRecipe { public net.minecraft.item.ItemStack[][] mOreDictAlt; public int[] mOreDictIds; } }");
        source(arguments,"codechicken.nei.PositionedStack",
                "public final class PositionedStack { public net.minecraft.item.ItemStack[] items; public net.minecraft.item.ItemStack item;"
                        +"public int chance,relx,rely,width,height,effectiveChance; public codechicken.nei.recipe.Recipe.RecipeIngredient projected; }");
        source(arguments,"codechicken.nei.recipe.IRecipeHandler",
                "public interface IRecipeHandler { int numRecipes(); java.util.ArrayList<codechicken.nei.PositionedStack> getIngredientStacks(int index); }");
        source(arguments,"codechicken.nei.recipe.ICraftingHandler",
                "public interface ICraftingHandler extends IRecipeHandler { ICraftingHandler getRecipeHandler(String name,Object... arguments); }");
        source(arguments,"codechicken.nei.recipe.HandlerInfo",
                "public final class HandlerInfo { public String handlerName; public String getHandlerName(){return handlerName;} }");
        source(arguments,"codechicken.nei.recipe.GuiRecipeTab",
                "public final class GuiRecipeTab { public static final java.util.HashMap<String,HandlerInfo> handlerMap=new java.util.HashMap<>();"
                        +"public static final HandlerInfo DEFAULT_HANDLER_INFO=new HandlerInfo(); public static HandlerInfo getHandlerInfo(IRecipeHandler handler){return ((gregtech.nei.GTNEIDefaultHandler)handler).info;} }");
        source(arguments,"codechicken.nei.recipe.GuiCraftingRecipe",
                "public final class GuiCraftingRecipe { public static final java.util.ArrayList<ICraftingHandler> craftinghandlers=new java.util.ArrayList<>(),serialCraftingHandlers=new java.util.ArrayList<>(); }");
        source(arguments,"codechicken.nei.recipe.Recipe",
                "public final class Recipe { public String handlerName; public RecipeId recipeId; public RecipeIngredient[] ingredients,results; public RecipeId getRecipeId(){return recipeId;}"
                        +"public static Recipe of(IRecipeHandler handler,int index){return ((gregtech.nei.GTNEIDefaultHandler)handler).arecipes.get(index).materialized;}"
                        +"public static final class RecipeId { public String handlerName,key; public net.minecraft.item.ItemStack result; public java.util.ArrayList<net.minecraft.item.ItemStack> ingredients;"
                        +"public boolean equalsIngredients(java.util.List<?> recordedMatch){return true;} public net.minecraft.item.ItemStack getResult(){return result;}"
                        +"public String toJsonObject(){return key;} public String getHandlerName(){return handlerName;} }"
                        +"public static final class RecipeIngredient { public net.minecraft.item.ItemStack[] items; public int activeIndex,amount,chance,relx,rely,width,height;"
                        +"public static RecipeIngredient of(codechicken.nei.PositionedStack slot){return slot.projected;} } }");
        source(arguments,"gregtech.nei.GTNEIDefaultHandler",
                "public final class GTNEIDefaultHandler implements codechicken.nei.recipe.ICraftingHandler {"
                        +"public final java.util.ArrayList<CachedDefaultRecipe> arecipes=new java.util.ArrayList<>();"
                        +"public final codechicken.nei.recipe.HandlerInfo info=new codechicken.nei.recipe.HandlerInfo(); public final Properties neiProperties=new Properties();"
                        +"public int numRecipes(){return arecipes.size();} public java.util.ArrayList<codechicken.nei.PositionedStack> getIngredientStacks(int i){return arecipes.get(i).mInputs;}"
                        +"public codechicken.nei.recipe.ICraftingHandler getRecipeHandler(String name,Object... arguments){return this;}"
                        +"public static final class CachedDefaultRecipe { public gregtech.api.util.GTRecipe mRecipe; public java.util.ArrayList<codechicken.nei.PositionedStack> mInputs,mOutputs; public codechicken.nei.recipe.Recipe materialized; }"
                        +"public static final class Properties { public java.util.function.Function<Object,Object> itemInputsGetter,itemOutputsGetter,fluidInputsGetter,fluidOutputsGetter; } }");
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();
        if(compiler==null){throw new IOException("离线回放需使用 JDK");}
        ByteArrayOutputStream errors=new ByteArrayOutputStream();
        if(compiler.run(null,errors,errors,arguments.toArray(new String[0]))!=0){
            throw new IOException(new String(errors.toByteArray(),StandardCharsets.UTF_8));
        }
        loader=new URLClassLoader(new URL[]{root.toUri().toURL()},null);
    }

    URLClassLoader newLoader(){return new URLClassLoader(loader.getURLs(),null);}

    private void source(List<String> arguments,String name,String contents)throws IOException {
        Path file=root.resolve(name.replace('.','/')+".java");
        Files.createDirectories(file.getParent());
        Files.write(file,("package "+name.substring(0,name.lastIndexOf('.'))+"; "+contents).getBytes(StandardCharsets.UTF_8));
        arguments.add(file.toString());
    }

    @Override public void close()throws IOException {
        loader.close();
        try(java.util.stream.Stream<Path> paths=Files.walk(root)){
            for(Path path:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator){Files.delete(path);}
        }
    }
}
