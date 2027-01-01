package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 正常慢读取分片推进；结构上限、完整NBT与权限仍决定是否能发布观察。 */
public final class GenericInventoryFrameReadTest {
    private static int checks;
    private GenericInventoryFrameReadTest(){ }
    public static void main(String[] args)throws Exception {
        Method begin=GenericInventoryPort.class.getMethod("beginFrameRead",Endpoint.class);
        Fake slow=new Fake(72);slow.raw[71]=new Raw("ore",3);slow.virtual=4;
        GenericInventoryPort port=new GenericInventoryPort(slow,"world");Object read=begin.invoke(port,target(72));
        complete(read,slow);GenericInventoryPort.Frame result=(GenericInventoryPort.Frame)invoke(read,"completedFrame");
        check(result.values.size()==72&&result.values.get(71).count==3&&slow.now>50000000L,"累计慢读取仍发布完整72槽");
        for(int slot:result.accessible){check(slot!=4,"虚拟槽不授权实体物流");}
        check(slow.maximum<=32+4*72&&slow.writes==0,"分片最多32槽操作，发布原子终检有限且零写");
        Fake resized=new Fake(3);
        GenericInventoryPort inventory=new GenericInventoryPort(resized,"world");
        try{inventory.beginSourceLayoutRead(target(2)).poll();throw new AssertionError("初始布局不匹配");}
        catch(InvalidStorageException invalid){check(invalid.getMessage().contains("槽数"),"稳定换仓须标明槽数变化");}
        resized.resolutions=0;resized.removedAt=2;
        try{inventory.beginSourceLayoutRead(target(2)).poll();throw new AssertionError("布局确认时站点消失");}
        catch(ReflectiveOperationException changed){
            check(!(changed instanceof InvalidStorageException)&&changed.getCause() instanceof InvalidStorageException,
                    "读中消失不能当作初始失效");
        }
        Fake maximum=new Fake(4096);complete(begin.invoke(new GenericInventoryPort(maximum,"world"),target(4096)),maximum);
        Fake tooLarge=new Fake(4097);reject(()->complete(begin.invoke(new GenericInventoryPort(tooLarge,"world"),target(4097)),tooLarge));
        for(String change:new String[]{"count","nbt","empty","permission"}){
            Fake bad=new Fake(72);bad.raw[0]=new Raw("ore",3);Object pending=begin.invoke(new GenericInventoryPort(bad,"world"),target(72));
            for(int i=0;i<3;i++){invoke(pending,"poll");}
            if("count".equals(change)){bad.raw[0].count++;}
            if("nbt".equals(change)){bad.raw[0].tag="changed";}
            if("empty".equals(change)){bad.raw[1]=new Raw("late",1);}
            if("permission".equals(change)){bad.allowed=false;}
            reject(()->complete(pending,bad));check(bad.writes==0,"变化观察不能写入："+change);
        }
        Fake synchronous=new Fake(72);
        check(new GenericInventoryPort(synchronous,"world").capture(target(72)).slots.size()==72&&synchronous.now>50000000L,
                "同步有界事务不因累计50ms误判失败");
        Fake bounded=new Fake(1);GenericInventoryPort fixed=new GenericInventoryPort(bounded,"world");fixed.begin();
        reject(()->{for(int i=0;i<130;i++){fixed.frame(target(1));}});
        System.out.println("GenericInventoryFrameReadTest: "+checks+" checks passed; maxSlotsPolls="+maximum.polls);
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
        final Raw[] raw;long now;int operations,writes,maximum,polls,virtual=-1;boolean allowed=true;
        int resolutions,removedAt;
        Fake(int slots){raw=new Raw[slots];}
        public long nanoTime(){return now;}
        public Object resolve(Endpoint endpoint)throws ReflectiveOperationException {
            if(++resolutions==removedAt){throw new InvalidStorageException("站点没有正规IInventory能力");}
            if(!allowed){throw new ReflectiveOperationException("permission");}return this;}
        public int size(Object inventory){return raw.length;}public int limit(Object inventory){return 64;}
        public int virtualSlot(Object inventory){return virtual;}public Object virtualOwner(Object inventory){return this;}
        public boolean passiveScope(Object inventory,Endpoint endpoint){return allowed&&inventory==this;}
        public int[] accessible(Object inventory,int side,int size){int[] result=new int[size];for(int i=0;i<size;i++){result[i]=i;}return result;}
        public Object stack(Object inventory,int slot){operations++;now+=1000000L;return raw[slot];}
        public GenericInventoryPort.Value describe(Object value,int limit){operations++;now+=1000000L;Raw stack=(Raw)value;return stack==null?new GenericInventoryPort.Value(null,0,64,limit):new GenericInventoryPort.Value(stack.item+":"+stack.tag,stack.count,64,limit);}
        public GenericInventoryPort.Value describeVirtual(Object value,int limit){return GenericInventoryPort.Value.virtual("clear",limit);}
        public Object freeze(Object value){if(value==null){return null;}Raw stack=(Raw)value;return new Object[]{stack,stack.count,stack.tag};}
        public boolean stable(Object guard){if(guard==null){return true;}Object[] saved=(Object[])guard;Raw stack=(Raw)saved[0];return Integer.valueOf(stack.count).equals(saved[1])&&stack.tag.equals(saved[2]);}
        public Object copy(Object value,int count){throw new AssertionError("只读不复制");}
        public boolean extractAllowed(Object inventory,Endpoint endpoint,Object stack){throw new AssertionError("只读不取出");}
        public boolean insertAllowed(Object inventory,Endpoint endpoint,Object stack){throw new AssertionError("只读不插入");}
        public Object decr(Object inventory,int slot,int count){writes++;throw new AssertionError("只读不拆栈");}
        public void put(Object inventory,int slot,Object stack){writes++;throw new AssertionError("只读不写库存");}
        public void dirty(Object inventory){writes++;throw new AssertionError("只读不通知");}
    }
}
