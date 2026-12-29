package org.betterautosteve.inventory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidContainerTest.Container;
import org.betterautosteve.inventory.GenericFluidContainerTest.Dynamic;
import org.betterautosteve.inventory.GenericFluidContainerTest.Fluid;
import org.betterautosteve.inventory.GenericFluidContainerTest.Fluids;
import org.betterautosteve.inventory.GenericFluidContainerTest.Registry;
import org.betterautosteve.inventory.GenericFluidContainerTest.Stack;

/** 完整容器操作的重复测量；时间只报告，真实回调次数与隔离语义才是断言。 */
public final class GenericFluidContainerReflectionTest {
    private static int checks;
    private GenericFluidContainerReflectionTest() { }

    public static void main(String[] args) throws Exception {
        GenericFluidContainer adapter=new GenericFluidContainer(Stack.class,Fluid.class,Container.class,Registry.class,Fluids.class);
        Counted item=new Counted();Stack full=new Stack(item,new Fluid("water",1000),1);
        for(int n=0;n<500;n++){cycle(adapter,full);}
        int metadataBefore=metadataSize(Stack.class,Fluid.class,Container.class,Registry.class,Fluids.class);
        item.reads=0;item.drains=0;item.fills=0;
        int rounds=500;long[] samples=new long[5];
        for(int sample=0;sample<samples.length;sample++){
            long start=System.nanoTime();
            for(int n=0;n<rounds;n++){cycle(adapter,full);}
            samples[sample]=System.nanoTime()-start;
        }
        Arrays.sort(samples);
        check(item.reads==10000&&item.drains==2500&&item.fills==2500,"每个容器操作仍逐次调用原生读液、排液、填液接口");
        check(full.fluid.amount==1000&&full.stackSize==1,"反复隔离操作不改变原满载栈");
        check(metadataSize(Stack.class,Fluid.class,Container.class,Registry.class,Fluids.class)==metadataBefore,
                "暖机后2500次完整容器循环不新增成功元数据解析");
        full.fluid.amount=700;
        check(((Fluid)adapter.contained(full)).amount==700,"当前流体数量变化不被元数据缓存隐藏");
        GenericFluidContainerTest.main(new String[0]);
        metadataKeepsLiveCallbacks();
        System.out.println("GenericFluidContainerReflectionTest: "+checks+" checks passed; batches=5; roundsPerBatch="+rounds
                +"; medianNs="+samples[2]+"; minNs="+samples[0]+"; maxNs="+samples[4]
                +"; metadataEntries="+metadataBefore+"; newWarmMetadataEntries=0; reads="+item.reads+"; drains="+item.drains+"; fills="+item.fills+" (synthetic only)");
    }
    private static void metadataKeepsLiveCallbacks()throws Exception {
        Method fields=GenericFluidContainer.class.getDeclaredMethod("findField",Class.class,String[].class);
        Method methods=GenericFluidContainer.class.getDeclaredMethod("findMethod",Class.class,Class[].class,String[].class);
        fields.setAccessible(true);methods.setAccessible(true);
        String[] aliases={"missingMcp","field_123"};
        Field field=(Field)fields.invoke(null,AliasChild.class,aliases);
        check(field==fields.invoke(null,AliasChild.class,aliases.clone()),"相同真实Class成功字段元数据复用");
        AliasChild value=new AliasChild();value.field_123=19;
        check(field.getInt(value)==19,"缓存字段仍读取实时值");
        Class<?>[] signature={int.class};String[] names={"missingMcp","func_123"};
        Method method=(Method)methods.invoke(null,AliasChild.class,signature,names);
        check(method==methods.invoke(null,AliasChild.class,signature.clone(),names.clone()),"相同别名签名成功方法元数据复用");
        method.invoke(value,1);method.invoke(value,2);
        check(value.calls==2,"复用方法元数据仍执行每次真实回调");
        check(field!=fields.invoke(null,Other.class,aliases),"不同真实Class不会串用字段");
        check(method!=methods.invoke(null,AliasChild.class,new Class<?>[0],names),"不同方法签名不会串用缓存");
        int before=metadataSize(AliasChild.class);
        for(int n=0;n<2;n++){
            try{fields.invoke(null,AliasChild.class,new String[]{"absent"});throw new AssertionError("缺字段应失败");}
            catch(java.lang.reflect.InvocationTargetException error){check(error.getCause() instanceof NoSuchFieldException,"缺失字段不缓存伪成功");}
        }
        check(metadataSize(AliasChild.class)==before,"失败解析不写入成功缓存");
    }
    private static int metadataSize(Class<?>... types)throws Exception {
        int result=0;
        for(String name:new String[]{"FIELDS","METHODS"}){
            Field field=GenericFluidContainer.class.getDeclaredField(name);field.setAccessible(true);
            ClassValue<?> cache=(ClassValue<?>)field.get(null);
            for(Class<?> type:types){result+=((Map<?,?>)cache.get(type)).size();}
        }
        return result;
    }
    private static void cycle(GenericFluidContainer adapter,Stack full)throws Exception {
        GenericFluidContainer.Result drained=adapter.exchangeDrain(full,500);
        Stack restored=(Stack)adapter.fill(drained.fluid,drained.after);
        if(restored.fluid.amount!=1000||((Stack)drained.after).fluid.amount!=500){throw new AssertionError("完整容器操作未守恒");}
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    public static final class Counted extends Dynamic {
        int reads,drains,fills;
        @Override public Fluid getFluid(Stack stack){reads++;return super.getFluid(stack);}
        @Override public Fluid drain(Stack stack,int amount,boolean act){drains++;return super.drain(stack,amount,act);}
        @Override public int fill(Stack stack,Fluid fluid,boolean act){fills++;return super.fill(stack,fluid,act);}
    }
    public static class Alias {
        public int field_123=7,calls;
        public int func_123(int value){calls++;return field_123+value;}
        public int func_123(){calls++;return field_123;}
    }
    public static final class AliasChild extends Alias { }
    public static final class Other {public int field_123=99;}
}
