package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 专用投料授权绑定完整私人基线；不是加工或原生执行证明。 */
public final class FurnaceFeedTransactionTest {
    private static int checks;
    private FurnaceFeedTransactionTest() { }
    public static void main(String[] args) throws Exception {
        Class<?> type;
        try { type=Class.forName("org.betterautosteve.task.FurnaceFeedTransaction$Request"); }
        catch(ClassNotFoundException missing) { throw new AssertionError("缺少专用熔炉FEED契约，普通搬运不能获得机器写权限",missing); }
        Constructor<?> constructor=type.getConstructor(TransferIntent.class,FurnacePermit.class,List.class,List.class,long.class);
        Fixture f=new Fixture(); Object request=make(constructor,f.intent,f.permit,f.before,f.reserved,1);
        check(type.getField("transfer").get(request)==f.intent,"保留真实pending身份");
        check(type.getField("permit").get(request)==f.permit,"绑定完整typed炉配置");
        f.before.set(0,new WorkbenchTransaction.Stack(null,0,64,64));f.reserved.set(0,0);
        check(((List<?>)type.getField("before").get(request)).get(0)!=f.before.get(0),"完整背包基线冻结");
        check(((List<?>)type.getField("reserved").get(request)).get(0).equals(3),"私人预留冻结");
        rejectMutation(()->((List<?>)type.getField("before").get(request)).clear());
        rejectMutation(()->((List<?>)type.getField("reserved").get(request)).clear());
        for(int kind=0;kind<12;kind++) {
            Fixture bad=new Fixture();long runs=1;TransferIntent transfer=bad.intent;
            switch(kind) {
                case 0:bad.before.remove(35);break;
                case 1:bad.reserved.remove(35);break;
                case 2:bad.reserved.set(0,4);break;
                case 3:bad.reserved.set(1,1);break;
                case 4:bad.before.set(0,new WorkbenchTransaction.Stack("different-nbt",5,64,64));break;
                case 5:bad.before.set(0,new WorkbenchTransaction.Stack("ore",4,64,64));break;
                case 6:runs=2;break;
                case 7:runs=0;break;
                case 8:transfer=bad.transfer(TaskSession.Kind.TAKE,"snapshot",bag(0),input(),3);break;
                case 9:transfer=bad.transfer(TaskSession.Kind.FEED,"different-snapshot",bag(0),input(),3);break;
                case 10:transfer=bad.transfer(TaskSession.Kind.FEED,"snapshot",bag(0),input(),2);break;
                case 11:transfer=bad.transfer(TaskSession.Kind.FEED,"snapshot",bag(1),input(),3);break;
                default:throw new AssertionError();
            }
            final long count=runs;final TransferIntent intent=transfer;
            reject(()->make(constructor,intent,bad.permit,bad.before,bad.reserved,count),"拒绝不完整或不一致专用基线："+kind);
        }
        System.out.println("FurnaceFeedTransactionTest: "+checks+" checks passed");
    }
    private static Object make(Constructor<?> constructor,TransferIntent intent,FurnacePermit permit,List<WorkbenchTransaction.Stack> before,List<Integer> reserved,long runs)throws Exception {
        try {return constructor.newInstance(intent,permit,before,reserved,runs);}
        catch(InvocationTargetException error) {Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw error;}
    }
    private static final class Fixture {
        final List<WorkbenchTransaction.Stack> before=new ArrayList<WorkbenchTransaction.Stack>();
        final List<Integer> reserved=new ArrayList<Integer>();
        final FurnacePermit permit;
        final TransferIntent intent;
        Fixture() {
            ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,
                    "{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","ingot",1,1,
                    Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
            List<Binding> bindings=new ArrayList<Binding>();
            bindings.add(new Binding(0,Role.SOURCE,chest()));bindings.add(new Binding(0,Role.DEPOSIT,chest()));
            bindings.add(new Binding(0,Role.INPUT,input()));bindings.add(new Binding(0,Role.OUTPUT,output()));
            for(int slot=0;slot<36;slot++){bindings.add(new Binding(0,Role.BACKPACK,bag(slot)));before.add(new WorkbenchTransaction.Stack(slot==0?"ore":null,slot==0?5:0,64,64));reserved.add(slot==0?3:0);}
            TaskConfiguration config=new TaskConfiguration("world",1,bindings);
            permit=new FurnacePermit(plan,0,config,"episode",station(),input(),output(),MachineInputConfiguration.empty(plan,0).assign(0,"ore").quantity(0,2));
            intent=transfer(TaskSession.Kind.FEED,"snapshot",bag(0),input(),3);
        }
        TransferIntent transfer(TaskSession.Kind kind,String snapshot,Endpoint from,Endpoint to,int privateCount) {
            return new TransferIntent("task",snapshot,1,"action",1,"episode",5,kind,"ore",2,from,to,5,0,64,64,privateCount,0);
        }
    }
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,slot);}
    private static Endpoint chest(){return Endpoint.block("world",0,0,4,0,"minecraft-chest",1,0,-1);}
    private static Endpoint station(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,-1);}
    private static Endpoint input(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,0,1);}
    private static Endpoint output(){return Endpoint.block("world",0,1,4,0,"minecraft-furnace",1,2,0);}
    private interface Operation {void run()throws Exception;}
    private static void reject(Operation operation,String message)throws Exception {checks++;try{operation.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError(message);}
    private static void rejectMutation(Operation operation)throws Exception {checks++;try{operation.run();}catch(UnsupportedOperationException expected){return;}throw new AssertionError("专用基线可变");}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
