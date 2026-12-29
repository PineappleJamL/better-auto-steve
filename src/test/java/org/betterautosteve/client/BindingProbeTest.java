package org.betterautosteve.client;

import org.betterautosteve.client.BindingScan.Finding;
import org.betterautosteve.client.BindingScan.Target;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 只给探针暴露方块、身份和布局，读取物品、流体、机器运行状态均会失败。 */
public final class BindingProbeTest {
    private static int checks;
    private static void check(boolean ok){if(!ok){throw new AssertionError("检查 "+(checks+1));}checks++;}
    private static final Endpoint ITEM=Endpoint.inventory("w",0,1,64,2,8,6,-1);
    private static Target item(Kind kind){return new Target(kind,ITEM,null,kind==Kind.BIND_CATALYST);}
    private static Target sided(Kind kind){return new Target(kind,ITEM.inventorySlot(8,6,2),null,false);}
    private static Target fluid(Kind kind){return new Target(kind,null,new Address("w",0,1,64,2,3),false);}
    public static final class Player {
        public World worldObj;public int dimension;
        Player(World world){worldObj=world;}
    }
    public static final class World {
        public boolean isRemote;
        boolean loaded=true;int reads,metadata;
        final Block air=new Block(),bench=new Block();
        Block block=new Block();Object tile=new Tile();
        public boolean blockExists(int x,int y,int z){return loaded&&x==1&&y==64&&z==2;}
        public Block getBlock(int x,int y,int z){reads++;return block;}
        public int getBlockMetadata(int x,int y,int z){return metadata;}
    }
    public static final class Position {
        final int x,y,z;
        public Position(int x,int y,int z){this.x=x;this.y=y;this.z=z;}
        @Override public int hashCode(){return x+16*(z+16*y);}
        @Override public boolean equals(Object other){return other instanceof Position&&other.hashCode()==hashCode();}
    }
    public static final class MappedWorld {
        public final Map<Position,Object> field_150816_i=Collections.singletonMap(new Position(15,64,2),this);
        public MappedWorld func_72938_d(int x,int z){check(x==-17&&z==34);return this;}
        public Object getTileEntity(int x,int y,int z){throw new AssertionError("不能触发缺失实体的创建");}
    }
    public static final class Block {
        boolean machine=true;
        public boolean hasTileEntity(int meta){return machine;}
    }
    public static class NoPort {
        public boolean tileEntityInvalid;
    }
    public static final class Tile extends NoPort {
        int count=8;Meta meta=new Meta(this);
        public int getSizeInventory(){return count;}
        public Meta getMetaTileEntity(){return meta;}
        public Object getStackInSlot(int slot){throw new AssertionError("不能读取库存");}
    }
    public static class Meta {
        final Tile tile;boolean selectable=true;int circuit=4;
        boolean physical=true;
        Meta(Tile tile){this.tile=tile;}
        public Tile getBaseMetaTileEntity(){return tile;}
        public boolean allowSelectCircuit(){return selectable;}
        public Meta getInventoryHandler(){return this;}
        public int getSlots(){return 8;}
        public int getCircuitSlot(){return circuit;}
        public boolean isValidSlot(int slot){return physical;}
        public int[] func_94128_d(int side){throw new AssertionError("不能直接绕过端口权限读取槽表");}
    }
    public static final class OutputBus extends Meta {OutputBus(Tile tile){super(tile);}}
    public static final class InputBus extends Meta {InputBus(Tile tile){super(tile);}}
    public static final class OutputHatch extends Meta {OutputHatch(Tile tile){super(tile);}}
    public static final class InputHatch extends Meta {InputHatch(Tile tile){super(tile);}}
    public static final class Custom extends Meta {
        Custom(Tile tile){super(tile);}
        @Override public boolean isValidSlot(int slot){return false;}
    }
    private static final class Fixture extends BindingProbe.Access {
        final World world=new World();
        final Player player=new Player(world);
        final BindingProbe probe=new BindingProbe(player,world,"w",this);
        boolean allowed=true,privateAccess,swap,revoke,changeMeta;
        boolean sided,fluid=true;
        int tileReads,face=2,sideReads;
        @Override Class<?> type(String name)throws ClassNotFoundException {
            switch(name.substring(name.lastIndexOf('.')+1)){
                case "IGregTechTileEntity":case "IInventory":return Tile.class;
                case "IFluidHandler":return fluid?Tile.class:Void.class;
                case "ISidedInventory":return sided?Tile.class:Void.class;
                case "IConfigurationCircuitSupport":case "MTEBasicMachine":case "CommonMetaTileEntity":return Meta.class;
                case "MTEHatchOutputBus":return OutputBus.class;
                case "MTEHatchInputBus":return InputBus.class;
                case "MTEHatchInput":return InputHatch.class;
                case "MTEHatchOutput":return OutputHatch.class;
                case "MTEHatchMultiInput":return Void.class;
                default:throw new ClassNotFoundException(name);
            }
        }
        @Override boolean allowed(Object w,Object p,Endpoint e){return allowed;}
        @Override boolean air(Object block){return block==world.air;}
        @Override boolean crafting(Object block,Object w,Endpoint e){return block==world.bench;}
        @Override Object tile(Object w,Endpoint e){tileReads++;return world.tile;}
        @Override Object station(Object p,Endpoint e)throws ReflectiveOperationException {
            if(privateAccess){throw new ReflectiveOperationException("拒绝读取");}
            Object before=world.tile;
            if(swap){world.tile=new Tile();}
            if(revoke){privateAccess=true;}
            if(changeMeta){world.metadata++;}
            return before;
        }
        @Override NativeCatalystSlot.InputLayout layout(Object tile){
            return new NativeCatalystSlot.InputLayout(((Tile)tile).meta,5,7,8);
        }
        @Override Map<Integer,List<Integer>> sides(Endpoint anchor){
            if(privateAccess||anchor.slot!=0||anchor.side!=2){throw new AssertionError("未先核实权限或绑定面");}
            sideReads++;
            return face<0?Collections.emptyMap():Collections.singletonMap(face,Collections.singletonList(6));
        }
        void unknown(Target target)throws Exception {Finding f=probe.inspect(target);check(f!=null&&f.unknown);}
        void invalid(Target target)throws Exception {Finding f=probe.inspect(target);check(f!=null&&!f.unknown&&!f.reason.isEmpty());}
        void ok(Target target)throws Exception {check(probe.inspect(target)==null);}
    }
    public static void main(String[] args)throws Exception {
        MappedWorld mapped=new MappedWorld();
        BindingProbe.Access nativeAccess=new BindingProbe.Access(){
            @Override Class<?> type(String name){check("net.minecraft.world.ChunkPosition".equals(name));return Position.class;}
        };
        check(nativeAccess.tile(mapped,Endpoint.inventory("w",0,-17,64,34,8,6,-1))==mapped);
        Fixture f=new Fixture();World w=f.world;Tile tile=(Tile)w.tile;
        Target in=item(Kind.ITEM_INPUT),out=item(Kind.ITEM_OUTPUT),craft=item(Kind.CRAFT);
        w.loaded=false;f.unknown(in);w.loaded=true;
        f.allowed=false;f.unknown(in);f.allowed=true;
        f.player.dimension=1;f.unknown(in);f.player.dimension=0;
        w.isRemote=true;f.unknown(in);w.isRemote=false;
        check(w.reads==0&&f.tileReads==0);
        Block machine=w.block;w.block=w.air;f.invalid(in);f.invalid(fluid(Kind.FLUID_OUTPUT));check(f.tileReads==0);
        w.block=w.bench;w.block.machine=false;f.ok(craft);f.invalid(out);check(f.tileReads==0);
        w.block=machine;f.invalid(craft);w.tile=null;f.unknown(in);w.tile=tile;
        tile.tileEntityInvalid=true;f.unknown(out);tile.tileEntityInvalid=false;
        f.privateAccess=true;tile.count=7;f.unknown(in);f.unknown(craft);
        f.fluid=false;f.unknown(fluid(Kind.FLUID_INPUT));f.fluid=true;f.privateAccess=false;
        f.invalid(in);tile.count=8;f.ok(in);f.ok(out);
        f.ok(fluid(Kind.FLUID_INPUT));f.ok(fluid(Kind.FLUID_OUTPUT));
        f.ok(item(Kind.BIND_CATALYST));
        f.invalid(new Target(Kind.BIND_CATALYST,Endpoint.inventory("w",0,1,64,2,8,7,-1),null,true));
        Target circuit=new Target(Kind.SET_CIRCUIT,Endpoint.block("w",0,1,64,2,"gt-virtual-circuit",1,0,-1),null,false);
        f.ok(circuit);tile.meta.selectable=false;f.invalid(circuit);tile.meta.selectable=true;
        tile.meta.circuit=8;f.invalid(circuit);tile.meta=new OutputBus(tile);
        f.invalid(in);f.ok(out);
        tile.meta=new OutputHatch(tile);f.invalid(fluid(Kind.FLUID_INPUT));f.ok(fluid(Kind.FLUID_OUTPUT));
        tile.meta=new InputHatch(tile);f.ok(fluid(Kind.FLUID_OUTPUT));
        tile.meta=new InputBus(tile);f.ok(out);
        f.sided=true;f.invalid(in);f.invalid(out);
        f.privateAccess=true;f.unknown(sided(Kind.ITEM_INPUT));check(f.sideReads==0);f.privateAccess=false;
        f.ok(sided(Kind.ITEM_INPUT));f.face=5;f.ok(sided(Kind.ITEM_OUTPUT));
        f.face=-1;f.unknown(sided(Kind.ITEM_INPUT));f.unknown(sided(Kind.ITEM_OUTPUT));
        tile.meta.circuit=6;f.invalid(sided(Kind.ITEM_INPUT));tile.meta.circuit=4;
        tile.meta.physical=false;f.invalid(sided(Kind.ITEM_OUTPUT));tile.meta=new Custom(tile);f.unknown(sided(Kind.ITEM_OUTPUT));
        tile.meta=new Meta(tile);
        f.ok(item(Kind.BIND_CATALYST));f.sided=false;
        tile.meta=null;f.unknown(in);tile.meta=new Meta(tile);
        NoPort noPort=new NoPort();w.tile=noPort;f.invalid(out);f.invalid(fluid(Kind.FLUID_OUTPUT));
        noPort.tileEntityInvalid=true;f.unknown(out);
        w.tile=tile;tile.count=5;f.revoke=true;f.unknown(in);f.revoke=false;f.privateAccess=false;
        f.changeMeta=true;f.unknown(in);f.changeMeta=false;
        f.swap=true;f.unknown(in);
        System.out.println("BindingProbeTest passed: "+checks);
    }
}
