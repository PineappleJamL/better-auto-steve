package org.betterautosteve.inventory;

import org.betterautosteve.inventory.GenericFluidContainerTest.Container;
import org.betterautosteve.inventory.GenericFluidContainerTest.Dynamic;
import org.betterautosteve.inventory.GenericFluidContainerTest.Fluid;
import org.betterautosteve.inventory.GenericFluidContainerTest.Fluids;
import org.betterautosteve.inventory.GenericFluidContainerTest.Registry;
import org.betterautosteve.inventory.GenericFluidContainerTest.Stack;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 换装只改变背包中两件容器，精确注液由后续独立动作完成。 */
public final class BackpackFluidExchangeTest {
    private static final Endpoint BAG=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001",NearbyInventoryAdapter.BACKPACK,1,0);
    private static final String ID="4:acid:null";
    private static int checks;
    private BackpackFluidExchangeTest(){ }
    public static void main(String[] args)throws Exception {
        ordinary();constraints();pending();preflight();
        System.out.println("BackpackFluidExchangeTest: "+checks+" checks passed");
    }
    private static void ordinary()throws Exception {
        Fake f=new Fake();
        f.slots[1]=new Stack("bucket-empty",null,1);
        f.slots[2]=new Stack(new Dynamic(),new Fluid("water",100),1);
        f.slots[3]=new Stack(new Fixed(),null,1);
        f.slots[4]=new Stack(new Dynamic(),new Fluid("acid",1),1);
        BackpackFluidExchange.Request r=f.prepare();
        check(r!=null&&r.sourceSlot==6&&r.targetSlot==7&&r.amountMb==1000&&r.tailMb==500&&f.writes==0,"只选能完整接收并分量排出的载体");
        check(r.before.size()==36&&r.after.size()==36&&r.targetInitialMb==0,"保存全背包前后快照");
        BackpackFluidExchange.Result result=f.exchange.execute(r,data->{check(data.equals(r.toData()),"写前核同一动作");f.persisted=true;});
        check(result.confirmed&&f.slots[6].fluid==null&&f.slots[7].fluid.amount==1000&&f.writes==2,"整份换装，零机器投入");
        GenericFluidContainer.Result tail=f.api.probeDrain(f.slots[7],500);
        check(((Fluid)tail.fluid).amount==500&&((Stack)tail.after).fluid.amount==500,"最后500mB可精确排出，余液留包");
        reject(()->f.exchange.execute(r,data->{}));
        Fake g=new Fake();g.slots[6]=new Stack(new Fixed(),new Fluid("acid",750),2);
        g.slots[7]=new Stack(new Dynamic(),new Fluid("acid",125),1);g.reserved.set(6,1);
        BackpackFluidExchange.Request split=g.prepare();
        check(split.amountMb==750&&split.targetInitialMb==125&&split.shellSlot!=6,"非整桶、已有同液，保留预留份额");
        check(g.exchange.execute(split,data->g.persisted=true).confirmed&&g.slots[6].stackSize==1&&g.slots[6].fluid.amount==750
                &&g.slots[7].fluid.amount==875&&g.slots[split.shellSlot].fluid==null,"只增750mB，原有125mB不重记");
    }
    private static void constraints()throws Exception {
        for(int i=0;i<9;i++){
            Fake f=new Fake();
            if(i==0){f.reserved.set(6,1);}
            if(i==1){f.reserved.set(7,1);}
            if(i==2){f.slots[6]=new Stack("consumed",new Fluid("acid",1000),1);}
            if(i==3){f.slots[7]=new Stack("bucket-empty",null,1);}
            if(i==4){f.slots[7]=new Stack(new Dynamic(),new Fluid("acid",1),1);}
            if(i==5){f.slots[6].fluid.tag.put("grade","other");}
            if(i==6){f.slots[7]=new Stack(new Dynamic(),new Fluid("water",20),1);}
            if(i==7){f.slots[6].stackSize=2;f.fillBag();}
            if(i==8){f.slots[7]=new Stack(new Dynamic(){@Override public int fill(Stack stack,Fluid fluid,boolean act){return 0;}},null,1);}
            check(f.prepare()==null&&f.writes==0&&f.slots[6].fluid.amount==1000,"无解完整保留现场 "+i);
            check(f.exchange.lacksSpace()==(i==7),"只有接收件兼容但落位失败才触发腾位 "+i);
        }
        Fake f=new Fake();f.slots[6]=new Stack("bucket-full",new Fluid("acid",1000),1);f.fillBag();
        BackpackFluidExchange.Request r=f.prepare();
        check(r!=null&&f.exchange.execute(r,data->f.persisted=true).confirmed&&"bucket-empty".equals(f.slots[6].getItem()),"满包两单件原槽换装，返还注册桶");
        Fake g=new Fake();g.slots[6]=new Stack("bucket-full",new Fluid("acid",1000),2);g.fillBag();
        g.slots[9]=new Stack("bucket-empty",null,2);g.stackable=false;
        check(g.prepare()==null,"原生拒绝堆叠时不借用空壳堆");
        g.stackable=true;g.reserved.set(9,1);
        check(g.prepare()==null,"含私人物品的空壳堆保持不动");
        g.reserved.set(9,0);BackpackFluidExchange.Request merged=g.prepare();
        check(merged.shellSlot==9&&g.exchange.execute(merged,data->g.persisted=true).confirmed&&g.slots[9].stackSize==3
                &&g.slots[6].stackSize==1&&g.slots[7].fluid.amount==1000,"满包时返还空壳合并至同身份可堆叠槽");
    }
    private static void pending()throws Exception {
        for(int i=0;i<5;i++){
            Fake f=new Fake();BackpackFluidExchange.Request r=f.prepare();f.failure=i;
            if(i==1){f.slots[10]=new Stack("changed",null,1);}
            BackpackFluidExchange.Result result=f.exchange.execute(r,data->{if(f.failure==0){throw new IllegalStateException("未持久确认");}f.persisted=true;});
            if(i==1){
                check(result.confirmed&&!f.exchange.needsRescan()&&f.writes==2&&"changed".equals(f.slots[10].getItem()),
                        "换装等候期间无关物品变化保留，真实换装仍只一次");
                check(r.toData().equals(result.evidence.get("request"))&&result.evidence.get("operationBefore") instanceof List<?>
                        &&((List<?>)result.evidence.get("operationBefore")).get(10).equals(((List<?>)result.evidence.get("after")).get(10)),
                        "落盘请求不改，按同刻背包实物验证换装守恒");
                reject(()->f.exchange.execute(r,data->{}));continue;
            }
            check(!result.confirmed&&f.exchange.needsRescan()&&f.writes==(i<2?0:1),"回调或持久确认异常停止后续写入 "+i);
            reject(()->f.exchange.execute(r,data->{}));reject(f::prepare);
        }
        for(int changed:new int[]{6,7,9}){
            Fake current=new Fake();current.slots[9]=new Stack("private",null,1);current.reserved.set(9,1);
            BackpackFluidExchange.Request before=current.prepare();current.slots[changed].stackSize++;
            try{current.exchange.execute(before,data->current.persisted=true);throw new AssertionError("相关槽变化不得沿用旧换装请求");}
            catch(GenericInventoryPort.BackpackChangedException expected){check(current.writes==0&&!current.exchange.needsRescan(),"确认未写的换装允许重查");}
            reject(()->current.exchange.execute(before,data->{}));
            check(current.prepare()!=null,"可用新鲜背包重新计划");
        }
        Fake occupied=new Fake();occupied.slots[6].stackSize=2;
        BackpackFluidExchange.Request shell=occupied.prepare();occupied.slots[shell.shellSlot]=new Stack("picked-up",null,1);
        try{occupied.exchange.execute(shell,data->occupied.persisted=true);throw new AssertionError("空壳预留位已被占用");}
        catch(GenericInventoryPort.BackpackChangedException expected){check(occupied.writes==0&&occupied.prepare().shellSlot!=shell.shellSlot,"空壳重选位置不覆盖拾取物");}
        Fake vacated=new Fake();vacated.slots[6].stackSize=2;vacated.slots[0]=new Stack("tool",null,1);
        BackpackFluidExchange.Request relocated=vacated.prepare();vacated.slots[0]=null;
        try{vacated.exchange.execute(relocated,data->vacated.persisted=true);throw new AssertionError("新空位改变返还顺序");}
        catch(GenericInventoryPort.BackpackChangedException expected){check(vacated.writes==0&&vacated.prepare().shellSlot==0,"返还位变化先复查");}
        Fake callback=new Fake();BackpackFluidExchange.Request original=callback.prepare();
        check(!callback.exchange.execute(original,data->{callback.persisted=true;callback.slots[11]=new Stack("unexpected",null,1);}).confirmed
                &&callback.writes==0&&callback.exchange.needsRescan(),"首次持久许可回调改背包不纳入新基线");
        Fake partial=new Fake();BackpackFluidExchange.Request attempt=partial.prepare();partial.slots[9]=new Stack("changed",null,1);
        check(!partial.exchange.execute(attempt,data->{partial.persisted=true;if(partial.writes>0){throw new GenericInventoryPort.BackpackChangedException();}}).confirmed
                &&partial.writes==1&&partial.exchange.needsRescan(),"刷新后写入异常仍保留未知");
        Fake f=new Fake();BackpackFluidExchange.Request r=f.prepare();f.exchange.discard();
        reject(()->f.exchange.execute(r,data->{}));check(f.writes==0,"取消后不派发");
    }
    private static void preflight()throws Exception {
        Fake drifting=new Fake();drifting.slots[10]=new Stack("clock-a",null,1);
        List<WorkbenchTransaction.Stack> observed=drifting.snapshot();drifting.slots[10]=new Stack("clock-b",null,1);
        BackpackFluidExchange.Request fresh=drifting.exchange.prepare(BAG,drifting.reserved,observed,ID,6,500);
        check(fresh!=null&&fresh.before.get(10).sameValue(drifting.snapshot().get(10))&&drifting.writes==0,
                "换装准备阶段采用新鲜无关物品且不提前写入");
        for(int changed:new int[]{2,6,8}){
            Fake guarded=new Fake();guarded.slots[8]=new Stack("private",null,1);guarded.reserved.set(8,1);
            List<WorkbenchTransaction.Stack> expected=guarded.snapshot();
            if(changed==2){guarded.slots[2]=new Stack(new Dynamic(),null,1);}
            else{guarded.slots[changed].stackSize++;}
            try{guarded.exchange.prepare(BAG,guarded.reserved,expected,ID,6,500);throw new AssertionError("不能沿用旧保留量");}
            catch(GenericInventoryPort.BackpackChangedException change){
                check(change.slot==changed&&guarded.writes==0&&!guarded.exchange.needsRescan(),"新接收件、来源和保留件变化要先重查 "+changed);
            }
            if(changed==2){guarded.reserved.set(2,1);}
            check(guarded.prepare().targetSlot==7,"按最新保留量重选，避开新接收件 "+changed);
        }
        Fake f=new Fake();f.slots[6]=new Stack("bucket-empty",null,1);
        check(f.exchange.canSplitFill(BAG,f.reserved,f.snapshot(),ID,6,1000,500)&&f.slots[6].fluid==null&&f.writes==0,
                "只读预检证明装满后能精确换装");
        f.reserved.set(7,1);
        check(!f.exchange.canSplitFill(BAG,f.reserved,f.snapshot(),ID,6,1000,500),"预留接收件不允许整份多取");
        f.reserved.set(7,0);f.slots[6].stackSize=2;f.fillBag();
        check(!f.exchange.canSplitFill(BAG,f.reserved,f.snapshot(),ID,6,1000,500),"成堆空桶无返还位置不能多取");
        f.slots[6].stackSize=1;
        check(!f.exchange.canSplitFill(BAG,f.reserved,f.snapshot(),ID,6,1500,500),"核实际接收量，不能虚报整份");
        Endpoint stored=Endpoint.inventory("world",0,5,2,3,36,7,1);
        check(f.exchange.acceptsExchange(stored,ID,1000,500)&&!f.exchange.acceptsExchange(stored,ID,1500,500)
                &&!f.exchange.acceptsExchange(BAG,ID,1000,500)&&f.writes==0,"共享仓按真实兼容性预检，无写入");
        f.slots[7]=new Stack(new Dynamic(),new Fluid("acid",200),1);
        check(f.exchange.acceptsExchange(stored,ID,750,500)&&!f.exchange.acceptsExchange(stored,ID,1000,500),"共享仓同液续装只用实际剩余容量");
        String tagged="4:acid:{grade=clean}";
        check(!f.exchange.acceptsExchange(stored,tagged,750,500),"同名异标签禁止续装");
        f.slots[7].fluid.tag.put("grade","clean");
        check(f.exchange.acceptsExchange(stored,tagged,750,500)&&!f.exchange.acceptsExchange(stored,"4:acid:{grade=unknown}",750,500),
                "已核实的标签样本能续装，未知样本不去掉标签猜测");
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    private interface Action {void run()throws Exception;}
    private static void reject(Action action)throws Exception {
        try{action.run();}catch(IllegalStateException expected){checks++;return;}throw new AssertionError("旧请求或未知动作被重复派发");
    }
    private static final class Fixed extends Dynamic {
        @Override public int getCapacity(Stack stack){return 0;}
        @Override public int fill(Stack stack,Fluid fluid,boolean act){return 0;}
        @Override public Fluid drain(Stack stack,int amount,boolean act){return amount<stack.fluid.amount?null:super.drain(stack,amount,act);}
    }
    private static final class Fake implements GenericInventoryPort.Access,BackpackFluidExchange.Context {
        final GenericFluidContainer api=new GenericFluidContainer(Stack.class,Fluid.class,Container.class,Registry.class,Fluids.class);
        final List<Integer> reserved=new ArrayList<>(Collections.nCopies(36,0));
        final BackpackFluidExchange exchange=new BackpackFluidExchange(new GenericInventoryPort(this,"world"),api,this,"world");
        Stack[] slots=new Stack[36];int writes,failure=-1;boolean persisted,stackable=true;
        Fake(){slots[6]=new Stack(new Fixed(),new Fluid("acid",1000),1);slots[7]=new Stack(new Dynamic(),null,1);}
        void fillBag(){for(int i=0;i<36;i++){if(slots[i]==null){slots[i]=new Stack("ordinary",null,1);}}}
        List<WorkbenchTransaction.Stack> snapshot(){
            List<WorkbenchTransaction.Stack> list=new ArrayList<>();
            for(Stack raw:slots){GenericInventoryPort.Value v=describe(raw,64);list.add(new WorkbenchTransaction.Stack(v.item,v.count,v.stackLimit,64));}
            return list;
        }
        BackpackFluidExchange.Request prepare()throws Exception{return exchange.prepare(BAG,reserved,snapshot(),ID,6,500);}
        @Override public Object[] contents(Object ignored){return slots;}
        @Override public Endpoint anchor(Endpoint stored){return BAG;}
        @Override public boolean stackable(Object unit){return stackable;}
        @Override public Object taggedSample(String identity,int amount){
            if(!"4:acid:{grade=clean}".equals(identity)){return null;}
            Fluid sample=new Fluid("acid",amount);sample.tag.put("grade","clean");return sample;
        }
        @Override public GenericFluidPort.Tank describe(Object raw){
            Fluid f=(Fluid)raw;return new GenericFluidPort.Tank(f.name,f.tag.isEmpty()?"null":f.tag.toString(),f.amount,f.amount);
        }
        @Override public long nanoTime(){return 0;}
        @Override public Object resolve(Endpoint endpoint){return this;}
        @Override public int size(Object ignored){return 36;}
        @Override public int limit(Object ignored){return 64;}
        @Override public int[] accessible(Object ignored,int side,int size){int[] result=new int[36];for(int i=0;i<36;i++){result[i]=i;}return result;}
        @Override public Object stack(Object ignored,int slot){return slots[slot];}
        @Override public GenericInventoryPort.Value describe(Object raw,int limit){
            Stack s=(Stack)raw;if(s==null){return new GenericInventoryPort.Value(null,0,64,limit);}
            String item=s.getItem().toString()+s.stackTagCompound+(s.fluid==null?"":s.fluid.name+s.fluid.amount+s.fluid.tag);
            return new GenericInventoryPort.Value(item,s.stackSize,64,limit);
        }
        @Override public Object freeze(Object raw){return raw==null?null:new Object[]{raw,describe(raw,64)};}
        @Override public boolean stable(Object guard){if(guard==null){return true;}Object[] state=(Object[])guard;return state[1].equals(describe(state[0],64));}
        @Override public Object copy(Object raw,int count){Stack result=((Stack)raw).copy();result.stackSize=count;return result;}
        @Override public boolean extractAllowed(Object ignored,Endpoint endpoint,Object stack){return true;}
        @Override public boolean insertAllowed(Object ignored,Endpoint endpoint,Object stack){return true;}
        @Override public Object decr(Object ignored,int slot,int count){throw new AssertionError("换装不直接递减原栈");}
        @Override public void put(Object ignored,int slot,Object raw){
            check(persisted,"写入前已持久确认");writes++;Stack original=slots[slot];slots[slot]=(Stack)raw;
            if(failure==2){slots[10]=new Stack("changed",null,1);}
            if(failure==3){slots=slots.clone();}
            if(failure==4){original.stackSize++;}
        }
        @Override public void dirty(Object ignored){ }
    }
}
