package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 正常慢读取分片推进；结构上限、完整NBT与权限仍决定是否能发布观察。 */
public final class FluidBackpackFrameBudgetTest {
    private static int checks;
    private FluidBackpackFrameBudgetTest(){ }
    public static void main(String[] args)throws Exception {
        Endpoint player=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001",NearbyInventoryAdapter.BACKPACK,1,0);
        Fake fast=new Fake(36);fast.cost=0;
        GenericInventoryPort.FrameRead read=new GenericInventoryPort(fast,"world").beginFluidBackpackFrameRead(player);
        check(Boolean.TRUE.equals(read.poll())&&read.completedFrame().values.size()==36,"快速完整主背包不因32步限额强制跨tick");
        Fake ordinary=new Fake(36);ordinary.cost=0;
        check(new GenericInventoryPort(ordinary,"world").beginFrameRead(player).poll()==null,"默认读取仍32步分片");
        Fake slow=new Fake(36);read=new GenericInventoryPort(slow,"world").beginFluidBackpackFrameRead(player);
        check(read.poll()==null&&slow.now>=2000000L,"慢原生回调仍在2ms合作预算让出");
        complete(read,slow);check(read.completedFrame().values.size()==36&&slow.writes==0,"慢读取跨片仍完整且零写");
        jointRead(false,0);jointRead(true,0);jointRead(false,4000);
        Fake scope=new Fake(36);scope.cost=0;scope.scopeCost=3000000L;
        GenericInventoryPort.FrameRead scopeRead=new GenericInventoryPort(scope,"world").beginFrameRead(player);
        complete(scopeRead,scope);check(scopeRead.completedFrame().values.size()==36,"每次权限回调超过2ms仍保证至少一个工作单元，不发生饥饿");
        System.out.println("FluidBackpackFrameBudgetTest: "+checks+" checks passed");
    }
    public static final class Player {
        public final java.util.UUID entityUniqueID=java.util.UUID.fromString("00000000-0000-0000-0000-000000000001");
        public final PlayerInventory inventory=new PlayerInventory();
    }
    public static final class PlayerInventory {public final Object[] mainInventory=new Object[36];}
    private static void jointRead(boolean slow,long guardCost)throws Exception {
        Player player=new Player();Fake bag=new Fake(36);bag.cost=slow?1000000L:0;bag.externalInventory=player.inventory;
        bag.guardCost=guardCost;
        if(guardCost!=0){
            for(int i=0;i<36;i++){player.inventory.mainInventory[i]=bag.raw[i]=new Raw("cell",1);}
        }
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,2,3);
        GenericFluidPort.Access tanks=new GenericFluidPort.Access(){
            public long nanoTime(){return bag.now;}
            public Object resolve(GenericFluidPort.Address at){return this;}
            public Object currentTile(GenericFluidPort.Address at){return this;}
            public boolean passiveScope(Object tile,GenericFluidPort.Address at){return true;}
            public java.util.List<GenericFluidPort.Tank> read(Object tile,GenericFluidPort.Address at){
                bag.tankReads++;bag.now+=bag.cost;return java.util.Collections.singletonList(new GenericFluidPort.Tank("water","null",1000,2000));
            }
            public boolean allows(Object tile,GenericFluidPort.Address at,String name,boolean fill){return true;}
        };
        GenericFluidTransfer.JointRead joint=new GenericFluidTransfer.JointRead(player,"world",new GenericInventoryPort(bag,"world"),new GenericFluidPort(tanks,"world"),address);
        GenericFluidTransfer.State result=null;int polls=0;
        while(result==null&&polls++<500){result=joint.poll();}
        if(guardCost!=0){System.out.println("Full fluid JointRead polls="+polls+" guards="+bag.guardCalls+" slot operations="+bag.operations);}
        check(result!=null&&(slow?polls>1:polls==1),"真实JointRead快回调同片完成、慢回调跨片，slow="+slow);
        check(bag.operations>=288&&bag.tankReads>=6&&bag.writes==0,"联合读取保留两次完整背包前后读、两次罐体观察及最终核验");
    }
    private static Endpoint target(int slots){return Endpoint.inventory("world",0,1,4,1,slots,0,1);}
    private static Object invoke(Object target,String name)throws Exception {
        Method method=target.getClass().getDeclaredMethod(name);method.setAccessible(true);
        try{return method.invoke(target);}catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw error;}
    }
    private static void complete(Object read,Fake fake)throws Exception {
        for(int i=0;i<50000;i++){
            int previous=fake.operations;Object result=invoke(read,"poll");fake.maximum=Math.max(fake.maximum,fake.operations-previous);fake.polls++;
            if(Boolean.TRUE.equals(result)){return;}
        }
        throw new AssertionError("有界步骤必须完成");
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();throw new AssertionError("变化必须拒绝");}catch(ReflectiveOperationException|IllegalStateException|IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Raw {final String item;int count;String tag="original";Raw(String item,int count){this.item=item;this.count=count;}}
    private static final class Fake implements GenericInventoryPort.Access {
        final Raw[] raw;long now,cost=1000000L,scopeCost;int operations,writes,maximum,polls,virtual=-1,tankReads;boolean allowed=true;Object externalInventory;
        long guardCost;int guardCalls;
        Fake(int slots){raw=new Raw[slots];}
        public long nanoTime(){return now;}
        public Object playerArray(Object inventory){return raw;}
        public boolean playerSlotsSame(Object inventory,Object array,Object[] expected){return (inventory==this||inventory==externalInventory)&&array==raw&&java.util.Arrays.equals(raw,expected);}
        public Object resolve(Endpoint endpoint)throws ReflectiveOperationException {if(!allowed){throw new ReflectiveOperationException("permission");}return externalInventory==null?this:externalInventory;}
        public int size(Object inventory){return raw.length;}public int limit(Object inventory){return 64;}
        public int virtualSlot(Object inventory){return virtual;}public Object virtualOwner(Object inventory){return this;}
        public boolean passiveScope(Object inventory,Endpoint endpoint){now+=scopeCost;return allowed&&(inventory==this||inventory==externalInventory);}
        public int[] accessible(Object inventory,int side,int size){int[] result=new int[size];for(int i=0;i<size;i++){result[i]=i;}return result;}
        public Object stack(Object inventory,int slot){operations++;now+=cost;return raw[slot];}
        public GenericInventoryPort.Value describe(Object value,int limit){operations++;now+=cost;Raw stack=(Raw)value;return stack==null?new GenericInventoryPort.Value(null,0,64,limit):new GenericInventoryPort.Value(stack.item+":"+stack.tag,stack.count,64,limit);}
        public GenericInventoryPort.Value describeVirtual(Object value,int limit){return GenericInventoryPort.Value.virtual("clear",limit);}
        public Object freeze(Object value){if(value==null){return null;}Raw stack=(Raw)value;return new Object[]{stack,stack.count,stack.tag};}
        public boolean stable(Object guard){if(guard==null){return true;}now+=guardCost;guardCalls++;Object[] saved=(Object[])guard;Raw stack=(Raw)saved[0];return Integer.valueOf(stack.count).equals(saved[1])&&stack.tag.equals(saved[2]);}
        public Object copy(Object value,int count){throw new AssertionError("只读不复制");}
        public boolean extractAllowed(Object inventory,Endpoint endpoint,Object stack){throw new AssertionError("只读不取出");}
        public boolean insertAllowed(Object inventory,Endpoint endpoint,Object stack){throw new AssertionError("只读不插入");}
        public Object decr(Object inventory,int slot,int count){writes++;throw new AssertionError("只读不拆栈");}
        public void put(Object inventory,int slot,Object stack){writes++;throw new AssertionError("只读不写库存");}
        public void dirty(Object inventory){writes++;throw new AssertionError("只读不通知");}
    }
}
