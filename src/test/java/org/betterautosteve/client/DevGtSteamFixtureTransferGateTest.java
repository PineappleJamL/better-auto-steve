package org.betterautosteve.client;

public final class DevGtSteamFixtureTransferGateTest {
    private static int checks;
    public static void main(String[] args) {
        for(String action:new String[]{"prepare_chest_fixture","prepare_gt_steam_fixture"}){
            DevActions.requireNoUnknownFixtureTransfer(action,false,null);checks++;
            for(int mode=1;mode<4;mode++){
                try{DevActions.requireNoUnknownFixtureTransfer(action,(mode&1)!=0,(mode&2)!=0?new Object():null);throw new AssertionError("未知搬运不得获初始设施写权："+action+"/"+mode);}
                catch(IllegalStateException expected){checks++;}
            }
        }
        DevActions.requireNoUnknownFixtureTransfer("status",true,new Object());checks++;
        System.out.println("DevGtSteamFixtureTransferGateTest: "+checks+" checks");
    }
}
