package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.*;

/** 自动面只读正规拓扑；慢调用不冒充失败，回调漂移与不完整面仍拒绝。 */
public final class AutomaticInventorySidesTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Map<Integer,List<Integer>> sides=new LinkedHashMap<Integer,List<Integer>>();
        sides.put(5,Arrays.asList(0,1));sides.put(2,Arrays.asList(0,1));sides.put(1,Collections.singletonList(0));
        check(AutomaticInventorySides.choose(sides)==2,"最大覆盖面同分按数字稳定选择");
        check(AutomaticInventorySides.choose(sides,Collections.singletonList(0),1)==1,"旧面仍覆盖原槽时保原面");
        check(AutomaticInventorySides.choose(sides,Collections.singletonList(1),1)==2,"原面不覆盖时选实际完整覆盖面");
        reject(()->AutomaticInventorySides.choose(sides,Arrays.asList(0,2),-2));
        Map<Integer,List<Integer>> malformed=new HashMap<Integer,List<Integer>>();malformed.put(1,Arrays.asList(0,0));reject(()->AutomaticInventorySides.choose(malformed));
        Fake fake=new Fake();GenericInventoryPort.Layout result=new GenericInventoryPort(fake,"world").captureAutomatic(discovery());
        check(result.slots.size()==4&&result.slots.get(0).endpoint.side==2&&result.slots.get(3).endpoint.inventorySlots==4,"命中不可用面仍自动按真实布局选面");
        check(result.accessible.equals(Arrays.asList(0,1,2)),"返回选定正规面可访问槽");
        check(fake.writes==0&&fake.permissions==0,"配置读不写库存、不拿槽表伪造物品权限");
        Fake nativeGuard=new Fake();check(new GenericInventoryPort(nativeGuard,"world").validateAutomaticStation(discovery())==nativeGuard.tile,"原生开窗预核不再强制玩家命中面，按真实允许面核同对象");
        Fake unsided=new Fake();unsided.sided=false;result=new GenericInventoryPort(unsided,"world").captureAutomatic(discovery());
        check(result.slots.get(0).endpoint.side== -1&&result.accessible.size()==4,"普通库存不伪造玩家选面");
        Fake no=new Fake();no.denyAll=true;reject(()->new GenericInventoryPort(no,"world").captureAutomatic(discovery()));check(no.writes==0,"无正规面时零写");
        Fake drift=new Fake();drift.drift=true;reject(()->new GenericInventoryPort(drift,"world").captureAutomatic(discovery()));
        Fake slow=new Fake();slow.increment=10000000L;result=new GenericInventoryPort(slow,"world").captureAutomatic(discovery());
        check(result.accessible.equals(Arrays.asList(0,1,2))&&slow.writes==0&&slow.permissions==0,"同调用虽慢但稳定时完成核验，不以墙钟伪造失败或写库存");
        Fake slowDrift=new Fake();slowDrift.increment=10000000L;slowDrift.lateSide=true;
        reject(()->new GenericInventoryPort(slowDrift,"world").captureAutomatic(discovery()));check(slowDrift.writes==0,"慢读仍拒绝同调用物品回调改变候选访问面，零写");
        Fake lateSide=new Fake();lateSide.lateSide=true;reject(()->new GenericInventoryPort(lateSide,"world").captureAutomatic(discovery()));check(lateSide.writes==0,"完整物品回调改变未选访问面也必须拒绝旧候选表");
        Fake identity=new Fake();identity.swap=true;reject(()->new GenericInventoryPort(identity,"world").captureAutomatic(discovery()));
        GenericInventoryPort port=new GenericInventoryPort(new Fake(),"world");final boolean[] refused={false};Thread other=new Thread(()->{try{port.captureAutomatic(discovery());}catch(Exception expected){refused[0]=true;}});other.start();other.join();check(refused[0],"自动面仅创建端口线程");
        System.out.println("AutomaticInventorySidesTest: "+checks+" checks passed");
    }
    private static Endpoint discovery(){return Endpoint.block("world",0,1,4,2,"inventory-api",1,0,5);}
    private static final class Fake implements GenericInventoryPort.Access {
        final Object tile=new Object(),replacement=new Object();boolean sided=true,denyAll,drift,swap,lateSide,described;int tables,resolves,writes,permissions;long now,increment;
        public long nanoTime(){now+=increment;return now;}
        public Object resolve(Endpoint e)throws ReflectiveOperationException{resolves++;if(denyAll||sided&&(e.side==0||e.side==5)){throw new ReflectiveOperationException("面权限拒绝");}return swap&&resolves>12?replacement:tile;}
        public int size(Object inventory){return 4;}
        public int limit(Object inventory){return 64;}
        public boolean sided(Object inventory){return sided;}
        public int[] accessible(Object inventory,int side,int count){tables++;if(!sided){return new int[]{0,1,2,3};}if(drift&&tables>4){return new int[]{3};}return side==2?new int[]{0,1,2}:lateSide&&described?new int[0]:new int[]{0};}
        public Object stack(Object inventory,int slot){return null;}
        public GenericInventoryPort.Value describe(Object raw,int limit){described=true;return new GenericInventoryPort.Value(null,0,64,limit);}
        public Object freeze(Object raw){return raw;}
        public boolean stable(Object guard){return true;}
        public Object copy(Object raw,int count){throw new AssertionError("配置无副本搬运");}
        public boolean extractAllowed(Object inventory,Endpoint endpoint,Object raw){permissions++;return false;}
        public boolean insertAllowed(Object inventory,Endpoint endpoint,Object raw){permissions++;return false;}
        public Object decr(Object inventory,int slot,int count){writes++;throw new AssertionError("配置不能取物");}
        public void put(Object inventory,int slot,Object raw){writes++;throw new AssertionError("配置不能存物");}
        public void dirty(Object inventory){writes++;throw new AssertionError("配置不能标脏");}
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();}catch(IllegalArgumentException|ReflectiveOperationException expected){checks++;return;}throw new AssertionError("无效或漂移接口须拒绝");}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
