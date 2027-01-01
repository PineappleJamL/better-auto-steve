package org.betterautosteve.inventory;

/** 初次只读检查确认已失去原接口。是否可以跳过，由本轮仓储用途决定。 */
public final class InvalidStorageException extends ReflectiveOperationException {
    private static final long serialVersionUID=1L;
    public InvalidStorageException(String message){super(message);}

    /** 方块实体为 null 也可能只是暂未就绪。只认可已加载且稳定的无实体方块。 */
    public static boolean noTileExpected(Object world,int x,int y,int z)throws ReflectiveOperationException {
        Class<?>[] types={int.class,int.class,int.class};
        Object[] args={x,y,z};
        if(!Boolean.TRUE.equals(GenericInventoryPort.call(world,types,args,"blockExists","func_72899_e"))){return false;}
        Object block=GenericInventoryPort.call(world,types,args,"getBlock","func_147439_a");
        if(block==null){return false;}
        Object meta=GenericInventoryPort.call(world,types,args,"getBlockMetadata","func_72805_g");
        return Boolean.FALSE.equals(GenericInventoryPort.call(block,new Class<?>[]{int.class},new Object[]{meta},"hasTileEntity"))
                &&Boolean.TRUE.equals(GenericInventoryPort.call(world,types,args,"blockExists","func_72899_e"))
                &&block==GenericInventoryPort.call(world,types,args,"getBlock","func_147439_a")
                &&meta.equals(GenericInventoryPort.call(world,types,args,"getBlockMetadata","func_72805_g"))
                &&GenericInventoryPort.call(world,types,args,"getTileEntity","func_147438_o")==null;
    }
}
