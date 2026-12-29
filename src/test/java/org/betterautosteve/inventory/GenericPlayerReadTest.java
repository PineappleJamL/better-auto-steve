package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.util.List;

/** 分tick只读完整主背包；替身时间和回调用于核预算与失效边界。 */
public final class GenericPlayerReadTest {
    private static final Endpoint BAG=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001",NearbyInventoryAdapter.BACKPACK,1,0);
    private static int checks;
    private GenericPlayerReadTest(){ }
    public static void main(String[] args)throws Exception {
        Method begin=GenericInventoryPort.class.getMethod("beginPlayerRead",Endpoint.class);
        nativeArrayFence();
        Fake f=new Fake();for(int i=0;i<36;i++){f.raw[i]=new Raw("item-"+i,i+1);}
        GenericInventoryPort port=new GenericInventoryPort(f,"world");Object read=begin.invoke(port,BAG);
        List<Stack> result=complete(read,f);
        check(result.size()==36,"必须发布完整36槽");
        for(int i=0;i<36;i++){check(result.get(i).count==i+1&&result.get(i).item.equals("item-"+i+":original"),"每槽完整身份与数量保留");}
        check(f.now>50000000L&&f.writes==0,"累计超过旧50ms仍能分片完成且零写");
        System.out.println("Incremental player read: polls="+f.polls+", slotOperations="+(f.stackCalls+f.describeCalls)+", maximumPerPoll="+f.maximumOperations+", syntheticElapsedNs="+f.now);
        planningSearch(f);
        consecutiveSearch();
        freshPreflight();
        Fake synchronous=new Fake();for(int i=0;i<36;i++){synchronous.raw[i]=new Raw("item-"+i,i+1);}
        check(new GenericInventoryPort(synchronous,"world").readPlayer(BAG).size()==36&&synchronous.now>50000000L,"同步联合读取按结构有界，不因累计50ms误杀");
        System.out.println("Synchronous player read (same costs): slotOperations="+(synchronous.stackCalls+synchronous.describeCalls)+", syntheticElapsedNs="+synchronous.now);
        try{result.clear();throw new AssertionError("immutable");}catch(UnsupportedOperationException expected){checks++;}
        for(String change:new String[]{"array","replace","emptyInsert","count","nbt","permission","context","lastCallback"}){
            Fake invalid=new Fake();invalid.raw[0]=new Raw("first",1);invalid.raw[35]=new Raw("last",1);
            Object pending=begin.invoke(new GenericInventoryPort(invalid,"world"),BAG);
            for(int i=0;i<12;i++){poll(pending);}
            if("array".equals(change)){invalid.raw=invalid.raw.clone();}
            if("replace".equals(change)){invalid.raw[0]=new Raw("first",1);}
            if("emptyInsert".equals(change)){invalid.raw[2]=new Raw("late",1);}
            if("count".equals(change)){invalid.raw[0].count++;}
            if("nbt".equals(change)){invalid.raw[0].tag="changed";}
            if("permission".equals(change)){invalid.allowed=false;}
            if("context".equals(change)){invalid.inventory=new Object();}
            if("lastCallback".equals(change)){invalid.changeAtLastDescribe=true;}
            reject(()->complete(pending,invalid));
            check(invalid.writes==0,"失效观察不写物品："+change);
        }
        Fake cancelled=new Fake();Object pending=begin.invoke(new GenericInventoryPort(cancelled,"world"),BAG);poll(pending);
        pending.getClass().getMethod("discard").invoke(pending);int calls=cancelled.stackCalls+cancelled.describeCalls;
        reject(()->poll(pending));check(calls==cancelled.stackCalls+cancelled.describeCalls,"终止后零新增读取");
        Fake unknown=new Fake(){@Override public Object playerArray(Object inventory)throws ReflectiveOperationException {throw new ReflectiveOperationException("unknown native array");}};
        reject(()->complete(begin.invoke(new GenericInventoryPort(unknown,"world"),BAG),unknown));
        Fake latePermission=new Fake(){@Override public GenericInventoryPort.Value describe(Object value,int limit){GenericInventoryPort.Value result=super.describe(value,limit);if(describeCalls==144){allowed=false;}return result;}};
        reject(()->complete(begin.invoke(new GenericInventoryPort(latePermission,"world"),BAG),latePermission));
        Fake slow=new Fake(){@Override public GenericInventoryPort.Value describe(Object value,int limit){GenericInventoryPort.Value result=super.describe(value,limit);now+=3000000L;return result;}};
        complete(begin.invoke(new GenericInventoryPort(slow,"world"),BAG),slow);
        check(slow.polls>f.polls&&slow.maximumOperations<=4,"单槽回调超过2ms时让出当前片，不重新累计整包50ms");
        System.out.println("GenericPlayerReadTest: "+checks+" checks passed");
    }
    private static void planningSearch(Fake old)throws Exception {
        Fake full=new Fake();
        for(int slot=0;slot<36;slot++){full.raw[slot]=new Raw("item-"+slot,slot+1);}
        GenericInventoryPort port=new GenericInventoryPort(full,"world");
        GenericInventoryPort.PlayerRead search=port.beginBackpackSearch(BAG);
        List<Stack> result=null;
        int polls=0;
        for(;polls<512&&result==null;polls++){result=search.poll();}
        int work=full.stackCalls+full.describeCalls;
        check(result!=null&&result.size()==36&&result.get(35).count==36,"分帧发布完整主背包");
        check(polls<old.polls&&work*2==old.stackCalls+old.describeCalls,"同等满包模拟成本下，完成更早且槽读取和描述减半");
        search.requireSearchCurrent();
        search.searchFrame(BAG);
        check(work==full.stackCalls+full.describeCalls,"启动、材料及容量查询复用时零新增槽读取或物品描述");
        System.out.println("Full backpack search: polls "+old.polls+" -> "+polls+", slot operations "+(old.stackCalls+old.describeCalls)+" -> "+work);
        full.raw[35].tag="new-nbt";
        try{search.requireSearchCurrent();throw new AssertionError("必须刷新原槽NBT改变");}
        catch(GenericInventoryPort.BackpackChangedException expected){checks++;}
        full.allowed=false;
        try{search.requireSearchCurrent();throw new AssertionError("必须停止权限撤销");}
        catch(GenericInventoryPort.BackpackChangedException unexpected){throw new AssertionError("权限撤销不能当成背包刷新",unexpected);}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void consecutiveSearch()throws Exception {
        for(int occupied:new int[]{8,36}){
            Fake live=new Fake();live.stackCost=0;live.clockCost=0;live.describeCost=0;
            for(int slot=0;slot<occupied;slot++){live.raw[slot]=new Raw("carrier",1);}
            GenericInventoryPort port=new GenericInventoryPort(live,"world");
            int waits=0;
            for(int batch=0;batch<8;batch++){
                GenericInventoryPort.PlayerRead search=port.beginBackpackSearch(BAG);
                List<Stack> observed=null;
                for(int poll=0;poll<12&&observed==null;poll++){
                    int calls=live.stackCalls+live.describeCalls;
                    observed=search.poll();
                    check(live.stackCalls+live.describeCalls-calls<=32,"每片不得增加槽回调预算");
                    if(observed==null){waits++;}
                }
                check(observed!=null&&observed.size()==36&&observed.get(batch).count==1,"每件载体须重新核对完整背包");
                live.raw[batch]=new Raw("filled",1);
                try{search.requireSearchCurrent();throw new AssertionError("回执后上一轮观察不得再用");}
                catch(GenericInventoryPort.BackpackChangedException expected){checks++;}
            }
            System.out.println("8 backpack searches occupied="+occupied+" waits="+waits+" getters="+live.stackCalls+" descriptions="+live.describeCalls);
            check(live.stackCalls==8*72&&live.writes==0,"每次仍双读全部 36 槽");
            check(waits<=(occupied==8?16:32),"连续搬运不得为重复守卫或空槽物品描述额外等待");
        }
        Fake changed=new Fake();changed.clockCost=0;changed.stackCost=0;changed.describeCost=0;
        GenericInventoryPort.PlayerRead pending=new GenericInventoryPort(changed,"world").beginBackpackSearch(BAG);
        check(pending.poll()==null,"不能越过第一片的读取上限");
        changed.raw[0]=new Raw("late",1);
        reject(()->{while(pending.poll()==null){/* 跨刻读取 */}});
    }
    private static void freshPreflight()throws Exception {
        Fake live=new Fake();
        live.stackCost=live.describeCost=3000000L;
        for(int slot=0;slot<36;slot++){live.raw[slot]=new Raw("9:test:cell:3",slot+1);}
        GenericInventoryPort port=new GenericInventoryPort(live,"world");
        GenericInventoryPort.PlayerRead stale=port.beginBackpackSearch(BAG);
        check(stale.poll()==null,"普通检索依然按片让出");
        reject(stale::pollFresh);
        try{port.beginBackpackSearch(BAG).pollFresh();throw new AssertionError("高代价的满背包重读必须限时让出");}
        catch(ReflectiveOperationException expected){check(expected.getMessage().contains("耗时"),"单刻重读有独立时间预算");}
        live.stackCost=live.describeCost=100000L;
        live.clockCost=10000L;
        live.stackCalls=live.describeCalls=0;
        GenericInventoryPort.PlayerRead fresh=port.beginBackpackSearch(BAG);
        List<Stack> bag=fresh.pollFresh();
        check(bag.size()==36&&bag.get(35).count==36&&live.stackCalls==72&&live.describeCalls==72,
                "失效后可在原线程一次完成完整双读，不复用旧片");
        reject(fresh::pollFresh);
        final int[] probes={0};
        GenericFluidTransfer.Access access=(GenericFluidTransfer.Access)java.lang.reflect.Proxy.newProxyInstance(
                GenericPlayerReadTest.class.getClassLoader(),new Class<?>[]{GenericFluidTransfer.Access.class},(proxy,method,args)->{
                    if("pollInspectBackpackFluid".equals(method.getName())&&args.length==4){
                        check(args[0]==fresh&&args[2]==bag,"流体降级必须复用同一次物品检索");
                        if(++probes[0]<=36){return null;}
                        return java.util.Collections.singletonMap("water",36000L);
                    }
                    if("discardRead".equals(method.getName())){return null;}
                    throw new AssertionError("意外访问 "+method);
                });
        GenericFluidTransfer fluids=new GenericFluidTransfer(access);
        check(fluids.inspectFreshBackpackFluid(fresh,BAG,bag,new java.util.HashMap<>()).get("water")==36000L
                &&probes[0]==37,"每片只扫一槽也须完整发布");
        probes[0]=-100;
        reject(()->fluids.inspectFreshBackpackFluid(fresh,BAG,bag,new java.util.HashMap<>()));
        check(probes[0]==-63,"无进展的流体读取必须有界停止");
        live.raw[33].tag="private-nbt";
        try{fresh.requireSearchCurrent();throw new AssertionError("变化后不得继续使用旧读数");}
        catch(GenericInventoryPort.BackpackChangedException changed){
            check(changed.slot==33&&"test:cell@3".equals(changed.item),"原槽变化记录注册名和槽号，不输出标签");
        }
        live.raw[12]=new Raw("9:test:cell:3",13);
        try{fresh.requireSearchCurrent();throw new AssertionError("替换对象也必须刷新");}
        catch(GenericInventoryPort.BackpackChangedException changed){
            check(changed.slot==12&&"test:cell@3".equals(changed.item),"替换实物应标明首个变化槽位");
        }
        live.allowed=false;
        try{port.beginBackpackSearch(BAG).pollFresh();throw new AssertionError("降级不能越过权限");}
        catch(GenericInventoryPort.BackpackChangedException ex){throw new AssertionError("权限错误不能按物品变化重试",ex);}
        catch(ReflectiveOperationException expected){checks++;}
        check(live.writes==0,"只读预检不能写入物品");
    }
    @SuppressWarnings("unchecked")
    private static List<Stack> poll(Object read)throws Exception {
        try{return (List<Stack>)read.getClass().getMethod("poll").invoke(read);}
        catch(java.lang.reflect.InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw error;}
    }
    private static List<Stack> complete(Object read,Fake f)throws Exception {
        for(int i=0;i<512;i++){
            int before=f.stackCalls+f.describeCalls;List<Stack> values=poll(read);int operations=f.stackCalls+f.describeCalls-before;
            f.maximumOperations=Math.max(f.maximumOperations,operations);f.polls++;
            check(operations<=4,"每poll最多四次槽读取或描述");
            f.now+=20000000L;
            if(values!=null){return values;}
        }
        throw new AssertionError("读取必须有限完成");
    }
    private static void nativeArrayFence()throws Exception {
        Class<?> type=Class.forName(GenericInventoryPort.class.getName()+"$ReflectiveAccess");
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        Object access=unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type);
        Field bag=type.getDeclaredField("bag"),stack=type.getDeclaredField("stackType");bag.setAccessible(true);stack.setAccessible(true);
        NativeBag nativeBag=new NativeBag();bag.set(access,nativeBag);stack.set(access,Raw.class);
        Method array=type.getDeclaredMethod("playerArray",Object.class),same=type.getDeclaredMethod("playerSlotsSame",Object.class,Object.class,Object[].class);
        array.setAccessible(true);same.setAccessible(true);
        for(int size:new int[]{36,37}){
            nativeBag.mainInventory=new Raw[size];nativeBag.mainInventory[0]=new Raw("first",1);
            Raw[] main=nativeBag.mainInventory;Object contents=array.invoke(access,nativeBag);Object[] expected=java.util.Arrays.copyOf(main,36);
            check(contents==main&&Boolean.TRUE.equals(same.invoke(access,nativeBag,contents,expected)),"生产数组fence支持已由resolve认证的36主槽及Backhand副手布局");
            nativeBag.mainInventory[0]=new Raw("replacement",1);
            check(Boolean.FALSE.equals(same.invoke(access,nativeBag,contents,expected)),"原数组换槽引用拒绝");
            nativeBag.mainInventory=main.clone();
            check(Boolean.FALSE.equals(same.invoke(access,nativeBag,contents,expected)),"换原生数组拒绝");
        }
        nativeBag.mainInventory=new Raw[38];reject(()->array.invoke(access,nativeBag));
        reject(()->array.invoke(access,new Object()));
    }
    public static final class NativeBag {public Raw[] mainInventory=new Raw[36];}
    private static void reject(Action action)throws Exception {try{action.run();throw new AssertionError("必须拒绝变化");}catch(ReflectiveOperationException|IllegalStateException expected){checks++;}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private interface Action{void run()throws Exception;}
    private static final class Raw {final String item;int count;String tag="original";Raw(String item,int count){this.item=item;this.count=count;}}
    private static class Fake implements GenericInventoryPort.Access {
        Raw[] raw=new Raw[36];Object inventory=this;long now,describeCost=100000,clockCost=100000,stackCost=100000;int stackCalls,describeCalls,writes,polls,maximumOperations;boolean allowed=true,changeAtLastDescribe;
        public long nanoTime(){now+=clockCost;return now;}
        public Object resolve(Endpoint endpoint)throws ReflectiveOperationException {if(!allowed){throw new ReflectiveOperationException("permission");}return inventory;}
        public boolean passiveScope(Object inv,Endpoint endpoint){return allowed&&inv==inventory;}
        public int size(Object inv){return 36;}public int limit(Object inv){return 64;}
        public int[] accessible(Object inv,int side,int size){int[] result=new int[36];for(int i=0;i<36;i++){result[i]=i;}return result;}
        public Object stack(Object inv,int slot){stackCalls++;now+=stackCost;return raw[slot];}
        public GenericInventoryPort.Value describe(Object value,int limit){
            describeCalls++;now+=describeCost;
            if(changeAtLastDescribe&&describeCalls>=144){raw[2]=new Raw("late",1);changeAtLastDescribe=false;}
            Raw stack=(Raw)value;return new GenericInventoryPort.Value(stack==null?null:stack.item+":"+stack.tag,stack==null?0:stack.count,64,limit);
        }
        public Object freeze(Object value){Raw stack=(Raw)value;return stack==null?null:new Object[]{stack,stack.count,stack.tag};}
        public boolean stable(Object guard){if(guard==null){return true;}Object[] state=(Object[])guard;Raw stack=(Raw)state[0];return Integer.valueOf(stack.count).equals(state[1])&&stack.tag.equals(state[2]);}
        public Object playerArray(Object inv)throws ReflectiveOperationException {return raw;}
        public boolean playerSlotsSame(Object inv,Object array,Object[] expected){if(inv!=inventory||array!=raw||expected.length!=36){return false;}for(int i=0;i<36;i++){if(raw[i]!=expected[i]){return false;}}return true;}
        public Object copy(Object stack,int count){throw new AssertionError("copy mutation not used");}
        public boolean extractAllowed(Object inv,Endpoint e,Object stack){throw new AssertionError("not transfer");}
        public boolean insertAllowed(Object inv,Endpoint e,Object stack){throw new AssertionError("not transfer");}
        public Object decr(Object inv,int slot,int count){writes++;throw new AssertionError("not transfer");}
        public void put(Object inv,int slot,Object stack){writes++;throw new AssertionError("not transfer");}
        public void dirty(Object inv){writes++;throw new AssertionError("not transfer");}
    }
}
