package org.betterautosteve.inventory;

import static org.betterautosteve.inventory.GenericFluidPort.call;
import static org.betterautosteve.inventory.GenericFluidPort.field;

/** 将纯储罐的已加载外壳与流体处理器真正读写的原生储液对象一并固定。 */
final class NativeFluidStorage {
    private static final String ENDER="codechicken.enderstorage.storage.liquid.TileEnderTank";
    private static final String DRUM="com.rwtema.extrautils.tileentity.TileEntityDrum";
    private static final String BC="buildcraft.factory.TileTank";
    private static final String RESERVOIR="crazypants.enderio.machine.reservoir.TileReservoir";
    private static final Class<?>[] COORDS={int.class,int.class,int.class};
    private NativeFluidStorage(){}

    static boolean supports(Object tile){
        String type=tile.getClass().getName();
        return ENDER.equals(type)||DRUM.equals(type)||BC.equals(type)||RESERVOIR.equals(type);
    }
    static boolean networkBacked(Object tile){return ENDER.equals(tile.getClass().getName());}

    static boolean allowed(Object world,Object player,Class<?> playerType,GenericFluidPort.Address a)throws ReflectiveOperationException {
        return NativeBlockAccess.allowed(world,player,playerType,a.x,a.y,a.z);
    }

    static boolean permitsSide(Object tile,int side,boolean fill)throws ReflectiveOperationException {
        String type=tile.getClass().getName();
        // Drum.canDrain 总返回 true，实际 drain 还检查 sided；Reservoir 多方块注液会碰隐藏的再生罐。
        if(DRUM.equals(type)){return !Boolean.TRUE.equals(field(tile,"sided"))||side<=1;}
        return !fill||!RESERVOIR.equals(type)||field(tile,"multiblock")==null;
    }

    static Object backing(Object tile,Object world,GenericFluidPort.Address a)throws ReflectiveOperationException {
        switch(tile.getClass().getName()){
            case "gregtech.api.metatileentity.BaseMetaTileEntity":
                // GT 可以在同一方块壳内更换机器模块；事务必须绑定实际负责储液的模块。
                return required(call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity"));
            case ENDER:
                Object storage=field(tile,"storage");Object owner=field(tile,"owner");
                if(storage==null||!(owner instanceof String)||!owner.equals(field(storage,"owner"))
                        ||!field(tile,"freq").equals(field(storage,"freq"))){
                    throw new ReflectiveOperationException("末影储罐的频道与实际储液位置不一致");
                }
                // owner 是频道命名空间；发行实现通过所选罐的同一 storage 对象访问该频道。
                return required(field(storage,"tank"));
            case DRUM:
                return required(field(tile,"tank"));
            case BC:
                // 叠罐从底罐抽取，getTankInfo 却合并整列。在可核对真实端点的独立罐上执行。
                if(neighbourTank(tile,world,a,-1)||neighbourTank(tile,world,a,1)){
                    throw new ReflectiveOperationException("当前连接的 BuildCraft 叠罐通过底罐转移，请选择独立储罐");
                }
                return required(field(tile,"tank"));
            case RESERVOIR:
                if(field(tile,"multiblock")!=null&&!Boolean.TRUE.equals(call(tile,new Class<?>[0],new Object[0],"isMaster"))){
                    throw new ReflectiveOperationException("此蓄水池方块把抽液转交主罐，请选择蓄水池主罐");
                }
                return required(field(tile,"tank"));
            default:
                return tile;
        }
    }

    private static boolean neighbourTank(Object tile,Object world,GenericFluidPort.Address a,int offset)throws ReflectiveOperationException {
        int y=a.y+offset;
        if(y<0||y>255){return false;}
        Object[] xyz={a.x,y,a.z};
        if(!Boolean.TRUE.equals(call(world,COORDS,xyz,"blockExists","func_72899_e"))){throw new ReflectiveOperationException("储罐上下邻域未加载");}
        return tile.getClass().isInstance(call(world,COORDS,xyz,"getTileEntity","func_147438_o"));
    }
    private static Object required(Object storage)throws ReflectiveOperationException {
        if(storage==null){throw new ReflectiveOperationException("原生储液对象尚未建立");}
        return storage;
    }
}
