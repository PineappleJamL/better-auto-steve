package org.betterautosteve.task;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.betterautosteve.task.TaskConfiguration.*;

public final class FurnaceProcessFactsTest {
    private static int checks;
    private FurnaceProcessFactsTest() {}
    public static void main(String[] args) {
        TransferReceipt feed=feed();
        FurnaceProcessFacts.Recorder live=new FurnaceProcessFacts.Recorder(feed,frame(10,10,100,1,0));
        FurnaceProcessFacts prefix=live.snapshot();
        live.observe(frame(11,11,200,1,0));
        live.observe(frame(12,12,300,0,1));
        check(prefix.frames.size()==1,"交给文件线程的前缀不随自然tick改变");
        check(live.snapshot().frames.size()==3,"未完成Future期间可保留自然消耗和产物帧");
        check(!live.snapshot().hasGap(),"连续采样只证明连续事实，不擅自授产物归属");
        FurnaceProcessFacts copy=FurnaceProcessFacts.fromData(live.snapshot().toData(),Collections.singletonList(feed));
        check(copy.toData().equals(live.snapshot().toData()),"严格codec保留原始事实");
        reject(()->copy.frames.clear(),"已提交帧列表不可变");
        reject(()->copy.frames.get(0).slots.clear(),"三槽列表不可变");
        reject(()->copy.toData().put("owner",true),"纯数据不允许添加伪owner");
        live.observe(frame(14,14,400,0,1));
        check(live.snapshot().hasGap()&&live.snapshot().frames.size()==3,"漏END不补帧");
        String reason=live.snapshot().gapReason;
        live.observe(frame(13,13,500,1,0));
        check(live.snapshot().gapReason.equals(reason)&&live.snapshot().frames.size()==3,"库存再吻合不能洗掉缺口");
        gap(frame(11,12,200,1,0),"世界tick缺口");
        gap(frame(11,10,200,1,0),"世界tick不推进");
        gap(frame(11,11,99,1,0),"单调时间倒退");
        gap(frame(11,11,100+FurnaceProcessFacts.MAX_INTERVAL_NANOS+1,1,0),"长时间无观察");
        FurnaceProcessFacts.Recorder replaced=new FurnaceProcessFacts.Recorder(feed,frame(10,10,100,1,0));
        replaced.observe(new FurnaceProcessFacts.Frame(station(),"another-tile",11,11,200,slots(1,0),10,1600,1));
        check(replaced.snapshot().hasGap(),"同位置不同lifetime拒绝续链");
        reject(()->new FurnaceProcessFacts.Recorder(feed,frame(10,10,100,0,1)),"锚点须与即时投料回执相符");
        FurnaceProcessFacts.Recorder unavailable=new FurnaceProcessFacts.Recorder(feed,null);
        unavailable.gap(10,"投料后原生读失败");
        check(unavailable.snapshot().hasGap()&&unavailable.snapshot().frames.isEmpty(),"已搬运但首帧未知仍有可持久缺口");
        FurnaceProcessFacts.fromData(unavailable.snapshot().toData(),Collections.singletonList(feed));
        Map<String,Object> extra=new LinkedHashMap<String,Object>(copy.toData());extra.put("nativeOwner",true);
        reject(()->FurnaceProcessFacts.fromData(extra,Collections.singletonList(feed)),"未知字段拒绝");
        reject(()->FurnaceProcessFacts.fromData(copy.toData(),Collections.<TransferReceipt>emptyList()),"孤立事实无FEED回执拒绝");
        reject(()->FurnaceProcessFacts.fromData(copy.toData(),Arrays.asList(feed,feed)),"重复因果锚拒绝");
        FurnaceProcessFacts.Recorder bounded=new FurnaceProcessFacts.Recorder(feed,frame(10,10,100,1,0));
        for(int i=1;i<FurnaceProcessFacts.MAX_FRAMES;i++){bounded.observe(frame(10+i,10+i,100+i,1,0));}
        bounded.observe(frame(10+FurnaceProcessFacts.MAX_FRAMES,10+FurnaceProcessFacts.MAX_FRAMES,100+FurnaceProcessFacts.MAX_FRAMES,1,0));
        check(bounded.snapshot().frames.size()<=FurnaceProcessFacts.MAX_FRAMES&&bounded.snapshot().hasGap(),"有界缓冲满时封缺口，不丢中间帧");
        char[] hugeChars=new char[65536];Arrays.fill(hugeChars,'x');String huge=new String(hugeChars);
        FurnaceProcessFacts.Frame oversized=new FurnaceProcessFacts.Frame(station(),"lifetime",10,10,100,Arrays.asList(
                new WorkbenchTransaction.Stack("ore",1,64,64),new WorkbenchTransaction.Stack(huge,1,64,64),new WorkbenchTransaction.Stack(huge,1,64,64)),0,0,0);
        FurnaceProcessFacts.Recorder hugeRecorder=new FurnaceProcessFacts.Recorder(feed,oversized);
        for(int i=1;i<4;i++){hugeRecorder.observe(new FurnaceProcessFacts.Frame(station(),"lifetime",10+i,10+i,100+i,oversized.slots,0,0,0));}
        check(hugeRecorder.snapshot().hasGap()&&hugeRecorder.snapshot().frames.size()<4,"大身份帧须提前保留文件预算");
        System.out.println("FurnaceProcessFactsTest: "+checks+" checks");
    }
    private static void gap(FurnaceProcessFacts.Frame next,String label){
        FurnaceProcessFacts.Recorder recorder=new FurnaceProcessFacts.Recorder(feed(),frame(10,10,100,1,0));
        recorder.observe(next);check(recorder.snapshot().hasGap(),label);
    }
    static Endpoint station(){return Endpoint.block("world",0,1,2,3,"minecraft-furnace",1,0,-1);}
    static TransferReceipt feed(){
        TransferIntent intent=new TransferIntent("task","snapshot",1,"feed",0,"episode",1,TaskSession.Kind.FEED,"ore",1,
                Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player-main",1,0),Endpoint.block("world",0,1,2,3,"minecraft-furnace",1,0,1),1,0,64,64,0,0);
        return new TransferReceipt(intent,"episode",2,null,0,"ore",1);
    }
    static java.util.List<WorkbenchTransaction.Stack> slots(int input,int output){return Arrays.asList(
            new WorkbenchTransaction.Stack(input==0?null:"ore",input,64,64),new WorkbenchTransaction.Stack("coal",1,64,64),
            new WorkbenchTransaction.Stack(output==0?null:"ingot",output,64,64));}
    static FurnaceProcessFacts.Frame frame(long server,long world,long nanos,int input,int output){
        return new FurnaceProcessFacts.Frame(station(),"tile-lifetime",server,world,nanos,slots(input,output),10,1600,0);
    }
    private static void check(boolean value,String label){checks++;if(!value){throw new AssertionError(label);}}
    private static void reject(Runnable operation,String label){checks++;try{operation.run();}catch(IllegalArgumentException|UnsupportedOperationException expected){return;}throw new AssertionError(label);}
}
