package org.betterautosteve.client;

import java.util.Collections;
import java.util.UUID;

public final class ConfigurationReadTest {
    private static int checks;
    public static void main(String[] args){
        ConfigurationRead.Request request=request("token","world","episode",0);
        check(UUID.fromString(request.id).toString().equals(request.id),"请求使用唯一规范UUID");
        check(!request.id.equals(request("token","world","episode",0).id),"同位置的新请求身份不同");
        ConfigurationRead.Result result=new ConfigurationRead.Result(request,"失败原因",Collections.emptyList(),false);
        check(result.request==request&&"失败原因".equals(result.error)&&result.slots.isEmpty()&&!result.workbenchValidated,"失败结果只含不可变纯数据");
        try{result.slots.clear();throw new AssertionError("列表必须不可修改");}catch(UnsupportedOperationException expected){checks++;}
        reject(()->request("","world","episode",0));reject(()->request("token","","episode",0));
        reject(()->request("token","world","",0));reject(()->request("token","world","episode",-1));
        reject(()->new ConfigurationRead.Request("token","world","episode","bad-uuid","snapshot",0,1,4,2,0,false));
        System.out.println("ConfigurationReadTest: "+checks+" checks");
    }
    private static ConfigurationRead.Request request(String token,String world,String episode,long revision){return new ConfigurationRead.Request(token,world,episode,"00000000-0000-0000-0000-000000000001","snapshot",0,1,4,2,revision,false);}
    private static void reject(Runnable run){try{run.run();throw new AssertionError("无效请求应拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
