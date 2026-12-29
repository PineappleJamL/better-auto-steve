package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 只读熔炉稳定快照的离线边界；不替代原生机器加工实测。 */
public final class FurnaceReaderTest {
    private static int checks;
    /** 跨配置消息契约复用真实Reader和普通Access替身，不手造观察对象或Minecraft类型。 */
    public static FurnaceReader.Observation configurationObservation(Endpoint station) throws ReflectiveOperationException {
        return new FurnaceReader(new Fake(), "world").capture(station);
    }
    public static void main(String[] args) throws Exception {
        if(args.length>0){if(args[0].equals("late")){lateCallbacks();}else if(args[0].equals("query-guards")){queryDelegateGuards();}
            else if(args[0].equals("result-guards")){sharedResultGuards();}else if(args[0].equals("tag-loader")){nativeTagLoader();}else{budgetStops();}return;}
        nativeSlotsMapping();
        nativeDelegateFields();
        nativeRawFields();
        nativeTagLoader();
        lateDelegates();
        queryDelegateGuards();sharedResultGuards();
        Fake f=new Fake(); Map<String,Object> data=new FurnaceReader(f,"world").capture(station()).toData();
        check(Boolean.FALSE.equals(data.get("executable")),"观察不能授予执行资格");
        check(data.get("burnTime").equals(12345)&&data.get("currentItemBurnTime").equals(24000)
                &&data.get("cookTime").equals(97),"三个原生int保持真实值，不由有写副作用的缩放getter推算");
        check(((List<?>)data.get("slots")).size()==3&&((Map<?,?>)data.get("recipeResult")).get("count").equals(2),"完整三槽及真实多件配方返回量保持");
        check(data.get("fuelBurnTime").equals(777)&&f.recipeInput!=f.slots[0]&&f.fuelInput!=f.slots[1]
                &&f.recipeInput!=f.fuelInput,"配方及燃料查询只收到各自原生副本");
        check(f.slots[0].count==3&&f.slots[1].count==4&&f.recipeResult.count==2,"查询不改变现场与注册表共享返回");
        f.slots[0].count=1;f.recipeResult.count=7;f.sideSlots[0]=0;
        check(((Map<?,?>)((List<?>)data.get("slots")).get(0)).get("count").equals(3)
                &&((Map<?,?>)data.get("recipeResult")).get("count").equals(2),"结果不逃逸原生物品或注册表共享对象");
        rejectMutation(()->data.put("burnTime",0));
        rejectMutation(()->((Map<?,?>)((List<?>)data.get("slots")).get(0)).clear());
        rejectMutation(()->((List<?>)data.get("sides")).clear());

        Fake empty=new Fake();Arrays.fill(empty.slots,null);
        Map<String,Object> blank=new FurnaceReader(empty,"world").capture(station()).toData();
        check(blank.get("recipeResult")==null&&blank.get("fuelBurnTime")==null
                &&empty.queries==0,"空输入燃料保持未查询，不能伪造零或空配方事实");
        Map<?,?> firstSide=(Map<?,?>)((List<?>)blank.get("sides")).get(0);
        check(((Map<?,?>)((List<?>)firstSide.get("rules")).get(0)).get("queried").equals(false),"空槽侧面规则明确未查询");

        for(int kind=0;kind<32;kind++){
            Fake bad=new Fake();
            switch(kind){
                case 0:bad.loaded=false;break;case 1:bad.server=false;break;case 2:bad.remote=true;break;
                case 3:bad.dimension=1;break;case 4:bad.exact=false;break;case 5:bad.usable=false;break;
                case 6:bad.distance=Math.nextUp(20.25);break;case 7:bad.distance=Double.NaN;break;
                case 8:bad.distance=Double.POSITIVE_INFINITY;break;case 9:bad.size=4;break;
                case 10:bad.sideSlots=new int[]{1,1};break;case 11:bad.sideSlots=new int[]{3};break;
                case 12:bad.sideSlots=new int[]{0,1,2,0};break;case 13:bad.callback=()->bad.timers[0]++;break;
                case 14:bad.callback=()->bad.slots[0].count--;break;case 15:bad.callback=()->bad.tile=new Object();break;
                case 16:bad.callback=()->bad.loaded=false;break;case 17:bad.callback=()->bad.usable=false;break;
                case 18:bad.copySame=true;break;case 19:bad.mutateRecipe=true;break;case 20:bad.mutateFuel=true;break;
                case 21:bad.mutateRule=true;break;case 22:bad.callback=()->bad.world=new Object();break;
                case 23:bad.callback=()->bad.dimension=1;break;case 24:bad.callback=()->bad.distance=21;break;
                case 25:bad.copyCallback=()->bad.slots[0].count--;break;
                case 26:bad.callback=()->bad.slots[0]=new Stack("ore",3);break;
                case 27:bad.callback=()->bad.timers[2]++;break;
                case 28:bad.callback=()->bad.clock=50000001;break;
                case 29:bad.fuelValue=-1;break;case 30:bad.callback=()->bad.exact=false;break;
                case 31:bad.distance=-1;break;default:throw new AssertionError();
            }
            if(kind==28){check(new FurnaceReader(bad,"world").capture(station())!=null,"慢稳定回调完成完整读取");}
            else{reject(()->new FurnaceReader(bad,"world").capture(station()),"未知或读取变化必须拒绝："+kind);}
            if(kind==0){check(bad.tileReads==0,"未加载在getTile之前拒绝，不强加载");}
        }
        Fake edge=new Fake();edge.distance=20.25;new FurnaceReader(edge,"world").capture(station());checks++;
        Fake timerEdge=new Fake();timerEdge.callback=()->timerEdge.clock=50000000;
        new FurnaceReader(timerEdge,"world").capture(station());checks++;
        Fake zero=new Fake();zero.timers=new int[]{0,0,0};zero.slots[0]=null;
        Map<String,Object> zeroData=new FurnaceReader(zero,"world").capture(station()).toData();
        check(zeroData.get("currentItemBurnTime").equals(0)&&zero.timers[1]==0,"零总燃时保持零，不调用有写副作用的原生显示getter");
        for(Endpoint e:Arrays.asList(Endpoint.block("other",0,1,2,3,FurnaceReader.ADAPTER,1,0,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,2,0,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,1,-1),
                Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,0,1),
                Endpoint.block("world",0,1,2,3,"minecraft-chest",1,0,-1))){
            reject(()->new FurnaceReader(new Fake(),"world").capture(e),"不匹配的观察端点拒绝");
        }
        FurnaceReader threaded=new FurnaceReader(new Fake(),"world");boolean[] denied={false};
        Thread thread=new Thread(()->{try{threaded.capture(station());}catch(ReflectiveOperationException expected){denied[0]=true;}});
        thread.start();thread.join();check(denied[0],"拒绝跨线程世界访问");
        Fake changedWorld=new Fake();FurnaceReader bound=new FurnaceReader(changedWorld,"world");changedWorld.world=new Object();
        reject(()->bound.capture(station()),"旧Reader不能用同维度新世界冒充原worldKey");
        lateCallbacks();budgetStops();
        System.out.println("FurnaceReaderTest: "+checks+" checks passed");
    }
    private static void nativeSlotsMapping()throws Exception{
        // 精确1614映射：n是三槽数组，k是static int[]侧面槽；直接覆盖产品终检实际调用的反射路径。
        SrgFurnace mapped=new SrgFurnace();
        Object[] slots=FurnaceReader.nativeSlots(mapped,Object.class);
        check(slots==mapped.field_145957_n,"SRG-only对象必须读真实n三槽，不能把静态k侧面数组当库存");
        check(SrgFurnace.field_145962_k.length==1&&SrgFurnace.field_145962_k[0]==2,"读取三槽不能修改静态侧面数组");
        McpFurnace mcp=new McpFurnace();
        check(FurnaceReader.nativeSlots(mcp,Object.class)==mcp.furnaceItemStacks,"MCP原生字段别名继续支持");
        for(Object value:new Object[]{null,new int[3],new String[3],new Object[2],new Object[4]}){
            reject(()->FurnaceReader.nativeSlots(new SlotField(value),Object.class),"原生数组必须精确类型且恰好三槽");
        }
    }
    private static final class SrgFurnace{
        private final Object[] field_145957_n={new Object(),null,new Object()};
        private static final int[] field_145962_k={2};
    }
    private static final class McpFurnace{private final Object[] furnaceItemStacks=new Object[3];}
    private static final class SlotField{private final Object field_145957_n;SlotField(Object value){field_145957_n=value;}}
    private static void nativeDelegateFields()throws Exception{
        for(int kind=0;kind<4;kind++){
            DelegateStack stack=new DelegateStack();
            FurnaceReader.DelegateState frozen=FurnaceReader.delegateFields(stack,DelegateStack.class,Object.class,DelegateRef.class,Delegate.class);
            check(frozen.unchanged(),"直接字段冻结不能改变原始委托");
            if(kind==0){((Delegate)stack.delegate).referant=new Object();}
            else if(kind==1){stack.delegate=new Delegate();}
            else if(kind==2){((Delegate)stack.delegate).name=new String("test:item");}
            else{((Delegate)stack.delegate).type=String.class;}
            check(!frozen.unchanged(),"原生等值遗漏的委托引用或原地字段变化必须直接捕获："+kind);
        }
        DelegateStack unknown=new DelegateStack();unknown.delegate=new UnknownDelegate();
        reject(()->FurnaceReader.delegateFields(unknown,DelegateStack.class,Object.class,DelegateRef.class,Delegate.class),"未知委托实现拒绝，不调用get");
        DelegateStack nullDelegate=new DelegateStack();nullDelegate.delegate=null;
        reject(()->FurnaceReader.delegateFields(nullDelegate,DelegateStack.class,Object.class,DelegateRef.class,Delegate.class),"空委托拒绝");
        DelegateStack wrongType=new DelegateStack();((Delegate)wrongType.delegate).type=String.class;
        reject(()->FurnaceReader.delegateFields(wrongType,DelegateStack.class,Object.class,DelegateRef.class,Delegate.class),"委托type必须是物品类型");
        DelegateStack wrongTarget=new DelegateStack();((Delegate)wrongTarget.delegate).referant=null;
        reject(()->FurnaceReader.delegateFields(wrongTarget,DelegateStack.class,Object.class,DelegateRef.class,Delegate.class),"空referant拒绝");
        reject(()->FurnaceReader.delegateFields(new StaticDelegateStack(),StaticDelegateStack.class,Object.class,DelegateRef.class,Delegate.class),"静态delegate字段不冒充原栈委托");
        reject(()->FurnaceReader.delegateFields(new DelegateStack(),DelegateStack.class,Object.class,DelegateRef.class,OpenDelegate.class),"非final委托实现拒绝");
    }
    private interface DelegateRef{}
    private static class OpenDelegate implements DelegateRef{}
    private static final class UnknownDelegate implements DelegateRef{}
    private static final class Delegate implements DelegateRef{
        Object referant=new Object();String name="test:item";Class<?> type=Object.class;
    }
    private static final class DelegateStack{DelegateRef delegate=new Delegate();}
    private static final class StaticDelegateStack{static DelegateRef delegate=new Delegate();}
    private static void nativeRawFields()throws Exception{
        RawStack first=new RawStack(),second=new RawStack();
        FurnaceReader.NativeStackState a=FurnaceReader.nativeStackFields(first,RawStack.class,Object.class,Object.class,DelegateRef.class,Delegate.class);
        FurnaceReader.NativeStackState b=FurnaceReader.nativeStackFields(second,RawStack.class,Object.class,Object.class,DelegateRef.class,Delegate.class);
        check(a.countField==b.countField&&a.itemField==b.itemField&&a.damageField==b.damageField&&a.tagField==b.tagField,
                "同类栈反复核验须复用已解析的 SRG 字段");
        first.field_77994_a++;
        check(!a.unchanged()&&b.unchanged(),"仅复用字段，独立读取每个栈的内容");
        reject(()->FurnaceReader.nativeStackFields(second,RawStack.class,Object.class,String.class,DelegateRef.class,Delegate.class),
                "缓存命中仍核验字段类型");
        for(int kind=0;kind<4;kind++){
            RawStack stack=new RawStack();
            FurnaceReader.NativeStackState guard=FurnaceReader.nativeStackFields(stack,RawStack.class,Object.class,Object.class,DelegateRef.class,Delegate.class);
            check(guard.unchanged(),"SRG-only原生原始字段守卫基线保持");
            if(kind==0){stack.field_151002_e=new Object();}else if(kind==1){stack.field_77994_a++;}
            else if(kind==2){stack.field_77991_e++;}else{stack.field_77990_d=new Object();}
            check(!guard.unchanged(),"共享配方栈原始item/count/damage/tag变化必须直接拒绝："+kind);
        }
        RawStack unknown=new RawStack();unknown.field_77990_d=new Object();
        reject(()->FurnaceReader.nativeStackFields(unknown,RawStack.class,Object.class,Object.class,DelegateRef.class,Delegate.class),"未知NBT必须在复制或equals前拒绝");
    }
    private static final class RawStack{
        Object field_151002_e=new Object(),field_77990_d;int field_77994_a=2,field_77991_e;
        DelegateRef delegate=new Delegate();
    }
    private static void nativeTagLoader()throws Exception{
        ClassLoader trusted=FurnaceReader.class.getClassLoader();String name=TagShape.class.getName();
        check(FurnaceReader.sameNativeType(new TagShape(),name,trusted),"受信任加载器的精确类保持可读");
        byte[] bytes;
        try(InputStream input=FurnaceReaderTest.class.getResourceAsStream("/"+name.replace('.','/')+".class")){
            if(input==null){throw new AssertionError("普通测试类字节缺失");}
            ByteArrayOutputStream data=new ByteArrayOutputStream();int value;
            while((value=input.read())!=-1){if(data.size()>8192){throw new AssertionError("普通测试类字节超限");}data.write(value);}
            bytes=data.toByteArray();
        }
        Object shadow=new ClassLoader(trusted){Class<?> define(){return defineClass(name,bytes,0,bytes.length);}}.define().getDeclaredConstructor().newInstance();
        check(shadow.getClass().getName().equals(name)&&shadow.getClass()!=TagShape.class,"仅普通同名类由另一加载器定义，没有伪Minecraft类");
        check(!FurnaceReader.sameNativeType(shadow,name,trusted),"自身加载器反查同名类不能冒充原生NBT精确类");
    }
    public static final class TagShape{public TagShape(){}}
    private static void lateDelegates()throws Exception{
        Fake probe=new Fake();new FurnaceReader(probe,"world").capture(station());
        for(int kind=0;kind<4;kind++){
            Fake late=new Fake();late.itemAt=probe.itemCalls;
            if(kind==0){late.lateItem=()->((Delegate)late.slots[0].delegate).referant=new Object();}
            else if(kind==1){late.lateItem=()->late.slots[0].delegate=new Delegate();}
            else if(kind==2){late.lateItem=()->((Delegate)late.slots[0].delegate).name="late";}
            else{late.lateItem=()->((Delegate)late.slots[0].delegate).type=String.class;}
            reject(()->new FurnaceReader(late,"world").capture(station()),"最后另一槽物品钩子改已读槽委托必须整读拒绝："+kind);
        }
        Fake early=new Fake();early.itemAt=1;early.lateItem=()->early.slots[2].delegate=new Delegate();
        reject(()->new FurnaceReader(early,"world").capture(station()),"首个物品钩子前必须已冻结全部三槽委托");
    }
    private static void queryDelegateGuards()throws Exception{
        for(int query=1;query<=5;query++){
            Fake changed=new Fake();changed.replaceQueryDelegate=query;
            reject(()->new FurnaceReader(changed,"world").capture(station()),"查询替换副本委托但身份Map不变仍须拒绝："+query);
        }
    }
    private static void sharedResultGuards()throws Exception{
        for(int kind=0;kind<5;kind++){
            Fake changed=new Fake();changed.slots[2]=null;
            if(kind==0){changed.fuelCallback=()->changed.recipeResult.count++;}
            else if(kind==1){changed.fuelCallback=()->changed.recipeResult.delegate=new Delegate();}
            else if(kind==2){changed.fuelCallback=()->((Delegate)changed.recipeResult.delegate).referant=new Object();}
            else if(kind==3){changed.fuelCallback=()->changed.recipeResult.identity="changed";}
            else{changed.fuelCallback=()->changed.recipeResult.tag="changed";}
            reject(()->new FurnaceReader(changed,"world").capture(station()),"后续燃料查询改变共享配方栈必须整读拒绝："+kind);
        }
    }
    private static void lateCallbacks()throws Exception{
        Fake probe=new Fake();new FurnaceReader(probe,"world").capture(station());
        for(int kind=0;kind<5;kind++){
            Fake late=new Fake();
            Runnable mutation=kind%2==0?()->late.timers[2]++:()->late.slots[0].count--;
            if(kind==4){late.copyAt=probe.copyCalls;late.lateCopy=()->late.slots[0].tag="changed";}
            else if(kind<2){late.copyAt=probe.copyCalls;late.lateCopy=mutation;}
            else{late.itemAt=probe.itemCalls;late.lateItem=mutation;}
            reject(()->new FurnaceReader(late,"world").capture(station()),"最后copy/item修改计时或已读前槽必须整读拒绝："+kind);
        }
    }
    private static void budgetStops()throws Exception{
        Fake recipe=new Fake();recipe.callback=()->recipe.clock=50000001;
        check(new FurnaceReader(recipe,"world").capture(station())!=null&&recipe.fuelCalls>0,"慢配方仍完整复核燃料及权限");
        Fake insert=new Fake();insert.insertClock=true;
        check(new FurnaceReader(insert,"world").capture(station())!=null&&insert.extractCalls>0,"慢槽规则仍完整核验");
        Fake copy=new Fake();copy.copyCallback=()->copy.clock=50000001;
        check(new FurnaceReader(copy,"world").capture(station())!=null&&copy.copyCalls>1,"慢原生copy仍完整复核");
        Fake fuel=new Fake();fuel.fuelClock=true;
        check(new FurnaceReader(fuel,"world").capture(station())!=null&&fuel.validCalls>0,"慢燃料仍完整核验槽许可");
        Fake item=new Fake();item.itemClock=true;
        check(new FurnaceReader(item,"world").capture(station())!=null&&item.copyCalls>0,"慢身份序列化仍完整复核");
    }
    private static Endpoint station(){return Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,0,-1);}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception{try{action.run();throw new AssertionError(message);}catch(ReflectiveOperationException expected){checks++;}}
    private static void rejectMutation(Action action)throws Exception{try{action.run();throw new AssertionError("结果必须不可变");}catch(UnsupportedOperationException expected){checks++;}}
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    private static final class Stack{String identity,tag;int count;DelegateRef delegate=new Delegate();Stack(String identity,int count){this.identity=identity;this.count=count;}}
    private static final class Fake implements FurnaceReader.Access{
        Object world=new Object(),tile=new Object();boolean loaded=true,server=true,remote,exact=true,usable=true,copySame,mutateRecipe,mutateFuel,mutateRule;
        int dimension,size=3,tileReads,queries,fuelValue=777,copyCalls,itemCalls,copyAt,itemAt,fuelCalls,extractCalls,validCalls,replaceQueryDelegate;
        int[] slotReads=new int[3];boolean insertClock,fuelClock,itemClock;double distance=20.25;long clock;
        int[] timers={12345,24000,97},sideSlots={2,1};
        Stack[] slots={new Stack("ore",3),new Stack("fuel",4),new Stack("plate",2)};
        Stack recipeResult=new Stack("plate",2);Object recipeInput,fuelInput;Runnable callback,copyCallback,lateCopy,lateItem,fuelCallback;
        @Override public long nanoTime(){return clock;}
        @Override public boolean serverPlayer(){return server;}
        @Override public Object world(){return world;}
        @Override public boolean remote(Object w){return remote;}
        @Override public int dimension(){return dimension;}
        @Override public boolean loaded(Object w,Endpoint e){return loaded;}
        @Override public Object tile(Object w,Endpoint e){tileReads++;return tile;}
        @Override public boolean exactFurnace(Object t){return exact;}
        @Override public boolean reachable(Endpoint e){return Double.isFinite(distance)&&distance>=0&&distance<=20.25;}
        @Override public boolean usable(Object t){return usable;}
        @Override public int size(Object t){return size;}
        @Override public int limit(Object t){return 64;}
        @Override public Object stack(Object t,int slot){slotReads[slot]++;return slots[slot];}
        @Override public Object copy(Object value){copyCalls++;if(copyCalls==copyAt&&lateCopy!=null){lateCopy.run();}if(value==null){return null;}if(copyCallback!=null){copyCallback.run();copyCallback=null;}Stack s=(Stack)value;if(copySame){return s;}Stack result=new Stack(s.identity,s.count);result.tag=s.tag;result.delegate=s.delegate;return result;}
        @Override public Object freeze(Object value)throws ReflectiveOperationException{return value==null?null:new FakeGuard((Stack)value);}
        @Override public boolean stable(Object guard)throws ReflectiveOperationException{return guard==null||((FakeGuard)guard).unchanged();}
        @Override public Map<String,Object> item(Object value){itemCalls++;Map<String,Object> m=new LinkedHashMap<String,Object>();Stack s=(Stack)value;m.put("identity",s==null?null:s.identity+(s.tag==null?"":s.tag));m.put("count",s==null?0:s.count);m.put("stackLimit",64);if(itemCalls==itemAt&&lateItem!=null){lateItem.run();}if(itemClock){clock=50000001;}return m;}
        @Override public int[] timers(Object t){return timers.clone();}
        @Override public boolean unchanged(Object t,Object[] raw,Object[] frozen,int[] expected,int limit){
            if(!Arrays.equals(expected,timers)||limit!=64){return false;}
            for(int slot=0;slot<3;slot++){
                if(raw[slot]!=slots[slot]){return false;}
                Stack a=slots[slot],b=(Stack)frozen[slot];
                if(a==null?b!=null:b==null||a.count!=b.count||!a.identity.equals(b.identity)||!java.util.Objects.equals(a.tag,b.tag)){return false;}
            }return true;
        }
        @Override public Object recipe(Object input){recipeInput=input;queries++;if(mutateRecipe){((Stack)input).count=1;}replaceDelegate(input,1);if(callback!=null){callback.run();callback=null;}return recipeResult;}
        @Override public int fuel(Object input){fuelCalls++;fuelInput=input;queries++;if(mutateFuel){((Stack)input).count=1;}replaceDelegate(input,2);if(fuelCallback!=null){fuelCallback.run();fuelCallback=null;}if(fuelClock){clock=50000001;}return fuelValue;}
        @Override public int[] accessible(Object t,int side){return sideSlots;}
        @Override public boolean valid(Object t,int slot,Object input){validCalls++;check(input!=slots[slot],"槽权限查询只用副本");if(mutateRule){((Stack)input).count=1;}replaceDelegate(input,3);return slot!=2;}
        @Override public boolean insert(Object t,int slot,Object input,int side){replaceDelegate(input,4);if(insertClock){clock=50000001;}return slot!=2;}
        @Override public boolean extract(Object t,int slot,Object input,int side){extractCalls++;replaceDelegate(input,5);return slot==2;}
        private void replaceDelegate(Object input,int query){
            if(replaceQueryDelegate==query){Stack stack=(Stack)input;Delegate before=(Delegate)stack.delegate,after=new Delegate();
                after.referant=before.referant;after.name=before.name;after.type=before.type;stack.delegate=after;}
        }
    }
    private static final class FakeGuard{
        final Stack stack;final String identity,tag;final int count;final FurnaceReader.DelegateState delegate;
        FakeGuard(Stack stack)throws ReflectiveOperationException{
            this.stack=stack;identity=stack.identity;tag=stack.tag;count=stack.count;
            delegate=FurnaceReader.delegateFields(stack,Stack.class,Object.class,DelegateRef.class,Delegate.class);
        }
        boolean unchanged()throws ReflectiveOperationException{return stack.identity==identity&&stack.tag==tag&&stack.count==count&&delegate.unchanged();}
    }
}
