package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.task.CatalystRouteBindings.Binding;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Kind;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 用正式发行的字段、双向引用与 MCP 方法签名验证只读隔离，不接触玩家世界。 */
public final class MachineIsolationTest {
    private static final UUID ID=UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static int checks;
    private static void check(boolean ok){if(!ok){throw new AssertionError("检查 "+(checks+1));}checks++;}
    private static Endpoint slot(int x,int index){return Endpoint.inventory("w",0,x,64,9,8,index,-1);}
    private static Node input(int x){return new Node("item",Kind.ITEM_INPUT,"ore",1,slot(x,5),null);}
    private static Node fluid(int x){return new Node("fluid",Kind.FLUID_INPUT,"water",10,null,new Address("w",0,x,64,9,2));}
    private static Node circuit(int x){return new Node("circuit",Kind.SET_CIRCUIT,null,3,
            Endpoint.block("w",0,x,64,9,"gt-virtual-circuit",1,0,-1),null);}
    private static Node output(int x){return Node.collection("output",new SerialRoute.CollectionOutput(
            Collections.singletonList(new SerialRoute.Resource(false,"result",1)),Collections.singletonList(slot(x,7)),Collections.emptyList()));}
    private static Node output(int x,int index){return new Node("output",Kind.ITEM_OUTPUT,"result",1,slot(x,index),null);}
    private static Node outputFluid(int x,int side){return new Node("out-fluid",Kind.FLUID_OUTPUT,"steam",1,null,new Address("w",0,x,64,9,side));}
    public static final class World {
        public boolean isRemote;
        public final World provider=this;
        public int dimensionId;
        final Map<Integer,Object> tiles=new HashMap<>();
        int reads;
        public boolean blockExists(int x,int y,int z){return y==64&&z==9&&tiles.containsKey(x);}
        public Object getTileEntity(int x,int y,int z){reads++;return tiles.get(x);}
        <T extends Meta>T place(int x,T meta){meta.tile=new Tile(this,x,meta);tiles.put(x,meta.tile);return meta;}
        MachineIsolation.Result read(Node... nodes){return read(new SerialRoute("w",ID.toString(),0,Arrays.asList(nodes)));}
        MachineIsolation.Result read(SerialRoute route){return MachineIsolation.inspect(this,0,route.nodes,route,new Player(this),API,false);}
        MachineIsolation.Result ownership(Node... nodes){
            SerialRoute route=new SerialRoute("w",ID.toString(),0,Arrays.asList(nodes));
            return MachineIsolation.inspect(this,0,route.nodes,route,new Player(this),API,true);
        }
    }
    public static final class Player {
        public final World worldObj;public int dimension;
        Player(World w){worldObj=w;}
        public UUID getUniqueID(){return ID;}
    }
    public static final class Tile {
        public int xCoord,yCoord=64,zCoord=9;
        protected final World worldObj;final Meta meta; boolean active,locked;
        Tile(World world,int x,Meta meta){this.worldObj=world;xCoord=x;this.meta=meta;}
        public Meta getMetaTileEntity(){return meta;}
        public boolean canAccessData(){return true;}
        public boolean isActive(){return active;}
        public boolean privateAccess(){return locked;}
        public UUID getOwnerUuid(){return null;}
    }
    public static final class Circuit { }
    public static final class Stack {
        public int stackSize,number=3;
        public Object stackTagCompound,item=new Circuit();
        public Object getItem(){return item;}
        public int getItemDamage(){return number;}
    }
    public static class Meta {
        boolean selectable=true;
        public boolean allowSelectCircuit(){return selectable;}
        Tile tile;
        public Object[] mInventory=new Object[8];
        public Tile getBaseMetaTileEntity(){return tile;}
        public boolean isValid(){return true;}
        public boolean isAccessAllowed(Player player){return true;}
    }
    public static class Machine extends Meta {
        public int mProgresstime,mMaxProgresstime;
        public Object[] mOutputItems;
    }
    public static final class Single extends Machine {
        public Object mFluid,mOutputFluid;
        public boolean hasInputFluidSlot=true;
        public Object getFillableStack(){return mFluid;}
        public int getInputSlot(){return 5;}
        public int getOutputSlot(){return 7;}
        public int getSpecialSlotIndex(){return 3;}
        public int getCircuitSlot(){return 4;}
    }
    public static final class Control extends Machine {
        public boolean mMachine=true,mUpdated,mStructureChanged,mRunningOnLoad;
        public int mUpdate,mStartUpCheck=-1;
        public final List<Hatch> mElementalDataOrbHatches=new ArrayList<>(),mDataAccessHatches=new ArrayList<>(),
                mCryotheumHatches=new ArrayList<>(),mPyrotheumHatches=new ArrayList<>();
        public Object[] mOutputFluids;
        public final List<Hatch> mInputBusses=new ArrayList<>(),mInputHatches=new ArrayList<>(),
                mOutputBusses=new ArrayList<>(),mOutputHatches=new ArrayList<>(),mDualInputHatches=new ArrayList<>();
        private final List<Hatch> mSmartInputHatches=new ArrayList<>();
        Control(){mInventory=new Object[2];}
    }
    public static class Hatch extends Meta {
        protected final List<Control> watchers=new ArrayList<>();
        public Object mFluid;
        public Object getFillableStack(){return mFluid;}
    }
    public static final class Bus extends Hatch {public int getCircuitSlot(){return 7;}}
    public static class Tank extends Hatch {public int getInputSlot(){return 0;}}
    public static final class MultiTank extends Tank {public Object[] getStoredFluid(){return fluids;}Object[] fluids=new Object[3];}
    public static final class OutBus extends Hatch { }
    public static final class OutTank extends Hatch { }
    private static final MachineIsolation.Access API=new MachineIsolation.Access(){
        @Override Class<?> type(String name)throws ClassNotFoundException {
            switch(name.substring(name.lastIndexOf('.')+1)){
                case "IGregTechTileEntity":return Tile.class;
                case "MTEBasicMachine":
                case "MTEBasicMachineWithRecipe":return Single.class;
                case "ItemIntegratedCircuit":return Circuit.class;
                case "MTEAssemblyLine":
                case "MTEMultiBlockBase":return Control.class;
                case "MTEHatch":return Hatch.class;
                case "MTEHatchInputBus":return Bus.class;
                case "MTEHatchInput":return Tank.class;
                case "MTEHatchMultiInput":return MultiTank.class;
                case "MTEHatchOutputBus":return OutBus.class;
                case "MTEHatchOutput":return OutTank.class;
                case "EntityPlayer":return Player.class;
                default:throw new ClassNotFoundException(name);
            }
        }
        @Override boolean allowed(Object world,Object player,int x,int y,int z){return true;}
        @Override int count(Object stack){return 1;}
        @Override String identity(Object stack){return (String)stack;}
        @Override String fluidIdentity(Object stack){return ((Liquid)stack).identity;}
    };
    public static final class Liquid {
        final String identity;
        public int amount;
        Liquid(String identity,int amount){this.identity=identity;this.amount=amount;}
    }
    private static void rejected(Runnable operation){
        try{operation.run();throw new AssertionError("预装输入未核对，不应允许派发");}
        catch(IllegalStateException expected){checks++;}
    }
    private static void sharedPorts(){
        World w=new World();
        Control left=w.place(1,new Control()),right=w.place(2,new Control());
        Bus a=w.place(3,new Bus()),b=w.place(4,new Bus());
        a.selectable=false;b.selectable=false;
        Tank common=w.place(5,new Tank());
        OutBus shared=w.place(6,new OutBus()),onlyLeft=w.place(7,new OutBus());
        link(left,left.mInputBusses,a);link(right,right.mInputBusses,b);
        link(left,left.mInputHatches,common);link(right,right.mInputHatches,common);
        link(left,left.mOutputBusses,shared);link(right,right.mOutputBusses,shared);
        link(left,left.mOutputBusses,onlyLeft);
        OutTank tankOut=w.place(8,new OutTank());
        link(left,left.mOutputHatches,tankOut);link(right,right.mOutputHatches,tankOut);
        Bus commonItems=w.place(9,new Bus());
        link(left,left.mInputBusses,commonItems);link(right,right.mInputBusses,commonItems);
        MachineIsolation.Result asymmetric=w.read(input(3),fluid(5),output(7));
        check(asymmetric.known&&asymmetric.safeToSwitch&&asymmetric.sameStructure(w.ownership(input(3),fluid(5),output(7))));
        check(w.read(input(9),outputFluid(8,2)).safeToSwitch);
        right.mProgresstime=1;
        MachineIsolation.Result sharedInputBusy=w.read(input(9),outputFluid(8,2));
        check(sharedInputBusy.known&&sharedInputBusy.busy&&!sharedInputBusy.safeToSwitch);
        right.mProgresstime=0;
        b.mInventory[0]=new Stack();
        MachineIsolation.Result sharedInputResidue=w.read(input(9),outputFluid(8,2));
        check(sharedInputResidue.known&&sharedInputResidue.safeToSwitch&&!sharedInputResidue.residue&&b.mInventory[0]!=null);
        b.mInventory[0]=null;
        b.selectable=true;
        Stack unrelatedCircuit=new Stack();
        b.mInventory[7]=unrelatedCircuit;
        MachineIsolation.Result separateCircuit=w.read(input(9),outputFluid(8,2));
        check(separateCircuit.safeToSwitch&&separateCircuit.circuits.isEmpty()&&b.mInventory[7]==unrelatedCircuit);
        unrelatedCircuit.stackSize=1;
        MachineIsolation.Result sharedInputCircuit=w.read(input(9),outputFluid(8,2));
        check(sharedInputCircuit.known&&!sharedInputCircuit.safeToSwitch&&sharedInputCircuit.circuits.isEmpty());
        b.mInventory[7]=null;b.selectable=false;
        check(w.read(input(3),outputFluid(8,2)).conflicts(w.read(input(4),outputFluid(8,3))));
        commonItems.mInventory[7]=new Stack();
        MachineIsolation.Result residual=w.read(input(3),output(7));
        check(residual.known&&!residual.safeToSwitch&&!residual.clearable&&residual.circuits.isEmpty());
        commonItems.mInventory[7]=null;
        right.mProgresstime=1;
        MachineIsolation.Result first=w.read(input(3),output(6,6));
        check(first.known&&first.safeToSwitch);
        right.mProgresstime=0;
        check(!first.conflicts(w.read(input(4),output(6,7))));
        check(first.conflicts(w.read(input(4),output(6,6))));
        check(asymmetric.conflicts(w.read(input(4),output(6,7))));
        checkGuardSharing(w,input(3),input(4),output(6,6),output(6,7));
        Collections.reverse(shared.watchers);
        check(first.sameStructure(w.ownership(input(3),output(6,6))));
        right.mOutputBusses.remove(shared);
        check(!w.read(input(3),output(6,6)).known);
        right.mOutputBusses.add(shared);right.tile.locked=true;
        check(!w.ownership(input(3),output(6,6)).known);
        right.tile.locked=false;
        shared.watchers.remove(right);right.mOutputBusses.remove(shared);right.mSmartInputHatches.remove(shared);
        check(!first.sameStructure(w.ownership(input(3),output(6,6))));
    }
    private static void link(Control control,List<Hatch> ports,Hatch hatch){
        ports.add(hatch);control.mSmartInputHatches.add(hatch);hatch.watchers.add(control);
    }
    private static void checkGuardSharing(World world,Node a,Node b,Node outA,Node outB){
        Node distinct=new Node(b.id,b.kind,"another-ore",1,b.item,null);
        Node distinctOutput=new Node(outB.id,outB.kind,"another-result",1,outB.item,null);
        SerialRoute first=guardRoute(a,outA),second=guardRoute(distinct,distinctOutput);
        ExecutionPlan left=guardPlan(a,outA),right=guardPlan(distinct,distinctOutput);
        MachineGuard lead=new MachineGuard("lead",(r,ns,only,selectedRecipe)->MachineIsolation.inspect(world,0,ns,r,new Player(world),API,only,selectedRecipe));
        MachineGuard peer=new MachineGuard("peer",(r,ns,only,selectedRecipe)->MachineIsolation.inspect(world,0,ns,r,new Player(world),API,only,selectedRecipe));
        check(lead.enter(first,SerialRecipePlan.batch(left,first,0,1),0,left.treeSteps.get(0).node));
        lead.confirmedFeed();
        check(lead.available(second,second.nodes,right.treeSteps.get(0).node));
        peer.join(lead);
        check(peer.enter(second,SerialRecipePlan.batch(right,second,0,1),1,right.treeSteps.get(0).node));
        lead.checkItemPort(outA.item);peer.checkItemPort(outB.item);
        rejected(()->lead.checkItemPort(outB.item));
        rejected(()->peer.checkItemPort(outA.item));
        lead.verifyAll();peer.verifyAll();
        check(true);
    }
    private static ExecutionPlan guardPlan(Node input,Node output){
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"{\"handlerName\":\"gt.recipe.fixture\",\"ingredients\":[]}",
                output.identity,1,1,Collections.singletonMap(input.identity,1L),Collections.emptyMap(),Collections.emptyList(),true);
        return ExecutionPlan.compile("shared-port",Collections.singletonList(recipe),Collections.singletonList(0));
    }
    private static SerialRoute guardRoute(Node input,Node output){
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new HashMap<>();
        for(Node node:Arrays.asList(input,output)){
            capacities.put(SerialRecipeConfiguration.itemKey(node.item,node.identity),SerialRecipeConfiguration.Capacity.item(64,64));
        }
        return new SerialRoute("w",ID.toString(),0,Arrays.asList(input,output)).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,guardPlan(input,output).treeSteps.get(0).node.recipeKey,
                        Arrays.asList(input.id,output.id),capacities))));
    }
    private static void preloadedInput(){
        World world=new World();
        Single machine=world.place(1,new Single());
        String water="5:water:null",result="11:test:result:0:null";
        String key="{\"handlerName\":\"gt.recipe.cool\",\"ingredients\":[{\"neiFluidName\":\"water\",\"Count\":\"1000L\"}],"
                +"\"result\":{\"Count\":0,\"Damage\":0,\"strId\":\"test:result\"}}";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(1,key,result,1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(water,1000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("cooling",Collections.singletonList(recipe),Collections.singletonList(1));
        Node fill=new Node("fill",Kind.FLUID_INPUT,water,1000,null,fluid(1).fluid);
        Node output=new Node("output",Kind.ITEM_OUTPUT,result,1,slot(1,7),null);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new HashMap<>();
        caps.put(SerialRecipeConfiguration.fluidKey(fill.fluid,water),SerialRecipeConfiguration.Capacity.fluid(16000));
        caps.put(SerialRecipeConfiguration.itemKey(output.item,output.identity),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("w",ID.toString(),0,Arrays.asList(fill,output))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(1,key,Arrays.asList(fill.id,output.id),caps))));
        SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,route,1,1);
        MachineGuard guard=new MachineGuard("preloaded",(r,nodes,ownership,selectedRecipe)->
                MachineIsolation.inspect(world,0,nodes,r,new Player(world),API,ownership,selectedRecipe));
        machine.mFluid=new Liquid(water,400);
        check(guard.enter(route,batch,1,recipe)&&guard.cleanupFirst());
        Node current=batch.nodes.get(0);
        rejected(()->guard.beforeWrite(true));
        rejected(()->guard.retainInputFluid(new Node("fill",Kind.FLUID_INPUT,water,1000,null,fluid(2).fluid),400));
        guard.retainInputFluid(current,400);
        guard.beforeWrite(true);
        check(true);
        rejected(()->guard.retainInputFluid(current,500));
        for(Object changed:new Object[]{new Liquid("3:oil:null",400),new Liquid("5:water:tag",400),new Liquid(water,399),null}){
            machine.mFluid=changed;
            rejected(()->guard.beforeWrite(true));
        }
        machine.mFluid=new Liquid(water,400);
        machine.mInventory[6]="other";guard.beforeWrite(true);check(machine.mInventory[6].equals("other"));machine.mInventory[6]=null;
        machine.tile.active=true;rejected(()->guard.beforeWrite(true));machine.tile.active=false;
        machine.tile.locked=true;rejected(()->guard.beforeWrite(true));machine.tile.locked=false;
        machine.hasInputFluidSlot=false;rejected(()->guard.beforeWrite(true));machine.hasInputFluidSlot=true;
        guard.clear();machine.mFluid=new Liquid(water,1200);
        check(guard.enter(route,batch,2,recipe));
        rejected(()->guard.beforeWrite(true));
        guard.retainInputFluid(current,1200);
        guard.beforeWrite(true);
        machine.mInventory[5]="old";
        check(!world.read(input(1),current).onlyRetainedInputs(Collections.singletonMap(current,1200)));
        machine.mInventory[5]=null;
        guard.clear();machine.mInventory[4]=new Stack();
        check(guard.enter(route,batch,3,recipe));
        Endpoint pending=guard.nextCircuit();
        check(pending!=null);
        rejected(()->guard.beforeClear(pending));
        guard.retainInputFluid(current,1200);
        rejected(()->guard.beforeWrite(true));
        guard.beforeClear(pending);
        machine.mInventory[4]=null;
        guard.confirmedClear(pending);
        check(guard.nextCircuit()==null);
        Control owner=world.place(4,new Control());
        Tank tank=world.place(6,new Tank());tank.watchers.add(owner);owner.mInputHatches.add(tank);owner.mSmartInputHatches.add(tank);
        Node atHatch=new Node("hatch",Kind.FLUID_INPUT,water,1000,null,fluid(6).fluid);
        tank.mFluid=new Liquid(water,400);
        Map<Node,Integer> retained=Collections.singletonMap(atHatch,400);
        check(world.read(atHatch).onlyRetainedInputs(retained));
        tank.mInventory[0]="unconfigured";
        check(world.read(atHatch).onlyRetainedInputs(retained)&&tank.mInventory[0].equals("unconfigured"));tank.mInventory[0]=null;
        Node other=new Node("second",Kind.FLUID_INPUT,water,1000,null,new Address("w",0,6,64,9,3));
        rejected(()->world.read(atHatch,other).onlyRetainedInputs(retained));
    }

    private static void savedButUnusedInputs(){
        World w=new World();
        Single machine=w.place(1,new Single());
        Node active=input(1),out=output(1),tank=new Node("backup-fluid",Kind.FLUID_INPUT,"5:water:null",1000,null,fluid(1).fluid);
        Node slot=new Node("backup-items",Kind.ITEM_INPUT,active.identity,1,slot(1,6),null);
        SerialRoute route=new SerialRoute("w",ID.toString(),0,Arrays.asList(active,out,slot,tank));
        SerialRecipeConfiguration.Group recipe=new SerialRecipeConfiguration.Group(0,"recipe",
                Arrays.asList(active.id,out.id,slot.id,tank.id),Collections.emptyMap());
        SerialRecipeConfiguration.Group other=new SerialRecipeConfiguration.Group(1,"other",
                Arrays.asList(slot.id,tank.id),Collections.emptyMap());
        SerialRecipeConfiguration.Group activeOnly=recipe.withNodes(Arrays.asList(active.id,out.id));
        List<Node> batch=Arrays.asList(active,out);
        Player player=new Player(w);
        for(boolean fluid:new boolean[]{false,true}){
            machine.mInventory[6]=fluid?null:"reserved";
            machine.mFluid=fluid?new Liquid("5:water:null",1000):null;
            MachineIsolation.Result unused=MachineIsolation.inspect(w,0,batch,
                    route.withRecipes(new SerialRecipeConfiguration(Collections.singletonList(recipe))),player,API,false);
            check(unused.known&&!unused.safeToSwitch&&!unused.clearable&&!unused.residue);
            MachineIsolation.Result unrelated=MachineIsolation.inspect(w,0,batch,
                    route.withRecipes(new SerialRecipeConfiguration(Arrays.asList(activeOnly,other))),player,API,false);
            check(unrelated.safeToSwitch&&!unrelated.residue);
        }
    }

    private static void alternateLens(){
        World world=new World();
        Single machine=world.place(1,new Single());
        String foil="23:gregtech:gt.metaitem.01:29308:null",jasper="23:gregtech:gt.metaitem.01:24511:null";
        String ruby="23:gregtech:gt.metaitem.01:24502:null",wire="33:dreamcraft:EtchedLowVoltageWiring:0:null";
        String key="{\"handlerName\":\"gt.recipe.laserengraver\",\"ingredients\":[{\"Count\":0,\"Damage\":19,"
                +"\"strId\":\"bartworks:gt.bwMetaGeneratedlens\"},{\"Count\":1,\"Damage\":29308,\"strId\":\"gregtech:gt.metaitem.01\"}],"
                +"\"result\":{\"Count\":0,\"Damage\":0,\"strId\":\"dreamcraft:EtchedLowVoltageWiring\"}}";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(13,key,wire,1,1,Collections.singletonMap(foil,1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap(jasper,1L),1L,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList(wire),Collections.singletonMap(jasper,Arrays.asList(jasper,ruby)));
        ExecutionPlan plan=ExecutionPlan.compile("etch",Collections.singletonList(recipe),Collections.singletonList(13));
        Node setup=new Node("bind",Kind.BIND_CATALYST,null,0,null,null);
        Node input=new Node("foil",Kind.ITEM_INPUT,foil,1,slot(1,5),null);
        Node output=new Node("wire",Kind.ITEM_OUTPUT,wire,1,slot(1,7),null);
        Map<String,SerialRecipeConfiguration.Capacity> caps=new HashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(input.item,foil),SerialRecipeConfiguration.Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.itemKey(output.item,wire),SerialRecipeConfiguration.Capacity.item(64,64));
        SerialRoute route=new SerialRoute("w",ID.toString(),0,Arrays.asList(setup,input,output))
                .withCatalystBindings(Collections.singletonList(Binding.forSlots(13,key,Collections.singletonMap(jasper,slot(1,6)),setup.id)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(13,key,Arrays.asList(setup.id,input.id,output.id),caps))));
        SerialRecipePlan.Batch batch=SerialRecipePlan.batch(plan,route,13,1);
        MachineGuard guard=new MachineGuard("etch",(r,nodes,ownership,selectedRecipe)->
                MachineIsolation.inspect(world,0,nodes,r,new Player(world),API,ownership,selectedRecipe));
        check(guard.enter(route,batch,1,recipe));
        machine.mInventory[6]=ruby;
        check(SerialRecipeConfiguration.catalystStages(plan,route).get(input.id).acceptsAt(6,ruby));
        guard.beforeWrite(true);
        guard.clear();
        check(!guard.safeFirst(route,batch.nodes,null));
        check(!Binding.forSlots(12,key,Collections.singletonMap(jasper,slot(1,6)),setup.id).candidates(recipe,jasper).contains(ruby));
        check(!Binding.forSlots(13,key+"other",Collections.singletonMap(jasper,slot(1,6)),setup.id).candidates(recipe,jasper).contains(ruby));
        check(guard.safeFirst(route,batch.nodes,recipe)&&guard.enter(route,batch,2,recipe)&&!guard.cleanupFirst());
        guard.remember(13);
        check(guard.returnable(route,recipe));
        check(MachineIsolation.inspect(world,0,batch.nodes,route,new Player(world),API,false).residue);
        machine.mInventory[5]=ruby;
        String reason=MachineIsolation.inspect(world,0,batch.nodes,route,new Player(world),API,false,recipe).reason;
        check(reason.contains("输入槽 5")&&reason.contains("gregtech:gt.metaitem.01@24502"));
        rejected(()->guard.beforeWrite(true));
        machine.mInventory[5]=null;
        machine.mInventory[6]=ruby+"changed";
        String changed=MachineIsolation.inspect(world,0,batch.nodes,route,new Player(world),API,false,recipe).reason;
        check(changed.contains("催化剂槽 6")&&changed.contains("#nbt-")&&!changed.contains("changed"));
        rejected(()->guard.beforeWrite(true));
        // 新批次仍可使用原选透镜。已装模后禁止偷换的检查由 CatalystMachineOperationsTest 覆盖。
        guard.clear();
        machine.mInventory[6]=jasper;
        check(guard.enter(route,batch,3,recipe));
        guard.beforeWrite(true);
    }
    public static void main(String[] args){
        alternateLens();
        sharedPorts();
        preloadedInput();
        savedButUnusedInputs();
        World w=new World();
        Single a=w.place(1,new Single()),b=w.place(2,new Single());
        MachineIsolation.Result idle=w.read(input(1),output(1));
        check(idle.known&&idle.safeToSwitch&&!idle.busy&&!idle.residue);
        check(idle.circuitCapable&&!w.read(output(1)).circuitCapable);
        check(!new MachineIsolation.Result(idle.owners,false,false,false,"").circuitCapable
                &&new MachineIsolation.Result(idle.owners,false,false,false,"",Collections.emptyList()).circuitCapable);
        a.selectable=false;check(!w.read(input(1),output(2)).circuitCapable);a.selectable=true;
        check(Collections.disjoint(idle.owners,w.read(input(2)).owners));
        check(w.read(input(1),output(2)).owners.containsAll(idle.owners));
        b.mInventory[4]=new Stack();
        MachineIsolation.Result outputOnly=w.read(input(1),output(2));
        check(outputOnly.known&&!outputOnly.clearable&&!outputOnly.safeToSwitch&&outputOnly.circuits.isEmpty());
        b.mInventory[4]=null;
        check(idle.sameStructure(w.ownership(input(1))));
        w.place(1,new Single());check(!idle.sameStructure(w.ownership(input(1))));
        w.tiles.put(1,a.tile);
        a.mInventory[7]="external output";check(w.read(input(1)).safeToSwitch);
        a.mMaxProgresstime=1;check(w.read(input(1)).busy&&!w.read(input(1)).safeToSwitch);
        a.mMaxProgresstime=0;a.tile.active=true;check(w.read(input(1)).busy);
        a.tile.active=false;a.mOutputItems=new Object[]{"pending"};check(w.read(input(1)).busy);
        a.mOutputItems=null;a.mOutputFluid="pending";check(w.read(input(1)).busy);
        a.mOutputFluid=null;a.mInventory[5]="old";check(w.read(input(1)).residue&&!w.read(input(1)).safeToSwitch);
        a.mInventory[6]="unbound";check(w.read(input(1)).residue&&!w.read(input(1)).safeToSwitch);
        a.mInventory[5]=null;
        check(w.read(input(1)).safeToSwitch&&a.mInventory[6].equals("unbound"));
        MachineIsolation.Result running=w.ownership(input(1));
        check(running.known&&!running.safeToSwitch&&!running.busy&&!running.residue&&running.owners.equals(idle.owners));
        a.mFluid=new Liquid("6:oxygen:null",17943);
        MachineIsolation.Result unbound=w.read(input(1),output(1));
        check(unbound.safeToSwitch&&!unbound.residue&&((Liquid)a.mFluid).amount==17943&&a.mInventory[6].equals("unbound"));
        a.mInventory[3]="special";
        check(!w.read(input(1)).safeToSwitch&&a.mInventory[3].equals("special"));
        a.mInventory[3]=null;a.mInventory[6]=null;
        check(w.read(input(1),fluid(1)).residue);
        a.mFluid=null;
        Stack ghost=new Stack();
        a.mInventory[4]=ghost;
        check(!w.read(input(1)).safeToSwitch&&w.read(input(1)).reason.contains("1,64,9"));
        a.mInventory[5]="old";
        check(w.read(input(1)).residue&&!w.read(input(1)).safeToSwitch);
        a.mInventory[5]=null;
        MachineIsolation.Result automatic=w.read(input(1),output(1));
        check(automatic.clearable&&automatic.circuits.size()==1);
        check(automatic.circuits.get(0).toData().equals(circuit(1).item.toData()));
        check(!w.ownership(input(1)).clearable&&w.ownership(input(1)).circuits.isEmpty());
        check(w.read(circuit(1),input(1)).safeToSwitch&&w.read(circuit(1),input(1)).circuits.isEmpty());
        ghost.number=0;check(w.read(input(1)).clearable);
        ghost.number=24;check(w.read(input(1)).clearable);
        ghost.number=25;check(!w.read(input(1)).known);
        ghost.number=1;ghost.stackSize=1;check(!w.read(input(1)).known);
        ghost.stackSize=0;ghost.stackTagCompound="private";check(!w.read(input(1)).known);
        ghost.stackTagCompound=null;ghost.item=new Object();check(!w.read(input(1)).known);
        ghost.item=new Circuit();a.selectable=false;check(!w.read(input(1)).known);a.selectable=true;
        a.tile.active=true;check(!w.read(input(1)).clearable);a.tile.active=false;
        check(!w.read(input(1),circuit(1)).known);a.mInventory[4]=null;
        a.mInventory[6]="tool";
        Node setup=new Node("bind",Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute route=new SerialRoute("w",ID.toString(),0,Arrays.asList(setup,input(1))).withCatalystBindings(
                Collections.singletonList(Binding.forSlots(0,"recipe",Collections.singletonMap("tool",slot(1,6)),setup.id)));
        check(w.read(route).safeToSwitch);
        a.mInventory[6]="other";check(!w.read(route).safeToSwitch);a.mInventory[6]=null;
        a.tile.locked=true;check(!w.read(input(1)).known);a.tile.locked=false;
        int before=w.reads;check(!w.read(input(99)).known&&w.reads==before);
        w.tiles.put(3,new Object());check(w.read(input(3)).nonGt&&!w.read(input(3)).circuitCapable);
        check(!w.read(input(3),output(2)).nonGt&&!w.read(input(3),output(2)).known);
        w.dimensionId=1;check(!w.read(input(1)).known);w.dimensionId=0;
        w.isRemote=true;check(!w.read(input(1)).known);w.isRemote=false;
        b.tile.xCoord=1;check(!w.read(input(2)).known);
        Control owner=w.place(4,new Control());
        Bus bus=w.place(5,new Bus());owner.mInputBusses.add(bus);bus.watchers.add(owner);
        MultiTank tank=w.place(6,new MultiTank());owner.mInputHatches.add(tank);tank.watchers.add(owner);
        OutBus out=w.place(7,new OutBus());owner.mOutputBusses.add(out);out.watchers.add(owner);
        Collections.addAll(owner.mSmartInputHatches,bus,tank,out);
        MachineIsolation.Result first=w.read(input(5)),second=w.read(fluid(6),output(7));
        check(first.safeToSwitch&&first.owners.size()==4&&second.owners.equals(first.owners));
        check(first.circuitCapable&&second.circuitCapable&&!w.read(output(7)).circuitCapable);
        bus.selectable=false;check(!w.read(fluid(6)).circuitCapable);bus.selectable=true;
        owner.mDataAccessHatches.add(bus);check(!w.read(input(5)).known);owner.mDataAccessHatches.clear();
        owner.mElementalDataOrbHatches.add(bus);check(!w.ownership(input(5)).known);owner.mElementalDataOrbHatches.clear();
        bus.mInventory[7]=new Stack();
        MachineIsolation.Result missingClear=w.read(fluid(6));
        check(missingClear.known&&!missingClear.safeToSwitch&&missingClear.clearable&&missingClear.reason.contains("5,64,9"));
        check(missingClear.circuits.size()==1&&missingClear.circuits.get(0).toData().equals(circuit(5).item.toData()));
        Bus extra=w.place(9,new Bus());extra.watchers.add(owner);owner.mInputBusses.add(extra);owner.mSmartInputHatches.add(extra);
        extra.mInventory[7]=new Stack();
        MachineIsolation.Result combined=w.read(fluid(6),input(5),output(7));
        check(combined.clearable&&!combined.safeToSwitch&&combined.circuits.size()==2);
        check(combined.circuits.get(0).x==5&&combined.circuits.get(1).x==9);
        MachineIsolation.Result secondController=w.read(input(1),output(7));
        check(secondController.known&&!secondController.clearable&&!secondController.safeToSwitch&&secondController.circuits.isEmpty());
        MachineIsolation.Result downstreamFirst=w.read(output(7),fluid(6));
        check(downstreamFirst.clearable&&downstreamFirst.circuits.size()==2);
        a.mInventory[4]=new Stack();
        MachineIsolation.Result both=w.read(input(1),output(7));
        check(!both.clearable&&!both.safeToSwitch&&both.circuits.size()==1&&both.circuits.get(0).x==1);
        a.mInventory[4]=null;
        MachineIsolation.Result explicit=w.read(circuit(5),fluid(6));
        check(explicit.circuits.size()==1&&explicit.circuits.get(0).x==9);
        extra.tile.locked=true;check(!w.read(input(5)).known&&w.read(input(5)).circuits.isEmpty());extra.tile.locked=false;
        extra.mInventory[1]="foreign";check(w.read(input(5)).clearable&&!w.read(input(5)).residue&&extra.mInventory[1].equals("foreign"));extra.mInventory[1]=null;
        bus.mInventory[5]="old";check(w.read(input(5)).clearable&&w.read(input(5)).residue);bus.mInventory[5]=null;
        owner.mOutputItems=new Object[]{"pending"};check(!w.read(fluid(6)).clearable);owner.mOutputItems=null;
        owner.mInputBusses.remove(extra);owner.mSmartInputHatches.remove(extra);
        check(w.read(input(5)).circuits.size()==1&&!combined.sameStructure(w.read(input(5))));
        check(w.read(circuit(5),fluid(6)).safeToSwitch);
        check(!w.read(fluid(6),circuit(5)).known);
        check(w.read(new Node("clear",Kind.SET_CIRCUIT,null,0,circuit(5).item,null),fluid(6)).safeToSwitch);
        check(!w.read(new Node("unset",Kind.SET_CIRCUIT,null,-1,circuit(5).item,null),fluid(6)).known);
        bus.mInventory[7]=null;
        owner.mSmartInputHatches.add(new Bus());check(!w.read(input(5)).known);owner.mSmartInputHatches.remove(3);
        tank.watchers.add(owner);owner.mSmartInputHatches.add(tank);
        check(w.read(fluid(6)).safeToSwitch&&w.ownership(input(5)).owners.equals(first.owners));
        tank.watchers.remove(1);owner.mSmartInputHatches.remove(3);
        tank.fluids[2]="left";check(w.read(input(5)).safeToSwitch&&tank.fluids[2].equals("left"));
        check(w.read(input(5),fluid(6)).residue);tank.fluids[2]=null;
        owner.mProgresstime=1;check(w.read(input(5)).busy);
        bus.mInventory=null;
        check(w.ownership(input(5)).owners.equals(first.owners)&&!w.ownership(input(5)).safeToSwitch);
        bus.mInventory=new Object[8];owner.mProgresstime=0;
        owner.mUpdated=true;check(!w.read(input(5)).known);owner.mUpdated=false;
        owner.mMachine=false;check(!w.read(input(5)).known);owner.mMachine=true;
        owner.mDualInputHatches.add(bus);check(!w.read(input(5)).known);owner.mDualInputHatches.clear();
        bus.watchers.add(w.place(8,new Control()));check(!w.read(fluid(6)).known);bus.watchers.remove(1);
        owner.mInputBusses.clear();check(!w.read(input(5)).known);owner.mInputBusses.add(bus);
        out.watchers.clear();check(!w.read(input(5)).known);out.watchers.add(owner);
        w.tiles.remove(6);check(!w.read(input(5)).known&&!w.ownership(input(5)).known);
        System.out.println("MachineIsolationTest: "+checks+" checks");
    }
}
