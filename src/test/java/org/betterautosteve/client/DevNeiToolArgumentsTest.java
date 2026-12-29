package org.betterautosteve.client;

import org.betterautosteve.dev.DevFileBridge;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** 只验证已存在的客户端参数门，不创建游戏对象或执行任何NEI动作。 */
public final class DevNeiToolArgumentsTest {
    private static int checks;
    private DevNeiToolArgumentsTest() {}
    public static void main(String[] args)throws Exception {
        accept("nei_search","{\"query\":\"cooked chicken\"}");
        accept("nei_open_furnace_recipe","{\"registryName\":\"minecraft:cooked_chicken\"}");
        for(String action:new String[]{"nei_search","nei_open_furnace_recipe"}){
            String key="nei_search".equals(action)?"query":"registryName";
            for(String value:new String[]{"null","true","12","[]","{}","\"\""}){
                reject(action,"{\""+key+"\":"+value+"}");
            }
            reject(action,"{}");reject(action,"{\""+key+"\":\"minecraft:chicken\",\"extra\":0}");
            StringBuilder longValue=new StringBuilder();for(int index=0;index<129;index++){longValue.append('a');}
            reject(action,"{\""+key+"\":\""+longValue+"\"}");
        }
        reject("nei_open_furnace_recipe","{\"registryName\":\"minecraft:chicken;eval\"}");
        reject("nei_open_furnace_recipe","{\"registryName\":\"minecraft\"}");
        accept("merge_furnace_chain_groups","{}");reject("merge_furnace_chain_groups","{\"groupId\":2}");
        for(String action:new String[]{"prepare_furnace_chain_fixture","aim_furnace_chain_chest","aim_furnace_chain_furnace"}){
            accept(action,"{}");reject(action,"{\"x\":1}");reject(action,"{\"count\":2}");
        }
        System.out.println("DevNeiToolArgumentsTest: "+checks+" checks passed");
    }
    private static void invoke(String action,String json)throws Exception {
        Constructor<DevFileBridge.Request> constructor=DevFileBridge.Request.class.getDeclaredConstructor(String.class,String.class,JsonObject.class);
        constructor.setAccessible(true);
        DevFileBridge.Request request=constructor.newInstance("test",action,JsonParser.parseString(json).getAsJsonObject());
        Method method=DevActions.class.getDeclaredMethod("validateArguments",DevFileBridge.Request.class);method.setAccessible(true);
        try{method.invoke(null,request);}catch(InvocationTargetException wrapped){
            if(wrapped.getCause() instanceof IllegalArgumentException){throw (IllegalArgumentException)wrapped.getCause();}
            throw wrapped;
        }
    }
    private static void accept(String action,String json)throws Exception {invoke(action,json);checks++;}
    private static void reject(String action,String json)throws Exception {
        try{invoke(action,json);throw new AssertionError("参数必须拒绝："+json);}catch(IllegalArgumentException expected){checks++;}
    }
}
