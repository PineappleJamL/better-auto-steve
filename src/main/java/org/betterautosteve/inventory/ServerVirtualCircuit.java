package org.betterautosteve.inventory;

import java.nio.file.Paths;
import java.util.UUID;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 仅在服务端线程、通过本轮机器归属和 Forge 交互许可后执行。 */
public final class ServerVirtualCircuit {
    private ServerVirtualCircuit(){}

    public static UUID playerId(Object player)throws ReflectiveOperationException{
        return (UUID)GenericInventoryPort.call(player,new Class<?>[0],new Object[0],"getUniqueID","func_110124_au");
    }
    public static boolean loaded(Object world,int x,int y,int z)throws ReflectiveOperationException{
        return Boolean.TRUE.equals(GenericInventoryPort.call(world,new Class<?>[]{int.class,int.class,int.class},
                new Object[]{x,y,z},"blockExists","func_72899_e"));
    }
    public static void checkOwner(Object world,Object player,int x,int y,int z)throws ReflectiveOperationException{
        Class<?>[] xyz={int.class,int.class,int.class};Object[] pos={x,y,z};
        if(!Boolean.TRUE.equals(GenericInventoryPort.call(world,xyz,pos,"blockExists","func_72899_e"))){
            throw new IllegalStateException("机器区块未加载");
        }
        Object tile=GenericInventoryPort.call(world,xyz,pos,"getTileEntity","func_147438_o");
        if(tile==null){throw new IllegalStateException("机器端口已移除");}
        if(Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,tile.getClass().getClassLoader()).isInstance(tile)){
            GenericInventoryPort.requireRemoteGtOwner(tile,player,playerId(player));
        }
    }
    public static void set(Object player,Endpoint point,int setting)throws Exception{
        if(!InteractionReach.canReach(player,point.x,point.y,point.z)){throw new IllegalStateException("编程电路不在实际触及范围");}
        String owner=playerId(player).toString();
        Endpoint anchor=Endpoint.player(point.worldKey,point.dimension,owner,NearbyInventoryAdapter.BACKPACK,1,0);
        GtVirtualCircuit adapter=new GtVirtualCircuit(player,point.worldKey);
        GtVirtualCircuit.Request request=adapter.prepare(point,setting);
        if(!request.changesSetting()){return;}
        ServerFluidTransfer.Journal journal=new ServerFluidTransfer.Journal(Paths.get("config","gtnhwalking","server-circuit",owner),
                anchor,UUID.randomUUID().toString(),request.toData());
        GtVirtualCircuit.Result result=adapter.execute(request,journal);
        journal.finish(result.evidence);
        if(!result.confirmed){throw new IllegalStateException("服务端编程电路回执未确认，禁止重发");}
    }
}
