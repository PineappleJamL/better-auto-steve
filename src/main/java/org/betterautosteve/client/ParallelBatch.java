package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 机器可以同时加工，实际行走、搬运与回执始终只由当前端口推进。 */
final class ParallelBatch {
    private static final int MAX_BATCHES=8;
    private static final int REVISIT=80;
    private static final class Side {
        final SerialRouteRun run;
        final SerialRouteWorldPort port;
        final NeiSupplyCatalog.Candidate source;
        final boolean borrowed;
        boolean fluidRetryUsed;
        long due;
        Side(SerialRouteWorldPort port,NeiSupplyCatalog.Candidate source,boolean borrowed,long tick){
            this.port=port;this.source=source;this.borrowed=borrowed;
            SerialRoute route=port.batchRoute();
            run=route.catalystBindings.isEmpty()?new SerialRouteRun(route,port):SerialRouteRun.withCatalysts(route,port);
            due=tick+REVISIT;
        }
        void close(){run.pause();port.discard();}
    }
    final SerialRouteRun owner;
    final SerialRouteWorldPort primary;
    private final List<Side> sides=new ArrayList<>();
    private Side current;
    boolean servicingOwner;
    private long ownerDue,spaceRevisit,offerAfter;
    private boolean ownerDone,closed;
    private int returned;
    int returnedOrdinal(){return returned;}

    ParallelBatch(SerialRouteRun owner,SerialRouteWorldPort primary,SerialRouteWorldPort port,
            NeiSupplyCatalog.Candidate source,boolean borrowed,long tick){
        this.owner=owner;this.primary=primary;
        ownerDue=tick+REVISIT;
        add(port,source,borrowed,tick);
    }

    SerialRouteWorldPort currentPort(){return servicingOwner?primary:current.port;}
    SerialRouteRun currentRun(){return servicingOwner?owner:current.run;}
    NeiSupplyCatalog.Candidate currentSource(){return current.source;}
    int size(){return sides.size()+(ownerDone?0:1);}
    void scopes(Set<String> active){
        for(Side side:sides){if(side.source!=null){active.add(side.source.treeScope);}}
    }
    ParallelLinks.Materials foreign(){
        ParallelLinks.Materials running=new ParallelLinks.Materials();
        for(Side side:sides){
            if(!side.borrowed){running.add(side.port,side.port.parentRecipe());}
        }
        return running;
    }
    void add(SerialRouteWorldPort port,NeiSupplyCatalog.Candidate source,boolean borrowed,long tick){
        if(closed||size()>=MAX_BATCHES){throw new IllegalStateException("本轮并行批次已满或已关闭");}
        Side next=new Side(port,source,borrowed,tick);
        if(current==null){primary.yieldTiming();}
        else{park(tick);}
        current=next;sides.add(next);servicingOwner=false;offerAfter=0;
    }
    boolean canOffer(long tick){
        if(closed||servicingOwner||size()>=MAX_BATCHES||tick<offerAfter||primary.needsReplan()||!currentPort().canYield()
                ||primary.spaceWaiting()||currentPort().guard.waiting()||!ownerDone&&ownerDue<=tick){return false;}
        for(Side side:sides){
            if(side.port.spaceWaiting()||side.port.needsReplan()||side!=current&&side.due<=tick){return false;}
        }
        offerAfter=tick+REVISIT;
        return true;
    }
    private void park(long tick){
        currentPort().yieldTiming();
        if(servicingOwner){ownerDue=tick+REVISIT;}
        else{current.due=tick+REVISIT;}
    }
    private Side oldest(Side except){
        Side first=null;
        for(Side side:sides){
            if(side!=except&&(first==null||side.due<first.due)){first=side;}
        }
        return first;
    }
    private void resume(Side next){
        servicingOwner=next==null;
        if(next!=null){current=next;}
        currentPort().resumeReads();
    }
    private static IllegalStateException stopForMissing(SerialRouteRun run){
        // 不再等待补料的分支须先冻结自己的步骤、真实缺口和投料回执，再由宿主停止整轮。
        SerialRouteRun.Missing need=run.missing();
        run.stopForMissing("缺少材料，并行批次缺少 "+need.amount+(need.fluid?" mB":" 件"));
        return new IllegalStateException(String.valueOf(run.status().get("reason")));
    }
    /** 主批实收后只推进至下一次盘点前，等全部借出预算结清才允许重新选主批或唤醒父树。 */
    boolean tick(long tick,boolean released){
        if(closed){throw new IllegalStateException("并行调度已关闭");}
        returned=0;
        if(servicingOwner){
            if(!ownerDone){owner.tick();}
            ownerDone=owner.checkingGoal()&&primary.batchId()<0;
            if(owner.missing()!=null){throw stopForMissing(owner);}
            if(!owner.running()){throw new IllegalStateException(String.valueOf(owner.status().get("reason")));}
            if(released&&(ownerDone||primary.canYield())){
                park(tick);spaceRevisit=tick+20;
                if(ownerDone){offerAfter=0;}
                resume(oldest(null));
            }
            return false;
        }
        SerialRouteRun run=current.run;
        SerialRouteWorldPort port=current.port;
        if(run.running()&&run.missing()==null){run.tick();}
        boolean deferred=run.missing()!=null&&!current.borrowed&&run.missing().preflight
                ||run.running()&&port.guard.waiting()&&!port.spaceWaiting();
        if(run.missing()!=null&&!deferred){
            if(run.missing().fluid&&!current.fluidRetryUsed&&current.port.retryParallelFluidInput()){
                current.fluidRetryUsed=true;
                run.retryMissing();
                return false;
            }
            throw stopForMissing(run);
        }
        if(!run.running()&&!deferred){
            Map<String,Object> terminal=run.status();
            if(!"COMPLETED".equals(terminal.get("phase"))){throw new IllegalStateException(String.valueOf(terminal.get("reason")));}
        }
        if(!released){return false;}
        if(!run.running()||deferred){
            if(!deferred&&current.borrowed){primary.acceptBatch(port);}
            returned=port.ordinal();
            sides.remove(current);
            if(sides.isEmpty()){return true;}
            current.close();
            offerAfter=deferred?tick+REVISIT:0;
            Side next=oldest(null);
            resume(!ownerDone&&ownerDue<=next.due?null:next);
            return false;
        }
        if(!port.canYield()){return false;}
        Side next=oldest(current);
        boolean space=port.spaceWaiting()||primary.spaceWaiting();
        boolean visitOwner=!ownerDone&&(space&&tick>=spaceRevisit
                ||tick>=ownerDue&&(next==null||ownerDue<=next.due));
        if(visitOwner||next!=null&&tick>=next.due){
            park(tick);
            resume(visitOwner?null:next);
        }
        return false;
    }
    void close(){
        if(closed){return;}
        closed=true;
        if(sides.isEmpty()){current.close();}
        else{for(Side side:sides){side.close();}}
        sides.clear();
    }
}
