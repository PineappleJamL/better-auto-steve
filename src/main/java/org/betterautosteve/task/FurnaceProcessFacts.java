package org.betterautosteve.task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

/** 已发生投料之后的原始采样事实；连续采样不等于原生产物归属或收货许可。 */
public final class FurnaceProcessFacts {
    public static final int MAX_FRAMES=2048;
    public static final long MAX_ESTIMATED_BYTES=1048576;
    public static final long MAX_INTERVAL_NANOS=5000000000L,MAX_DURATION_NANOS=120000000000L;
    public final TransferReceipt feed;
    public final List<Frame> frames;
    public final String gapReason;
    public final long gapTick;

    public static final class Frame {
        public final Endpoint station;
        public final String lifetime;
        public final long serverTick,worldTick,nanoTime;
        public final List<WorkbenchTransaction.Stack> slots;
        public final int burnTime,currentItemBurnTime,cookTime;
        public Frame(Endpoint station,String lifetime,long serverTick,long worldTick,long nanoTime,
                List<WorkbenchTransaction.Stack> slots,int burnTime,int currentItemBurnTime,int cookTime) {
            text(lifetime);
            if(station==null||station.location!=Location.BLOCK||!"minecraft-furnace".equals(station.adapter)
                    ||station.adapterVersion!=1||station.slot!=0||station.side!=-1||serverTick<0||worldTick<0
                    ||slots==null||slots.size()!=3||burnTime<0||currentItemBurnTime<0||cookTime<0){throw invalid("原生帧身份或字段不完整");}
            List<WorkbenchTransaction.Stack> copy=new ArrayList<WorkbenchTransaction.Stack>(3);
            for(WorkbenchTransaction.Stack slot:slots){if(slot==null){throw invalid("三槽帧缺槽");}copy.add(slot);}
            this.station=station;this.lifetime=lifetime;this.serverTick=serverTick;this.worldTick=worldTick;this.nanoTime=nanoTime;
            this.slots=Collections.unmodifiableList(copy);this.burnTime=burnTime;this.currentItemBurnTime=currentItemBurnTime;this.cookTime=cookTime;
        }
        public Map<String,Object> toData(){
            List<Object> values=new ArrayList<Object>(3);for(WorkbenchTransaction.Stack slot:slots){values.add(slot.toData());}
            return data("station",station.toData(),"lifetime",lifetime,"serverTick",serverTick,"worldTick",worldTick,"nanoTime",nanoTime,
                    "slots",Collections.unmodifiableList(values),"burnTime",burnTime,"currentItemBurnTime",currentItemBurnTime,"cookTime",cookTime);
        }
        static Frame fromData(Map<String,Object> value){
            fields(value,"station","lifetime","serverTick","worldTick","nanoTime","slots","burnTime","currentItemBurnTime","cookTime");
            List<WorkbenchTransaction.Stack> slots=new ArrayList<WorkbenchTransaction.Stack>(3);
            for(Object raw:list(value.get("slots"),3)){slots.add(WorkbenchTransaction.Stack.fromData(map(raw)));}
            return new Frame(Endpoint.fromData(map(value.get("station"))),string(value,"lifetime"),number(value,"serverTick"),number(value,"worldTick"),
                    number(value,"nanoTime"),slots,integer(value,"burnTime"),integer(value,"currentItemBurnTime"),integer(value,"cookTime"));
        }
        /** 只接收Reader纯数据，不把client摘要、配方预测或原生对象当采样。 */
        public static Frame fromObservation(Map<String,Object> value,long serverTick,long worldTick,long nanoTime){
            fields(value,"kind","executable","station","lifetime","slots","burnTime","currentItemBurnTime","cookTime");
            if(!"furnace-state-observation".equals(value.get("kind"))||!Boolean.FALSE.equals(value.get("executable"))){throw invalid("不是被动炉状态");}
            List<WorkbenchTransaction.Stack> slots=new ArrayList<WorkbenchTransaction.Stack>(3);
            for(Object raw:list(value.get("slots"),3)){
                Map<String,Object> slot=map(raw);fields(slot,"slot","slotLimit","identity","count","stackLimit");
                if(integer(slot,"slot")!=slots.size()){throw invalid("原生物理槽次序不符");}
                slots.add(new WorkbenchTransaction.Stack(nullableString(slot,"identity"),integer(slot,"count"),integer(slot,"stackLimit"),integer(slot,"slotLimit")));
            }
            return new Frame(Endpoint.fromData(map(value.get("station"))),string(value,"lifetime"),serverTick,worldTick,nanoTime,slots,
                    integer(value,"burnTime"),integer(value,"currentItemBurnTime"),integer(value,"cookTime"));
        }
    }

    private FurnaceProcessFacts(TransferReceipt feed,List<Frame> frames,String gapReason,long gapTick){
        requireFeed(feed);if(frames==null||frames.size()>MAX_FRAMES||gapReason==null||gapReason.length()>512){throw invalid("事实数量或缺口原因越界");}
        if(!gapReason.isEmpty()){text(gapReason);}
        if(gapReason.isEmpty()?gapTick!=-1:gapTick<0){throw invalid("缺口标记不完整");}
        if(frames.isEmpty()&&gapReason.isEmpty()){throw invalid("无锚帧不能声称连续观察");}
        Frame previous=null,first=null;long bytes=0;
        for(Frame frame:frames){
            if(frame==null){throw invalid("采样帧为空");}
            bytes=Math.addExact(bytes,estimatedBytes(frame));if(bytes>MAX_ESTIMATED_BYTES){throw invalid("机器事实超过预留文件预算");}
            if(previous==null){anchor(feed,frame);first=frame;}else if(!continuous(previous,frame,first)){throw invalid("持久帧有未声明的观察缺口");}
            previous=frame;
        }
        if(previous!=null&&!gapReason.isEmpty()&&gapTick<previous.serverTick){throw invalid("缺口时序倒退");}
        this.feed=feed;this.frames=Collections.unmodifiableList(new ArrayList<Frame>(frames));this.gapReason=gapReason;this.gapTick=gapTick;
    }
    public boolean hasGap(){return !gapReason.isEmpty();}
    public Map<String,Object> toData(){
        List<Object> values=new ArrayList<Object>(frames.size());for(Frame frame:frames){values.add(frame.toData());}
        return data("schema",1,"kind","furnace-process-facts","feedActionId",feed.intent.actionId,
                "frames",Collections.unmodifiableList(values),"gapReason",gapReason,"gapTick",gapTick);
    }
    public static FurnaceProcessFacts fromData(Map<String,Object> value,List<TransferReceipt> receipts){
        fields(value,"schema","kind","feedActionId","frames","gapReason","gapTick");
        if(number(value,"schema")!=1||!"furnace-process-facts".equals(value.get("kind"))||receipts==null){throw invalid("未知机器事实版本");}
        TransferReceipt anchor=null;String id=string(value,"feedActionId");
        for(TransferReceipt receipt:receipts){if(receipt!=null&&id.equals(receipt.intent.actionId)){if(anchor!=null){throw invalid("重复投料锚");}anchor=receipt;}}
        List<Frame> frames=new ArrayList<Frame>();for(Object raw:list(value.get("frames"),MAX_FRAMES)){frames.add(Frame.fromData(map(raw)));}
        Object reason=value.get("gapReason");if(!(reason instanceof String)){throw invalid("缺口原因缺失");}
        return new FurnaceProcessFacts(anchor,frames,(String)reason,number(value,"gapTick"));
    }

    /** owner线程追加；只有snapshot时复制前缀，文件线程永远看不到活动尾部。 */
    public static final class Recorder {
        private final TransferReceipt feed;
        private final List<Frame> frames=new ArrayList<Frame>();
        private final Thread owner=Thread.currentThread();
        private String gapReason="";
        private long gapTick=-1;
        private long bytes;
        public Recorder(TransferReceipt feed,Frame first){
            requireFeed(feed);this.feed=feed;
            if(first!=null){anchor(feed,first);bytes=estimatedBytes(first);
                if(bytes>MAX_ESTIMATED_BYTES){gap(first.serverTick,"首帧超过机器事实预留预算");}else{frames.add(first);}}
        }
        public void observe(Frame frame){
            requireThread();if(!gapReason.isEmpty()){return;}
            Frame last=frames.isEmpty()?null:frames.get(frames.size()-1);
            if(frame==null||last==null){gap(last==null?0:last.serverTick,"原生帧读取未完成");return;}
            if(frames.size()==MAX_FRAMES){gap(Math.max(last.serverTick,frame.serverTick),"机器观察缓冲已满，后续状态待确认");return;}
            if(!continuous(last,frame,frames.get(0))){gap(Math.max(last.serverTick,frame.serverTick),"机器生命周期、END、世界tick或真实观察时间有缺口");return;}
            long required=estimatedBytes(frame);
            if(required>MAX_ESTIMATED_BYTES-bytes){gap(frame.serverTick,"机器事实预留文件预算已满，后续状态待确认");return;}
            frames.add(frame);bytes+=required;
        }
        public void gap(long serverTick,String reason){
            requireThread();if(!gapReason.isEmpty()){return;}text(reason);
            int end=Math.min(512,reason.length());if(Character.isHighSurrogate(reason.charAt(end-1))){end--;}
            gapReason=reason.substring(0,end);
            gapTick=Math.max(serverTick,frames.isEmpty()?0:frames.get(frames.size()-1).serverTick);
        }
        public FurnaceProcessFacts snapshot(){requireThread();return new FurnaceProcessFacts(feed,frames,gapReason,gapTick);}
        public boolean hasGap(){requireThread();return !gapReason.isEmpty();}
        public int size(){requireThread();return frames.size();}
        TransferReceipt feed(){requireThread();return feed;}
        private void requireThread(){if(Thread.currentThread()!=owner){throw new IllegalStateException("机器事实只能在owner线程追加");}}
    }
    private static boolean continuous(Frame previous,Frame next,Frame first){
        long elapsed=next.nanoTime-previous.nanoTime,total=next.nanoTime-first.nanoTime;
        return previous.serverTick!=Long.MAX_VALUE&&previous.worldTick!=Long.MAX_VALUE
                &&next.serverTick==previous.serverTick+1&&next.worldTick==previous.worldTick+1
                &&elapsed>=0&&elapsed<=MAX_INTERVAL_NANOS&&total>=0&&total<=MAX_DURATION_NANOS
                &&previous.lifetime.equals(next.lifetime)&&previous.station.toData().equals(next.station.toData());
    }
    private static void requireFeed(TransferReceipt feed){
        if(feed==null||feed.intent.kind!=TaskSession.Kind.FEED||feed.intent.target.location!=Location.BLOCK
                ||!"minecraft-furnace".equals(feed.intent.target.adapter)||feed.intent.target.adapterVersion!=1
                ||feed.intent.target.slot!=0||feed.intent.target.side!=1){throw invalid("缺少同任务真实顶面投料回执");}
        TransferReceipt.fromData(feed.toData());
    }
    private static void anchor(TransferReceipt feed,Frame frame){
        WorkbenchTransaction.Stack input=frame.slots.get(0);
        if(!feed.intent.target.physicalInventoryId().equals(frame.station.physicalInventoryId())
                ||!java.util.Objects.equals(input.item,feed.targetItemAfter)||input.count!=feed.targetAfter||input.slotLimit!=feed.intent.targetLimit){throw invalid("锚帧与即时投料双端事实不同");}
    }
    private static long estimatedBytes(Frame frame){
        // 按JSON最坏转义预留，不等到文件线程才发现自然观察已挤满整个WAL。
        long characters=(long)frame.station.worldKey.length()+frame.lifetime.length();
        for(WorkbenchTransaction.Stack slot:frame.slots){if(slot.item!=null){characters+=slot.item.length();}}
        return 768+characters*6;
    }
    private static List<?> list(Object raw,int maximum){if(!(raw instanceof List<?>)||((List<?>)raw).size()>maximum){throw invalid("事实清单越界");}return (List<?>)raw;}
    private static IllegalArgumentException invalid(String reason){return new IllegalArgumentException("机器自然观察拒绝："+reason);}
}
