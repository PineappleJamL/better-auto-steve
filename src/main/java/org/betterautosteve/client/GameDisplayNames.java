package org.betterautosteve.client;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.regex.Pattern;

/** 游戏显示数据仅用于名称和图标，不参与选择、授权或物品匹配。 */
final class GameDisplayNames {
    static final class Display {
        final String name;
        final Object stack;

        Display(String name,Object stack){
            this.name=name;
            this.stack=stack;
        }
    }

    private static final Pattern FORMATTING=Pattern.compile("(?i)\\u00a7[0-9A-FK-OR]");
    private static final Pattern INTERNAL_NAME=Pattern.compile(
            "(?:item|tile|fluid|gt\\.block|gt\\.metaitem)\\.[^\\s]+|[a-z0-9_.-]+:[a-z0-9_.~/:-]+|gt\\.meta[^\\s]+",
            Pattern.CASE_INSENSITIVE);
    private static final Class<?>[] NO_ARGS=new Class<?>[0];
    private static final Class<?>[] COORDINATES={int.class,int.class,int.class};
    private static final Display UNKNOWN_ITEM=new Display("未知物品",null);
    private static final Display UNKNOWN_FLUID=new Display("未知流体",null);
    private static final Display UNKNOWN_BLOCK=new Display("未知方块",null);

    private GameDisplayNames(){}

    static Display resource(String identity){
        return fluidRegistryName(identity)==null?item(identity):fluid(identity);
    }

    static Display item(String identity){
        TreeConfigurationRenderer.VisualIdentity parsed=TreeConfigurationRenderer.parseIdentity(identity);
        ItemAccess access=Items.ACCESS;
        if(parsed==null||access==null){return UNKNOWN_ITEM;}
        try{
            Object item=access.lookup.invoke(access.registry,parsed.registry);
            if(item==null){return UNKNOWN_ITEM;}
            // 规范化标签保留在原身份中。这里仅构造用于渲染的基本外观。
            Object stack=access.stack.newInstance(item,1,parsed.damage);
            return new Display(access.name(stack,parsed.registry,UNKNOWN_ITEM.name),stack);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            return UNKNOWN_ITEM;
        }
    }

    static Display stack(Object stack){
        ItemAccess access=Items.ACCESS;
        if(stack==null||access==null||!access.stack.getDeclaringClass().isInstance(stack)){return UNKNOWN_ITEM;}
        try{
            return new Display(access.name(stack,null,UNKNOWN_ITEM.name),stack);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            return UNKNOWN_ITEM;
        }
    }

    static Display fluid(String identity){
        String registryName=fluidRegistryName(identity);
        FluidAccess access=Fluids.ACCESS;
        if(registryName==null||access==null){return UNKNOWN_FLUID;}
        try{
            Object value=access.getStack.invoke(null,registryName,1000);
            if(value==null){return UNKNOWN_FLUID;}
            String name=readableName(access.localized.invoke(value),access.unlocalized.invoke(value),registryName,UNKNOWN_FLUID.name);
            Object icon=null;
            if(access.icon!=null){
                try{
                    icon=access.icon.invoke(null,value,false);
                }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                    // 图标失败时仍可显示 Forge 提供的流体名称。
                }
            }
            return new Display(name,icon);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            return UNKNOWN_FLUID;
        }
    }

    static Display block(Object world,int x,int y,int z){
        if(world==null){return UNKNOWN_BLOCK;}
        BlockAccess access=Blocks.ACCESS;
        if(access==null||!access.loaded.getDeclaringClass().isInstance(world)){return UNKNOWN_BLOCK;}
        try{
            if(!Boolean.TRUE.equals(access.loaded.invoke(world,x,y,z))
                    ||Boolean.TRUE.equals(access.air.invoke(world,x,y,z))){return UNKNOWN_BLOCK;}
            Object block=access.read.invoke(world,x,y,z);
            if(block==null){return UNKNOWN_BLOCK;}
            String fallback=readableName(access.localized.invoke(block),access.unlocalized.invoke(block),null,UNKNOWN_BLOCK.name);
            Object stack=null;
            if(access.gregtech!=null){
                Object tile=access.tile.invoke(world,x,y,z);
                stack=access.gregtech.stack(tile);
            }
            if(stack==null){
                Object item=access.itemFromBlock.invoke(null,block);
                if(item!=null){
                    int damage=((Number)(access.damage==null?access.metadata.invoke(world,x,y,z):access.damage.invoke(block,world,x,y,z))).intValue();
                    stack=access.items.stack.newInstance(item,1,damage);
                }
            }
            return new Display(stack==null?fallback:access.items.name(stack,null,fallback),stack);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            return UNKNOWN_BLOCK;
        }
    }

    static String fluidRegistryName(String identity){
        if(identity==null){return null;}
        int split=identity.indexOf(':');
        if(split<1||split>4){return null;}
        try{
            String size=identity.substring(0,split);
            int length=Integer.parseInt(size), end=split+1+length;
            if(length<1||length>1024||!size.equals(Integer.toString(length))
                    ||end>=identity.length()||identity.charAt(end)!=':'){return null;}
            String tag=identity.substring(end+1);
            if(!"null".equals(tag)&&!(tag.startsWith("compound{")&&tag.endsWith("}"))){return null;}
            String name=identity.substring(split+1,end);
            for(int index=0;index<name.length();index++){
                char letter=name.charAt(index);
                if(Character.isISOControl(letter)||Character.isWhitespace(letter)||letter=='\u00a7'){return null;}
            }
            return name;
        }catch(NumberFormatException invalid){
            return null;
        }
    }

    static String readableName(Object value,Object translationKey,String registryName,String fallback){
        if(!(value instanceof String)){return fallback;}
        String name=FORMATTING.matcher((String)value).replaceAll("").trim();
        String key=translationKey instanceof String?(String)translationKey:"";
        if(name.isEmpty()||name.equalsIgnoreCase("null")||name.equals(key)
                ||name.equals(key+".name")||(registryName!=null&&name.equals(registryName))){
            return fallback;
        }
        // 模组缺失翻译时可能直接返回语言键，界面使用角色对应的短提示。
        return INTERNAL_NAME.matcher(name).matches()?fallback:name;
    }

    private static final class Items {
        static final ItemAccess ACCESS=load();
        private static ItemAccess load(){
            try{return new ItemAccess();}catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return null;}
        }
    }

    private static final class ItemAccess {
        final Object registry;
        final Constructor<?> stack;
        final Method lookup,display,unlocalized;

        ItemAccess()throws ReflectiveOperationException {
            Class<?> item=Class.forName("net.minecraft.item.Item");
            Class<?> stackType=Class.forName("net.minecraft.item.ItemStack");
            registry=ConfigurationClient.NativeUi.field(item,"itemRegistry","field_150901_e").get(null);
            lookup=ConfigurationClient.NativeUi.method(registry.getClass(),new Class<?>[]{String.class},"getObject","func_82594_a");
            stack=stackType.getConstructor(item,int.class,int.class);
            display=ConfigurationClient.NativeUi.method(stackType,NO_ARGS,"getDisplayName","func_82833_r");
            unlocalized=ConfigurationClient.NativeUi.method(stackType,NO_ARGS,"getUnlocalizedName","func_77977_a");
        }

        String name(Object stack,String registryName,String fallback)throws ReflectiveOperationException {
            return readableName(display.invoke(stack),unlocalized.invoke(stack),registryName,fallback);
        }
    }

    private static final class Fluids {
        static final FluidAccess ACCESS=load();
        private static FluidAccess load(){
            try{return new FluidAccess();}catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return null;}
        }
    }

    private static final class FluidAccess {
        final Method getStack,localized,unlocalized,icon;

        FluidAccess()throws ReflectiveOperationException {
            Class<?> stackType=Class.forName("net.minecraftforge.fluids.FluidStack");
            getStack=Class.forName("net.minecraftforge.fluids.FluidRegistry").getMethod("getFluidStack",String.class,int.class);
            localized=stackType.getMethod("getLocalizedName");
            unlocalized=stackType.getMethod("getUnlocalizedName");
            Method display=null;
            try{
                display=Class.forName("gregtech.api.util.GTUtility").getMethod("getFluidDisplayStack",stackType,boolean.class);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                // Forge 名称查询独立于 GTNH 的图标接口。
            }
            icon=display;
        }
    }

    private static final class Blocks {
        static final BlockAccess ACCESS=load();
        private static BlockAccess load(){
            try{return new BlockAccess();}catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return null;}
        }
    }

    private static final class BlockAccess {
        final ItemAccess items;
        final Method loaded,air,read,metadata,tile,localized,unlocalized,itemFromBlock,damage;
        final GregTechAccess gregtech;

        BlockAccess()throws ReflectiveOperationException {
            items=Items.ACCESS;
            if(items==null){throw new ClassNotFoundException("ItemStack");}
            Class<?> block=Class.forName("net.minecraft.block.Block");
            Class<?> world=Class.forName("net.minecraft.world.World");
            Class<?> item=Class.forName("net.minecraft.item.Item");
            loaded=ConfigurationClient.NativeUi.method(world,COORDINATES,"blockExists","func_72899_e");
            air=ConfigurationClient.NativeUi.method(world,COORDINATES,"isAirBlock","func_147437_c");
            read=ConfigurationClient.NativeUi.method(world,COORDINATES,"getBlock","func_147439_a");
            metadata=ConfigurationClient.NativeUi.method(world,COORDINATES,"getBlockMetadata","func_72805_g");
            tile=ConfigurationClient.NativeUi.method(world,COORDINATES,"getTileEntity","func_147438_o");
            localized=ConfigurationClient.NativeUi.method(block,NO_ARGS,"getLocalizedName","func_149732_F");
            unlocalized=ConfigurationClient.NativeUi.method(block,NO_ARGS,"getUnlocalizedName","func_149739_a");
            itemFromBlock=ConfigurationClient.NativeUi.method(item,new Class<?>[]{block},"getItemFromBlock","func_150898_a");
            Method displayDamage=null;
            try{
                displayDamage=ConfigurationClient.NativeUi.method(block,new Class<?>[]{world,int.class,int.class,int.class},"getDamageValue","func_149643_k");
            }catch(NoSuchMethodException unavailable){
                // 方块未提供此方法时，保留当前客户端元数据。
            }
            damage=displayDamage;
            gregtech=GregTechAccess.load();
        }
    }

    private static final class GregTechAccess {
        final Class<?> tileType;
        final Method metaTile,stackForm;

        private GregTechAccess()throws ReflectiveOperationException {
            tileType=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity");
            metaTile=tileType.getMethod("getMetaTileEntity");
            stackForm=Class.forName("gregtech.api.interfaces.metatileentity.IMetaTileEntity").getMethod("getStackForm",long.class);
        }

        static GregTechAccess load(){
            try{return new GregTechAccess();}catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return null;}
        }

        Object stack(Object tile){
            if(!tileType.isInstance(tile)){return null;}
            try{
                // GT 机器料号来自已加载的 MetaTileEntity，不从承载方块的朝向或元数据推断。
                Object meta=metaTile.invoke(tile);
                return meta==null?null:stackForm.invoke(meta,1L);
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                return null;
            }
        }
    }
}
