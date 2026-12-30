package org.betterautosteve.inventory;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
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

/** 直接核生产反射的GT能力与原生count0栈，不以Access替身替代该接线。 */
public final class GenericInventoryVirtualNativeTest {
    private static int checks;
    private GenericInventoryVirtualNativeTest() { }
    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"generic-ghost-native-");
        try(URLClassLoader loader=fixture(root)){
            Class<?> accessType=Class.forName(GenericInventoryPort.class.getName()+"$ReflectiveAccess");
            Object access=allocate(accessType),reader=allocate(FurnaceReader.ReflectiveAccess.class);
            for(String name:new String[]{"stackClass","itemClass","tagClass","delegateType","delegateClass"}){
                String type=name.equals("stackClass")?"net.minecraft.item.ItemStack":name.equals("itemClass")?"net.minecraft.item.Item"
                        :name.equals("tagClass")?"net.minecraft.nbt.NBTTagCompound":name.equals("delegateType")
                        ?"cpw.mods.fml.common.registry.RegistryDelegate":"cpw.mods.fml.common.registry.RegistryDelegate$Delegate";
                set(reader,name,Class.forName(type,true,loader));
            }
            set(access,"items",reader);
            Object bag=new Object();set(access,"bag",bag);
            Method virtual=accessType.getDeclaredMethod("virtualSlot",Object.class);virtual.setAccessible(true);
            Method virtualOwner=accessType.getDeclaredMethod("virtualOwner",Object.class);virtualOwner.setAccessible(true);
            Method describe=accessType.getDeclaredMethod("describeVirtual",Object.class,int.class);describe.setAccessible(true);
            Object tile=Class.forName("fixture.Tile",true,loader).getConstructor().newInstance();
            Method ownership=GenericInventoryPort.class.getMethod("requireExistingGtOwner",Object.class,Object.class);
            java.util.UUID player=java.util.UUID.fromString("00000000-0000-0000-0000-000000000001");
            remoteGtOwner(loader,player);
            ownership.invoke(null,new Object(),player);
            ownership.invoke(null,tile,player);check(true,"公开且已认领GT仍进入后续原生权限核验");
            tile.getClass().getField("ownerName").set(tile,"");
            reject(()->ownership.invoke(null,tile,player),"未认领GT在可用性回调前拒绝，不隐式写所有权");
            tile.getClass().getField("ownerName").set(tile,null);
            reject(()->ownership.invoke(null,tile,player),"缺失GT所有权不当作公开许可");
            tile.getClass().getField("ownerName").set(tile,"owner");
            tile.getClass().getField("restricted").setBoolean(tile,true);
            reject(()->ownership.invoke(null,tile,player),"私有GT其它玩家UUID拒绝，即使原生名字相同也不扩权");
            tile.getClass().getField("ownerUuid").set(tile,player);
            ownership.invoke(null,tile,player);check(true,"本人私有GT通过预检但仍须核原生权限");
            reject(()->ownership.invoke(null,tile,null),"私有GT缺少当前玩家UUID拒绝");
            tile.getClass().getField("ownerUuid").set(tile,null);
            reject(()->ownership.invoke(null,tile,player),"私有GT缺失所有者UUID拒绝");
            Object meta=tile.getClass().getField("meta").get(tile);
            check(((Integer)virtual.invoke(access,tile))==4,"正规GT能力读取动态电路槽");
            check(virtualOwner.invoke(access,tile)==meta,"虚拟槽来源冻结实际元机器引用");
            meta.getClass().getField("slot").setInt(meta,7);
            check(((Integer)virtual.invoke(access,tile))==7,"不硬编码基础机器4号槽");
            for(int slot:new int[]{-1,9}){
                meta.getClass().getField("slot").setInt(meta,slot);
                reject(()->virtual.invoke(access,tile),"声明能力但槽号越界时拒绝");
            }
            meta.getClass().getField("slot").setInt(meta,7);
            check(((Integer)virtual.invoke(access,bag))==-1&&((Integer)virtual.invoke(access,new Object()))==-1,"背包与非GT对象无虚拟槽");
            meta.getClass().getField("allowed").setBoolean(meta,false);
            check(((Integer)virtual.invoke(access,tile))==-1,"未开放电路选择能力不抹实体槽");
            meta.getClass().getField("allowed").setBoolean(meta,true);
            meta.getClass().getField("base").set(meta,new Object());
            reject(()->virtual.invoke(access,tile),"元机器反向所属不一致拒绝");
            meta.getClass().getField("base").set(meta,tile);
            GenericInventoryPort.Value empty=(GenericInventoryPort.Value)describe.invoke(access,null,64);
            check(empty.count==0&&empty.item==null&&empty.virtualIdentity.equals("clear"),"空配置带独立虚拟身份");
            Class<?> item=Class.forName("net.minecraft.item.Item",true,loader),stack=Class.forName("net.minecraft.item.ItemStack",true,loader);
            verifyFeedUnification(loader,item,stack,tile);
            Object circuit=Class.forName("gregtech.common.items.ItemIntegratedCircuit",true,loader).getConstructor().newInstance();
            Object raw=stack.getConstructor(item,int.class,int.class).newInstance(circuit,0,1);
            GenericInventoryPort.Value one=(GenericInventoryPort.Value)describe.invoke(access,raw,64);
            check(one.count==0&&one.item==null&&one.virtualIdentity.equals("circuit:1"),"原生零数量1号电路不作为实体材料");
            Object guard=((FurnaceReader.ReflectiveAccess)reader).freeze(raw);
            check(((FurnaceReader.ReflectiveAccess)reader).stable(guard),"真实栈守卫接受未变零数量栈");
            stack.getField("stackSize").setInt(raw,1);
            reject(()->describe.invoke(access,raw,64),"正数量实体电路仍拒绝覆盖");
            check(!((FurnaceReader.ReflectiveAccess)reader).stable(guard),"数量变化使既有零栈守卫失效");
            stack.getField("stackSize").setInt(raw,0);
            for(int setting:new int[]{0,25,-1}){
                stack.getField("itemDamage").setInt(raw,setting);
                reject(()->describe.invoke(access,raw,64),"不合法原生编号拒绝");
            }
            stack.getField("itemDamage").setInt(raw,24);
            GenericInventoryPort.Value last=(GenericInventoryPort.Value)describe.invoke(access,raw,64);
            check(last.virtualIdentity.equals("circuit:24")&&!last.equals(one),"不同电路配置参与完整库存等值");
            stack.getField("stackTagCompound").set(raw,Class.forName("net.minecraft.nbt.NBTTagCompound",true,loader).getConstructor().newInstance());
            reject(()->describe.invoke(access,raw,64),"带NBT的零栈不获得正规ghost资格");
            Object other=stack.getConstructor(item,int.class,int.class).newInstance(item.getConstructor().newInstance(),0,1);
            reject(()->describe.invoke(access,other,64),"任意其它零数量物品不成为电路配置");
        }
        System.out.println("GenericInventoryVirtualNativeTest: "+checks+" checks passed");
    }
    private static void verifyFeedUnification(ClassLoader loader,Class<?> item,Class<?> stack,Object tile)throws Exception {
        Object gt=Class.forName("gregtech.api.metatileentity.BaseMetaTileEntity",true,loader).getConstructor().newInstance();
        Object derived=Class.forName("fixture.DerivedMetaTileEntity",true,loader).getConstructor().newInstance();
        Object overridden=Class.forName("fixture.OverriddenMetaTileEntity",true,loader).getConstructor().newInstance();
        Class<?> unificator=Class.forName("gregtech.api.util.GTOreDictUnificator",true,loader);
        Field calls=unificator.getField("calls"),damage=stack.getField("itemDamage");
        Object copy=stack.getConstructor(item,int.class,int.class).newInstance(item.getConstructor().newInstance(),3,1);
        for(Object inventory:new Object[]{new Object(),tile}){
            check(GenericInventoryPort.unifyFeedCopy(inventory,copy,stack)==copy
                            &&calls.getInt(null)==0&&damage.getInt(copy)==1,
                    "普通库存与仅实现GT接口者不统一投入");
        }
        Method setter=derived.getClass().getMethod("setInventorySlotContents",int.class,stack);
        check(setter.getDeclaringClass()==Class.forName("gregtech.api.metatileentity.BaseMetaTileEntity",true,loader),
                "GT继承setter仍由BaseMetaTileEntity声明");
        check(GenericInventoryPort.unifyFeedCopy(derived,copy,stack)==copy&&calls.getInt(null)==1,
                "继承BaseMetaTileEntity setter的GT子类允许预先统一");
        check(calls.getInt(null)==1&&damage.getInt(copy)==42,"继承setter统一保持原栈引用");
        try{
            GenericInventoryPort.unifyFeedCopy(overridden,copy,stack);
            throw new AssertionError("GT setter override必须拒绝预览");
        }catch(ReflectiveOperationException expected){
            check(overridden.getClass().getMethod("setInventorySlotContents",int.class,stack).getDeclaringClass()==overridden.getClass()
                            &&calls.getInt(null)==1,
                    "GT setter override拒绝预测且不调用统一器");
        }
        GenericInventoryPort.unifyFeedCopy(gt,copy,stack);
        check(calls.getInt(null)==2&&damage.getInt(copy)==42&&stack.getField("stackSize").getInt(copy)==3,
                "GT按发行签名调用setStack(true,copy)，原地更改物品元数据且保留数量");
        unificator.getField("replace").setBoolean(null,true);
        try{
            GenericInventoryPort.unifyFeedCopy(gt,copy,stack);
            throw new AssertionError("统一器返回另一份同值栈时必须拒绝");
        }catch(ReflectiveOperationException expected){
            check(calls.getInt(null)==3,"拒绝来自统一器错误回执");
        }
    }
    private static void remoteGtOwner(ClassLoader loader,java.util.UUID uuid)throws Exception {
        Class<?> base=Class.forName("gregtech.api.metatileentity.BaseMetaTileEntity",true,loader);
        Object tile=base.getConstructor().newInstance();
        Method owner=GenericInventoryPort.class.getDeclaredMethod("requireRemoteGtOwner",Object.class,Object.class,Object.class);
        RemotePlayer player=new RemotePlayer();
        check("Player".equals(base.getMethod("getOwnerName").invoke(tile)),"发行版无主方块的名称读取返回占位值");
        reject(()->owner.invoke(null,tile,player,uuid),"真实无主方块不能被远读认领");
        Method nearby=GenericInventoryPort.class.getMethod("requireExistingGtOwner",Object.class,Object.class);
        reject(()->nearby.invoke(null,tile,uuid),"单人和专服现场盘点均不能让可用性回调认领无主方块");
        check("".equals(base.getField("mOwnerName").get(tile)),"核验后仍为无主方块");
        set(tile,"mOwnerName","Player");
        nearby.invoke(null,tile,uuid);
        set(tile,"mOwnerName","owner");
        owner.invoke(null,tile,player,uuid);
        set(tile,"restricted",true);set(tile,"ownerUuid",uuid);
        reject(()->owner.invoke(null,tile,player,uuid),"私有 GT 即便 UUID 一致仍核验显示名");
        player.name="owner";
        owner.invoke(null,tile,player,uuid);
        set(tile,"ownerUuid",null);
        reject(()->owner.invoke(null,tile,player,uuid),"同名但 UUID 不明不得读取私有库存");
    }
    public static final class RemotePlayer {
        String name="other";
        public String getDisplayName(){return name;}
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {
        try{action.run();throw new AssertionError(message);}catch(InvocationTargetException expected){
            if(!(expected.getCause() instanceof ReflectiveOperationException)){throw expected;}checks++;
        }
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
    private static Object allocate(Class<?> type)throws Exception {
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        return unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type);
    }
    private static void set(Object target,String name,Object value)throws Exception {Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    static URLClassLoader fixture(Path root)throws Exception {
        Map<String,String> sources=new LinkedHashMap<String,String>();
        sources.put("gregtech.api.metatileentity.BaseMetaTileEntity","public class BaseMetaTileEntity implements gregtech.api.interfaces.tileentity.IGregTechTileEntity { "
                +"public String mOwnerName=\"\"; public boolean restricted; public java.util.UUID ownerUuid; "
                +"public String getOwnerName(){return mOwnerName.isEmpty()?\"Player\":mOwnerName;} "
                +"public boolean privateAccess(){return restricted;} public java.util.UUID getOwnerUuid(){return ownerUuid;} "
                +"public void setInventorySlotContents(int slot,net.minecraft.item.ItemStack stack){ } }");
        sources.put("gregtech.api.util.GTOreDictUnificator","import net.minecraft.item.ItemStack; public final class GTOreDictUnificator { "
                +"public static int calls; public static boolean replace; public static ItemStack setStack(boolean enforce,ItemStack stack){ "
                +"calls++; if(!enforce){throw new AssertionError();} stack.itemDamage=42; "
                +"return replace ? new ItemStack(stack.getItem(),stack.stackSize,stack.itemDamage) : stack; } }");
        sources.put("fixture.DerivedMetaTileEntity","public class DerivedMetaTileEntity extends gregtech.api.metatileentity.BaseMetaTileEntity { }");
        sources.put("fixture.OverriddenMetaTileEntity","public class OverriddenMetaTileEntity extends gregtech.api.metatileentity.BaseMetaTileEntity { @Override public void setInventorySlotContents(int slot,net.minecraft.item.ItemStack stack){ } }");
        sources.put("net.minecraft.item.Item","public class Item { }");
        sources.put("cpw.mods.fml.common.registry.RegistryDelegate","public interface RegistryDelegate { public static final class Delegate implements RegistryDelegate { private Object referant; private String name=\"fixture\"; private Class<?> type=net.minecraft.item.Item.class; public Delegate(Object item){referant=item;} } }");
        sources.put("net.minecraft.nbt.NBTTagCompound","public class NBTTagCompound { private java.util.Map<String,Object> tagMap=new java.util.HashMap<String,Object>(); public NBTTagCompound copy(){return new NBTTagCompound();} }");
        sources.put("net.minecraft.item.ItemStack","public class ItemStack { private Item item; private cpw.mods.fml.common.registry.RegistryDelegate delegate; public int stackSize,itemDamage; public net.minecraft.nbt.NBTTagCompound stackTagCompound; public ItemStack(Item value,int count,int damage){item=value;delegate=new cpw.mods.fml.common.registry.RegistryDelegate.Delegate(value);stackSize=count;itemDamage=damage;} public Item getItem(){return item;} public int getItemDamage(){return itemDamage;} }");
        sources.put("gregtech.api.interfaces.tileentity.IGregTechTileEntity","public interface IGregTechTileEntity { }");
        sources.put("gregtech.api.interfaces.IConfigurationCircuitSupport","public interface IConfigurationCircuitSupport { boolean allowSelectCircuit(); int getCircuitSlot(); }");
        sources.put("gregtech.common.items.ItemIntegratedCircuit","public class ItemIntegratedCircuit extends net.minecraft.item.Item { }");
        sources.put("fixture.Meta","public class Meta implements gregtech.api.interfaces.IConfigurationCircuitSupport { public Object base; public int slot=4; public boolean allowed=true; public boolean allowSelectCircuit(){return allowed;} public int getCircuitSlot(){return slot;} public Object getBaseMetaTileEntity(){return base;} }");
        sources.put("fixture.Tile","public class Tile implements gregtech.api.interfaces.tileentity.IGregTechTileEntity { public String ownerName=\"owner\"; public java.util.UUID ownerUuid; public boolean restricted; public String getOwnerName(){return ownerName;} public java.util.UUID getOwnerUuid(){return ownerUuid;} public boolean privateAccess(){return restricted;} public Meta meta=new Meta(); public Tile(){meta.base=this;} public Meta getMetaTileEntity(){return meta;} public int getSizeInventory(){return 9;} }");
        List<String> args=new ArrayList<String>();args.add("--release");args.add("8");args.add("-proc:none");args.add("-d");args.add(root.toString());
        for(Map.Entry<String,String> entry:sources.entrySet()){
            String name=entry.getKey();Path file=root.resolve(name.replace('.','/')+".java");Files.createDirectories(file.getParent());
            Files.write(file,("package "+name.substring(0,name.lastIndexOf('.'))+"; "+entry.getValue()).getBytes(StandardCharsets.UTF_8));args.add(file.toString());
        }
        JavaCompiler compiler=ToolProvider.getSystemJavaCompiler();if(compiler==null){throw new AssertionError("需要JDK编译器");}
        ByteArrayOutputStream errors=new ByteArrayOutputStream();int code=compiler.run(null,errors,errors,args.toArray(new String[args.size()]));
        if(code!=0){throw new AssertionError(new String(errors.toByteArray(),StandardCharsets.UTF_8));}
        return new URLClassLoader(new URL[]{root.toUri().toURL()},null);
    }
}
