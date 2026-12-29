package org.betterautosteve.task;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class GenericEndpointLayoutTest {
    private static int checks;
    public static void main(String[] args){
        TaskConfiguration.Endpoint e=TaskConfiguration.Endpoint.inventory("world",0,1,4,3,72,71,2);
        check(e.inventorySlots==72&&e.toData().equals(TaskConfiguration.Endpoint.fromData(e.toData()).toData()),"显式布局完整往返");
        new TaskConfiguration("world",0,Collections.singletonList(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,e)));checks++;
        Map<String,Object> stripped=new LinkedHashMap<String,Object>(e.toData());stripped.remove("inventorySlots");
        reject(()->new TaskConfiguration("world",0,Collections.singletonList(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,TaskConfiguration.Endpoint.fromData(stripped)))));
        Map<String,Object> bad=new LinkedHashMap<String,Object>(e.toData());bad.put("inventorySlots",71);reject(()->TaskConfiguration.Endpoint.fromData(bad));
        bad.put("inventorySlots",0);reject(()->new TaskConfiguration("world",0,Collections.singletonList(new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,TaskConfiguration.Endpoint.fromData(bad)))));
        TaskConfiguration.Endpoint legacy=TaskConfiguration.Endpoint.block("world",0,1,4,3,"minecraft-chest",1,0,-1);
        check(!legacy.toData().containsKey("inventorySlots"),"旧codec字节语义不加字段");
        Map<String,Object> poison=new LinkedHashMap<String,Object>(legacy.toData());poison.put("inventorySlots",27);reject(()->TaskConfiguration.Endpoint.fromData(poison));
        reject(()->new TaskConfiguration("world",0,java.util.Arrays.asList(new TaskConfiguration.Binding(0,TaskConfiguration.Role.SOURCE,e),new TaskConfiguration.Binding(0,TaskConfiguration.Role.DEPOSIT,TaskConfiguration.Endpoint.inventory("world",0,1,4,3,73,71,2)))));
        System.out.println("GenericEndpointLayoutTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void reject(Runnable action){try{action.run();throw new AssertionError("布局缺失、漂移或旧协议扩权必须拒绝");}catch(IllegalArgumentException expected){checks++;}}
}
