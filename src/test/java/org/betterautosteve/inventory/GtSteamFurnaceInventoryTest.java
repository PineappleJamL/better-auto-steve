package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** 假端口验证只读协议与晚回调；不冒充真实GT发行反射或实机认证。 */
public final class GtSteamFurnaceInventoryTest {
    private static int checks;
    private GtSteamFurnaceInventoryTest(){ }
    public static void main(String[] args)throws Exception {
        copying();ownership();contexts();lateCallbacks();sideRules();declarations();
        System.out.println("GtSteamFurnaceInventoryTest: "+checks+" checks passed");
    }
    private static void copying()throws Exception {
        for(int kind=0;kind<3;kind++) {
            Fake f=new Fake();f.corruptCopy=kind;
            reject(()->new GtSteamFurnaceInventory(f,"world").captureInventory(station()),"原生copy不能用不同身份/数量/NBT冒充真实槽");
        }
        Fake f=new Fake();f.open=true;GtSteamFurnaceInventory helper=new GtSteamFurnaceInventory(f,"world");
        Map<String,Object> data=helper.captureInventory(station());
        check(data.size()==4&&data.get("kind").equals("gt-steam-furnace-inventory-observation")&&data.get("executable").equals(false),"纯库存四字段，不制造执行证书");
        check(((List<?>)data.get("slots")).size()==8&&slot(data,5).get("identity").equals("raw:nbt")&&slot(data,6).get("count").equals(2),"完整八物理槽含真实旧输出");
        check(f.usableCalls==2&&f.itemCalls==8&&f.forbidden==0,"原生窗口可保持打开；不访问加工/能源或配方状态");
        rejectMutation(data::clear);rejectMutation(()->((List<?>)data.get("slots")).clear());rejectMutation(()->slot(data,5).clear());
        f.slots[5].count=1;f.slots[6]=new Raw("old-product",3,"next");
        Map<String,Object> next=helper.captureInventory(station());
        check(slot(data,5).get("count").equals(3)&&slot(next,5).get("count").equals(1),"前帧纯数据不逃逸，后续库存可以自然变化");
        check(helper.validateStation(station())==f.tile,"配置验证只返回当前精确物理对象");
    }
    private static void ownership()throws Exception {
        for(int kind=0;kind<2;kind++) {
            Fake f=new Fake();if(kind==0){f.ownerName="";}else{f.ownerUuid=null;}
            reject(()->new GtSteamFurnaceInventory(f,"world").validateStation(station()),"空owner须在原权限查询前拒绝");
            check(f.usableCalls==0&&f.claims==0,"被动读取不能触发原生自动认领");
        }
    }
    private static void contexts()throws Exception {
        for(int kind=0;kind<17;kind++) {
            Fake f=new Fake();
            switch(kind){case 0:f.loaded=false;break;case 1:f.server=false;break;case 2:f.remote=true;break;case 3:f.dimension=1;break;
                case 4:f.distance=20.251;break;case 5:f.distance=Double.NaN;break;case 6:f.distance=Double.POSITIVE_INFINITY;break;case 7:f.distance=-1;break;
                case 8:f.exact=false;break;case 9:f.id=104;break;case 10:f.valid=false;break;case 11:f.dead=true;break;case 12:f.covered=true;break;
                case 13:f.slots=new Raw[9];break;case 14:f.usable=false;break;case 15:f.size=9;break;case 16:f.limit=65;break;default:throw new AssertionError();}
            reject(()->new GtSteamFurnaceInventory(f,"world").validateStation(station()),"非法上下文拒绝："+kind);
            if(kind==0){check(f.tileCalls==0,"未加载先拒，不读tile或强加载");}
            check(f.forbidden==0,"失败路径不访问机器运行状态");
        }
        for(Endpoint e:Arrays.asList(null,endpoint("other",0,-1),endpoint("world",5,-1),endpoint("world",6,0),
                Endpoint.block("world",0,1,4,2,GtSteamFurnaceInventory.ADAPTER,2,0,-1))) {
            Fake f=new Fake();reject(()->new GtSteamFurnaceInventory(f,"world").validateStation(e),"配置只允许当前整机anchor");
            check(f.tileCalls==0,"无效anchor不先访问世界");
        }
        Fake f=new Fake();GtSteamFurnaceInventory helper=new GtSteamFurnaceInventory(f,"world");Throwable[] error={null};
        Thread other=new Thread(()->{try{helper.validateStation(station());}catch(Throwable denied){error[0]=denied;}});other.start();other.join();
        check(error[0] instanceof ReflectiveOperationException&&f.tileCalls==0,"非owner线程在世界读取前拒绝");
        f.world=new Object();reject(()->helper.validateStation(station()),"worldKey相同也不能借新world对象");
    }
    private static void lateCallbacks()throws Exception {
        for(int kind=0;kind<9;kind++) {
            Fake f=new Fake();final int selected=kind;f.mutation=()->{
                if(selected==0){f.meta=new Object();}else if(selected==1){f.slots[7].count++;}else if(selected==2){f.slots=new Raw[8];}
                else if(selected==3){f.ownerName="changed-owner";}else if(selected==4){f.front=new Object();}else if(selected==5){f.main=new Object();}
                else if(selected==6){f.covered=true;}else if(selected==7){f.clock=50000001L;}else{f.lastCopy.tag="late-copy";}
            };
            if(kind==7){check(new GtSteamFurnaceInventory(f,"world").captureInventory(station())!=null,"稳定慢回调不以50ms误判库存失效");}
            else{reject(()->new GtSteamFurnaceInventory(f,"world").captureInventory(station()),"晚物品回调变更不发布库存："+kind);}
        }
        Fake f=new Fake();f.lateUsable=()->f.ownerName="changed-after-query";
        reject(()->new GtSteamFurnaceInventory(f,"world").validateStation(station()),"末权限回调也不能替换owner");
    }
    private static void sideRules()throws Exception {
        Fake f=new Fake();GtSteamFurnaceInventory helper=new GtSteamFurnaceInventory(f,"world");
        Object tile=helper.validateStation(station());Object guard=helper.sideGuard(tile,endpoint("world",5,1));
        check(helper.insert(tile,endpoint("world",5,1),new Raw("raw",1,"nbt"))&&helper.extract(tile,endpoint("world",6,0),new Raw("old-product",1,"")),"插取均走原Base侧面规则");
        check(f.insertCalls==1&&f.extractCalls==1,"没有直接meta绕过Base包装");
        f.front=new Object();check(!helper.stable(guard),"侧面守卫保存原权限结构");
        f.accessible=new int[]{5,5};reject(()->helper.sideGuard(tile,endpoint("world",5,1)),"重复侧槽拒绝");
        f.accessible=new int[]{5,8};reject(()->helper.sideGuard(tile,endpoint("world",5,1)),"越界侧槽拒绝");
        f.accessible=new int[]{6};reject(()->helper.sideGuard(tile,endpoint("world",5,1)),"不在原侧槽列表不授权");
        reject(()->helper.sideGuard(tile,endpoint("world",5,0)),"输入错误面拒绝");
        reject(()->helper.decr(tile,5,1),"不能借GT拆栈任意输入槽");
    }
    private static void declarations()throws Exception {
        Method field=GtSteamFurnaceInventory.class.getDeclaredMethod("direct",Class.class,Class.class,String.class);field.setAccessible(true);
        field.invoke(null,Fields.class,int.class,"value");checks++;
        rejectReflection(()->field.invoke(null,Fields.class,long.class,"value"));
        rejectReflection(()->field.invoke(null,Fields.class,int.class,"global"));
        rejectReflection(()->field.invoke(null,InheritedFields.class,int.class,"value"));
        Method method=GtSteamFurnaceInventory.class.getDeclaredMethod("method",Class.class,Class.class,Class[].class,String[].class);method.setAccessible(true);
        method.invoke(null,Fields.class,int.class,new Class<?>[0],new String[]{"query"});checks++;
        rejectReflection(()->method.invoke(null,InheritedFields.class,int.class,new Class<?>[0],new String[]{"query"}));
        rejectReflection(()->method.invoke(null,Fields.class,boolean.class,new Class<?>[0],new String[]{"query"}));
    }
    public static class Fields {public int value;public static int global;public int query(){return 1;}}
    public static final class InheritedFields extends Fields { }
    @SuppressWarnings("unchecked") private static Map<String,Object> slot(Map<String,Object> data,int index){return ((List<Map<String,Object>>)data.get("slots")).get(index);}
    private static Endpoint station(){return endpoint("world",0,-1);}
    private static Endpoint endpoint(String world,int slot,int side){return Endpoint.block(world,0,1,4,2,GtSteamFurnaceInventory.ADAPTER,1,slot,side);}
    private static final class Raw {String item,tag;int count;Raw(String item,int count,String tag){this.item=item;this.count=count;this.tag=tag;}}
    private static final class Frozen {final Raw raw;final String item,tag;final int count;Frozen(Raw value){raw=value;item=value.item;tag=value.tag;count=value.count;}boolean stable(){return item.equals(raw.item)&&Objects.equals(tag,raw.tag)&&count==raw.count;}}
    private static final class Gate {final Fake f;final Object world,tile,meta,array,owner,uuid,front,main;final boolean covered;
        Gate(Fake f){this.f=f;world=f.world;tile=f.tile;meta=f.meta;array=f.slots;owner=f.ownerName;uuid=f.ownerUuid;front=f.front;main=f.main;covered=f.covered;}
        boolean stable(){return f.world==world&&f.tile==tile&&f.meta==meta&&f.slots==array&&f.ownerName==owner&&f.ownerUuid==uuid&&f.front==front&&f.main==main&&f.covered==covered&&f.valid&&!f.dead;}}
    private static final class Fake implements GtSteamFurnaceInventory.Access {
        Object world=new Object(),tile=new Object(),meta=new Object(),front=new Object(),main=new Object();String ownerName="owner";UUID ownerUuid=UUID.randomUUID();
        Raw[] slots=new Raw[8];int[] accessible={5,6};boolean loaded=true,server=true,remote,exact=true,valid=true,dead,covered,usable=true,open;
        int dimension,id=103,size=8,limit=64,usableCalls,tileCalls,itemCalls,forbidden,claims,insertCalls,extractCalls,corruptCopy=-1;double distance=1;long clock;Runnable mutation,lateUsable;Raw lastCopy;
        Fake(){slots[5]=new Raw("raw",3,"nbt");slots[6]=new Raw("old-product",2,"");slots[7]=new Raw("unconfigured",1,"private");}
        public long nanoTime(){return clock;}
        public Object world(){return world;}
        public boolean serverPlayer(){return server;}
        public boolean remote(Object ignored){return remote;}
        public int dimension(){return dimension;}
        public boolean reachable(Endpoint ignored){return Double.isFinite(distance)&&distance>=0&&distance<=20.25;}
        public boolean loaded(Object ignored,Endpoint endpoint){return loaded;}
        public Object tile(Object ignored,Endpoint endpoint){tileCalls++;return tile;}
        public Object guard(Object value,Endpoint endpoint)throws ReflectiveOperationException {
            if(value!=tile||!exact||id!=103||!valid||dead||covered||slots.length!=8||ownerName==null||ownerName.isEmpty()||ownerUuid==null){throw new ReflectiveOperationException("raw guard");}return new Gate(this);
        }
        public boolean stable(Object guard){return ((Gate)guard).stable();}
        public boolean usable(Object ignored){usableCalls++;if(ownerName.isEmpty()){claims++;ownerName="claimed";}if(lateUsable!=null){Runnable run=lateUsable;lateUsable=null;run.run();}return usable;}
        public int size(Object ignored){return size;}
        public int limit(Object ignored){return limit;}
        public Object[] slots(Object ignored){return slots;}
        public int[] accessible(Object ignored,int side){return accessible.clone();}
        public boolean insert(Object ignored,int slot,Object stack,int side){insertCalls++;return true;}
        public boolean extract(Object ignored,int slot,Object stack,int side){extractCalls++;return true;}
        public Object decr(Object ignored,int slot,int count){throw new AssertionError("not a read");}
        public Object copy(Object value){if(value==null){return null;}Raw raw=(Raw)value;lastCopy=new Raw(raw.item,raw.count,raw.tag);if(corruptCopy==0){lastCopy.item="wrong";}else if(corruptCopy==1){lastCopy.count++;}else if(corruptCopy==2){lastCopy.tag="wrong";}return lastCopy;}
        public boolean equivalent(Object a,Object b){if(a==null||b==null){return a==b;}Raw x=(Raw)a,y=(Raw)b;return x.item.equals(y.item)&&x.count==y.count&&Objects.equals(x.tag,y.tag);}
        public Object freezeStack(Object value){return value==null?null:new Frozen((Raw)value);}
        public boolean stableStack(Object guard){return guard==null||((Frozen)guard).stable();}
        public Map<String,Object> item(Object value){itemCalls++;if(mutation!=null){Runnable run=mutation;mutation=null;run.run();}Raw raw=(Raw)value;
            Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("identity",raw==null?null:raw.item+":"+raw.tag);result.put("count",raw==null?0:raw.count);result.put("stackLimit",64);return result;}
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {checks++;try{action.run();}catch(ReflectiveOperationException|IllegalArgumentException expected){return;}throw new AssertionError(message);}
    private static void rejectReflection(Action action)throws Exception {checks++;try{action.run();}catch(InvocationTargetException expected){if(expected.getCause() instanceof ReflectiveOperationException){return;}throw expected;}throw new AssertionError("declaration accepted");}
    private static void rejectMutation(Runnable action){checks++;try{action.run();}catch(UnsupportedOperationException expected){return;}throw new AssertionError("mutable data");}
    private static void check(boolean valid,String message){checks++;if(!valid){throw new AssertionError(message);}}
}
