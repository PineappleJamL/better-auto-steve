package org.betterautosteve.client;

import org.betterautosteve.task.SerialRouteRun.Progress;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** 每个串行端口独占固定数量的计时器。按阶段统计真实经过时间，嵌套阶段不能相加。 */
final class SerialRouteTiming {
    /** 并行序号只用于关联日志。同树借用沿用原树来源，跨树补料有独立的链接来源。 */
    static final class Source {
        final int ordinal;
        final boolean linked;
        final String fields;
        Source(int ordinal,Source owner,boolean borrowed){
            this.ordinal=ordinal;
            linked=owner==null?ordinal!=0:!borrowed||owner.linked;
            fields=" source="+(linked?"linked":"main")+" ordinal="+ordinal
                    +(owner==null?"":" parallel="+(borrowed?"same_tree":"linked")+" ownerOrdinal="+owner.ordinal);
        }
    }
    private static final class Counter {
        final String name;
        long started,count,done,skipped,elapsed;
        boolean active;
        Counter(String name){this.name=name;}
        void resume(long now){active=true;started=now;}
        void start(long now){if(!active){resume(now);count++;}}
        void stop(long now){
            if(active){elapsed+=now-started;active=false;}
        }
        void confirm(long now){
            if(active){stop(now);done++;}
        }
        void append(StringBuilder line,long now){
            if(count==0){return;}
            stop(now);
            line.append(' ').append(name).append('=').append(count).append('/').append(done)
                    .append('/').append(skipped).append('/').append(elapsed);
            count=done=skipped=elapsed=0;
        }
    }

    private final Counter inventory=new Counter("inventory"),walk=new Counter("walk"),waitOutput=new Counter("waitOutput"),
            take=new Counter("take"),feed=new Counter("feed"),collect=new Counter("collect"),other=new Counter("otherMutation");
    private final Counter empty=new Counter("waitEmpty"),batch=new Counter("waitBatch"),
            ready=new Counter("readyToReceipt"),recheck=new Counter("waitRecheck"),overlap=new Counter("waitOverlap");
    private final Counter machine=new Counter("waitMachine");
    private final Counter[] counters={inventory,walk,take,feed,collect,machine,waitOutput,empty,batch,ready,recheck,overlap,other};
    private final LongSupplier clock;
    private final Consumer<String> log;
    private Counter transfer,waitStage;
    private boolean active,preflight,waitingMachine;
    private long started;
    private String run;
    private Source source=new Source(0,null,false);
    private long planNanos,reusedItems,reusedTanks;
    private final StringBuilder stops=new StringBuilder();
    private int stopCount;

    void reused(boolean tank){if(tank){reusedTanks++;}else{reusedItems++;}}
    void plan(long elapsed){planNanos+=elapsed;}
    void station(int x,int y,int z,String operation){
        if(run==null||stopCount++>=48){return;}
        if(stops.length()>0){stops.append('|');}
        stops.append(operation).append('@').append(x).append(',').append(y).append(',').append(z);
    }

    SerialRouteTiming(LongSupplier clock,Consumer<String> log){this.clock=clock;this.log=log;}
    void context(String id,int sequence){context(id,sequence,null,false);}
    void context(String id,int sequence,SerialRouteTiming owner,boolean borrowed){
        run=id;source=new Source(sequence,owner==null?null:owner.source,borrowed);
    }
    Source source(){return source;}

    void inventory(boolean checkingChain){
        if(waitingMachine){return;}
        if(!active){started=clock.getAsLong();active=true;preflight=checkingChain;}
        if(!inventory.active){inventory.start(clock.getAsLong());}
    }
    void inventoryDone(){inventory.confirm(clock.getAsLong());}
    void machineWaiting(){
        if(!waitingMachine){waitingMachine=true;machine.start(clock.getAsLong());}
    }
    void machineReady(){
        if(waitingMachine){waitingMachine=false;machine.confirm(clock.getAsLong());}
    }
    void walk(){walk.start(clock.getAsLong());}
    void arrived(){walk.confirm(clock.getAsLong());}
    void waiting(Progress progress){
        // 跨刻读槽、准备搬运和写前登记都可能返回 BUSY，只有真实收货回执能确认等待成功。
        if(progress.waitingForOutput()){
            if(!waitOutput.active){startWait(empty);}
        }else if(waitOutput.active&&(progress.finished()||progress.shortage()||progress.blockage()!=null)){
            long now=clock.getAsLong();
            waitStage.stop(now);waitStage=null;waitOutput.stop(now);
        }
    }

    // 只拆分已发生的等待。首次就有足量现货的普通搬运仍只计 collect。
    void output(boolean deferred){
        if(deferred||waitOutput.active){startWait(deferred?batch:ready);}
    }
    void outputEmpty(){startWait(empty);}
    // 让出角色期间不可见机器现场，不把其它批次的行走、搬运归到本站的空等。
    void overlap(){
        if(waitingMachine){
            long now=clock.getAsLong();machine.stop(now);overlap.start(now);
        }else if(waitOutput.active){startWait(overlap);}
    }
    void resumed(){
        if(waitingMachine&&overlap.active){
            long now=clock.getAsLong();overlap.confirm(now);machine.resume(now);
        }else if(waitStage==overlap){startWait(recheck);}
    }
    private void startWait(Counter next){
        if(waitStage==next){return;}
        long now=clock.getAsLong();
        waitOutput.start(now);
        if(waitStage==ready){waitStage.stop(now);waitStage.skipped++;}
        else if(waitStage!=null){waitStage.confirm(now);}
        waitStage=next;next.start(now);
    }

    // 从写前登记到回执持久确认。取料包括作为来源的输出槽，非本节点收货。
    void transfer(Object kind,Object direction,boolean counts){
        if("FEED".equals(kind)||"CARRIER_TO_TANK".equals(direction)){transfer=feed;}
        else if("COLLECT".equals(kind)||"TANK_TO_CARRIER".equals(direction)){transfer=counts?collect:take;}
        else if("TAKE".equals(kind)){transfer=take;}
        else{transfer=other;}
        if(transfer==collect){output(false);}
        transfer.start(clock.getAsLong());
    }
    void receipt(boolean obsolete){
        if(transfer==null){return;}
        long now=clock.getAsLong();
        if(obsolete){transfer.stop(now);transfer.skipped++;}
        else{transfer.confirm(now);}
        if(transfer==collect&&waitOutput.active){
            if(obsolete){
                waitStage.stop(now);waitStage.skipped++;
                waitStage=recheck;waitStage.start(now);
            }else{
                waitStage.confirm(now);waitStage=null;waitOutput.confirm(now);
            }
        }
        transfer=null;
    }

    void finish(String result){
        if(!active){return;}
        active=false;transfer=null;waitStage=null;waitingMachine=false;
        long now=clock.getAsLong();
        StringBuilder line=new StringBuilder("event=serial_route_timing run=").append(run)
                .append(source.fields)
                .append(" mode=").append(preflight?"preflight":"execution").append(" result=").append(result)
                .append(" elapsedNs=").append(now-started).append(" fields=started/completed/skipped/elapsedNs");
        for(Counter counter:counters){counter.append(line,now);}
        line.append(" planNs=").append(planNanos).append(" reusedItems=").append(reusedItems)
                .append(" reusedTanks=").append(reusedTanks);
        if(stopCount>0){line.append(" firstStops=").append(stops);}
        stops.setLength(0);stopCount=0;planNanos=reusedItems=reusedTanks=0;
        // 日志失败不能把成功变成受阻，也不参与任何库存、派发或回执判断。
        try{if(run!=null){log.accept(line.toString());}}catch(RuntimeException|LinkageError ignored){ }
    }
}
