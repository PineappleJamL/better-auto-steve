package org.betterautosteve.client;

import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** 机器可以并行加工，角色、步行输入和原生窗口在本轮始终只有一个所有者。 */
final class RemoteRun {
    final String id=UUID.randomUUID().toString();
    private final String episode,worldKey;
    private final int dimension;
    private final Object client,player,world;
    private final Path journal;
    private final ExecutorService files;
    private final RemoteWindow window;
    private final RemoteChain chain;
    private RemoteSchedule schedule;
    private RemoteOp op;
    private RemoteDispatch dispatch;
    private BoundedWalkingNavigator walk;
    private String phase="NODE",reason="正在核对主任务和补料链接";
    private boolean unknown;
    private int sequence,confirmed,actionTicks;

    RemoteRun(Object client,Object player,Object world,Path folder,ExecutorService files,String episode,
            ChainPreflight.Job root,List<WorkbenchSelection> recipes){
        this.client=client;this.player=player;this.world=world;this.files=files;this.episode=episode;
        worldKey=root.route.worldKey;dimension=root.route.dimension;
        chain=new RemoteChain(folder,files,episode,root,recipes);
        journal=folder.resolve("remote-"+id+".jsonl");
        window=new RemoteWindow(client);
    }
    boolean running(){return "NODE".equals(phase);}
    boolean windowActive(){return running()&&window.active();}
    void releasePulse(){if(walk!=null){walk.releaseElevatorPulse();}}
    void stop(String cause,boolean failed){
        if(!running()){return;}
        unknown=dispatch!=null&&dispatch.uncertain();
        phase=failed||unknown?"BLOCKED":"PAUSED";
        reason=(unknown?"结果待核实，已暂停整轮，禁止自动重发 · ":"")+target()+cause+" · 已确认 "+confirmed+" 次操作";
        chain.cancel();
        releaseWalk();
        window.abandon();
    }
    private void releaseWalk(){
        if(walk!=null){walk.cancel("联机站点导航结束");walk=null;}
    }
    void tick()throws Exception {
        if(!running()){return;}
        if(schedule==null){
            if(!chain.tick()){return;}
            schedule=new RemoteSchedule(chain.jobs(),chain.links(),chain.choices());
        }
        if(op==null){
            if(schedule.done()){phase="COMPLETED";reason="任务已完成 · 已确认 "+confirmed+" 次操作";return;}
            op=schedule.next();reason=schedule.status();
            if(op==null){return;}
            if(op.kind!=RemoteOp.Kind.BAG&&(!worldKey.equals(op.item==null?op.fluid.worldKey:op.item.worldKey)
                    ||op.dimension()!=dimension)){throw new IllegalStateException("端口不属于本次服务器或维度");}
        }
        RemoteOp.Result result;
        try{
            if(dispatch==null){
                reason="正在靠近 · "+target()+schedule.status();
                if(op.kind!=RemoteOp.Kind.BAG&&!arrived()){return;}
                dispatch=begin(op,++sequence);actionTicks=0;
            }
            reason=target()+schedule.status();
            if(++actionTicks>2400){throw new IllegalStateException("等待服务器同步或记录写入超时");}
            result=dispatch.tick();
            if(result==null){return;}
        }catch(Exception failure){
            if(op.kind!=RemoteOp.Kind.READ||window.active()||dispatch!=null&&dispatch.uncertain()){throw failure;}
            releaseWalk();
            result=new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),
                    Collections.emptyMap(),0,detail(failure));
        }
        if(op.write()){confirmed++;}
        schedule.accept(result);op=null;dispatch=null;
        reason=schedule.status();
    }
    private RemoteDispatch begin(RemoteOp request,int serial)throws Exception {
        RemoteActions actions=new RemoteActions(client,window);
        return new RemoteDispatch(request,new RemoteDispatch.IO(){
            public Future<?> record(String state,long moved){
                Path destination=journal;
                return files.submit(()->{RemoteDispatch.append(destination,request,serial,state,moved);return null;});
            }
            public RemoteOp.Result poll()throws Exception {return actions.poll(request);}
            public boolean dispatched(){return actions.dispatched();}
        });
    }
    private boolean arrived()throws Exception {
        if(walk==null){
            Object box=field(player,"boundingBox","field_70121_D");
            double x=number(player,"posX","field_70165_t"),feet=number(box,"minY","field_72338_b"),z=number(player,"posZ","field_70161_v");
            double eyes=number(player,"posY","field_70163_u")-feet+scalar(player,"getEyeHeight","func_70047_e");
            double reach=scalar(field(client,"playerController","field_71442_b"),"getBlockReachDistance","func_78757_d");
            if(InteractionReach.canReachFrom(world,x,feet+eyes,z,reach,op.x(),op.y(),op.z())){return true;}
            Endpoint destination=op.item!=null?op.item:Endpoint.inventory(worldKey,dimension,op.x(),op.y(),op.z(),1,0,op.fluid.side);
            List<Endpoint> targets=Collections.singletonList(destination);
            List<int[]> goals=CommonWorkspace.candidates(targets,dimension,x,feet,z,reach,eyes,false);
            walk=new BoundedWalkingNavigator();
            walk.requestForBlocks(dimension,goals,episode,targets,reach,eyes,x,z);
        }
        walk.tick();
        Map<String,Object> status=walk.status();
        Object current=status.get("phase");
        if("BLOCKED".equals(current)||"IDLE".equals(current)){throw new IllegalStateException("无法到站 · "+status.get("reason"));}
        if(!"ARRIVED".equals(current)||!Boolean.FALSE.equals(status.get("ownsForward"))){return false;}
        walk=null;return true;
    }
    private static double scalar(Object target,String... names)throws Exception {
        return ((Number)ConfigurationClient.NativeUi.method(target.getClass(),new Class<?>[0],names).invoke(target)).doubleValue();
    }
    private static Object field(Object target,String... names)throws Exception {
        return ConfigurationClient.NativeUi.field(target.getClass(),names).get(target);
    }
    private static double number(Object target,String... names)throws Exception {return ((Number)field(target,names)).doubleValue();}
    static String detail(Throwable e){
        while(e.getCause()!=null&&e.getCause()!=e){e=e.getCause();}
        return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
    }
    private String target(){
        if(op==null){return "";}
        if(op.kind==RemoteOp.Kind.BAG){return "检查背包 · ";}
        String action;
        switch(op.kind){
            case READ:action="盘点";break;
            case TAKE:action="取料";break;
            case FEED:action="投料";break;
            case COLLECT:action="收货";break;
            case FLUID_TAKE:action="取液";break;
            case FLUID_FEED:action="注液";break;
            case FLUID_COLLECT:action="收液";break;
            case CIRCUIT:action="设置电路";break;
            case CRAFT:action="工作台合成";break;
            case INSTALL:action="安装催化剂";break;
            case RETURN:action="取回催化剂";break;
            default:throw new IllegalStateException("未知动作");
        }
        return action+" ("+op.x()+","+op.y()+","+op.z()+")"+(op.item==null?" 流体面 "+op.fluid.side:" 槽 "+op.item.slot)+" · ";
    }
    Map<String,Object> status(){
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("phase",phase);value.put("running",running());value.put("reason",reason);
        value.put("waiting",running()&&op==null);value.put("unknown",unknown);
        value.put("index",confirmed);value.put("nodeCount",confirmed+(running()?1:0));
        return Collections.unmodifiableMap(value);
    }
}
