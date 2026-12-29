package org.betterautosteve.client;

public final class DevGtSteamAimCacheTest {
    private static int checks;
    public static void main(String[] args) {
        Object server=new Object();
        DevActions.requireGtAimFixture(server,3,server,3,"test-instance-8ffd7066","WalkingGtSteam");checks++;
        reject(null,3,server,3,"test-instance-8ffd7066","WalkingGtSteam");
        reject(server,3,new Object(),3,"test-instance-8ffd7066","WalkingGtSteam");
        reject(server,2,server,3,"test-instance-8ffd7066","WalkingGtSteam");
        reject(server,3,server,3,"test-instance-e9384149","WalkingGtSteam");
        reject(server,3,server,3,"test-instance-8ffd7066","WalkingFurnaceChain");
        reject(server,3,server,3,null,"WalkingGtSteam");
        reject(server,3,server,3,"test-instance-8ffd7066",null);
        reject(server,3,null,3,"test-instance-8ffd7066","WalkingGtSteam");
        System.out.println("DevGtSteamAimCacheTest: "+checks+" checks");
    }
    private static void reject(Object cached,long oldEpoch,Object server,long epoch,String instance,String world){
        try{DevActions.requireGtAimFixture(cached,oldEpoch,server,epoch,instance,world);throw new AssertionError("GT镜头缓存不得跨server/epoch/实例/世界");}
        catch(IllegalStateException expected){checks++;}
    }
}
