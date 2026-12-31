package org.betterautosteve.client;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import org.betterautosteve.inventory.WorkbenchAdapter;

/** 仅请求打开已核验的原生界面，不发送手持物品使用或搬运指令。 */
public final class RemoteOpening {
    static final int BENCH=1,GT=2,CHEST=3,FURNACE=4,INVENTORY=5;
    private RemoteOpening(){}

    static int kind(Object world,Object block,Object tile,int x,int y,int z)throws ReflectiveOperationException {
        if(WorkbenchAdapter.isCraftingBlock(block,world,x,y,z)){return BENCH;}
        if(tile==null){return 0;}
        String name=tile.getClass().getName();
        if("net.minecraft.tileentity.TileEntityChest".equals(name)
                &&"net.minecraft.block.BlockChest".equals(block.getClass().getName())){return CHEST;}
        if("net.minecraft.tileentity.TileEntityFurnace".equals(name)
                &&"net.minecraft.block.BlockFurnace".equals(block.getClass().getName())){return FURNACE;}
        if(Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity").isInstance(tile)){return GT;}
        // 仅复用单人已核实的开窗入口。不能仅凭 IInventory 推断右键没有其它副作用。
        boolean modular=Class.forName("com.gtnewhorizons.modularui.api.screen.ITileWithModularUI").isInstance(tile);
        return inventoryKind(modular,modular?null:NativeConfigurationWindow.activationMethod(block).getDeclaringClass().getName());
    }

    static int inventoryKind(boolean modular,String activationOwner){
        return modular||NativeConfigurationWindow.knownWindowActivation(activationOwner)?INVENTORY:0;
    }

    public static final class Request implements IMessage {
        public long session,id;
        public int dimension,x,y,z,kind;
        boolean task;
        Reply reply;
        public Request(){}
        Request(int dimension,int x,int y,int z,int kind){
            this(dimension,x,y,z,kind,false);
        }
        Request(int dimension,int x,int y,int z,int kind,boolean task){
            this.dimension=dimension;this.x=x;this.y=y;this.z=z;this.kind=kind;this.task=task;
        }
        boolean valid(){
            return id>0&&(!task||kind==BENCH||kind==GT)&&kind>=BENCH&&kind<=INVENTORY&&y>=0&&y<=255
                    &&Math.abs((long)x)<=29999984&&Math.abs((long)z)<=29999984;
        }
        @Override public void toBytes(ByteBuf b){
            b.writeLong(session).writeLong(id).writeInt(dimension).writeInt(x).writeInt(y).writeInt(z).writeByte(kind).writeBoolean(task);
        }
        @Override public void fromBytes(ByteBuf b){
            session=b.readLong();id=b.readLong();dimension=b.readInt();x=b.readInt();y=b.readInt();z=b.readInt();kind=b.readByte();
            byte mode=b.readByte();task=mode==1;if(mode!=0&&!task){kind=0;}
        }
    }

    public static final class Reply implements IMessage {
        long session,id;
        int window;
        public Reply(){}
        Reply(Request request,int window){session=request.session;id=request.id;this.window=window;}
        boolean matches(Request request){return request.session==session&&request.id==id&&request.reply==null;}
        @Override public void toBytes(ByteBuf b){b.writeLong(session).writeLong(id).writeInt(window);}
        @Override public void fromBytes(ByteBuf b){session=b.readLong();id=b.readLong();window=b.readInt();}
    }

    public static Reply handle(Object player,Object world,Request request){
        try{
            if(request.valid()){return new Reply(request,NativeConfigurationWindow.openRemote(player,world,request));}
        }catch(Exception|LinkageError denied){/* 已尝试开窗时也不允许再次调用或补发右键。 */}
        return new Reply(request,0);
    }
}
