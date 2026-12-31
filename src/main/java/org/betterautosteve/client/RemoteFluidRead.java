package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Observation;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.task.RemoteMachineRoute;

/** 双端配置在服务端关闭原生窗口、重验目标后复用单人流体接口。 */
final class RemoteFluidRead {
    private RemoteFluidRead(){}

    static Observation capture(Object player,Request request)throws ReflectiveOperationException {
        return capture(new GenericFluidPort(player,request.worldKey),request);
    }

    static Observation capture(GenericFluidPort port,Request request)throws ReflectiveOperationException {
        Address anchor=address(request,request.side<0?0:request.side);
        Observation observed=request.automaticFluid?request.readAutomaticFluid(port,anchor)
                :port.capture(anchor,request.checkedFluidIdentity,request.fillDirection);
        requireTank(observed);
        return observed;
    }

    private static Address address(Request request,int side){
        if(request.kind!=ConfigurationRead.Kind.FLUID||request.checkedFluidIdentity==null
                ||!request.automaticFluid&&request.side!=side){
            throw new IllegalArgumentException("流体配置请求缺少身份或访问面不符");
        }
        return new Address(request.worldKey,request.dimension,request.x,request.y,request.z,side);
    }

    private static Tank requireTank(Observation observed){
        if(!Boolean.TRUE.equals(observed.directionAllowed)||observed.fillDirection==null||observed.checkedFluidIdentity==null){
            throw new IllegalStateException("原生液格不允许所选操作");
        }
        SerialRecipeCapacity.tankCapacity(observed);
        return observed.tanks.get(observed.directedTank);
    }

    static void write(ByteBuf out,Observation observed){
        Tank tank=requireTank(observed);
        out.writeByte(observed.address.side).writeBoolean(observed.fillDirection).writeBoolean(observed.partialOutput)
                .writeInt(tank.capacityMb).writeInt(tank.amountMb);
        RemoteMachineRoute.text(out,tank.identity==null?"":tank.identity);
    }

    // 外层会话和请求号已匹配，位置与所核流体取自同一份待确认请求。
    static Observation read(ByteBuf in,Request request){
        Address at=address(request,in.readUnsignedByte());
        int direction=in.readUnsignedByte(),partial=in.readUnsignedByte();
        if(direction!=(request.fillDirection?1:0)||partial>1){
            throw new IllegalArgumentException("流体配置回执方向不符");
        }
        int capacity=in.readInt(),amount=in.readInt();
        String contents=RemoteMachineRoute.text(in);
        return GenericFluidPort.confirmedConfigurationTank(at,request.checkedFluidIdentity,request.fillDirection,partial==1,
                contents.isEmpty()?null:contents,amount,capacity);
    }
}
