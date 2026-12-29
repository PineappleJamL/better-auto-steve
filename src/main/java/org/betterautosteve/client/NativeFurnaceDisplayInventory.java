package org.betterautosteve.client;

/** 原版开窗包在客户端新建炉显示库存；双端槽映射认证前不能将其当作世界实体。 */
final class NativeFurnaceDisplayInventory {
    private NativeFurnaceDisplayInventory(){ }
    static Object resolve(Object gui,Object container,Object physical)throws ReflectiveOperationException {
        return resolve(gui,container,physical,Class.forName("net.minecraft.client.gui.inventory.GuiFurnace"),
                Class.forName("net.minecraft.inventory.ContainerFurnace"),Class.forName("net.minecraft.tileentity.TileEntityFurnace"));
    }
    static Object resolve(Object gui,Object container,Object physical,Class<?> guiType,Class<?> containerType,Class<?> furnaceType)throws ReflectiveOperationException {
        if(gui==null||gui.getClass()!=guiType){return physical;}
        if(container==null||container.getClass()!=containerType||physical==null||physical.getClass()!=furnaceType
                ||NativeContainerConfigurationClient.field(gui,"inventorySlots","field_147002_h")!=container){
            throw new ReflectiveOperationException("炉显示库存缺少精确原生窗口和世界实体证明");
        }
        Object displayed=NativeContainerConfigurationClient.field(container,"tileFurnace","field_75158_e");
        if(displayed==null||displayed.getClass()!=furnaceType
                ||NativeContainerConfigurationClient.field(gui,"tileFurnace","field_147086_v")!=displayed){
            throw new ReflectiveOperationException("炉GUI与原生容器没有同一显示库存");
        }
        return displayed;
    }
}
