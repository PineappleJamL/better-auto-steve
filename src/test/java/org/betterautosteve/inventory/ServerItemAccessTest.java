package org.betterautosteve.inventory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import org.betterautosteve.inventory.GenericInventoryPort.Value;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 复现联机机器输入与输出落在 GT 主面，原生格可见但该面不允许插取。 */
public final class ServerItemAccessTest {
    private static final Endpoint OUT=Endpoint.inventory("world",180,19,64,20,8,6,3);
    private static final Endpoint IN=Endpoint.inventory("world",180,19,64,20,8,5,3);
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake f=new Fake();
        GenericInventoryPort port=new GenericInventoryPort(f,"world");
        f.machine[6]=new Value("ore",3,64,64);
        f.readOnly=true;
        check(output(port)==3,
                "面 3 不能取出时仍应按单人许可核对同一输出槽");
        check(f.checked.containsAll(Arrays.asList(3,0,2))&&!f.checked.contains(1),"显式拒绝才换面，不试不可见槽");
        f.checked.clear();f.hidden=3;
        check(ServerItemAccess.visible(port,OUT).side==0,"配置面不含已选槽时仅换至可见面");
        check(f.checked.isEmpty(),"空槽布局预核不能从槽表猜测物品许可");
        f.hidden=1;
        f.checked.clear();f.accept=-1;
        reject(()->output(port));
        check(f.checked.size()==5,"六面均拒绝时不可把无法提取的物资当库存");
        f.checked.clear();f.explode=true;
        reject(()->output(port));
        check(f.checked.equals(Collections.singletonList(3)),"未知权限错误不可换面");
        f.checked.clear();f.explode=false;f.mutate=true;
        reject(()->output(port));
        check(f.checked.equals(Collections.singletonList(3)),"权限回调改物不再继续筛面");
        f.checked.clear();f.mutate=false;f.machine[6]=null;
        check(output(port)==0&&f.checked.isEmpty(),"合法空输出槽可留待收货");
        f.readOnly=false;f.bag[10]=new Value("ore",3,64,64);f.accept=2;
        Endpoint bag=Endpoint.player("world",180,"11111111-1111-1111-1111-111111111111",NearbyInventoryAdapter.BACKPACK,1,10);
        Endpoint initial=Endpoint.player("world",180,bag.playerUuid,NearbyInventoryAdapter.BACKPACK,1,0);
        port.begin();
        Endpoint feed=ServerItemAccess.transfer(port,port.frame(IN),port.frame(initial),10,2,true,"ore");
        check(feed.side==2&&feed.sameInventorySlot(IN)&&f.bag[10].count==3,"投入只更换允许的面，不改机器、槽或背包");
        f.checked.clear();f.accept=3;
        check(ServerItemAccess.transfer(port,port.frame(IN),port.frame(initial),10,2,true,"ore").side==3
                &&f.checked.equals(Collections.singletonList(3)),"原面允许则不多查其他面");
        f.accept=2;
        f.checked.clear();f.bag[10]=null;f.machine[6]=new Value("ore",3,64,64);
        port.begin();
        Endpoint take=ServerItemAccess.transfer(port,port.frame(OUT),port.frame(bag),10,2,false,null);
        check(take.side==2&&take.sameInventorySlot(OUT)&&f.machine[6].count==3,"取出只更换允许的面，不扣库存");
        f.checked.clear();f.mutate=true;
        reject(()->ServerItemAccess.transfer(port,port.frame(OUT),port.frame(bag),10,2,false,null));
        check(f.checked.equals(Collections.singletonList(3)),"出料许可回调改变原始库存不得换面");
        System.out.println("ServerItemAccessTest: "+checks+" checks passed");
    }
    private static int output(GenericInventoryPort port)throws Exception{
        return ServerStockReader.machine(port,OUT,Collections.singletonList(6),new LinkedHashMap<>(),raw->null,false).get(6).count;
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action)throws Exception {
        try{action.run();throw new AssertionError("无可靠权限或库存不得继续");}
        catch(ReflectiveOperationException ok){checks++;}
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private static final class Fake implements GenericInventoryPort.Access {
        final Value[] machine=new Value[8],bag=new Value[36];
        final List<Integer> checked=new ArrayList<>();
        boolean readOnly,mutate,explode;
        int accept=2,hidden=1;
        public Object resolve(Endpoint point){return point.playerUuid==null?machine:bag;}
        public int size(Object owner){return ((Value[])owner).length;}
        public int limit(Object owner){return 64;}
        public int[] accessible(Object owner,int side,int size){
            if(owner==machine){return side==hidden?new int[]{4}:new int[]{4,5,6};}
            return java.util.stream.IntStream.range(0,size).toArray();
        }
        public boolean sided(Object owner){return owner==machine;}
        public Object stack(Object owner,int slot){
            if(readOnly&&(owner!=machine||slot!=6)){throw new AssertionError("只允许核验授权的物理输出槽");}
            return ((Value[])owner)[slot];
        }
        public Value describe(Object raw,int limit){return raw==null?new Value(null,0,64,limit):(Value)raw;}
        public Object freeze(Object raw){return raw;}
        public boolean stable(Object guard){return true;}
        public boolean sameFrozenContents(Object a,Object b){return java.util.Objects.equals(a,b);}
        public Object copy(Object raw,int count){return ((Value)raw).withCount(count);}
        public boolean extractAllowed(Object owner,Endpoint point,Object raw)throws ReflectiveOperationException {
            return owner==bag||permit(point,raw,6);
        }
        public boolean insertAllowed(Object owner,Endpoint point,Object raw)throws ReflectiveOperationException{
            return owner==bag||permit(point,raw,5);
        }
        boolean permit(Endpoint point,Object raw,int required)throws ReflectiveOperationException{
            if(point.slot!=required||raw==machine[required]||raw==bag[10]){throw new AssertionError("未隔离或跨槽");}
            checked.add(point.side);
            if(explode){throw new ReflectiveOperationException("权限回调异常");}
            if(mutate){machine[6]=null;}
            return point.side==accept;
        }
        public Object decr(Object owner,int slot,int count){throw new AssertionError("选面不取料");}
        public void put(Object owner,int slot,Object raw){throw new AssertionError("选面不投料");}
        public void dirty(Object owner){throw new AssertionError("选面不能写入");}
    }
}
