package org.betterautosteve.inventory;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.FurnaceFeedTransaction;
import org.betterautosteve.task.FurnacePermit;
import org.betterautosteve.task.MachineInputConfiguration;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 有界端口回归核真实写入的边界；不是原版反射或自然加工的实机证明。 */
public final class FurnaceFeedAdapterTest {
    private static int checks;
    private FurnaceFeedAdapterTest() {}
    public static void main(String[] args)throws Exception {
        Fake slow=new Fake();slow.timeStep=10000000L;
        FurnaceFeedAdapter slowAdapter=new FurnaceFeedAdapter(slow,"world");
        check(slowAdapter.feed(request(),"episode",2)!=null&&slow.clock>50000000L&&slow.puts==2&&!slowAdapter.needsRescan(),
                "慢稳定投料完成原子双端核验且每端只写一次");
        Fake access=new Fake();FurnaceFeedAdapter adapter=new FurnaceFeedAdapter(access,"world");
        TransferReceipt receipt=adapter.feed(request(),"episode",2);
        check(receipt.sourceAfter==1&&receipt.targetAfter==2,"整批实际2即时双端守恒，私人1保留");
        check(access.puts==2&&access.fuelReads==0&&access.bag[0].count==1&&access.furnace[0].count==2,"只写背包与输入0，不查询燃料或改燃时");
        check(access.furnace[1].count==1&&access.furnace[2]==null&&Arrays.equals(access.timer,new int[]{0,0,0}),"燃料/产物/三个计时未写");
        check(!adapter.needsRescan(),"完整终检成功才确认回执");
        check(!adapter.hasAttemptEvidence(),"成功后不保留可误用的原生候选");
        Fake countSensitive=new Fake();countSensitive.requiredRuleCount=2;countSensitive.requiredRecipeCount=2;
        new FurnaceFeedAdapter(countSensitive,"world").feed(request(),"episode",2);
        check(countSensitive.puts==2,"配方、侧面和玩家权限按实际整批2查询，不能借单件许可投整批");
        for(int kind=0;kind<15;kind++) {
            Fake f=new Fake();final int selected=kind;
            if(kind==0){f.loaded=false;}else if(kind==1){f.allowed=false;}else if(kind==2){f.side=new int[]{1};}
            else if(kind==3){f.valid=false;}else if(kind==4){f.insert=false;}else if(kind==5){f.take=false;}
            else if(kind==6){f.result=new Raw("other",1,64);}else if(kind==7){f.result=new Raw("ingot",2,64);}
            else if(kind==8){f.furnace[0]=new Raw("ore",1,64);}else if(kind==9){f.furnace[2]=new Raw("ingot",1,64);}
            else if(kind==10){f.timer[2]=1;}else if(kind==11){f.bag[1]=new Raw("private-changed",1,64);}
            else if(kind==12){f.cursor=true;}else if(kind==13){f.opened=true;}else{f.result=new Raw("ingot",1,1);}
            reject(()->new FurnaceFeedAdapter(f,"world").feed(request(),"episode",2),"不可信候选、布局、容量或规则拒绝："+selected);
            check(f.puts==0,"非法前置不改物品："+selected);
        }
        lateMutations();unknownWrites();threadAndEpisode();nativeLimitContract();
        System.out.println("FurnaceFeedAdapterTest: "+checks+" checks passed");
    }
    private static void lateMutations()throws Exception {
        for(int kind=0;kind<9;kind++) {
            Fake f=new Fake();final int selected=kind;
            f.queryMutation=()->{
                if(selected==0){f.bag[1]=new Raw("private",1,64);}else if(selected==1){f.bag[0].count--;}
                else if(selected==2){f.furnace[1].count++;}else if(selected==3){f.timer[0]++;}
                else if(selected==4){f.tile=new Object();}else if(selected==5){f.cursor=true;}
                else if(selected==6){f.result.item="changed";}else if(selected==7){f.rawCopy.item="changed";}
                else{f.bag[0].identityVersion++;}
            };
            reject(()->new FurnaceFeedAdapter(f,"world").feed(request(),"episode",2),"原生查询晚变更拒绝："+selected);
            check(f.puts==0,"晚变更在首写前阻断："+selected);
        }
        Fake late=new Fake();late.finalMutation=()->late.bag[0].count--;
        reject(()->new FurnaceFeedAdapter(late,"world").feed(request(),"episode",2),"最后权限回调后全39槽原字段终检");
        check(late.puts==0,"最终回调改栈不能发布旧基线");
        Fake copy=new Fake();copy.corruptCopy=true;
        reject(()->new FurnaceFeedAdapter(copy,"world").feed(request(),"episode",2),"copy返回错误身份拒绝");
        check(copy.puts==0,"失真副本不写入");
        Fake limit=new Fake();limit.finalMutation=()->limit.bag[0].limit=1;
        reject(()->new FurnaceFeedAdapter(limit,"world").feed(request(),"episode",2),"最后权限只改Item上限仍在首写前拒绝");
        check(limit.puts==0,"堆叠上限是独立原生metadata守卫");
        Fake resultLimit=new Fake();resultLimit.finalMutation=()->resultLimit.result.limit=1;
        reject(()->new FurnaceFeedAdapter(resultLimit,"world").feed(request(),"episode",2),"最后权限改变产物真实上限拒绝");
        check(resultLimit.puts==0,"产物metadata同样固定");
        for(int at:new int[]{1,36,39}) {
            Fake f=new Fake();f.describeAt=at;f.describeMutation=()->{f.bag[0].count--;f.furnace[1].count++;};
            reject(()->new FurnaceFeedAdapter(f,"world").feed(request(),"episode",2),"任一身份读取回调修改先前/稍后槽拒绝："+at);
            check(f.puts==0,"先冻结39原栈能捕获跨槽回调变化："+at);
        }
        Fake rule=new Fake();rule.ruleMutation=()->rule.bag[0].count--;
        reject(()->new FurnaceFeedAdapter(rule,"world").feed(request(),"episode",2),"canInsert晚改原料拒绝");
        check(rule.puts==0,"权限回调仍须通过全槽守卫");
        Fake side=new Fake();side.finalMutation=()->side.side[0]=1;
        reject(()->new FurnaceFeedAdapter(side,"world").feed(request(),"episode",2),"最后权限回调改变真实顶面静态槽数组拒绝");
        check(side.puts==0,"不能借旧top规则继续投料");
        Fake edit=new Fake();edit.finalMutation=()->edit.edit=false;
        reject(()->new FurnaceFeedAdapter(edit,"world").feed(request(),"episode",2),"最后回调撤销玩家allowEdit拒绝");
        check(edit.puts==0,"末终检保守要求原生玩家仍可编辑");
    }
    private static void unknownWrites()throws Exception {
        for(int stage=1;stage<=7;stage++) {
            Fake f=new Fake();f.failStage=stage;FurnaceFeedAdapter adapter=new FurnaceFeedAdapter(f,"world");
            reject(()->adapter.feed(request(),"episode",2),"写入或dirty异常待确认："+stage);
            check(adapter.needsRescan(),"尝试写以后失败粘性unknown："+stage);
            check(adapter.hasAttemptEvidence(),"失败保留原生候选及完整基线证据："+stage);
            int attempts=f.puts;reject(()->adapter.feed(request(),"episode",3),"未知动作不能重发");
            check(f.puts==attempts,"不会盲回滚或第二次投料");
        }
    }
    private static void nativeLimitContract()throws Exception {
        LimitItem item=new LimitItem();LimitStack stack=new LimitStack(item);
        FurnaceFeedAdapter.StackLimitState state=new FurnaceFeedAdapter.StackLimitState(stack,LimitStack.class,LimitItem.class,64);
        check(state.unchanged(),"带栈及无参getter均基类原生实现可认证");
        item.maxStackSize=1;check(!state.unchanged(),"直接原字段上限改变撤销metadata");item.maxStackSize=64;
        stack.delegate.referant=new LimitItem();check(!state.unchanged(),"注册委托item替换撤销上限");
        reject(()->new FurnaceFeedAdapter.StackLimitState(new LimitStack(new LimitItem()),LimitStack.class,LimitItem.class,1),"已观察上限与原字段不同拒绝");
        reject(()->new FurnaceFeedAdapter.StackLimitState(new LimitStack(new StackOverride()),LimitStack.class,LimitItem.class,64),"未知带栈动态覆写拒绝");
        reject(()->new FurnaceFeedAdapter.StackLimitState(new LimitStack(new NoArgOverride()),LimitStack.class,LimitItem.class,64),"未知无参虚方法覆写同样拒绝");
        FurnaceFeedAdapter.StackLimitState inherited=new FurnaceFeedAdapter.StackLimitState(new LimitStack(new PlainInherited()),LimitStack.class,LimitItem.class,64);
        check(inherited.unchanged(),"普通继承但不覆写两个getter仍可使用真实字段上限");
    }
    public static class LimitItem {
        int maxStackSize=64;
        public int getItemStackLimit(LimitStack stack){return getItemStackLimit();}
        public int getItemStackLimit(){return maxStackSize;}
    }
    public static final class PlainInherited extends LimitItem { }
    public static final class StackOverride extends LimitItem {@Override public int getItemStackLimit(LimitStack stack){return 64;}}
    public static final class NoArgOverride extends LimitItem {@Override public int getItemStackLimit(){return 64;}}
    public static final class LimitStack {
        final LimitDelegate delegate;
        LimitStack(LimitItem item){delegate=new LimitDelegate(item);}
    }
    public static final class LimitDelegate {Object referant;LimitDelegate(LimitItem item){referant=item;}}
    private static void threadAndEpisode()throws Exception {
        Fake f=new Fake();FurnaceFeedAdapter adapter=new FurnaceFeedAdapter(f,"world");
        reject(()->adapter.feed(request(),"other",2),"代次不符拒绝");
        reject(()->adapter.feed(request(),"episode",1),"序号未推进拒绝");
        Throwable[] result={null};Thread thread=new Thread(()->{try{adapter.feed(request(),"episode",2);}catch(Throwable error){result[0]=error;}});
        thread.start();thread.join();check(result[0] instanceof ReflectiveOperationException&&f.puts==0,"非原线程在读写世界前拒绝");
    }
    private static FurnaceFeedTransaction.Request request() {
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,
                "{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","ingot",1,1,Collections.singletonMap("ore",1L),
                Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
        List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>();
        Endpoint chest=Endpoint.block("world",0,0,4,0,"minecraft-chest",1,0,-1);
        bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,chest));bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,chest));
        Endpoint input=Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,1),output=Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,2,0);
        bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.INPUT,input));bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.OUTPUT,output));
        for(int i=0;i<36;i++){bindings.add(new TaskConfiguration.Binding(0,TaskConfiguration.Role.BACKPACK,bag(i)));}
        TaskConfiguration config=new TaskConfiguration("world",1,bindings);
        FurnacePermit permit=new FurnacePermit(plan,0,config,"episode",Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,-1),input,output,
                MachineInputConfiguration.empty(plan,0).assign(0,"ore").quantity(0,2));
        TransferIntent transfer=new TransferIntent("task","snapshot",1,"action",1,"episode",1,TaskSession.Kind.FEED,"ore",2,bag(0),input,3,0,64,64,1,0);
        List<Stack> before=new ArrayList<Stack>();List<Integer> reserved=new ArrayList<Integer>();
        for(int i=0;i<36;i++){before.add(new Stack(i==0?"ore":null,i==0?3:0,64,64));reserved.add(i==0?1:0);}
        return new FurnaceFeedTransaction.Request(transfer,permit,before,reserved,1);
    }
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static final class Raw {
        String item;int count,limit,identityVersion;
        Raw(String item,int count,int limit){this.item=item;this.count=count;this.limit=limit;}
    }
    private static final class Guard {
        final Raw raw;final String item;final int count,limit,version;
        Guard(Raw raw){this.raw=raw;item=raw.item;count=raw.count;limit=raw.limit;version=raw.identityVersion;}
        boolean stable(){return item.equals(raw.item)&&count==raw.count&&version==raw.identityVersion;}
    }
    private static final class Fake implements FurnaceFeedAdapter.Access {
        long clock,timeStep;
        @Override public long nanoTime(){clock+=timeStep;return clock;}
        final Raw[] bag=new Raw[36],furnace=new Raw[3];final int[] timer={0,0,0};
        Object tile=new Object(),originalTile=tile;boolean loaded=true,allowed=true,edit=true,valid=true,insert=true,take=true,cursor,opened,corruptCopy;
        Raw result=new Raw("ingot",1,64),rawCopy;int[] side={0};int puts,fuelReads,failStage,validations,requiredRuleCount,requiredRecipeCount,describes,describeAt;
        Runnable queryMutation,finalMutation,describeMutation,ruleMutation;
        Fake(){bag[0]=new Raw("ore",3,64);furnace[1]=new Raw("coal",1,64);}
        public Object validate(Endpoint station,Endpoint source)throws ReflectiveOperationException{validations++;if(finalMutation!=null&&validations>1){finalMutation.run();finalMutation=null;}if(!loaded||!allowed||cursor||opened){throw new ReflectiveOperationException("context");}return tile;}
        public Object bag(){return bag;}
        public Object[] bagSlots(){return bag;}
        public Object[] furnaceSlots(Object at){return furnace;}
        public int[] timers(Object at){return timer.clone();}
        public int bagLimit(){return 64;}
        public int furnaceLimit(Object at){return 64;}
        public Stack describe(Object raw,int slotLimit){describes++;if(describes==describeAt&&describeMutation!=null){describeMutation.run();describeMutation=null;}Raw r=(Raw)raw;return new Stack(r==null?null:r.item,r==null?0:r.count,r==null?64:r.limit,slotLimit);}
        public Object freeze(Object raw){return raw==null?null:new Guard((Raw)raw);}
        public boolean stable(Object guard){return guard==null||((Guard)guard).stable();}
        public Object freezeLimit(Object raw,int expected)throws ReflectiveOperationException {
            Raw value=(Raw)raw;if(value==null||value.limit!=expected){throw new ReflectiveOperationException("limit");}return new Object[]{raw,Integer.valueOf(expected)};
        }
        public boolean stableLimit(Object guard){Object[] value=(Object[])guard;return ((Raw)value[0]).limit==((Integer)value[1]).intValue();}
        public Object copy(Object raw,int count){if(count==0){return null;}Raw r=(Raw)raw;rawCopy=new Raw(corruptCopy?"bad":r.item,count,r.limit);return rawCopy;}
        public Object recipe(Object input){if(requiredRecipeCount!=0&&((Raw)input).count!=requiredRecipeCount){return null;}if(queryMutation!=null){queryMutation.run();queryMutation=null;}return result;}
        public int[] accessible(Object at,int selected){return side;}
        public boolean sideUnchanged(Object at,int[] captured,int[] expected){return captured==side&&Arrays.equals(side,expected);}
        private boolean countAllowed(Object subject){return requiredRuleCount==0||((Raw)subject).count==requiredRuleCount;}
        public boolean valid(Object at,Object subject){return valid&&countAllowed(subject);}
        public boolean insert(Object at,Object subject){if(ruleMutation!=null){ruleMutation.run();ruleMutation=null;}return insert&&countAllowed(subject);}
        public boolean canTake(int slot,Object subject){return take&&edit&&countAllowed(subject);}
        public boolean contextUnchanged(Object at,Object capturedBag,Object[] capturedBagSlots,Object[] capturedFurnaceSlots,Endpoint station,Endpoint source){return at==originalTile&&tile==at&&capturedBag==bag&&capturedBagSlots==bag&&capturedFurnaceSlots==furnace&&!cursor&&!opened&&loaded&&allowed&&edit;}
        public void putBag(int slot,Object value)throws ReflectiveOperationException{puts++;bag[slot]=(Raw)value;if(failStage==1){throw new ReflectiveOperationException("source write");}}
        public void putInput(Object at,Object value)throws ReflectiveOperationException{puts++;if(failStage==7){throw new ReflectiveOperationException("target rejected before write");}furnace[0]=(Raw)value;if(failStage==2){throw new ReflectiveOperationException("target write");}}
        public void dirty(Object at)throws ReflectiveOperationException{if(failStage==3){throw new ReflectiveOperationException("dirty");}if(failStage==4){bag[1]=new Raw("late",1,64);}if(failStage==5){furnace[1].count++;}if(failStage==6){result.limit=1;}}
    }
    private interface Operation{void run()throws Exception;}
    private static void reject(Operation operation,String text)throws Exception{checks++;try{operation.run();}catch(ReflectiveOperationException expected){return;}throw new AssertionError(text);}
    private static void check(boolean value,String text){checks++;if(!value){throw new AssertionError(text);}}
}
