package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 新场景初始材料只能承接当次完整原生树；文件标记不作为路线证明。 */
final class DevFurnaceChainSelection {
    interface Access {
        Object world() throws ReflectiveOperationException;
        Object player() throws ReflectiveOperationException;
        Object server() throws ReflectiveOperationException;
        Object screen() throws ReflectiveOperationException;
        long epoch();
        List<FurnaceSelection> capture(Object screen) throws ReflectiveOperationException;
    }
    final ExecutionPlan plan;
    private final Object world,player,server;
    private final long epoch;
    private DevFurnaceChainSelection(ExecutionPlan plan,Object world,Object player,Object server,long epoch){
        this.plan=plan;this.world=world;this.player=player;this.server=server;this.epoch=epoch;
    }
    static DevFurnaceChainSelection capture(Access access)throws ReflectiveOperationException {
        Object world=access.world(),player=access.player(),server=access.server(),screen=access.screen();
        long epoch=access.epoch();
        if(world==null||player==null||server==null||screen==null){throw failure();}
        List<FurnaceSelection> selected=access.capture(screen);
        if(selected==null||selected.size()!=2){throw failure();}
        ExecutionPlan plan=selected.get(0).plan;
        if(selected.get(1).plan!=plan||!plan.roots.equals(Arrays.asList(0,2))||plan.steps.size()!=2){throw failure();}
        for(int index=0;index<2;index++){
            FurnaceSelection item=selected.get(index);
            ExecutionPlan.Step step=plan.steps.get(index);
            String input=index==0?"18:minecraft:porkchop:0:null":"17:minecraft:chicken:0:null";
            String output=index==0?"25:minecraft:cooked_porkchop:0:null":"24:minecraft:cooked_chicken:0:null";
            if(item.nodeId!=index*2||step.node.id!=item.nodeId||item.target!=1||item.outputPerRun!=1||item.runs!=1||item.surplus!=0
                    ||!output.equals(item.output)||!item.inputsPerRun.equals(Collections.singletonMap(input,1L))
                    ||!step.node.dependencies.isEmpty()||!step.node.returnsPerRun.isEmpty()){
                throw failure();
            }
        }
        DevFurnaceChainSelection result=new DevFurnaceChainSelection(plan,world,player,server,epoch);
        result.requireCurrent(access);
        if(access.screen()!=screen){throw failure();}
        return result;
    }
    void requireCurrent(Access access)throws ReflectiveOperationException {
        if(world!=access.world()||player!=access.player()||server!=access.server()||epoch!=access.epoch()){throw failure();}
    }
    private static ReflectiveOperationException failure(){return new ReflectiveOperationException("初始预置需要当前完整原生猪排1与鸡肉1双目标炉树及同会话");}
}
