package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** 执行生产ReflectiveAccess使用的联合capture与stable协作方法，注入有界协议端口。 */
public final class GenericFluidLateBackpackTest {
    private static int checks;
    private GenericFluidLateBackpackTest() {}
    public static void main(String[] arguments)throws Exception {
        Fixture incremental=new Fixture();incremental.cost=10000000L;
        GenericFluidTransfer.JointRead reading=new GenericFluidTransfer.JointRead(incremental.player,"world",incremental.items,incremental.fluids,incremental.address);
        GenericFluidTransfer.State sliced=null;int polls=0;
        while(sliced==null&&polls++<1000){sliced=reading.poll();}
        check(sliced!=null&&polls>10&&incremental.clock>50000000L,"生产联合读取累计超过50ms仍分片完整完成");
        check(incremental.stable(sliced)&&"filled".equals(sliced.backpack.get(2).item),"分片完成后保留原生完整背包守卫");
        Fixture ticking=new Fixture();ticking.cost=1000000L;
        GenericFluidTransfer.JointRead changing=new GenericFluidTransfer.JointRead(ticking.player,"world",ticking.items,ticking.fluids,ticking.address);
        GenericFluidTransfer.State latest=null;
        for(int tick=0;tick<1000&&latest==null;tick++){
            ticking.player.inventory.mainInventory[7]=new Raw("updating-"+tick,1);latest=changing.poll();
        }
        check(latest!=null&&ticking.stable(latest)&&latest.backpack.get(7).item.equals(((Raw)ticking.player.inventory.mainInventory[7]).item),
                "跨刻更新的无关玩家物品以同一刻完整联合观察为准");
        Fixture flowing=new Fixture();
        GenericFluidTransfer.JointRead dynamic=new GenericFluidTransfer.JointRead(flowing.player,"world",flowing.items,flowing.fluids,flowing.address);
        GenericFluidTransfer.State current=null;
        for(int i=0;i<1000&&current==null;i++){flowing.amount=1000+i;current=dynamic.poll();}
        check(current!=null&&current.tanks.get(0).amountMb==flowing.amount,"跨片持续来液以最后完整罐体观察发布");
        Fixture lateSlice=new Fixture();lateSlice.mutation=4;
        GenericFluidTransfer.JointRead invalid=new GenericFluidTransfer.JointRead(lateSlice.player,"world",lateSlice.items,lateSlice.fluids,lateSlice.address);
        try{for(int i=0;i<1000;i++){if(invalid.poll()!=null){throw new AssertionError("分片末流体回调改变原背包应拒绝");}}throw new AssertionError("分片必须有界结束");}
        catch(IllegalStateException expected){checks++;}
        Fixture healthy=new Fixture();GenericFluidTransfer.State state=healthy.capture();
        check("filled".equals(state.backpack.get(2).item)&&healthy.stable(state),"无变化生产capture保留完整36背包");
        Fixture offhand=new Fixture();
        offhand.player.inventory.mainInventory=java.util.Arrays.copyOf(offhand.player.inventory.mainInventory,37);
        Object excluded=new Object();offhand.player.inventory.mainInventory[36]=excluded;
        state=offhand.capture();
        check(state.backpack.size()==36&&offhand.stable(state),"已由库存端口认证的37项原数组只观察36主背包槽");
        check(offhand.player.inventory.mainInventory[36]==excluded,"副手不进入载体观察或写入");
        offhand.player.inventory.mainInventory=offhand.player.inventory.mainInventory.clone();
        check(!offhand.stable(state),"37项原数组替换仍被最后被动核对拒绝");
        Fixture lateMain=new Fixture();
        lateMain.player.inventory.mainInventory=java.util.Arrays.copyOf(lateMain.player.inventory.mainInventory,37);
        lateMain.mutation=5;
        try{lateMain.capture();throw new AssertionError("37项布局末回调替换主槽35必须拒绝");}
        catch(IllegalStateException expected){checks++;}
        for(int length:new int[]{35,38}){
            Fixture unsupported=new Fixture();
            unsupported.player.inventory.mainInventory=java.util.Arrays.copyOf(unsupported.player.inventory.mainInventory,length);
            try{unsupported.capture();throw new AssertionError("未知原数组长度必须拒绝："+length);}
            catch(IllegalStateException expected){checks++;}
        }
        for(int mutation=1;mutation<=4;mutation++){
            Fixture fixture=new Fixture();fixture.mutation=mutation;
            try{fixture.capture();throw new AssertionError("最后流体读取变更背包必须拒绝："+mutation);}
            catch(IllegalStateException expected){checks++;}
            check(fixture.reads==4,"变更发生于完成fresh物品核对后的最后流体read");
        }
        for(int mutation=1;mutation<=4;mutation++){
            Fixture fixture=new Fixture();state=fixture.capture();fixture.passiveMutation=mutation;
            check(!fixture.stable(state),"末fluid passive之后必须再核真实背包："+mutation);
        }
        System.out.println("GenericFluidLateBackpackTest: "+checks+" checks");
    }
    private static void check(boolean condition,String reason){checks++;if(!condition){throw new AssertionError(reason);}}
    public static final class Player {public final UUID entityUniqueID=UUID.fromString("00000000-0000-0000-0000-000000000001");public final Inventory inventory=new Inventory();}
    public static final class Inventory {public Object[] mainInventory=new Object[36];}
    private static final class Raw {final String item;int count;Raw(String item,int count){this.item=item;this.count=count;}}
    private static final class Guard {final Raw raw;final int count;Guard(Raw raw){this.raw=raw;count=raw.count;}}
    private static final class Fixture implements GenericInventoryPort.Access,GenericFluidPort.Access {
        final Player player=new Player();final Object tile=new Object();
        final GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,2,3);
        final GenericInventoryPort items=new GenericInventoryPort(this,"world");final GenericFluidPort fluids=new GenericFluidPort(this,"world");int reads,mutation,passiveMutation,amount=1000;
        long clock,cost;
        Fixture()throws Exception {
            player.inventory.mainInventory[2]=new Raw("filled",1);player.inventory.mainInventory[8]=new Raw("private-book",1);
        }
        GenericFluidTransfer.State capture()throws Exception{return GenericFluidTransfer.captureJoint(player,"world",items,fluids,address);}
        boolean stable(GenericFluidTransfer.State state)throws Exception{return GenericFluidTransfer.stableJoint(player,items,fluids,state);}
        void mutate(int kind){
            if(kind==1){player.inventory.mainInventory[2]=new Raw("replacement",1);}
            else if(kind==2){player.inventory.mainInventory[8]=new Raw("changed-private",1);}
            else if(kind==3){player.inventory.mainInventory=player.inventory.mainInventory.clone();}
            else if(kind==4){((Raw)player.inventory.mainInventory[8]).count=2;}
            else if(kind==5){player.inventory.mainInventory[35]=new Raw("late-private",1);}
        }
        public long nanoTime(){return clock;}
        public Object resolve(Endpoint endpoint){return player.inventory;}
        public int size(Object inventory){return 36;}
        public int limit(Object inventory){return 64;}
        public int[] accessible(Object inventory,int side,int size){int[] result=new int[size];for(int i=0;i<size;i++){result[i]=i;}return result;}
        public Object stack(Object inventory,int slot){return player.inventory.mainInventory[slot];}
        public GenericInventoryPort.Value describe(Object stack,int limit){clock+=cost;Raw raw=(Raw)stack;return new GenericInventoryPort.Value(raw==null?null:raw.item,raw==null?0:raw.count,64,64);}
        public Object playerArray(Object who){return player.inventory.mainInventory;}
        public boolean playerSlotsSame(Object who,Object array,Object[] expected){
            if(array!=player.inventory.mainInventory||expected.length!=36){return false;}
            for(int i=0;i<36;i++){if(player.inventory.mainInventory[i]!=expected[i]){return false;}}return true;
        }
        public Object freeze(Object stack){return stack==null?null:new Guard((Raw)stack);}
        public boolean stable(Object guard){return guard==null||((Guard)guard).raw.count==((Guard)guard).count;}
        public Object copy(Object stack,int count){Raw raw=(Raw)stack;return new Raw(raw.item,count);}
        public boolean extractAllowed(Object inventory,Endpoint endpoint,Object stack){return true;}
        public boolean insertAllowed(Object inventory,Endpoint endpoint,Object stack){return true;}
        public Object decr(Object inventory,int slot,int count){throw new UnsupportedOperationException();}
        public void put(Object inventory,int slot,Object stack){throw new UnsupportedOperationException();}
        public void dirty(Object inventory){throw new UnsupportedOperationException();}
        public Object resolve(GenericFluidPort.Address current){return tile;}
        public Object currentTile(GenericFluidPort.Address current){return tile;}
        public List<GenericFluidPort.Tank> read(Object who,GenericFluidPort.Address current){reads++;if(reads==4&&mutation!=0){mutate(mutation);}return Collections.singletonList(new GenericFluidPort.Tank("water","null",amount,4000));}
        public boolean passiveScope(Object who,GenericFluidPort.Address current){if(passiveMutation!=0){int selected=passiveMutation;passiveMutation=0;mutate(selected);}return who==tile;}
    }
}
