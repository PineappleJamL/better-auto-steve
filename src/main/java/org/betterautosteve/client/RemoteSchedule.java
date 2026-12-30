package org.betterautosteve.client;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.task.SupplyLink;

/** 联机调度只接收已核实的窗口回执。未收齐的批次保留在队列中，不能再次参与投料规划。 */
final class RemoteSchedule {
    private final Job root;
    private final RemoteScheduleStock stock;
    private final Map<String,Map<SupplyLink,Job>> links;
    private final Map<String,List<WorkbenchSelection>> choices;
    private final ArrayDeque<RemoteScheduleBatch> ready=new ArrayDeque<>(),waiting=new ArrayDeque<>();
    private RemoteScheduleBatch current;
    private RemoteOp pending;
    private long tick;
    private boolean done,blocked,planned;
    private String status="核对联机仓储和输出端口";

    RemoteSchedule(List<Job> jobs,Map<String,Map<SupplyLink,Job>> links,Map<String,List<WorkbenchSelection>> choices){
        if(jobs.isEmpty()){throw new IllegalArgumentException("没有联机主任务");}
        root=jobs.get(0);
        stock=new RemoteScheduleStock(jobs);
        this.links=links;this.choices=choices;
    }
    boolean done(){return done;}
    String status(){return status;}

    RemoteOp next(){
        if(done||blocked||pending!=null){return null;}
        tick++;
        try{
            if(!stock.visits.isEmpty()){
                pending=stock.visits.removeFirst();
                status="核对联机仓储和输出端口 · 剩余 "+(stock.visits.size()+1)+" 处";
                return pending;
            }
            if(current==null&&ready.isEmpty()&&waiting.isEmpty()&&!planned){
                ready.addAll(new RemoteSchedulePlan(stock,links,choices).batches(root));
                planned=true;
                if(ready.isEmpty()){done=true;status="目标已满足";return null;}
            }
            // 先完成当前批次投料。其它分支启动时必须扣除已移出仓库和背包的实物。
            int candidates=ready.size();
            ArrayDeque<RemoteScheduleBatch> deferred=new ArrayDeque<>();
            while(current==null&&candidates-->0){
                RemoteScheduleBatch batch=ready.removeFirst();
                boolean conflicts=false;
                for(RemoteScheduleBatch inFlight:waiting){
                    if(batch.conflicts(inFlight)){conflicts=true;break;}
                }
                if(conflicts){deferred.addLast(batch);continue;}
                Map<String,Long> items=stock.items();
                if(batch.available(items,stock.fluids(items,false))){current=batch;}
                else{deferred.addLast(batch);}
            }
            ready.addAll(deferred);
            if(current!=null){
                pending=current.next(tick);
                status=(current.collecting()?"收货 · ":"准备配方 · ")+current.label();
                if(pending==null){yieldBatch();}
                return pending;
            }
            for(int i=waiting.size();i>0;i--){
                current=waiting.removeFirst();
                pending=current.next(tick);
                if(pending!=null){status="收货或归还模具 · "+current.label();return pending;}
                yieldBatch();
            }
            status="等待 "+waiting.size()+" 个已投批次收货";
            return null;
        }catch(RuntimeException failure){blocked=true;throw failure;}
    }
    void accept(RemoteOp.Result result){
        if(pending==null||blocked){throw new IllegalStateException("联机回执没有对应的待确认动作");}
        try{
            stock.update(pending,result);
            boolean finished=false;
            if(current!=null){
                current.accept(pending,result,tick);
                finished=current.done();
                if(current.collecting()){yieldBatch();}
            }
            pending=null;
            if(finished){planned=false;}
        }catch(RuntimeException failure){blocked=true;throw failure;}
    }
    private void yieldBatch(){
        if(!current.done()){waiting.addLast(current);}
        current=null;
    }
}
