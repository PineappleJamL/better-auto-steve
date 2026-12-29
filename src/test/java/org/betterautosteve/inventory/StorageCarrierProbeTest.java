package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 真实的来源分片核验必须发布每种可取容器的单件内容，不受工作台样本数上限影响。 */
public final class StorageCarrierProbeTest {
    private StorageCarrierProbeTest(){ }
    public static void main(String[] args)throws Exception {
        Store store=new Store();
        List<TaskRuntime.Slot> rows=new ArrayList<>();
        for(int i=0;i<store.values.length;i++){
            Endpoint endpoint=Endpoint.inventory("world",0,1,2,3,store.values.length,i,2);
            store.values[i]=new Item("item-"+i,7);
            rows.add(new TaskRuntime.Slot(endpoint,store.values[i].name,7,64,64));
        }
        InventoryLogisticsAdapter.Access old=(InventoryLogisticsAdapter.Access)Proxy.newProxyInstance(
                InventoryLogisticsAdapter.Access.class.getClassLoader(),new Class<?>[]{InventoryLogisticsAdapter.Access.class},
                (p,m,a)->{throw new AssertionError(m);});
        InventoryLogisticsAdapter adapter=new InventoryLogisticsAdapter(old,"world",new GenericInventoryPort(store,"world"));
        Map<String,GenericFluidTransfer.Contents> facts=new LinkedHashMap<>();
        GenericFluidTransfer fluids=new GenericFluidTransfer((GenericFluidTransfer.Access)Proxy.newProxyInstance(
                GenericFluidTransfer.Access.class.getClassLoader(),new Class<?>[]{GenericFluidTransfer.Access.class},(p,m,a)->{
                    if(!"inspectContents".equals(m.getName())){throw new AssertionError(m);}
                    Item item=(Item)a[0];
                    if(item.count!=1||item.name.equals("item-0")){throw new AssertionError("只探查有许可的单件副本");}
                    if(store.mutate){item.count++;}
                    store.probes++;
                    return item.name.equals("item-1")?null:new GenericFluidTransfer.Contents("5:water:tag",1000,true);
                }));
        List<TaskRuntime.Slot> allowed=null;
        for(int i=0;i<100&&allowed==null;i++){
            int prior=store.probes;
            allowed=adapter.pollStorageStock(rows,fluids,facts);
            if(allowed==null&&!facts.isEmpty()||store.probes-prior>16){throw new AssertionError("分帧预算或发布时机");}
        }
        GenericFluidTransfer.Contents last=facts.get("item-53");
        if(allowed==null||allowed.size()!=53||facts.size()!=52||last==null||last.amountMb!=1000||!last.partial
                ||!"5:water:tag".equals(last.identity)||facts.containsKey("item-0")||facts.containsKey("item-1")){
            throw new AssertionError("必须识别第 54 槽，排除无权限和非容器，保留每件量和流体标签");
        }
        facts.clear();store.mutate=true;
        try{
            for(int i=0;i<100;i++){if(adapter.pollStorageStock(rows,fluids,facts)!=null){break;}}
            throw new AssertionError("未拦截篡改副本的回调");
        }catch(ReflectiveOperationException expected){
            if(!facts.isEmpty()||store.values[1].count!=7){throw new AssertionError("回调失败后不得发布结果或改变原件");}
        }
        store.mutate=false;
        if(adapter.pollStorageStock(rows,fluids,facts)!=null){throw new AssertionError("54 槽不可越过分片上限");}
        store.values[2].count--;
        try{
            for(int i=0;i<100;i++){if(adapter.pollStorageStock(rows,fluids,facts)!=null){break;}}
            throw new AssertionError("未拦截分片期间取走的容器");
        }catch(ReflectiveOperationException expected){
            if(!facts.isEmpty()){throw new AssertionError("旧盘点不能发布容器内容");}
        }
        GenericFluidTransfer.Contents first=new GenericFluidTransfer.Contents("5:water:tag",1000,true);
        first.record(facts,"filled");
        try{
            new GenericFluidTransfer.Contents("5:water:other",1000,true).record(facts,"filled");
            throw new AssertionError("同种完整物品身份不得混入另一种流体标签");
        }catch(IllegalStateException expected){
            if(facts.get("filled")!=first){throw new AssertionError("冲突内容不得覆盖已证实的单件量");}
        }
        System.out.println("StorageCarrierProbeTest passed");
    }
    private static final class Item {
        final String name;int count;
        Item(String name,int count){this.name=name;this.count=count;}
    }
    private static final class Store implements GenericInventoryPort.Access {
        final Item[] values=new Item[54];
        int probes;boolean mutate;
        public long nanoTime(){return 0;}
        public Object resolve(Endpoint endpoint){return this;}
        public int size(Object inventory){return values.length;}
        public int limit(Object inventory){return 64;}
        public int[] accessible(Object inventory,int side,int count){return java.util.stream.IntStream.range(0,count).toArray();}
        public Object stack(Object inventory,int slot){return values[slot];}
        public GenericInventoryPort.Value describe(Object raw,int limit){
            Item item=(Item)raw;return new GenericInventoryPort.Value(item.name,item.count,64,limit);
        }
        public Object freeze(Object raw){return new Object[]{raw,((Item)raw).count};}
        public boolean sameFrozenContents(Object a,Object b){return java.util.Arrays.equals((Object[])a,(Object[])b);}
        public boolean stable(Object guard){Object[] state=(Object[])guard;return ((Item)state[0]).count==(Integer)state[1];}
        public Object copy(Object raw,int count){return new Item(((Item)raw).name,count);}
        public boolean extractAllowed(Object inventory,Endpoint e,Object raw){return e.side==2&&e.slot!=0;}
        public boolean insertAllowed(Object inventory,Endpoint e,Object raw){throw new AssertionError();}
        public Object decr(Object inventory,int slot,int count){throw new AssertionError();}
        public void put(Object inventory,int slot,Object raw){throw new AssertionError();}
        public void dirty(Object inventory){throw new AssertionError();}
    }
}
