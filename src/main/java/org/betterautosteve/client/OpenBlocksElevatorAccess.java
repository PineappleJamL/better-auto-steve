package org.betterautosteve.client;

import java.lang.reflect.Method;

/** 只读已加载电梯列；实际传送始终由原生跳跃/潜行事件及服务端规则决定。 */
public final class OpenBlocksElevatorAccess {
    private final Object world;
    private final Class<?> elevator;
    private final Method loaded,block,color,air,action;
    private final int range,maxBlocks;
    private final boolean ignoreBlocks;
    private final Object rules;
    OpenBlocksElevatorAccess(Object world)throws ReflectiveOperationException {
        this.world=world;Class<?> found=null;Method query=null,ruleQuery=null;int distance=0,max=0;boolean ignore=false;Object ruleSet=null;
        try{
            found=Class.forName("openblocks.api.IElevatorBlock");
            query=found.getMethod("getColor",Class.forName("net.minecraft.world.World"),int.class,int.class,int.class);
            Class<?> config=Class.forName("openblocks.Config"),ruleType=Class.forName("openblocks.common.ElevatorBlockRules");
            distance=config.getField("elevatorTravelDistance").getInt(null);
            ignore=config.getField("elevatorIgnoreBlocks").getBoolean(null);
            max=config.getField("elevatorMaxBlockPassCount").getInt(null);
            ruleSet=ruleType.getField("instance").get(null);
            ruleQuery=ruleType.getMethod("getActionForBlock",Class.forName("net.minecraft.block.Block"));
        }catch(ClassNotFoundException absent){/* 未安装OpenBlocks时保留普通行走。 */}
        elevator=found;color=query;range=Math.max(0,Math.min(256,distance));
        maxBlocks=Math.max(0,max);ignoreBlocks=ignore;rules=ruleSet;action=ruleQuery;
        loaded=find(world.getClass(),"blockExists","func_72899_e");block=find(world.getClass(),"getBlock","func_147439_a");
        air=find(world.getClass(),"isAirBlock","func_147437_c");
    }
    public static boolean isElevatorSupport(Object block){
        if(block==null){return false;}
        try{return Class.forName("openblocks.api.IElevatorBlock").isInstance(block);}
        catch(ClassNotFoundException absent){return false;}
    }
    int range(){return range;}
    int maxBlocks(){return maxBlocks;}
    int obstruction(int x,int feetY,int z)throws ReflectiveOperationException {
        int y=feetY-1;
        if(elevator==null||y<0||y>252||!Boolean.TRUE.equals(loaded.invoke(world,x,y,z))){return -1;}
        if(Boolean.TRUE.equals(air.invoke(world,x,y,z))||ignoreBlocks){return 0;}
        Object value=action.invoke(rules,block.invoke(world,x,y,z));
        if(!(value instanceof Enum<?>)){throw new IllegalStateException("电梯穿块规则接口返回未知值");}
        String name=((Enum<?>)value).name();
        if("ABORT".equals(name)){return -1;}
        if("IGNORE".equals(name)){return 0;}
        if("INCREMENT".equals(name)){return 1;}
        throw new IllegalStateException("未知电梯穿块规则："+name);
    }
    Integer color(int x,int feetY,int z)throws ReflectiveOperationException {
        if(elevator==null||feetY<1||feetY>253||!Boolean.TRUE.equals(loaded.invoke(world,x,feetY-1,z))){return null;}
        Object support=block.invoke(world,x,feetY-1,z);
        if(!elevator.isInstance(support)){return null;}
        Object value=color.invoke(support,world,x,feetY-1,z);
        if(!(value instanceof Integer)){throw new IllegalStateException("电梯颜色接口返回未知值");}
        return (Integer)value;
    }
    private static Method find(Class<?> type,String...names)throws NoSuchMethodException {
        for(String name:names){try{return type.getMethod(name,int.class,int.class,int.class);}catch(NoSuchMethodException missing){/* MCP/SRG别名。 */}}
        throw new NoSuchMethodException(names[0]);
    }
}
