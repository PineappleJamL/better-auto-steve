package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 以原版方块开窗方法返回的组合顺序核对两半，不从相邻容器猜测所有者。 */
public final class VanillaDoubleChest {
    public final Object inventory, first, second;
    public final Endpoint anchor;
    private VanillaDoubleChest(Object inventory,Object first,Object second,Endpoint anchor){
        this.inventory=inventory;this.first=first;this.second=second;this.anchor=anchor;
    }
    public boolean samePair(VanillaDoubleChest other){
        return other!=null&&first==other.first&&second==other.second&&anchor.doubleChestAxis==other.anchor.doubleChestAxis;
    }
    public static VanillaDoubleChest find(Object world,Object clicked,Endpoint at)throws ReflectiveOperationException{
        if(clicked==null||!"net.minecraft.tileentity.TileEntityChest".equals(clicked.getClass().getName())){return null;}
        // 原版会自行访问四邻；先核区块已经加载，避免开界面触发额外加载。
        loadedAround(world,at.x,at.y,at.z);
        Object block=position(world,at.x,at.y,at.z,"getBlock","func_147439_a");
        if(block==null||!"net.minecraft.block.BlockChest".equals(block.getClass().getName())){return null;}
        Object view=GenericInventoryPort.call(block,new Class<?>[]{Class.forName("net.minecraft.world.World",false,block.getClass().getClassLoader()),int.class,int.class,int.class},
                new Object[]{world,at.x,at.y,at.z},"func_149951_m");
        if(view==clicked){return null;}
        if(view==null||!"net.minecraft.inventory.InventoryLargeChest".equals(view.getClass().getName())){throw invalid();}
        Object first=GenericInventoryPort.field(view,"upperChest","field_70477_b"),second=GenericInventoryPort.field(view,"lowerChest","field_70478_c");
        if(first==null||second==null||first==second||clicked!=first&&clicked!=second||first.getClass()!=clicked.getClass()||second.getClass()!=clicked.getClass()){throw invalid();}
        int x=coord(first,"xCoord","field_145851_c"),z=coord(first,"zCoord","field_145849_e"),
                endX=coord(second,"xCoord","field_145851_c"),endZ=coord(second,"zCoord","field_145849_e");
        int axis=endX==(long)x+1&&endZ==z?1:endX==x&&endZ==(long)z+1?2:0;
        if(axis==0||coord(first,"yCoord","field_145848_d")!=at.y||coord(second,"yCoord","field_145848_d")!=at.y){throw invalid();}
        Endpoint anchor=Endpoint.doubleChest(at.worldKey,at.dimension,x,at.y,z,axis,0);
        if(!anchor.includesBlock(at.x,at.y,at.z)||position(world,x,at.y,z,"getTileEntity","func_147438_o")!=first
                ||position(world,endX,at.y,endZ,"getTileEntity","func_147438_o")!=second){throw invalid();}
        int otherX=clicked==first?endX:x,otherZ=clicked==first?endZ:z;
        loadedAround(world,otherX,at.y,otherZ);
        Object reverse=GenericInventoryPort.call(block,new Class<?>[]{Class.forName("net.minecraft.world.World",false,block.getClass().getClassLoader()),int.class,int.class,int.class},
                new Object[]{world,otherX,at.y,otherZ},"func_149951_m");
        if(reverse==null||reverse.getClass()!=view.getClass()||GenericInventoryPort.field(reverse,"upperChest","field_70477_b")!=first
                ||GenericInventoryPort.field(reverse,"lowerChest","field_70478_c")!=second){throw invalid();}
        return new VanillaDoubleChest(view,first,second,anchor);
    }
    public Endpoint half(boolean last){
        return Endpoint.inventory(anchor.worldKey,anchor.dimension,anchor.x+(last&&anchor.doubleChestAxis==1?1:0),anchor.y,
                anchor.z+(last&&anchor.doubleChestAxis==2?1:0),27,0,-1);
    }
    private static void loadedAround(Object world,int x,int y,int z)throws ReflectiveOperationException{
        for(int i=0;i<5;i++){
            int dx=i==1?-1:i==2?1:0,dz=i==3?-1:i==4?1:0;
            if(!Boolean.TRUE.equals(position(world,x+dx,y,z+dz,"blockExists","func_72899_e"))){throw invalid();}
        }
    }
    private static int coord(Object tile,String name,String alias)throws ReflectiveOperationException{
        return ((Number)GenericInventoryPort.field(tile,name,alias)).intValue();
    }
    private static Object position(Object world,int x,int y,int z,String...names)throws ReflectiveOperationException{
        return GenericInventoryPort.call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{x,y,z},names);
    }
    private static ReflectiveOperationException invalid(){return new ReflectiveOperationException("原版箱子被遮挡、邻区未加载或双箱连接已改变");}
}
