package org.betterautosteve.inventory;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.GenericFluidPort.Tank;

/** 投料前只能查看原绑定的实体输出格。异液须独立证明同格、同内容和实际抽取许可。 */
public final class OutputTankRead {
    private OutputTankRead(){}
    public static Tank read(Object player,Address at,String expected,boolean onSite,Object visited)throws ReflectiveOperationException {
        GenericFluidPort port=onSite?new GenericFluidPort(player,at.worldKey):
                GenericFluidPort.forServerStockRead(player,at.worldKey,visited);
        return read(port,at,expected);
    }
    static Tank read(GenericFluidPort port,Address at,String expected)throws ReflectiveOperationException {
        Observation bound=port.captureBindingCapacity(at,expected,false);
        if(bound.directedTank<0||bound.directedTank>=bound.tanks.size()){
            throw new ReflectiveOperationException("无法核实已绑定的实体输出罐，保留原液");
        }
        Tank tank=bound.tanks.get(bound.directedTank);
        if(tank.capacityMb<=0){throw new ReflectiveOperationException("输出罐容量无效");}
        if(tank.amountMb==0){return tank;}
        Observation live=ServerFluidTransfer.select(port,at,tank.identity,false);
        if(live==null||live.directedTank!=bound.directedTank||!Boolean.TRUE.equals(live.directionAllowed)
                ||!GenericFluidPort.sameOrdered(bound.tanks,live.tanks)){
            throw new ReflectiveOperationException("无法核实同一实体输出罐的抽取许可，保留原液");
        }
        return tank;
    }
    public static void verify(Object player,Address at,String identity,long amount,int capacity)throws ReflectiveOperationException {
        Tank tank=read(new GenericFluidPort(player,at.worldKey),at,identity);
        if(capacity!=tank.capacityMb||amount<1||amount>tank.amountMb||!identity.equals(tank.identity)){
            throw new ReflectiveOperationException("清理前实体输出罐身份、容量或余量已变化，保留原液");
        }
    }
}
