package org.betterautosteve.client;

public final class NativeConfigurationGtInputGateTest {
    public static void main(String[] args){
        NativeContainerConfigurationClient.requirePreDispatch(ConfigurationRead.Kind.FURNACE,false);
        NativeContainerConfigurationClient.requirePreDispatch(ConfigurationRead.Kind.CHEST,false);
        NativeContainerConfigurationClient.requirePreDispatch(ConfigurationRead.Kind.GT_STEAM_FURNACE,true);
        boolean rejected=false;
        try{NativeContainerConfigurationClient.requirePreDispatch(ConfigurationRead.Kind.GT_STEAM_FURNACE,false);}
        catch(IllegalStateException expected){rejected=true;}
        if(!rejected){throw new AssertionError("GT缺失真实Pre时不能经manager回落解码");}
        System.out.println("NativeConfigurationGtInputGateTest: 4 checks");
    }
}
