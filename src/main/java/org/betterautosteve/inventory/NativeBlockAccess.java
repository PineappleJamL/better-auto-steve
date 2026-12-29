package org.betterautosteve.inventory;

import java.lang.reflect.Method;
import static org.betterautosteve.inventory.GenericFluidPort.call;

/** 组合仓储和储液端点在接触每个实际方块前核对领地交互权限。 */
public final class NativeBlockAccess {
    private NativeBlockAccess() { }
    public static boolean allowed(Object world,Object player,Class<?> playerType,int x,int y,int z)throws ReflectiveOperationException {
        if(!Boolean.TRUE.equals(call(world,new Class<?>[]{playerType,int.class,int.class,int.class},
                new Object[]{player,x,y,z},"canMineBlock","func_72962_a"))){return false;}
        // GTNH 的领地交互规则按玩家、方块及元数据独立判断。
        Class<?> claims;
        try{claims=Class.forName("serverutils.data.ClaimedChunks",false,player.getClass().getClassLoader());}
        catch(ClassNotFoundException absent){return true;}
        Method rule=claims.getMethod("blockBlockInteractions",playerType,int.class,int.class,int.class,int.class);
        return Boolean.FALSE.equals(rule.invoke(null,player,x,y,z,0));
    }
}
