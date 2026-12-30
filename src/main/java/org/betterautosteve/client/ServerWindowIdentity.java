package org.betterautosteve.client;

import org.betterautosteve.inventory.VanillaDoubleChest;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 专服仅使用物理容器和同步对象，不能加载 Minecraft 客户端界面。 */
public final class ServerWindowIdentity {
    private ServerWindowIdentity(){}
    public static boolean matches(Object container,Object bag,Object world,Object tile,int x,int y,int z)
            throws ReflectiveOperationException {
        if(container==null||bag==null||tile==null||tile==bag){return false;}
        if("net.minecraft.inventory.ContainerChest".equals(container.getClass().getName())){
            Object owner;
            try{owner=container.getClass().getMethod("getLowerChestInventory").invoke(container);}
            catch(NoSuchMethodException absent){owner=container.getClass().getMethod("func_85151_d").invoke(container);}
            VanillaDoubleChest pair=VanillaDoubleChest.find(world,tile,Endpoint.inventory("visit",0,x,y,z,27,0,-1));
            if(pair==null){return owner==tile;}
            if(owner==null||!"net.minecraft.inventory.InventoryLargeChest".equals(owner.getClass().getName())){return false;}
            return half(owner,"upperChest","field_70477_b")==pair.first&&half(owner,"lowerChest","field_70478_c")==pair.second;
        }
        try{return GenericNativeConfigurationSlots.captureServer(container,bag,tile).machineSlotCount>0;}
        catch(ReflectiveOperationException noItems){
            return NativeFluidSlot.owner(container,tile,true)!=null||NativeFluidSlot.owner(container,tile,false)!=null;
        }
    }
    private static Object half(Object owner,String name,String alias)throws ReflectiveOperationException {
        java.lang.reflect.Field field;
        try{field=owner.getClass().getDeclaredField(name);}
        catch(NoSuchFieldException missing){field=owner.getClass().getDeclaredField(alias);}
        field.setAccessible(true);return field.get(owner);
    }
}
