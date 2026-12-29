package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/** 用精确公开协议夹具运行生产反射入口；不把夹具结果当作真实游戏兼容证明。 */
public final class NeiFluidReflectionTest {
    private static int checks;
    private NeiFluidReflectionTest() { }

    public static void main(String[] args) throws Exception {
        metadataFields();
        metadataMethods();
        Path root=Files.createTempDirectory(Paths.get("build"),"nei-fluid-reflection-");
        try(URLClassLoader loader=fixture(root)) {
            Class<?> accessType=Class.forName(NeiPlanAdapter.class.getName()+"$ReflectiveAccess");
            Constructor<?> constructor=accessType.getDeclaredConstructor();constructor.setAccessible(true);
            NeiPlanAdapter.Access access=(NeiPlanAdapter.Access)constructor.newInstance();
            fixedIc2Cell(access,loader);
            Object neiItem=type(loader,"codechicken.nei.item.ItemFluidDisplay").getField("INSTANCE").get(null);
            Object gtItem=type(loader,"gregtech.api.enums.ItemList").getField("Display_Fluid").get(null);
            gtItem=gtItem.getClass().getMethod("getItem").invoke(gtItem);
            Object nei=stack(loader,neiItem,"neiFluidDisplayAmount",1000L);
            check("5:water:null".equals(NeiPlanAdapter.displayedFluidIdentity(nei)),"配置树按正规原生NEI流体显示识别产物");
            check("5:water:null".equals(NeiPlanAdapter.configurationFluidSample(nei)),"选材页读取正规NEI流体显示");
            check(nei.getClass().getField("stackSize").getInt(nei)==1,"选材不修改原显示数量");
            NeiPlanAdapter.FluidDisplay value=access.fluidDisplay(nei);
            check(value!=null&&value.identity.equals("5:water:null")&&value.amountMb==1000,"生产NEI反射必须读取正规纯显示身份与mB");
            NeiPlanAdapter.RawStack frozen=access.rawStack(nei);
            check(frozen.unchanged(),"正规NEI显示NBT可冻结且不改原栈");
            Object fastutil=stack(loader,neiItem,"neiFluidDisplayAmount",1500L);
            Map<?,?> currentTags=tags(fastutil);Object replacement=type(loader,"it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap").getConstructor(Map.class).newInstance(currentTags);
            map(fastutil).set(fastutil.getClass().getField("stackTagCompound").get(fastutil),replacement);
            value=access.fluidDisplay(fastutil);
            check(value!=null&&value.amountMb==1500,"Hodgepodge精确fastutil NBT映射仍须读取正规显示");
            frozen=access.rawStack(fastutil);check(frozen.unchanged(),"精确发行fastutil映射可冻结");
            Object scalar=tags(fastutil).get("neiFluidDisplayAmount");Field amount=scalar.getClass().getDeclaredField("data");amount.setAccessible(true);amount.setLong(scalar,1499);
            check(!frozen.unchanged(),"fastutil原NBT标量就地变化使守卫失效");
            amount.setLong(scalar,1500);frozen=access.rawStack(fastutil);
            map(fastutil).set(fastutil.getClass().getField("stackTagCompound").get(fastutil),type(loader,"it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap").getConstructor(Map.class).newInstance(tags(fastutil)));
            check(!frozen.unchanged(),"同内容替换fastutil映射也不继承许可");
            check(!NativeNbtMap.isSupportedExact(new java.util.HashMap<Object,Object>(){private static final long serialVersionUID=1L;},loader),"未知HashMap子类不能认证自己");
            try(URLClassLoader other=new URLClassLoader(new URL[]{fastutilJar().toUri().toURL()},null)){
                check(!NativeNbtMap.isSupportedExact(replacement,other),"另一加载器的同名fastutil类不能获得当前许可");
            }
            final int[] hooks={0};Object untrusted=java.lang.reflect.Proxy.newProxyInstance(loader,new Class<?>[]{Map.class},(proxy,method,args0)->{hooks[0]++;throw new AssertionError("未知Map不应调用钩子");});
            check(!NativeNbtMap.isSupportedExact(untrusted,loader)&&hooks[0]==0,"拒绝未知Map前不调用任何Map方法");
            Object unknown=stack(loader,neiItem,"neiFluidDisplayAmount",1000L);map(unknown).set(unknown.getClass().getField("stackTagCompound").get(unknown),new LinkedHashMap<String,Object>(tags(unknown)));
            try{access.rawStack(unknown);throw new AssertionError("未知映射应拒绝");}catch(ReflectiveOperationException expected){check(expected.getMessage().contains("java.util.LinkedHashMap"),"只报未知映射精确类名");}
            sourceSnapshot(loader,replacement);
            frozen=access.rawStack(nei);
            setAmount(nei,"neiFluidDisplayAmount",2000L);
            check(!frozen.unchanged(),"原生显示mB晚变必须使冻结失效");
            Object gt=stack(loader,gtItem,"mFluidDisplayAmount",3000L);
            check("5:water:null".equals(NeiPlanAdapter.displayedFluidIdentity(gt)),"配置树按正规原生GT流体显示识别产物");
            check("5:water:null".equals(NeiPlanAdapter.configurationFluidSample(gt)),"选材页读取正规GT流体显示");
            value=access.fluidDisplay(gt);
            check(value!=null&&value.amountMb==3000&&value.identity.equals("5:water:null"),"生产GT反射必须读取正规显示");
            check(access.rawStack(gt).unchanged(),"正规GT标量元数据可冻结");
            zeroAmountRecipeResults(access,loader,neiItem,gtItem);
            Object ordinary=type(loader,"net.minecraft.item.Item").newInstance();
            Object plain=stack(loader,ordinary,null,0);
            Map<String,Object> ingredient=new LinkedHashMap<String,Object>();ingredient.put("sample",plain);
            Map<String,Object> slot=new LinkedHashMap<String,Object>();slot.put("ingrItem",ingredient);slot.put("prefItem",null);
            Map<String,Object> math=new LinkedHashMap<String,Object>();math.put("items",java.util.Collections.singletonList(slot));
            Map<String,Object> tree=new LinkedHashMap<String,Object>();tree.put("math",math);
            NeiPlanAdapter.Access samples=(NeiPlanAdapter.Access)java.lang.reflect.Proxy.newProxyInstance(NeiPlanAdapter.class.getClassLoader(),new Class<?>[]{NeiPlanAdapter.Access.class},(proxy,method,args0)->{
                if(method.getName().equals("field")){return ((Map<?,?>)args0[0]).get(args0[1]);}
                if(method.getName().equals("itemStack")){return ((Map<?,?>)args0[0]).get("sample");}
                if(method.getName().equals("rawValue")){return java.util.Collections.singletonMap("identity","tagged-sample");}
                if(method.getName().equals("recipeIdentityStack")){return NeiPlanAdapter.copySingleStack(args0[0]);}
                throw new AssertionError(method.getName());
            });
            Object sample=NeiPlanAdapter.configurationSample(tree,"tagged-sample",samples);
            check(sample!=null&&sample!=plain,"配置样本沿真实树slot的ingrItem读取并深拷贝");
            check(NeiPlanAdapter.configurationSample(tree,"different",samples)==null,"完整身份不匹配不拿近似样本核上限");
            check(NeiPlanAdapter.configurationFluidSample(plain)==null,"普通目录物品不误选成流体");
            Object carrierItem=type(loader,"net.minecraftforge.fluids.FluidContainerRegistry").getField("CARRIER").get(null);
            Object carrier=stack(loader,carrierItem,"cargoTag",17L);
            check("5:water:null".equals(NeiPlanAdapter.configurationFluidSample(carrier)),"真实流体载体任意物品NBT不走纯显示标签限制");
            Object interfaceItem=type(loader,"fixture.FluidCarrierItem").newInstance();
            check("5:water:null".equals(NeiPlanAdapter.configurationFluidSample(stack(loader,interfaceItem,"cargoTag",23L))),"IFluidContainerItem优先用于背包取样");
            check(access.fluidDisplay(plain)==null&&access.rawStack(plain).unchanged(),"普通物品不成为流体输入");
            NeiPlanAdapter.RawStack prior=access.rawStack(plain);
            plain.getClass().getField("stackSize").setInt(plain,2);
            NeiPlanAdapter.RawStack fresh=access.rawStack(plain);
            check(!prior.unchanged()&&fresh.unchanged(),"复用字段元数据仍按当次值冻结新栈，不复用旧观察");
            plain.getClass().getField("stackSize").setInt(plain,1);
            check(!fresh.unchanged(),"字段元数据热缓存不削弱原始数量晚变守卫");
            try(URLClassLoader other=fixture(Files.createDirectory(root.resolve("second-loader")))){
                Object otherItem=type(other,"net.minecraft.item.Item").newInstance();
                check(access.rawStack(stack(other,otherItem,null,0)).unchanged(),"同名异加载器原生字段布局按精确Class独立解析");
            }
            Object itemWithAmount=stack(loader,ordinary,"neiFluidDisplayAmount",1000L);
            check(access.fluidDisplay(itemWithAmount)==null&&access.rawStack(itemWithAmount).unchanged(),
                    "普通物品的同名标签保留为物品元数据，不伪装成流体");
            reject(access,stack(loader,neiItem,"mFluidDisplayAmount",1000L),"NEI显示不能借GT元数据");
            reject(access,stack(loader,gtItem,"neiFluidDisplayAmount",1000L),"GT显示不能借NEI元数据");
            reject(access,stack(loader,neiItem,"neiFluidDisplayAmount",0L),"零mB不能作为流体投入");
            reject(access,stack(loader,neiItem,"neiFluidDisplayAmount",2147483648L),"NEI原生int钳制不能掩盖long溢出");
            reject(access,stack(loader,gtItem,"mFluidDisplayAmount",4294968296L),"GT原生int截断不能掩盖long溢出");
            Object extra=stack(loader,neiItem,"neiFluidDisplayAmount",1000L);
            tags(extra).put("unexpressedFluidTag",type(loader,"net.minecraft.nbt.NBTTagLong").getConstructor(long.class).newInstance(1L));
            reject(access,extra,"不能丢弃显示中未表达NBT");
            Object fluidTag=stack(loader,neiItem,"neiFluidDisplayAmount",1000L);
            type(loader,"net.minecraftforge.fluids.FluidStack").getField("withTag").setBoolean(null,true);
            reject(access,fluidTag,"不能把非空原生流体NBT静默当null");
            type(loader,"net.minecraftforge.fluids.FluidStack").getField("withTag").setBoolean(null,false);
            type(loader,"net.minecraftforge.fluids.FluidRegistry").getField("missing").setBoolean(null,true);
            reject(access,stack(loader,gtItem,"mFluidDisplayAmount",1000L),"未知注册流体身份拒绝");
        }
        System.out.println("NeiFluidReflectionTest: "+checks+" checks passed");
    }

    private static void fixedIc2Cell(NeiPlanAdapter.Access access,ClassLoader loader)throws Exception {
        Object empty=type(loader,"ic2.core.Ic2Items").getField("cell").get(null);
        Object copy=NeiPlanAdapter.copySingleStack(empty);
        Field count=copy.getClass().getField("stackSize");
        count.setInt(copy,16);
        Bookmark bookmark=new Bookmark(copy);
        check(!access.fluid(bookmark)&&count.getInt(copy)==16,"注册空单元按物品计件，且不修改书签数量");
        String cell="17:IC2:itemCellEmpty:0:null";
        NeiFluidSelectionTest.Fixture route=new NeiFluidSelectionTest.Fixture(){
            @Override public boolean fluid(Object row)throws ReflectiveOperationException {
                return row==f.a?access.fluid(bookmark):super.fluid(row);
            }
            @Override public NeiPlanAdapter.RawStack rawStack(Object raw)throws ReflectiveOperationException {
                if(raw==f.a.get("itemStack")){access.rawStack(copy);}
                return super.rawStack(raw);
            }
        };
        route.syntheticNanos=0;
        route.f.a.put("identity",cell);
        route.f.a.put("itemStack",route.f.raw(cell,1));
        route.f.a.put("factor",1L);
        route.f.leafA.put("requestedAmount",2L);
        route.f.leafA.put("producedAmount",2L);
        route.f.recipe.put("ingredients",java.util.Arrays.asList(route.f.raw(cell,1),route.f.raw("5:water:null",1)));
        route.f.actual.put("ingredients",new Object[]{route.f.ingredient(cell,1),route.f.ingredient("5:water:null",1000)});
        GenericMachineSelection node=route.adapter.captureConfigurationRoutesFields(route.f.screen,"ic2-config").machines.get(0);
        check(node.inputsPerRun.equals(java.util.Collections.singletonMap(cell,1L))
                &&node.fluidInputsMbPerRun.equals(java.util.Collections.singletonMap("5:water:null",1000L)),
                "同一配置路线保留一件空单元和 1000 mB 水");
        Class<?> forge=type(loader,"net.minecraftforge.fluids.FluidContainerRegistry");
        forge.getField("filledEmptyCell").setBoolean(null,true);
        check(access.fluid(bookmark),"同时登记为已装液的单元不能按空单元计件");
        try {
            route.adapter.captureConfigurationRoutesFields(route.f.screen,"ic2-config");
            throw new AssertionError("实际含液时仍应阻止同一配置路线");
        } catch (ReflectiveOperationException expected) {
            check(expected.getMessage().contains(cell),"已装液的冲突注册继续报告物品身份");
        }
        forge.getField("filledEmptyCell").setBoolean(null,false);
        count.setInt(copy,1);
        copy.getClass().getField("stackTagCompound").set(copy,type(loader,"net.minecraft.nbt.NBTTagCompound").getConstructor().newInstance());
        check(route.adapter.captureConfigurationRoutesFields(route.f.screen,"ic2-empty-compound").machines.size()==1,
                "带空标签的固定空单元可通过包含物品和流体的配置路线");
        setCellTag(copy,loader);
        check(!access.fluid(bookmark)&&access.rawStack(copy).unchanged()&&access.rawWorkbenchStack(copy).unchanged(),
                "带标签的固定空单元仍按件，流体与纯物品配方读取都冻结原标签");
        NeiPlanAdapter.RawStack tagged=access.rawStack(copy);
        setAmount(copy,"customCellData",2L);
        check(!tagged.unchanged(),"同一标签对象内部变化使配方快照失效");
        copy.getClass().getField("stackTagCompound").set(copy,null);
        Field damage=copy.getClass().getDeclaredField("itemDamage");damage.setAccessible(true);damage.setInt(copy,1);
        check(access.fluid(new Bookmark(copy)),"同物品其他元数据的水单元仍需流体适配");
        Object dynamic=type(loader,"fixture.FluidCarrierItem").newInstance();
        check(access.fluid(new Bookmark(stack(loader,dynamic,null,0))),"可变流体容器不借用固定空单元例外");
        Object bucket=type(loader,"net.minecraftforge.fluids.FluidContainerRegistry").getField("BUCKET").get(null);
        check(!access.fluid(new Bookmark(stack(loader,bucket,null,0))),"其它固定注册空容器无需物品白名单");
        Object universal=type(loader,"ic2.core.item.ItemFluidCell").getConstructor().newInstance();
        Object universalEmpty=stack(loader,universal,null,0);
        Field sourceTag=universalEmpty.getClass().getField("stackTagCompound");
        check(!access.fluid(new Bookmark(universalEmpty))&&sourceTag.get(universalEmpty)==null,
                "通用流体单元空载时按件，查询惰性建标签只发生在副本");
        sourceTag.set(universalEmpty,type(loader,"net.minecraft.nbt.NBTTagCompound").getConstructor().newInstance());
        Object recipeIdentity=access.recipeIdentityStack(universalEmpty);
        check(sourceTag.get(recipeIdentity)==null&&sourceTag.get(universalEmpty)!=null,
                "NEI空标签仅在通用单元配方副本上回归原生空单元身份");
        Object named=stack(loader,universal,"customCellData",1);
        check(!access.fluid(new Bookmark(named))&&tags(access.recipeIdentityStack(named)).containsKey("customCellData"),
                "带实际标签的动态空单元按件但不剥离原标签");
        Object full=stack(loader,universal,"Fluid",1);
        check(access.fluid(new Bookmark(full))&&access.fluidDisplay(full)==null,"动态载体确实含液时继续拒绝计件转换");
        Object display=type(loader,"codechicken.nei.item.ItemFluidDisplay").getField("INSTANCE").get(null);
        check(access.fluid(new Bookmark(stack(loader,display,"neiFluidDisplayAmount",1000))),"原生流体显示保持独立");
    }
    private static void setCellTag(Object stack,ClassLoader loader)throws Exception {
        stack.getClass().getField("stackTagCompound").set(stack,type(loader,"net.minecraft.nbt.NBTTagCompound").newInstance());
        setAmount(stack,"customCellData",1);
    }
    private static final class Bookmark {
        private final Object itemStack;
        private final Object recipeId=new Object();
        private long multiplier, factor=270, chance=10000, fluidCellAmount=1;
        long getAmount(){return getAmount(multiplier);}
        long getAmount(long times){return times*factor;}
        boolean emptyFactor(){return factor==0;}
        Bookmark(Object itemStack){this.itemStack=itemStack;}
    }

    private static void reject(NeiPlanAdapter.Access access,Object stack,String reason)throws Exception {
        try { access.fluidDisplay(stack);throw new AssertionError(reason); }
        catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}
    }
    private static void zeroAmountRecipeResults(NeiPlanAdapter.Access access,ClassLoader loader,Object neiItem,Object gtItem)throws Exception {
        Object[] items={neiItem,gtItem};String[] keys={"neiFluidDisplayAmount","mFluidDisplayAmount"};
        for(int protocol=0;protocol<items.length;protocol++){
            Object zero=stack(loader,items[protocol],keys[protocol],0L);
            check("5:water:null".equals(access.fluidRecipeResultIdentity(zero)),"零mB主结果仍保留正规流体身份："+protocol);
            NeiPlanAdapter.RawStack frozen=access.rawRecipeResultStack(zero);
            check(frozen.unchanged(),"零mB主结果可单独冻结："+protocol);
            reject(access,zero,"普通流体显示仍拒绝零mB："+protocol);
            Constructor<?> bridgeType=Class.forName(NeiTreeBridge.class.getName()+"$ReflectiveAccess").getDeclaredConstructor();
            bridgeType.setAccessible(true);
            NeiTreeBridge.Access bridge=(NeiTreeBridge.Access)bridgeType.newInstance();
            Bookmark saved=new Bookmark(zero);
            check("5:water:null".equals(bridge.fluidIdentity(saved)),"零倍书签仍可绑定树中水节点");
            saved.multiplier=2;
            check("5:water:null".equals(bridge.fluidIdentity(saved)),"重算倍率后原栈仍为零，身份保持");
            saved.factor=0;
            try{bridge.fluidIdentity(saved);throw new AssertionError("无有效单次量不得以零量显示绑定流体");}
            catch(ReflectiveOperationException expected){checks++;}
            try{access.rawStack(zero);throw new AssertionError("普通栈资格不能继承主结果零量许可");}
            catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}
            // 就地修改同一NBT标量，不能只依赖容器或tag对象身份。
            Object scalar=tags(zero).get(keys[protocol]);Field amount=scalar.getClass().getDeclaredField("data");amount.setAccessible(true);amount.setLong(scalar,1L);
            check(!frozen.unchanged(),"零量主结果mB就地晚变使冻结失效："+protocol);
            for(int mutation=0;mutation<5;mutation++){
                Object bad=stack(loader,items[protocol],keys[protocol],mutation==0?-1L:mutation==1?2147483648L:0L);
                if(mutation==2){tags(bad).put("unexpressedFluidTag",type(loader,"net.minecraft.nbt.NBTTagLong").getConstructor(long.class).newInstance(1L));}
                if(mutation==3){type(loader,"net.minecraftforge.fluids.FluidStack").getField("withTag").setBoolean(null,true);}
                if(mutation==4){type(loader,"net.minecraftforge.fluids.FluidRegistry").getField("missing").setBoolean(null,true);}
                try{
                    rejectRecipeResult(access,bad,"主结果身份与冻结均须拒绝非法流体元数据："+protocol+":"+mutation);
                }finally{
                    type(loader,"net.minecraftforge.fluids.FluidStack").getField("withTag").setBoolean(null,false);
                    type(loader,"net.minecraftforge.fluids.FluidRegistry").getField("missing").setBoolean(null,false);
                }
            }
        }
    }
    private static void rejectRecipeResult(NeiPlanAdapter.Access access,Object stack,String reason)throws Exception {
        try{access.fluidRecipeResultIdentity(stack);throw new AssertionError(reason);}
        catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}
        try{access.rawRecipeResultStack(stack);throw new AssertionError(reason);}
        catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void metadataFields()throws Exception {
        java.lang.reflect.Method resolve=NeiPlanAdapter.RawStack.class.getDeclaredMethod("rawField",Class.class,Class.class,String[].class);resolve.setAccessible(true);
        Field first=(Field)resolve.invoke(null,Metadata.class,int.class,new String[]{"absent","first"});
        Field second=(Field)resolve.invoke(null,Metadata.class,int.class,new String[]{"absent","second"});
        Metadata sample=new Metadata();
        check(first.getInt(sample)==1&&second.getInt(sample)==2,"同首个缺失别名仍按完整有序别名分别解析");
        try{resolve.invoke(null,Metadata.class,long.class,new String[]{"absent","first"});throw new AssertionError("已热字段不能继承不匹配类型资格");}
        catch(java.lang.reflect.InvocationTargetException expected){check(expected.getCause() instanceof ReflectiveOperationException,"期望类型不同必须保守拒绝");}
        try{resolve.invoke(null,Metadata.class,int.class,new String[]{"staticField"});throw new AssertionError("静态字段不能获得实例字段资格");}
        catch(java.lang.reflect.InvocationTargetException expected){check(expected.getCause() instanceof ReflectiveOperationException,"静态字段归属检查保持");}
    }
    private static final class Metadata {private int first=1,second=2;private static int staticField;}
    private static void metadataMethods()throws Exception {
        Class<?> accessType=Class.forName(NeiPlanAdapter.class.getName()+"$ReflectiveAccess");Constructor<?> constructor=accessType.getDeclaredConstructor();constructor.setAccessible(true);
        NeiPlanAdapter.Access access=(NeiPlanAdapter.Access)constructor.newInstance();MethodSample sample=new MethodSample();
        check(access.call(sample,"value").equals(1L),"首次方法调用读取当前实例值");sample.value=2L;
        check(access.call(sample,"value").equals(2L),"热方法元数据不能复用上次调用结果");
        check(access.call(sample,"overload",3L).equals(4L)&&access.call(sample,"overload","abc").equals("abc!"),"相同方法名的精确参数签名分别缓存");
        java.lang.reflect.Method callAny=accessType.getDeclaredMethod("callAny",Object.class,String[].class,Object[].class);callAny.setAccessible(true);
        check(callAny.invoke(access,sample,new String[]{"primary","secondary"},new Object[0]).equals("base"),"别名优先顺序保持先完整继承查找再下一别名");
    }
    private static class MethodBase {private String primary(){return "base";}}
    private static final class MethodSample extends MethodBase {
        private long value=1L;
        private long value(){return value;}
        private long overload(long number){return number+1;}
        private String overload(String text){return text+"!";}
        private String secondary(){return "child";}
    }
    private static void sourceSnapshot(ClassLoader loader,Object map)throws Exception {
        Class<?> type=Class.forName(NeiFluidRecipeSource.class.getName()+"$Snapshot");Constructor<?> constructor=type.getDeclaredConstructor(Object.class,ClassLoader.class);constructor.setAccessible(true);
        Object snapshot=constructor.newInstance(map,loader);java.lang.reflect.Method matches=type.getDeclaredMethod("matches",Object.class);matches.setAccessible(true);
        check(Boolean.TRUE.equals(matches.invoke(snapshot,map)),"原配方来源守卫接受正规精确fastutil表");
        ((Map<?,?>)map).clear();check(Boolean.FALSE.equals(matches.invoke(snapshot,map)),"来源fastutil表结构变化使证书失效");
    }
    private static Class<?> type(ClassLoader loader,String name)throws ClassNotFoundException{return Class.forName(name,true,loader);}
    private static Object stack(ClassLoader loader,Object item,String key,long amount)throws Exception {
        Class<?> itemType=type(loader,"net.minecraft.item.Item"),compound=type(loader,"net.minecraft.nbt.NBTTagCompound");
        Object stack=type(loader,"net.minecraft.item.ItemStack").getConstructor(itemType).newInstance(item);
        if(key!=null){Object tag=compound.newInstance();stack.getClass().getField("stackTagCompound").set(stack,tag);setAmount(stack,key,amount);}
        return stack;
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> tags(Object stack)throws Exception {
        Object tag=stack.getClass().getField("stackTagCompound").get(stack);
        return (Map<String,Object>)map(stack).get(tag);
    }
    private static Field map(Object stack)throws Exception {
        Object tag=stack.getClass().getField("stackTagCompound").get(stack);Field field=tag.getClass().getDeclaredField("tagMap");field.setAccessible(true);return field;
    }
    private static void setAmount(Object stack,String key,long amount)throws Exception {
        Class<?> tag=type(stack.getClass().getClassLoader(),"net.minecraft.nbt.NBTTagLong");
        tags(stack).put(key,tag.getConstructor(long.class).newInstance(amount));
    }
    private static URLClassLoader fixture(Path root)throws Exception {
        Map<String,String> sources=new LinkedHashMap<String,String>();
        sources.put("cpw.mods.fml.common.registry.RegistryDelegate","public interface RegistryDelegate { public static final class Delegate implements RegistryDelegate { private Object referant; private String name=\"fixture\"; private Class<?> type=net.minecraft.item.Item.class; public Delegate(Object value){referant=value;} } }");
        sources.put("net.minecraft.item.Item","public class Item { }");
        sources.put("net.minecraft.item.ItemStack","public class ItemStack { private Item item; private cpw.mods.fml.common.registry.RegistryDelegate delegate; private int itemDamage=1; public int stackSize=1; public net.minecraft.nbt.NBTTagCompound stackTagCompound; public ItemStack(Item value){item=value;delegate=new cpw.mods.fml.common.registry.RegistryDelegate.Delegate(value);} public ItemStack(Item value,int damage){this(value);itemDamage=damage;} public Item getItem(){return item;} public Item func_77973_b(){return item;} public int getItemDamage(){return itemDamage;} public ItemStack copy(){ItemStack value=new ItemStack(item);value.itemDamage=itemDamage;value.stackSize=stackSize;value.stackTagCompound=stackTagCompound==null?null:stackTagCompound.copy();return value;} }");
        sources.put("net.minecraft.nbt.NBTTagCompound","public class NBTTagCompound { private java.util.Map<String,Object> tagMap=new java.util.HashMap<String,Object>(); public NBTTagCompound copy(){NBTTagCompound result=new NBTTagCompound();for(java.util.Map.Entry<String,Object> e:tagMap.entrySet()){Object v=e.getValue();result.tagMap.put(e.getKey(),v instanceof NBTTagLong?new NBTTagLong(((NBTTagLong)v).value()):v);}return result;} public long amount(String key){Object v=tagMap.get(key);return v instanceof NBTTagLong?((NBTTagLong)v).value():0L;} public boolean equals(Object v){return v instanceof NBTTagCompound&&tagMap.equals(((NBTTagCompound)v).tagMap);} public int hashCode(){return tagMap.hashCode();} }");
        sources.put("net.minecraft.nbt.NBTTagLong","public class NBTTagLong { private long data; public NBTTagLong(long value){data=value;} public long value(){return data;} public boolean equals(Object v){return v instanceof NBTTagLong&&data==((NBTTagLong)v).data;} public int hashCode(){return Long.hashCode(data);} }");
        sources.put("net.minecraftforge.fluids.Fluid","public class Fluid { }");
        sources.put("net.minecraftforge.fluids.FluidStack","public class FluidStack { public static boolean withTag; private Fluid fluid; public int amount; public net.minecraft.nbt.NBTTagCompound tag; public FluidStack(Fluid value,int count){fluid=value;amount=count;if(withTag){tag=new net.minecraft.nbt.NBTTagCompound();}} public Fluid getFluid(){return fluid;} }");
        sources.put("net.minecraftforge.fluids.FluidRegistry","public final class FluidRegistry { public static boolean missing; public static final Fluid WATER=new Fluid(); public static String getFluidName(Fluid fluid){return fluid==WATER&&!missing?\"water\":null;} public static Fluid getFluid(String name){return \"water\".equals(name)?WATER:null;} }");
        sources.put("net.minecraftforge.fluids.IFluidContainerItem","public interface IFluidContainerItem { FluidStack getFluid(net.minecraft.item.ItemStack stack); default int getCapacity(net.minecraft.item.ItemStack stack){return 1000;} }");
        sources.put("ic2.core.item.resources.ItemCell","public class ItemCell extends net.minecraft.item.Item { }");
        sources.put("ic2.core.Ic2Items","public final class Ic2Items { public static net.minecraft.item.ItemStack cell=new net.minecraft.item.ItemStack(new ic2.core.item.resources.ItemCell(),0); }");
        sources.put("ic2.core.item.ItemFluidCell","public final class ItemFluidCell extends net.minecraft.item.Item implements net.minecraftforge.fluids.IFluidContainerItem { public net.minecraftforge.fluids.FluidStack getFluid(net.minecraft.item.ItemStack stack){if(stack.stackTagCompound==null){stack.stackTagCompound=new net.minecraft.nbt.NBTTagCompound();}return stack.stackTagCompound.amount(\"Fluid\")==0?null:new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER,500);} }");
        sources.put("net.minecraftforge.fluids.FluidContainerRegistry","public final class FluidContainerRegistry { public static boolean filledEmptyCell; public static final net.minecraft.item.Item CARRIER=new net.minecraft.item.Item(),BUCKET=new net.minecraft.item.Item(); public static boolean isEmptyContainer(net.minecraft.item.ItemStack stack){return stack.getItem()==BUCKET||stack.getItem()==ic2.core.Ic2Items.cell.getItem()&&stack.getItemDamage()==0;} public static boolean isContainer(net.minecraft.item.ItemStack stack){return isEmptyContainer(stack)||getFluidForFilledItem(stack)!=null;} public static FluidStack getFluidForFilledItem(net.minecraft.item.ItemStack stack){return stack.getItem()==CARRIER||stack.getItem()==ic2.core.Ic2Items.cell.getItem()&&(stack.getItemDamage()==1||filledEmptyCell)?new FluidStack(FluidRegistry.WATER,500):null;} }");
        sources.put("codechicken.nei.recipe.StackInfo","public final class StackInfo { public static boolean isFluidDisplayItem(net.minecraft.item.ItemStack stack){return stack.getItem() instanceof codechicken.nei.item.ItemFluidDisplay;} public static boolean isFluidContainer(net.minecraft.item.ItemStack stack){return stack.getItem() instanceof net.minecraftforge.fluids.IFluidContainerItem&&!isFluidDisplayItem(stack)||net.minecraftforge.fluids.FluidContainerRegistry.isContainer(stack);} }");
        sources.put("fixture.FluidCarrierItem","public final class FluidCarrierItem extends net.minecraft.item.Item implements net.minecraftforge.fluids.IFluidContainerItem { public net.minecraftforge.fluids.FluidStack getFluid(net.minecraft.item.ItemStack stack){return new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER,250);} }");
        sources.put("codechicken.nei.item.ItemFluidDisplay","public class ItemFluidDisplay extends net.minecraft.item.Item { public static final ItemFluidDisplay INSTANCE=new ItemFluidDisplay(); public long getAmountLong(net.minecraft.item.ItemStack stack){return stack.stackTagCompound.amount(\"neiFluidDisplayAmount\");} public net.minecraftforge.fluids.FluidStack getFluid(net.minecraft.item.ItemStack stack){return new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER,(int)Math.min(getAmountLong(stack),Integer.MAX_VALUE));} }");
        sources.put("gregtech.common.items.ItemFluidDisplay","public class ItemFluidDisplay extends net.minecraft.item.Item { }");
        sources.put("gregtech.api.enums.ItemList","public enum ItemList { Display_Fluid; private final net.minecraft.item.Item item=new gregtech.common.items.ItemFluidDisplay(); public net.minecraft.item.Item getItem(){return item;} }");
        sources.put("gregtech.api.util.GTUtility","public final class GTUtility { public static net.minecraftforge.fluids.FluidStack getFluidFromDisplayStack(net.minecraft.item.ItemStack stack){if(stack.getItem()!=gregtech.api.enums.ItemList.Display_Fluid.getItem()){return null;}return new net.minecraftforge.fluids.FluidStack(net.minecraftforge.fluids.FluidRegistry.WATER,(int)stack.stackTagCompound.amount(\"mFluidDisplayAmount\"));} }");
        List<String> arguments=new ArrayList<String>();arguments.add("--release");arguments.add("8");arguments.add("-proc:none");arguments.add("-d");arguments.add(root.toString());
        for(Map.Entry<String,String> entry:sources.entrySet()){
            String name=entry.getKey();Path path=root.resolve(name.replace('.','/')+".java");Files.createDirectories(path.getParent());
            String source="package "+name.substring(0,name.lastIndexOf('.'))+"; "+entry.getValue();Files.write(path,source.getBytes(StandardCharsets.UTF_8));arguments.add(path.toString());
        }
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();if(compiler==null){throw new AssertionError("测试需要JDK编译器");}
        ByteArrayOutputStream errors=new ByteArrayOutputStream();int result=compiler.run(null,errors,errors,arguments.toArray(new String[arguments.size()]));
        if(result!=0){throw new AssertionError(new String(errors.toByteArray(),StandardCharsets.UTF_8));}
        Path fastutil=fastutilJar();
        return new URLClassLoader(new URL[]{root.toUri().toURL(),fastutil.toUri().toURL()},null);
    }
    private static Path fastutilJar()throws Exception{
        // 换电脑后由调用方指定精确发行依赖，不要求工程位于旧整合包目录。
        String configured=System.getProperty("gtnhwalking.test.fastutilJar");
        return Paths.get(configured==null?"../../.minecraft/versions/GT New Horizons 2.9.1/falsepattern/it.unimi.dsi-fastutil-8.5.18.jar":configured).toRealPath();
    }
}
