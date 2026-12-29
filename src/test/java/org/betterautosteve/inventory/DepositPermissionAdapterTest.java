package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 原生插入许可只读查询；拒绝和外部回调变化都不能产生搬运证据。 */
public final class DepositPermissionAdapterTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        InventoryLogisticsAdapter.class.getMethod("depositAllowed",TransferIntent.class,TaskConfiguration.class,List.class,List.class,String.class);
        for(boolean generic:new boolean[]{false,true}){
            for(boolean allow:new boolean[]{false,true}){
                Fake fake=new Fake(generic);fake.allow=allow;InventoryLogisticsAdapter adapter=fake.adapter();
                check(query(adapter,fake,fake.reserved())==allow,"真实许可和拒绝均能只读返回："+generic);
                check(fake.writes==0&&fake.bag[0].count==2&&fake.store[0].count==10,"许可不拆栈、不写槽、不通知");
                check(!adapter.needsRescan()&&!adapter.hasAttemptEvidence(),"只读许可不创建未知动作或attempt证据");
            }
            for(String mutation:new String[]{"bag","target","other","subject","exception"}){
                Fake fake=new Fake(generic);fake.mutation=mutation;fake.allow=false;InventoryLogisticsAdapter adapter=fake.adapter();
                reject(()->query(adapter,fake,fake.reserved()),"拒绝回调同时变化不能伪装为false："+generic+" "+mutation);
                check(fake.writes==0&&!adapter.needsRescan()&&!adapter.hasAttemptEvidence(),"读回调异常零原生写入和attempt证据");
            }
            Fake privateStack=new Fake(generic);List<Integer> reserved=privateStack.reserved();reserved.set(0,2);
            reject(()->query(privateStack.adapter(),privateStack,reserved),"只读许可不能借私人额度建立可搬候选");
            Fake changedBaseline=new Fake(generic);List<Stack> before=changedBaseline.before();changedBaseline.bag[35]=new Raw("changed-private",1);
            reject(()->invoke(changedBaseline.adapter(),changedBaseline.intent(),changedBaseline.config(),before,changedBaseline.reserved()),"完整私人背包基线改变拒绝");
            Fake wrongEpisode=new Fake(generic);InventoryLogisticsAdapter owner=wrongEpisode.adapter();
            reject(()->owner.depositAllowed(wrongEpisode.intent(),wrongEpisode.config(),wrongEpisode.before(),wrongEpisode.reserved(),"other"),"只读许可不跨世界代次");
            final boolean[] threadDenied={false};Thread foreign=new Thread(()->{
                try{query(owner,wrongEpisode,wrongEpisode.reserved());}catch(Exception expected){threadDenied[0]=true;}
            });foreign.start();foreign.join();check(threadDenied[0]&&wrongEpisode.writes==0,"只读许可只在创建它的真实线程运行");
        }
        System.out.println("DepositPermissionAdapterTest: "+checks+" checks passed");
    }
    private static boolean query(InventoryLogisticsAdapter adapter,Fake fake,List<Integer> reserved)throws Exception {
        return invoke(adapter,fake.intent(),fake.config(),fake.before(),reserved);
    }
    private static boolean invoke(InventoryLogisticsAdapter adapter,TransferIntent intent,TaskConfiguration config,List<Stack> before,List<Integer> reserved)throws Exception {
        Method method=InventoryLogisticsAdapter.class.getMethod("depositAllowed",TransferIntent.class,TaskConfiguration.class,List.class,List.class,String.class);
        try{return (Boolean)method.invoke(adapter,intent,config,before,reserved,"episode");}
        catch(InvocationTargetException wrapper){Throwable cause=wrapper.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw wrapper;}
    }
    private static final class Raw {String item;int count;Raw(String item,int count){this.item=item;this.count=count;}}
    private static final class Fake implements GenericInventoryPort.Access {
        final boolean generic;final Raw[] bag=new Raw[36],store;boolean allow=true;String mutation="";int writes;
        Fake(boolean generic){this.generic=generic;store=new Raw[generic?3:27];bag[0]=new Raw("product",2);bag[35]=new Raw("private-book",1);store[0]=new Raw("product",10);}
        Endpoint source(){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,0);}
        Endpoint target(){return generic?Endpoint.inventory("world",0,1,4,1,3,0,-1):Endpoint.block("world",0,1,4,1,"minecraft-chest",1,0,-1);}
        TransferIntent intent(){return new TransferIntent("task","snapshot",1,"deposit-permission",1,"episode",1,TaskSession.Kind.DEPOSIT,"product",1,source(),target(),2,10,64,64,0,0);}
        TaskConfiguration config(){List<Binding> result=new ArrayList<Binding>();result.add(new Binding(0,Role.DEPOSIT,target()));for(int i=0;i<36;i++){result.add(new Binding(0,Role.BACKPACK,Endpoint.player("world",0,source().playerUuid,"player-main",1,i)));}return new TaskConfiguration("world",1,result);}
        List<Stack> before(){List<Stack> result=new ArrayList<Stack>();for(Raw raw:bag){result.add(new Stack(raw==null?null:raw.item,raw==null?0:raw.count,64,64));}return result;}
        List<Integer> reserved(){List<Integer> result=new ArrayList<Integer>();for(int i=0;i<36;i++){result.add(i==35?1:0);}return result;}
        InventoryLogisticsAdapter adapter(){
            InventoryLogisticsAdapter.Access old=(InventoryLogisticsAdapter.Access)Proxy.newProxyInstance(InventoryLogisticsAdapter.Access.class.getClassLoader(),new Class<?>[]{InventoryLogisticsAdapter.Access.class},(proxy,method,args)->{
                String name=method.getName();
                if("nanoTime".equals(name)){return 0L;}if("inventory".equals(name)){return resolve((Endpoint)args[0]);}
                if("slots".equals(name)){return args[0];}if("slotCount".equals(name)){return ((Raw[])args[0]).length;}if("limit".equals(name)){return 64;}
                if("describe".equals(name)){Raw raw=(Raw)args[0];return new Stack(raw==null?null:raw.item,raw==null?0:raw.count,64,64);}
                if("freeze".equals(name)||"freezeLimit".equals(name)){return freeze(args[0]);}
                if("stable".equals(name)||"stableLimit".equals(name)){return stable(args[0]);}
                if("copy".equals(name)){return copy(args[0],(Integer)args[1]);}
                if("sideGuard".equals(name)||"inventoryGuard".equals(name)){return null;}
                if("sideStable".equals(name)||"inventoryStable".equals(name)||"context".equals(name)){return true;}
                if("permitted".equals(name)){return permit(args[3]);}
                throw new AssertionError("只读许可不得访问写入口："+name);
            });
            return generic?new InventoryLogisticsAdapter(old,"world",new GenericInventoryPort(this,"world")):new InventoryLogisticsAdapter(old,"world");
        }
        boolean permit(Object subject)throws ReflectiveOperationException {
            String change=mutation;mutation="";
            if("bag".equals(change)){bag[35].count++;}if("target".equals(change)){store[0].count++;}
            if("other".equals(change)){store[1]=new Raw("late",1);}if("subject".equals(change)){((Raw)subject).item="different-NBT";}
            if("exception".equals(change)){throw new ReflectiveOperationException("permission callback failed");}return allow;
        }
        public Object resolve(Endpoint endpoint){return endpoint.playerUuid==null?store:bag;}
        public int size(Object inventory){return ((Raw[])inventory).length;}
        public int limit(Object inventory){return 64;}
        public int[] accessible(Object inventory,int side,int size){int[] result=new int[size];for(int i=0;i<size;i++){result[i]=i;}return result;}
        public Object stack(Object inventory,int slot){return ((Raw[])inventory)[slot];}
        public GenericInventoryPort.Value describe(Object value,int limit){Raw raw=(Raw)value;return new GenericInventoryPort.Value(raw==null?null:raw.item,raw==null?0:raw.count,64,limit);}
        public Object freeze(Object value){Raw raw=(Raw)value;return raw==null?null:new Object[]{raw,raw.item,raw.count};}
        public boolean stable(Object guard){if(guard==null){return true;}Object[] state=(Object[])guard;Raw raw=(Raw)state[0];return Objects.equals(raw.item,state[1])&&Integer.valueOf(raw.count).equals(state[2]);}
        public Object copy(Object value,int count){Raw raw=(Raw)value;return count==0?null:new Raw(raw.item,count);}
        public boolean extractAllowed(Object inventory,Endpoint endpoint,Object subject){return true;}
        public boolean insertAllowed(Object inventory,Endpoint endpoint,Object subject)throws ReflectiveOperationException{return permit(subject);}
        public Object decr(Object inventory,int slot,int count){writes++;throw new AssertionError("不得拆栈");}
        public void put(Object inventory,int slot,Object value){writes++;throw new AssertionError("不得写槽");}
        public void dirty(Object inventory){writes++;throw new AssertionError("不得通知");}
        public long nanoTime(){return 0;}
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String reason)throws Exception {try{action.run();throw new AssertionError(reason);}catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
