package org.betterautosteve.client;

import org.betterautosteve.client.BindingScan.Finding;
import org.betterautosteve.client.BindingScan.Target;
import org.betterautosteve.client.ConfigurationClient.NativeUi;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.inventory.NativeBlockAccess;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/** 仅查已加载位置的静态绑定。不能据此授权搬运，也不以空罐、满槽或临时拒绝取放判定失效。 */
final class BindingProbe implements BindingScan.Probe {
    private static final Class<?>[] XYZ={int.class,int.class,int.class};
    private static final String GT="gregtech.api.metatileentity.implementations.";
    private final Object player,world;
    private final String worldKey;
    private final Thread owner=Thread.currentThread();
    private final Access api;

    BindingProbe(Object player,Object world,String worldKey){this(player,world,worldKey,new Access());}
    BindingProbe(Object player,Object world,String worldKey,Access api){
        this.player=player;this.world=world;this.worldKey=worldKey;this.api=api;
    }

    static class Access {
        private GenericInventoryPort inventories;
        Class<?> type(String name)throws ClassNotFoundException {
            return Class.forName(name,false,BindingProbe.class.getClassLoader());
        }
        boolean allowed(Object world,Object player,Endpoint e)throws ReflectiveOperationException {
            return NativeBlockAccess.allowed(world,player,type("net.minecraft.entity.player.EntityPlayer"),e.x,e.y,e.z)
                    &&Boolean.TRUE.equals(NativeUi.method(player.getClass(),
                    new Class<?>[]{int.class,int.class,int.class,int.class,type("net.minecraft.item.ItemStack")},
                    "canPlayerEdit","func_82247_a").invoke(player,e.x,e.y,e.z,e.side<0?1:e.side,null));
        }
        boolean air(Object block)throws ReflectiveOperationException {
            return block==NativeUi.field(type("net.minecraft.init.Blocks"),"air","field_150350_a").get(null);
        }
        boolean crafting(Object block,Object world,Endpoint e)throws ReflectiveOperationException {
            return WorkbenchAdapter.isCraftingBlock(block,world,e.x,e.y,e.z);
        }
        Object tile(Object world,Endpoint e)throws ReflectiveOperationException {
            // 1.7.10 的 getTileEntity 可能懒创建方块实体。只查已加载区块现有的映射。
            Object chunk=NativeUi.method(world.getClass(),new Class<?>[]{int.class,int.class},
                    "getChunkFromBlockCoords","func_72938_d").invoke(world,e.x,e.z);
            Object key=type("net.minecraft.world.ChunkPosition").getConstructor(XYZ).newInstance(e.x&15,e.y,e.z&15);
            return ((Map<?,?>)field(chunk,"chunkTileEntityMap","field_150816_i")).get(key);
        }
        Object station(Object player,Endpoint e)throws ReflectiveOperationException {
            if(inventories==null){inventories=new GenericInventoryPort(player,e.worldKey,true);}
            return inventories.validateStation(e);
        }
        Map<Integer,List<Integer>> sides(Endpoint anchor)throws ReflectiveOperationException {
            return inventories.configurationSides(anchor);
        }
        NativeCatalystSlot.InputLayout layout(Object tile)throws ReflectiveOperationException {
            return NativeCatalystSlot.inputLayout(tile);
        }
    }

    @Override public Finding inspect(Target target){
        if(Thread.currentThread()!=owner){throw new IllegalStateException("节点检查线程已改变");}
        try{
            Address a=target.fluid;
            Endpoint e=a==null?target.item:Endpoint.block(a.worldKey,a.dimension,a.x,a.y,a.z,GenericInventoryPort.ADAPTER,1,0,a.side);
            if(e.doubleChestAxis!=0){
                Endpoint second=Endpoint.inventory(e.worldKey,e.dimension,e.x+(e.doubleChestAxis==1?1:0),e.y,
                        e.z+(e.doubleChestAxis==2?1:0),27,0,-1);
                Finding other=at(target,second);
                if(other!=null){return other;}
            }
            return at(target,e);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            return Finding.unknown("无法核实端口权限或布局");
        }
    }

    private Finding at(Target target,Endpoint e)throws ReflectiveOperationException {
        Finding unavailable=unavailable(e);
        if(unavailable!=null){return unavailable;}
        Object block=position(e,"getBlock","func_147439_a");
        if(block==null){return Finding.unknown("方块尚未就绪");}
        boolean air=api.air(block);
        Object metadata=air?null:position(e,"getBlockMetadata","func_72805_g");
        Object tile=null;
        Finding result;
        if(air){result=Finding.invalid("原位置是空气，方块已拆除");}
        else if(!Boolean.TRUE.equals(block.getClass().getMethod("hasTileEntity",int.class).invoke(block,metadata))){
            result=target.kind==Kind.CRAFT&&api.crafting(block,world,e)?null:Finding.invalid("原位置已换成不适用的方块");
        }else{
            if(!loaded(e)){return Finding.unknown("区块未加载");}
            tile=api.tile(world,e);
            if(tile==null){return Finding.unknown("方块实体尚未就绪");}
            result=layout(target,e,tile,block);
        }
        if(unavailable(e)!=null||position(e,"getBlock","func_147439_a")!=block
                ||!air&&!metadata.equals(position(e,"getBlockMetadata","func_72805_g"))
                ||tile!=null&&(!loaded(e)||api.tile(world,e)!=tile||Boolean.TRUE.equals(field(tile,"tileEntityInvalid","field_145846_f")))){
            return Finding.unknown("检查期间方块或权限变化");
        }
        return result;
    }

    private Finding layout(Target target,Endpoint e,Object tile,Object block)throws ReflectiveOperationException {
        if(Boolean.TRUE.equals(field(tile,"tileEntityInvalid","field_145846_f"))){return Finding.unknown("方块实体正在更新");}
        boolean inventory=api.type("net.minecraft.inventory.IInventory").isInstance(tile);
        boolean gt=api.type("gregtech.api.interfaces.tileentity.IGregTechTileEntity").isInstance(tile);
        if(!gt&&target.kind==Kind.CRAFT&&api.crafting(block,world,e)){
            return "tconstruct.tools.logic.CraftingStationLogic".equals(tile.getClass().getName())
                    &&Integer.valueOf(10).equals(call(tile,"getSizeInventory","func_70302_i_"))?null:Finding.invalid("合成站九宫格布局已改变");
        }
        if(!inventory){
            if(gt){return Finding.unknown("无法核实 GT 端口权限");}
            if(target.fluid==null){return Finding.invalid("该方块已无物品接口");}
            return api.type("net.minecraftforge.fluids.IFluidHandler").isInstance(tile)
                    ?Finding.unknown("流体端口的原生权限须另行核实"):Finding.invalid("该方块已无流体接口");
        }
        Endpoint station=GenericInventoryPort.endpoint(e)?e:Endpoint.block(e.worldKey,e.dimension,e.x,e.y,e.z,
                GenericInventoryPort.ADAPTER,1,0,e.side);
        Object resolved=api.station(player,station);
        if(e.doubleChestAxis==0&&resolved!=tile){return Finding.unknown("端口正在变化");}
        Object meta=null;
        if(gt){
            meta=call(tile,"getMetaTileEntity");
            if(meta==null||call(meta,"getBaseMetaTileEntity")!=tile){return Finding.unknown("GT 端口尚未就绪");}
        }
        Finding result=check(target,e,resolved,meta);
        if(!loaded(e)||api.tile(world,e)!=tile||api.station(player,station)!=resolved){return Finding.unknown("检查期间端口或权限变化");}
        if(meta!=null&&call(tile,"getMetaTileEntity")!=meta){return Finding.unknown("GT 端口正在变化");}
        return result;
    }

    private Finding check(Target target,Endpoint e,Object inventory,Object meta)throws ReflectiveOperationException {
        if(target.kind==Kind.CRAFT){return Finding.invalid("该方块不支持普通 3×3 合成");}
        // GT 5.09.54.275 的这两个确切实现无条件拒绝投入。子类可能覆写，输入仓也可能允许抽取。
        if(meta!=null&&(target.kind==Kind.ITEM_INPUT&&meta.getClass()==api.type(GT+"MTEHatchOutputBus")
                ||target.kind==Kind.FLUID_INPUT&&meta.getClass()==api.type(GT+"MTEHatchOutput"))){
            return Finding.invalid("原位置已换成不允许投入的 GT 输出端口");
        }
        if(target.fluid!=null){
            return api.type("net.minecraftforge.fluids.IFluidHandler").isInstance(inventory)?null:Finding.invalid("该方块已无流体接口");
        }
        if(target.kind==Kind.SET_CIRCUIT){
            if(meta==null||!api.type("gregtech.api.interfaces.IConfigurationCircuitSupport").isInstance(meta)
                    ||!Boolean.TRUE.equals(call(meta,"allowSelectCircuit"))){return Finding.invalid("该方块不支持虚拟编程电路");}
            int count=(Integer)call(call(meta,"getInventoryHandler"),"getSlots"),slot=(Integer)call(meta,"getCircuitSlot");
            return count>4096||slot<0||slot>=count?Finding.invalid("虚拟电路槽已失效"):null;
        }
        int count=(Integer)call(inventory,"getSizeInventory","func_70302_i_");
        if(count<0||count>4096){return Finding.unknown("无法核实库存槽数");}
        if(e.inventorySlots>0&&e.inventorySlots!=count){return Finding.invalid("库存槽数已从 "+e.inventorySlots+" 变为 "+count);}
        if(e.slot>=count){return Finding.invalid("原绑定槽已不存在");}
        if(target.catalyst){
            if(meta==null||!api.type(GT+"MTEBasicMachine").isInstance(meta)){return Finding.invalid("该方块没有可绑定的 GT 模具槽");}
            NativeCatalystSlot.InputLayout layout=api.layout(inventory);
            if(layout.meta!=meta||layout.count!=count){return Finding.unknown("模具槽布局正在变化");}
            if(e.slot<layout.first||e.slot>=layout.end){return Finding.invalid("原模具槽已不是机器输入槽");}
            return null;
        }
        if(api.type("net.minecraft.inventory.ISidedInventory").isInstance(inventory)){
            if(e.side<0){return Finding.invalid("当前库存需要访问面，原节点未绑定访问面");}
            // 执行器允许机器在同一物理槽上自动选面。复用有权限、去除虚拟槽并二次核实的原生槽表。
            Map<Integer,List<Integer>> sides=api.sides(e.inventorySlot(count,0,e.side));
            for(List<Integer> slots:sides.values()){if(slots.contains(e.slot)){return null;}}
            if(meta!=null&&api.type("gregtech.api.interfaces.IConfigurationCircuitSupport").isInstance(meta)
                    &&Boolean.TRUE.equals(call(meta,"allowSelectCircuit"))&&Integer.valueOf(e.slot).equals(call(meta,"getCircuitSlot"))){
                return Finding.invalid("原物品槽已变为虚拟电路槽");
            }
            if(meta!=null&&excludedSlot(meta,e.slot)){return Finding.invalid("原槽位已不属于可用的物品槽");}
            return Finding.unknown("当前未核实到允许访问此槽的面");
        }
        return null;
    }

    private boolean excludedSlot(Object meta,int slot)throws ReflectiveOperationException {
        // GT 5.09.54.275 的槽表还受覆盖板影响。仅原生实现中独立于覆盖板的槽位排除可判失效。
        Method slots=NativeUi.method(meta.getClass(),new Class<?>[]{int.class},"getAccessibleSlotsFromSide","func_94128_d");
        if(slots.getDeclaringClass()!=api.type("gregtech.api.metatileentity.CommonMetaTileEntity")){return false;}
        Method valid=meta.getClass().getMethod("isValidSlot",int.class);
        Class<?> owner=valid.getDeclaringClass();
        return (owner==api.type(GT+"MTEBasicMachine")||owner==api.type(GT+"MTEHatchInputBus"))
                &&Boolean.FALSE.equals(valid.invoke(meta,slot));
    }

    private Finding unavailable(Endpoint e)throws ReflectiveOperationException {
        if(e.playerUuid!=null||!worldKey.equals(e.worldKey)||field(player,"worldObj","field_70170_p")!=world
                ||!Integer.valueOf(e.dimension).equals(field(player,"dimension","field_71093_bK"))
                ||!Boolean.FALSE.equals(field(world,"isRemote","field_72995_K"))){
            return Finding.unknown("当前世界或维度无法核实");
        }
        if(!loaded(e)){return Finding.unknown("区块未加载");}
        return api.allowed(world,player,e)?null:Finding.unknown("无权限检查此位置");
    }
    private boolean loaded(Endpoint e)throws ReflectiveOperationException {
        return e.y>=0&&e.y<=255&&Math.abs((long)e.x)<=29999984&&Math.abs((long)e.z)<=29999984
                &&Boolean.TRUE.equals(position(e,"blockExists","func_72899_e"));
    }
    private Object position(Endpoint e,String... names)throws ReflectiveOperationException {
        return NativeUi.method(world.getClass(),XYZ,names).invoke(world,e.x,e.y,e.z);
    }
    private static Object field(Object object,String... names)throws ReflectiveOperationException {
        return NativeUi.field(object.getClass(),names).get(object);
    }
    private static Object call(Object object,String... names)throws ReflectiveOperationException {
        return NativeUi.method(object.getClass(),new Class<?>[0],names).invoke(object);
    }
}
