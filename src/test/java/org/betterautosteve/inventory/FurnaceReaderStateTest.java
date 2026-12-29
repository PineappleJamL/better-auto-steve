package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** 被动事实读取不查询配方、燃料或槽规则，也不跨未知观察缺口复用lifetime。 */
public final class FurnaceReaderStateTest {
    private static int checks;
    private FurnaceReaderStateTest() { }
    public static void main(String[] args)throws Exception {
        Fake fake=new Fake();FurnaceReader reader=new FurnaceReader(fake,"world");
        Map<String,Object> first=capture(reader,station(1));
        check(first.keySet().equals(new HashSet<String>(Arrays.asList("kind","executable","station","lifetime","slots","burnTime","currentItemBurnTime","cookTime"))),"仅发布严格被动事实字段");
        check("furnace-state-observation".equals(first.get("kind"))&&Boolean.FALSE.equals(first.get("executable")),"事实不授执行");
        check(first.get("burnTime").equals(12345)&&first.get("currentItemBurnTime").equals(24000)&&first.get("cookTime").equals(97),"三个原生int完整保留");
        check(UUID.fromString((String)first.get("lifetime")).toString().equals(first.get("lifetime")),"lifetime规范随机UUID");
        check(first.get("station").equals(station(1).toData())&&((List<?>)first.get("slots")).size()==3,"同站点完整三物理槽");
        check(slot(first,0).get("identity").equals("ore{a:1}")&&slot(first,0).get("count").equals(3),"非空身份和NBT纯值保留");
        check(fake.queries==0&&fake.copyCalls==3,"非空三槽只深拷贝，无配方燃料事件槽规则查询");
        rejectMutation(()->first.clear());rejectMutation(()->((Map<?,?>)first.get("station")).clear());
        rejectMutation(()->((List<?>)first.get("slots")).clear());rejectMutation(()->slot(first,0).clear());
        fake.slots[0].count=2;fake.slots[0].tag="{a:2}";fake.timers[0]--;fake.timers[2]++;
        Map<String,Object> next=capture(reader,station(1));
        check(next.get("lifetime").equals(first.get("lifetime"))&&slot(next,0).get("count").equals(2)&&next.get("cookTime").equals(98),"连续新读接受真实自然变化而不伪造进度");
        check(slot(first,0).get("count").equals(3)&&slot(first,0).get("identity").equals("ore{a:1}")&&first.get("cookTime").equals(97),"后续现场变化不逃逸旧不可变帧");
        Map<String,Object> other=capture(new FurnaceReader(new Fake(),"world"),station(1));
        check(!other.get("lifetime").equals(first.get("lifetime")),"不同reader不能共享lifetime");
        Map<String,Object> blank=capture(new FurnaceReader(new Fake(true),"world"),station(1));
        check(slot(blank,0).get("identity")==null&&slot(blank,0).get("count").equals(0),"空槽原样零而无查询");
        invalidContexts();lateChanges();pins();
        check(fake.queries==0,"重复被动读取始终没有原生查询");
        System.out.println("FurnaceReaderStateTest: "+checks+" checks passed");
    }
    private static void invalidContexts()throws Exception {
        for(int kind=0;kind<13;kind++){
            Fake f=new Fake();
            switch(kind){case 0:f.loaded=false;break;case 1:f.server=false;break;case 2:f.remote=true;break;
                case 3:f.dimension=1;break;case 4:f.exact=false;break;case 5:f.usable=false;break;
                case 6:f.distance=20.26;break;case 7:f.distance=Double.NaN;break;case 8:f.distance=Double.POSITIVE_INFINITY;break;
                case 9:f.size=4;break;case 10:f.limit=0;break;case 11:f.distance=-1;break;case 12:f.copySame=true;break;default:throw new AssertionError();}
            reject(()->capture(new FurnaceReader(f,"world"),station(1)),"无效上下文拒绝："+kind);
            check(f.queries==0,"拒绝路径不查询："+kind);
            if(kind==0){check(f.tileReads==0,"未加载不getTile或强加载");}
        }
        for(Endpoint e:Arrays.asList(null,Endpoint.block("other",0,1,2,3,FurnaceReader.ADAPTER,1,0,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,2,0,-1),Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,1,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,0,1),Endpoint.block("world",0,1,2,3,"minecraft-chest",1,0,-1))){
            reject(()->capture(new FurnaceReader(new Fake(),"world"),e),"非整炉端点拒绝");
        }
        Fake f=new Fake();FurnaceReader reader=new FurnaceReader(f,"world");
        Throwable[] denied={null};Thread thread=new Thread(()->{try{capture(reader,station(1));}catch(Throwable error){denied[0]=error;}});
        thread.start();thread.join();check(denied[0] instanceof ReflectiveOperationException&&f.tileReads==0,"非owner读取在世界操作前拒绝");
        check(capture(reader,station(1)).get("lifetime")!=null,"首次非owner失败不建立半帧或pin");
    }
    private static void lateChanges()throws Exception {
        Fake probe=new Fake();capture(new FurnaceReader(probe,"world"),station(1));
        for(int kind=0;kind<18;kind++){
            Fake f=new Fake();
            if(kind==0){f.itemAt=1;f.itemMutation=()->f.slots[2].count++;}
            else if(kind==1){f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0].count--;}
            else if(kind==2){f.copyAt=probe.copyCalls;f.copyMutation=()->f.slots[0].tag="late";}
            else if(kind==3){f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0].delegate=new Delegate();}
            else if(kind==4){f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0].delegate.referent=new Object();}
            else if(kind==5){f.itemAt=probe.itemCalls;f.itemMutation=()->f.timers[2]++;}
            else if(kind==6){f.copyAt=probe.copyCalls;f.copyMutation=()->f.timers[0]++;}
            else if(kind==7){f.permissionAt=2;f.permissionMutation=()->f.tile=new Object();}
            else if(kind==8){f.permissionAt=2;f.permissionMutation=()->f.slots[0].count--;}
            else if(kind==9){f.permissionAt=2;f.permissionMutation=()->f.world=new Object();}
            else if(kind==10){f.permissionAt=2;f.permissionMutation=()->f.loaded=false;}
            else if(kind==11){f.permissionAt=2;f.permissionMutation=()->f.usable=false;}
            else if(kind==12){f.copyAt=1;f.copyMutation=()->f.clock=50000001L;}
            else if(kind==13){f.itemAt=probe.itemCalls;f.itemMutation=()->f.lastCopy.count++;}
            else if(kind==14){f.itemAt=probe.itemCalls;f.itemMutation=()->f.slots[0]=new Stack("ore",3,"{a:1}");}
            else if(kind==15){f.tileAt=probe.tileReads;f.tileMutation=()->f.slots[0].count--;}
            else if(kind==16){f.tileAt=probe.tileReads;f.tileMutation=()->f.timers[2]++;}
            else{f.loadedAt=probe.loadedCalls;f.loadedMutation=()->f.slots[1].count--;}
            if(kind==12){check(capture(new FurnaceReader(f,"world"),station(1))!=null,"慢复制完成完整原状态核验");}
            else{reject(()->capture(new FurnaceReader(f,"world"),station(1)),"晚回调破坏原栈/副本/委托/计时/权限/世界/tile整帧拒："+kind);}
            check(f.queries==0,"晚变化拒绝也不执行查询："+kind);
        }
        Fake edge=new Fake();edge.copyAt=1;edge.copyMutation=()->edge.clock=50000000L;
        check(capture(new FurnaceReader(edge,"world"),station(1)).get("cookTime").equals(97),"合作预算恰好50ms仍可发布完整帧");
    }
    private static void pins()throws Exception {
        Fake f=new Fake();FurnaceReader reader=new FurnaceReader(f,"world");
        capture(reader,station(1));Object original=f.tile;f.tile=new Object();
        reject(()->capture(reader,station(1)),"同地址tile替换不能沿原lifetime接受");
        f.tile=original;reject(()->capture(reader,station(1)),"替换后恢复旧tile也不能弥合未知缺口");
        Fake moved=new Fake();FurnaceReader bound=new FurnaceReader(moved,"world");capture(bound,station(1));
        reject(()->capture(bound,station(2)),"同tile不能重绑另一物理地址");
        reject(()->capture(bound,station(1)),"改地址失败后不恢复连续性");
        Fake failed=new Fake();FurnaceReader first=new FurnaceReader(failed,"world");failed.copySame=true;
        reject(()->capture(first,station(1)),"失败首次拷贝不发布半帧");failed.copySame=false;failed.tile=new Object();
        Map<String,Object> recovered=capture(first,station(2));check(recovered.get("station").equals(station(2).toData()),"首次失败不pin旧tile或地址");
        Fake lost=new Fake();FurnaceReader gap=new FurnaceReader(lost,"world");capture(gap,station(1));lost.loaded=false;
        reject(()->capture(gap,station(1)),"已pin卸载形成未知观察缺口");lost.loaded=true;
        reject(()->capture(gap,station(1)),"重新加载不能恢复同lifetime连续性");
        Fake late=new Fake();FurnaceReader budget=new FurnaceReader(late,"world");capture(budget,station(1));
        late.copyAt=late.copyCalls+1;late.copyMutation=()->late.clock=50000001L;
        check(capture(budget,station(1))!=null,"已pin慢复制完整确认后保持观察连续性");
        late.clock=0;late.copyMutation=null;check(capture(budget,station(1))!=null,"后续观察仍沿同一真实lifetime完整核验");
    }
    private static Map<?,?> slot(Map<String,Object> data,int at){return (Map<?,?>)((List<?>)data.get("slots")).get(at);}
    private static Map<String,Object> capture(FurnaceReader reader,Endpoint station)throws ReflectiveOperationException {
        Method method;
        try{method=FurnaceReader.class.getMethod("captureState",Endpoint.class);}
        catch(NoSuchMethodException absent){throw new AssertionError("被动炉状态入口尚未实现",absent);}
        try{return ((FurnaceReader.Observation)method.invoke(reader,station)).toData();}
        catch(InvocationTargetException wrapped){Throwable cause=wrapped.getCause();if(cause instanceof ReflectiveOperationException){throw (ReflectiveOperationException)cause;}if(cause instanceof RuntimeException){throw (RuntimeException)cause;}if(cause instanceof Error){throw (Error)cause;}throw new AssertionError(cause);}
    }
    private static Endpoint station(int x){return Endpoint.block("world",0,x,2,3,FurnaceReader.ADAPTER,1,0,-1);}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception{try{action.run();throw new AssertionError(message);}catch(ReflectiveOperationException expected){checks++;}}
    private static void rejectMutation(Action action)throws Exception{try{action.run();throw new AssertionError("事实必须深不可变");}catch(UnsupportedOperationException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Delegate{Object referent=new Object();}
    private static final class Stack{String identity,tag;int count;Delegate delegate=new Delegate();Stack(String identity,int count,String tag){this.identity=identity;this.count=count;this.tag=tag;}}
    private static final class Guard {
        final Stack stack;final String identity,tag;final int count;final Delegate delegate;final Object referent;
        Guard(Stack stack){this.stack=stack;identity=stack.identity;tag=stack.tag;count=stack.count;delegate=stack.delegate;referent=delegate.referent;}
        boolean stable(){return stack.identity==identity&&stack.tag==tag&&stack.count==count&&stack.delegate==delegate&&delegate.referent==referent;}
    }
    private static final class Fake implements FurnaceReader.Access {
        Object world=new Object(),tile=new Object();boolean server=true,remote,loaded=true,exact=true,usable=true,copySame;
        int dimension,size=3,limit=64,tileReads,queries,copyCalls,itemCalls,permissionCalls,itemAt,copyAt,permissionAt,tileAt,loadedAt,loadedCalls;
        long clock;double distance=20.25;int[] timers={12345,24000,97};
        final Stack[] slots={new Stack("ore",3,"{a:1}"),new Stack("fuel",4,null),new Stack("plate",2,null)};
        Stack lastCopy;Runnable itemMutation,copyMutation,permissionMutation,tileMutation,loadedMutation;
        Fake(){ }Fake(boolean empty){if(empty){Arrays.fill(slots,null);}}
        public long nanoTime(){return clock;}public Object world(){return world;}public boolean serverPlayer(){return server;}
        public boolean remote(Object ignored){return remote;}public int dimension(){return dimension;}
        public boolean loaded(Object ignored,Endpoint e){loadedCalls++;if(loadedCalls==loadedAt&&loadedMutation!=null){loadedMutation.run();}return loaded;}
        public Object tile(Object ignored,Endpoint e){tileReads++;if(tileReads==tileAt&&tileMutation!=null){tileMutation.run();}return tile;}
        public boolean exactFurnace(Object ignored){return exact;}public boolean reachable(Endpoint e){return Double.isFinite(distance)&&distance>=0&&distance<=20.25;}
        public boolean usable(Object ignored){permissionCalls++;if(permissionCalls==permissionAt&&permissionMutation!=null){permissionMutation.run();}return usable;}
        public int size(Object ignored){return size;}public int limit(Object ignored){return limit;}
        public Object stack(Object ignored,int slot){return slots[slot];}
        public Object copy(Object value){copyCalls++;if(copyCalls==copyAt&&copyMutation!=null){copyMutation.run();}if(value==null){return null;}Stack s=(Stack)value;if(copySame){return s;}Stack copy=new Stack(s.identity,s.count,s.tag);copy.delegate=s.delegate;lastCopy=copy;return copy;}
        public Object freeze(Object value){return value==null?null:new Guard((Stack)value);}
        public boolean stable(Object value){return value==null||((Guard)value).stable();}
        public Map<String,Object> item(Object value){itemCalls++;Stack s=(Stack)value;Map<String,Object> m=new LinkedHashMap<String,Object>();m.put("identity",s==null?null:s.identity+(s.tag==null?"":s.tag));m.put("count",s==null?0:s.count);m.put("stackLimit",64);if(itemCalls==itemAt&&itemMutation!=null){itemMutation.run();}return m;}
        public int[] timers(Object ignored){return timers.clone();}
        public boolean unchanged(Object ignored,Object[] raw,Object[] frozen,int[] expected,int expectedLimit){
            if(!Arrays.equals(expected,timers)||expectedLimit!=limit){return false;}
            for(int at=0;at<3;at++){if(raw[at]!=slots[at]){return false;}Stack a=slots[at],b=(Stack)frozen[at];if(a==null?b!=null:b==null||a.count!=b.count||!Objects.equals(a.identity,b.identity)||!Objects.equals(a.tag,b.tag)){return false;}}return true;
        }
        private AssertionError query(){queries++;return new AssertionError("被动状态禁止配方/燃料/侧面/槽规则查询");}
        public Object recipe(Object input){throw query();}public int fuel(Object input){throw query();}
        public int[] accessible(Object tile,int side){throw query();}public boolean valid(Object tile,int slot,Object input){throw query();}
        public boolean insert(Object tile,int slot,Object input,int side){throw query();}public boolean extract(Object tile,int slot,Object input,int side){throw query();}
    }
}
