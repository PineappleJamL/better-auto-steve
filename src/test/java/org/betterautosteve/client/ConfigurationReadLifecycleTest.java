package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.Collections;

/** 已受理只读任务可等待；结果新鲜度从完整完成开始计算。 */
public final class ConfigurationReadLifecycleTest {
    private static int checks;
    private ConfigurationReadLifecycleTest(){ }
    public static void main(String[] args)throws Exception {
        ConfigurationRead.Request request=request();long created=request.createdNanos;
        check(request.expired(created+6000000000L),"过期未受理请求仍拒绝");
        Method accepted=ConfigurationRead.Request.class.getDeclaredMethod("markAccepted");accepted.setAccessible(true);accepted.invoke(request);
        check(!request.expired(created+60000000000L),"已受理同上下文读取不受总墙钟限制");
        Method completed=ConfigurationRead.Request.class.getDeclaredMethod("markCompleted");completed.setAccessible(true);completed.invoke(request);
        java.lang.reflect.Field stamp=ConfigurationRead.Request.class.getDeclaredField("completedNanos");stamp.setAccessible(true);long done=stamp.getLong(request);
        check(!request.expired(done+4000000000L)&&request.expired(done+6000000000L),"完整结果从完成起保持五秒新鲜度");
        accepted.invoke(request);completed.invoke(request);check(stamp.getLong(request)==done,"重复标记不能延长旧结果新鲜度");
        Counter access=new Counter();
        Method begin=ConfigurationRead.class.getDeclaredMethod("beginRead",ConfigurationRead.Request.class,ConfigurationRead.Access.class);begin.setAccessible(true);
        Object reader=begin.invoke(null,request(),access);Method poll=reader.getClass().getDeclaredMethod("poll");poll.setAccessible(true);
        check(poll.invoke(reader)==null&&access.calls==1,"第一片只核物品能力，不发布部分结果");
        check(poll.invoke(reader)==null&&access.calls==2,"第二片仅核流体，不因上一能力慢而跳过");
        ConfigurationRead.Result result=(ConfigurationRead.Result)poll.invoke(reader);
        check(result!=null&&access.calls==3&&result.capabilities.contains("workbench")&&result.capabilityReasons.containsKey("inventory"),"失败能力不阻止后续独立能力识别，完整结果一次发布");
        try{poll.invoke(reader);throw new AssertionError("已完成reader不能重跑");}catch(java.lang.reflect.InvocationTargetException expected){check(expected.getCause() instanceof IllegalStateException,"完成后不可重读同一请求");}
        System.out.println("ConfigurationReadLifecycleTest: "+checks+" checks passed");
    }
    private static ConfigurationRead.Request request(){return new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,3,0,ConfigurationRead.Kind.CAPABILITIES,1);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Counter implements ConfigurationRead.Access {
        int calls;
        public java.util.List<org.betterautosteve.inventory.NearbyInventoryAdapter.Observation> chest(Endpoint e){throw new AssertionError();}
        public org.betterautosteve.inventory.FurnaceReader.Observation furnace(Endpoint e){throw new AssertionError();}
        public ConfigurationRead.InventoryLayout inventory(Endpoint e){calls++;throw new IllegalStateException("没有物品接口");}
        public org.betterautosteve.inventory.GenericFluidPort.Observation fluid(org.betterautosteve.inventory.GenericFluidPort.Address address){calls++;return null;}
        public void workbench(Endpoint e){calls++;}
    }
}
