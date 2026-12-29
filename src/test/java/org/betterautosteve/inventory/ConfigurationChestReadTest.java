package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.List;

public final class ConfigurationChestReadTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake access=new Fake();NearbyInventoryAdapter adapter=new NearbyInventoryAdapter(access,"world");
        List<NearbyInventoryAdapter.Observation> slots=adapter.readChest(chest());
        check(slots.size()==27&&access.reads==27,"配置一次完整读取27个实际单箱槽");
        for(int i=0;i<27;i++){check(slots.get(i).endpoint.slot==i&&slots.get(i).count==i%3&&slots.get(i).slotLimit==64,"顺序与物品观察属于对应物理槽");}
        check(access.mutations==0&&access.lookups==2,"只首尾认证同一物理对象，不执行任何库存变更");
        try{slots.clear();throw new AssertionError("观察列表不可修改");}catch(UnsupportedOperationException expected){checks++;}
        access=new Fake();access.replace=true;adapter=new NearbyInventoryAdapter(access,"world");reject(adapter,chest(),"箱子被替换时不能发布旧槽位观察");
        check(access.mutations==0,"替换失败不修改库存");
        access=new Fake();access.failSlot=13;adapter=new NearbyInventoryAdapter(access,"world");reject(adapter,chest(),"读取失败不发布部分布局");
        check(access.mutations==0,"槽读取失败不修改库存");
        access=new Fake();adapter=new NearbyInventoryAdapter(access,"world");
        reject(adapter,Endpoint.block("world",0,1,4,2,"machine",1,0,-1),"未认证适配器不进入世界读取");
        reject(adapter,Endpoint.block("world",0,1,4,2,NearbyInventoryAdapter.CHEST,1,0,5),"命中面不能冒充已认证库存侧面");
        reject(adapter,Endpoint.block("other",0,1,4,2,NearbyInventoryAdapter.CHEST,1,0,-1),"跨世界读取拒绝");
        check(access.lookups==0,"纯上下文失败在访问世界之前拒绝");
        final NearbyInventoryAdapter otherThread=adapter;final boolean[] refused={false};
        Thread thread=new Thread(()->{try{otherThread.readChest(chest());}catch(ReflectiveOperationException expected){refused[0]=true;}});thread.start();thread.join();
        check(refused[0]&&access.lookups==0,"非所有者线程不访问世界");
        System.out.println("ConfigurationChestReadTest: "+checks+" checks");
    }
    private static Endpoint chest(){return Endpoint.block("world",0,1,4,2,NearbyInventoryAdapter.CHEST,1,0,-1);}
    private static void reject(NearbyInventoryAdapter adapter,Endpoint endpoint,String message)throws Exception {
        try{adapter.readChest(endpoint);throw new AssertionError(message);}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fake implements NearbyInventoryAdapter.Access {
        final Object inventory=new Object();int reads,lookups,mutations,failSlot=-1;boolean replace;
        public Object inventory(Endpoint endpoint){lookups++;return replace&&lookups>1?new Object():inventory;}
        public Object stack(Object owner,int slot)throws ReflectiveOperationException{if(owner!=inventory){throw new AssertionError("不能读替换对象");}if(slot==failSlot){throw new ReflectiveOperationException("槽失效");}reads++;return Integer.valueOf(slot%3);}
        public NearbyInventoryAdapter.Item item(Object raw){int count=((Integer)raw).intValue();return new NearbyInventoryAdapter.Item(count==0?null:"stone",count,64);}
        public int limit(Object owner,int slot){return 64;}
        public boolean permitted(Object a,int b,Object c,int d,Object e){mutations++;throw new AssertionError("配置读取不请求取放权限");}
        public Object copy(Object raw,int count){mutations++;throw new AssertionError("不能复制出库存动作");}
        public void put(Object a,int b,Object c){mutations++;throw new AssertionError("不能写库存");}
        public void dirty(Object a,Object b){mutations++;throw new AssertionError("不能标脏库存");}
    }
}
