package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 新产品只读库存，不通过机器内部状态或配方查询认证物品。 */
public final class FurnaceReaderInventoryTest {
    private static int checks;
    private FurnaceReaderInventoryTest() { }
    public static void main(String[] args)throws Exception {
        Fake f=new Fake();FurnaceReader reader=new FurnaceReader(f,"world");Map<String,Object> data=capture(reader,station());
        check(data.keySet().equals(new HashSet<String>(Arrays.asList("kind","executable","station","slots"))),"只发布四个物流字段");
        check("furnace-inventory-observation".equals(data.get("kind"))&&Boolean.FALSE.equals(data.get("executable")),"只读库存不是执行凭据");
        check(slot(data,0).get("identity").equals("ore{a:1}")&&slot(data,0).get("count").equals(3),"输入完整NBT身份");
        check(slot(data,1).get("identity").equals("fuel")&&slot(data,2).get("identity").equals("old-product"),"燃料槽与旧产物只是库存");
        check(f.forbiddenCalls==0&&f.copyCalls==3,"非空三槽完全不访问内部状态或规则查询");
        check(f.copiesBeforeMetadata==3,"全部原始引用及原生副本先冻结再运行物品元数据钩子");
        rejectMutation(data::clear);rejectMutation(()->((Map<?,?>)data.get("station")).clear());
        rejectMutation(()->((List<?>)data.get("slots")).clear());rejectMutation(()->slot(data,0).clear());
        f.slots[0].count=1;f.slots[0].tag="{a:2}";f.slots[2]=new Stack("external-product",2,null);
        Map<String,Object> next=capture(reader,station());
        check(slot(next,0).get("count").equals(1)&&slot(next,2).get("identity").equals("external-product"),"独立fresh read允许自然或外部库存变化");
        check(slot(data,0).get("count").equals(3)&&slot(data,0).get("identity").equals("ore{a:1}"),"结果没有live物品逃逸");
        f.tile=new Object();capture(reader,station());checks++;
        Fake empty=new Fake();Arrays.fill(empty.slots,null);Map<String,Object> blank=capture(new FurnaceReader(empty,"world"),station());
        check(slot(blank,0).get("identity")==null&&slot(blank,0).get("count").equals(0)&&empty.forbiddenCalls==0,"空库存不查询机器状态");
        invalidContexts();lateChanges();
        System.out.println("FurnaceReaderInventoryTest: "+checks+" checks passed");
    }
    private static void invalidContexts()throws Exception {
        for(int kind=0;kind<14;kind++) {
            Fake f=new Fake();
            switch(kind) {
                case 0:f.loaded=false;break;case 1:f.server=false;break;case 2:f.remote=true;break;
                case 3:f.dimension=1;break;case 4:f.exact=false;break;case 5:f.usable=false;break;
                case 6:f.distance=Math.nextUp(20.25);break;case 7:f.distance=Double.NaN;break;
                case 8:f.distance=Double.POSITIVE_INFINITY;break;case 9:f.distance=-1;break;
                case 10:f.size=4;break;case 11:f.limit=0;break;case 12:f.copySame=true;break;
                case 13:f.limit=2;break;default:throw new AssertionError();
            }
            reject(()->capture(new FurnaceReader(f,"world"),station()),"无效物流上下文："+kind);
            check(f.forbiddenCalls==0,"拒绝路径也不读机器状态："+kind);
            if(kind==0){check(f.tileCalls==0,"加载失败在读tile之前拒，不强加载");}
        }
        for(Endpoint endpoint:Arrays.asList(null,Endpoint.block("other",0,1,2,3,FurnaceReader.ADAPTER,1,0,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,2,0,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,1,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,0,1),
                Endpoint.block("world",0,1,2,3,"minecraft-chest",1,0,-1))) {
            reject(()->capture(new FurnaceReader(new Fake(),"world"),endpoint),"仅完整原炉库存端点");
        }
        Fake f=new Fake();FurnaceReader reader=new FurnaceReader(f,"world");Throwable[] denied={null};
        Thread thread=new Thread(()->{try{capture(reader,station());}catch(Throwable error){denied[0]=error;}});thread.start();thread.join();
        check(denied[0] instanceof ReflectiveOperationException&&f.tileCalls==0,"非owner线程不读世界");
        f.world=new Object();reject(()->capture(reader,station()),"同worldKey不能借新world对象");
    }
    private static void lateChanges()throws Exception {
        Fake probe=new Fake();capture(new FurnaceReader(probe,"world"),station());
        for(int kind=0;kind<17;kind++) {
            Fake f=new Fake();
            switch(kind) {
                case 0:f.itemAt=1;f.itemMutation=()->f.slots[2].count++;break;
                case 1:f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0].count--;break;
                case 2:f.copyAt=probe.copyCalls;f.copyMutation=()->f.slots[0].tag="late-nbt";break;
                case 3:f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0].delegate=new Object();break;
                case 4:f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0]=new Stack("ore",3,"{a:1}");break;
                case 5:f.itemAt=probe.itemCalls;f.itemMutation=()->f.lastCopy.count++;break;
                case 6:f.permissionAt=2;f.permissionMutation=()->f.world=new Object();break;
                case 7:f.permissionAt=2;f.permissionMutation=()->f.tile=new Object();break;
                case 8:f.permissionAt=2;f.permissionMutation=()->f.usable=false;break;
                case 9:f.permissionAt=2;f.permissionMutation=()->f.loaded=false;break;
                case 10:f.copyAt=1;f.copyMutation=()->f.clock=50000001L;break;
                case 11:f.loadedAt=probe.loadedCalls;f.loadedMutation=()->f.slots[0].tag="last-loaded-hook";break;
                case 12:f.tileAt=probe.tileCalls;f.tileMutation=()->f.slots[1].count--;break;
                case 13:f.worldAt=probe.worldCalls;f.worldMutation=()->f.slots[2].delegate=new Object();break;
                case 14:f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0].identity="ore:other-nbt";break;
                case 15:f.copyAt=probe.copyCalls;f.copyMutation=()->f.slots[0].limit=1;break;
                case 16:f.loadedAt=probe.loadedCalls;f.loadedMutation=()->f.slots[0]=null;break;
                default:throw new AssertionError();
            }
            if(kind==10){check(capture(new FurnaceReader(f,"world"),station())!=null,"慢复制保持完整库存核验");}
            else{reject(()->capture(new FurnaceReader(f,"world"),station()),"晚物品/世界回调后的完整三槽守卫："+kind);}
            check(f.forbiddenCalls==0,"晚拒绝也不访问机器状态："+kind);
        }
        Fake edge=new Fake();edge.copyAt=1;edge.copyMutation=()->edge.clock=50000000L;
        capture(new FurnaceReader(edge,"world"),station());checks++;
    }
    private static Endpoint station(){return Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,0,-1);}
    private static Map<?,?> slot(Map<String,Object> data,int index){return (Map<?,?>)((List<?>)data.get("slots")).get(index);}
    private static Map<String,Object> capture(FurnaceReader reader,Endpoint endpoint)throws ReflectiveOperationException {
        Method method;
        try{method=FurnaceReader.class.getMethod("captureInventory",Endpoint.class);}
        catch(NoSuchMethodException missing){throw new AssertionError("缺少只读库存入口，配置不应要求机器状态",missing);}
        try{return ((FurnaceReader.Observation)method.invoke(reader,endpoint)).toData();}
        catch(InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof ReflectiveOperationException){throw (ReflectiveOperationException)cause;}if(cause instanceof RuntimeException){throw (RuntimeException)cause;}if(cause instanceof Error){throw (Error)cause;}throw new AssertionError(cause);}
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {checks++;try{action.run();}catch(ReflectiveOperationException expected){return;}throw new AssertionError(message);}
    private static void rejectMutation(Action action)throws Exception {checks++;try{action.run();}catch(UnsupportedOperationException expected){return;}throw new AssertionError("纯数据可变");}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Stack {
        String identity,tag;int count,limit=64;Object delegate=new Object();
        Stack(String identity,int count,String tag){this.identity=identity;this.count=count;this.tag=tag;}
    }
    private static final class Guard {
        final Stack stack;final String identity,tag;final int count,limit;final Object delegate;
        Guard(Stack stack){this.stack=stack;identity=stack.identity;tag=stack.tag;count=stack.count;limit=stack.limit;delegate=stack.delegate;}
        boolean stable(){return identity==stack.identity&&tag==stack.tag&&count==stack.count&&limit==stack.limit&&delegate==stack.delegate;}
    }
    private static final class Fake implements FurnaceReader.Access {
        Object world=new Object(),tile=new Object();boolean server=true,remote,loaded=true,exact=true,usable=true,copySame;
        int dimension,size=3,limit=64,forbiddenCalls,copyCalls,itemCalls,copiesBeforeMetadata=-1,permissionCalls,tileCalls,loadedCalls,worldCalls;
        int itemAt,copyAt,permissionAt,tileAt,loadedAt,worldAt;long clock;double distance=20.25;
        final Stack[] slots={new Stack("ore",3,"{a:1}"),new Stack("fuel",4,null),new Stack("old-product",2,null)};
        Stack lastCopy;Runnable itemMutation,copyMutation,permissionMutation,tileMutation,loadedMutation,worldMutation;
        public long nanoTime(){return clock;}public boolean serverPlayer(){return server;}
        public Object world(){worldCalls++;if(worldCalls==worldAt&&worldMutation!=null){worldMutation.run();}return world;}
        public boolean remote(Object ignored){return remote;}public int dimension(){return dimension;}
        public boolean loaded(Object ignored,Endpoint endpoint){loadedCalls++;if(loadedCalls==loadedAt&&loadedMutation!=null){loadedMutation.run();}return loaded;}
        public Object tile(Object ignored,Endpoint endpoint){tileCalls++;if(tileCalls==tileAt&&tileMutation!=null){tileMutation.run();}return tile;}
        public boolean exactFurnace(Object ignored){return exact;}public boolean reachable(Endpoint endpoint){return Double.isFinite(distance)&&distance>=0&&distance<=20.25;}
        public boolean usable(Object ignored){permissionCalls++;if(permissionCalls==permissionAt&&permissionMutation!=null){permissionMutation.run();}return usable;}
        public int size(Object ignored){return size;}public int limit(Object ignored){return limit;}
        public Object stack(Object ignored,int index){return slots[index];}
        public Object copy(Object value){copyCalls++;if(copyCalls==copyAt&&copyMutation!=null){copyMutation.run();}if(value==null){return null;}Stack raw=(Stack)value;if(copySame){return raw;}Stack result=new Stack(raw.identity,raw.count,raw.tag);result.delegate=raw.delegate;result.limit=raw.limit;lastCopy=result;return result;}
        public Object freeze(Object value){return value==null?null:new Guard((Stack)value);}
        public boolean stable(Object guard){return guard==null||((Guard)guard).stable();}
        public Map<String,Object> item(Object value){itemCalls++;if(copiesBeforeMetadata<0){copiesBeforeMetadata=copyCalls;}Stack stack=(Stack)value;Map<String,Object> data=new LinkedHashMap<String,Object>();data.put("identity",stack==null?null:stack.identity+(stack.tag==null?"":stack.tag));data.put("count",stack==null?0:stack.count);data.put("stackLimit",stack==null?64:stack.limit);if(itemCalls==itemAt&&itemMutation!=null){itemMutation.run();}return data;}
        public boolean inventoryUnchanged(Object ignored,Object[] raw,Object[] frozen,int expectedLimit){
            if(limit!=expectedLimit){return false;}for(int index=0;index<3;index++){if(slots[index]!=raw[index]){return false;}Stack a=slots[index],b=(Stack)frozen[index];if(a==null?b!=null:b==null||a.count!=b.count||a.limit!=b.limit||!Objects.equals(a.identity,b.identity)||!Objects.equals(a.tag,b.tag)){return false;}}return true;
        }
        private AssertionError forbidden(){forbiddenCalls++;return new AssertionError("库存读取禁止timer/recipe/fuel/side/slot-rule查询");}
        public int[] timers(Object ignored){throw forbidden();}
        public boolean unchanged(Object ignored,Object[] raw,Object[] frozen,int[] timers,int expectedLimit){throw forbidden();}
        public Object recipe(Object subject){throw forbidden();}public int fuel(Object subject){throw forbidden();}
        public int[] accessible(Object tile,int side){throw forbidden();}public boolean valid(Object tile,int slot,Object subject){throw forbidden();}
        public boolean insert(Object tile,int slot,Object subject,int side){throw forbidden();}public boolean extract(Object tile,int slot,Object subject,int side){throw forbidden();}
    }
}
