package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;

/** 绑定容量核验不得读取远处库存，也不能把改变后的布局沿用作绑定证据。 */
public final class GenericBindingCapacityTest {
    private static final Endpoint SLOT=Endpoint.inventory("world",0,1,4,0,4,2,2);
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake ordinary=new Fake();
        check(facade(ordinary).bindingSlotLimit(SLOT)==17,"返回真实库存声明上限而非固定64");
        check(ordinary.contents==0&&ordinary.writes==0&&ordinary.limits>=2,"结构容量双读且零内容读取零写入");
        for(String fault:Arrays.asList("limit","size","identity","scope","side","lateSide","duplicate","range","zero")){
            Fake changed=new Fake();changed.fault=fault;
            reject(()->facade(changed).bindingSlotLimit(SLOT),"容量/槽数/权限/侧面漂移拒绝："+fault);
            check(changed.contents==0&&changed.writes==0,"失败路径仍不读取物品或写入："+fault);
        }
        Fake changedWorld=new Fake();reject(()->facade(changedWorld).bindingSlotLimit(Endpoint.inventory("other",0,1,4,0,4,2,2)),"世界身份必须一致");
        Fake unknownSlots=new Fake();check(facade(unknownSlots).bindingSlotLimit(Endpoint.block("world",0,1,4,0,"inventory-api",1,2,2))==17,"无旧槽数时仍认证实际当前结构");
        Fake threaded=new Fake();GenericInventoryPort.LayoutConfiguration port=facade(threaded);boolean[] denied={false};
        Thread other=new Thread(()->{try{port.bindingSlotLimit(SLOT);}catch(ReflectiveOperationException|IllegalStateException expected){denied[0]=true;}});other.start();other.join();
        check(denied[0]&&threaded.resolves==0,"异线程在读取对象前拒绝");
        System.out.println("GenericBindingCapacityTest: "+checks+" checks passed");
    }
    private static GenericInventoryPort.LayoutConfiguration facade(Fake access)throws Exception {
        Constructor<GenericInventoryPort> ctor=GenericInventoryPort.class.getDeclaredConstructor(GenericInventoryPort.Access.class,String.class,boolean.class);
        ctor.setAccessible(true);GenericInventoryPort port=ctor.newInstance(access,"world",true);
        Constructor<GenericInventoryPort.LayoutConfiguration> facade=GenericInventoryPort.LayoutConfiguration.class.getDeclaredConstructor(GenericInventoryPort.class);
        facade.setAccessible(true);try{return facade.newInstance(port);}catch(InvocationTargetException error){throw new AssertionError(error.getCause());}
    }
    private static final class Fake implements GenericInventoryPort.Access {
        final Object inventory=new Object();int resolves,sizes,limits,tables,contents,writes;String fault="";
        @Override public long nanoTime(){return 0;}
        @Override public Object resolve(Endpoint endpoint){resolves++;return "identity".equals(fault)&&resolves>1?new Object():inventory;}
        @Override public boolean passiveScope(Object value,Endpoint endpoint){return !"scope".equals(fault);}
        @Override public int size(Object value){sizes++;return "size".equals(fault)&&sizes>1?5:4;}
        @Override public int structuralLimit(Object value){limits++;return "zero".equals(fault)?0:"limit".equals(fault)&&limits>1?18:17;}
        @Override public int limit(Object value){contents++;throw new AssertionError("只能使用结构容量接口");}
        @Override public boolean sided(Object value){return true;}
        @Override public int[] accessible(Object value,int side,int size){
            tables++;if("duplicate".equals(fault)){return new int[]{2,2};}if("range".equals(fault)){return new int[]{4};}
            if("side".equals(fault)||"lateSide".equals(fault)&&tables>6){return new int[]{0};}
            return side==2?new int[]{1,2}:new int[]{0};
        }
        @Override public Object stack(Object value,int slot){contents++;throw new AssertionError("绑定容量不得读取远处物品");}
        @Override public GenericInventoryPort.Value describe(Object stack,int limit){contents++;throw new AssertionError("绑定容量不得描述远处物品");}
        @Override public Object freeze(Object stack){contents++;throw new AssertionError();}
        @Override public boolean stable(Object stack){contents++;throw new AssertionError();}
        @Override public Object copy(Object stack,int count){contents++;throw new AssertionError();}
        @Override public boolean extractAllowed(Object value,Endpoint endpoint,Object stack){writes++;throw new AssertionError();}
        @Override public boolean insertAllowed(Object value,Endpoint endpoint,Object stack){writes++;throw new AssertionError();}
        @Override public Object decr(Object value,int slot,int count){writes++;throw new AssertionError();}
        @Override public void put(Object value,int slot,Object stack){writes++;throw new AssertionError();}
        @Override public void dirty(Object value){writes++;throw new AssertionError();}
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {
        try{action.run();}catch(ReflectiveOperationException|IllegalArgumentException|IllegalStateException expected){checks++;return;}
        throw new AssertionError(message);
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
