package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 虚拟设置与实体库存分离；异常只保留未知，不重放原生setter。 */
public final class GtVirtualCircuitTest {
    private static final Endpoint BLOCK=Endpoint.block("world",0,1,4,0,GtVirtualCircuit.ADAPTER,1,0,-1);
    private static int checks;
    private GtVirtualCircuitTest() { }
    public static void main(String[] args)throws Exception {
        for(int setting:new int[]{0,1,24}){
            Fake fake=new Fake();GtVirtualCircuit port=new GtVirtualCircuit(fake,"world");
            GtVirtualCircuit.Request request=port.prepare(BLOCK,setting);check(fake.writes==0,"prepare只冻结不写机器");
            GtVirtualCircuit.Result result=port.execute(request,data->{check(data.equals(request.toData()),"完整请求落盘后才写虚拟配置");fake.persisted=true;});
            check(result.confirmed&&fake.setting==setting&&fake.writes==(setting==0?0:1),"合法编号和0号清除按原生配置读回确认");
            check(fake.items==3&&fake.bag==7,"虚拟配置不消耗或搬运任何实体电路");
            int writes=fake.writes;reject(()->port.execute(request,data->{}),"已确认设置不重发");check(fake.writes==writes,"重复请求零setter");
        }
        for(int invalid:new int[]{-1,25,Integer.MAX_VALUE}){
            Fake fake=new Fake();rejectArgument(()->new GtVirtualCircuit(fake,"world").prepare(BLOCK,invalid),"非法编号拒绝");check(fake.writes==0,"非法编号零写");
        }
        for(int failure=1;failure<=7;failure++){
            Fake fake=new Fake();GtVirtualCircuit port=new GtVirtualCircuit(fake,"world");GtVirtualCircuit.Request request=port.prepare(BLOCK,3);
            fake.failure=failure;
            GtVirtualCircuit.Result result=port.execute(request,data->{fake.persisted=true;if(fake.failure==1){fake.items++;}});
            check(!result.confirmed&&result.notWritten==(failure<=4)&&port.needsRescan()==(failure>=5),"按setter是否进入区分未写和未知："+failure);
            int writes=fake.writes;reject(()->port.execute(request,data->{}),"UNKNOWN不重放");check(fake.writes==writes,"UNKNOWN零重发");
        }
        Fake missing=new Fake();GtVirtualCircuit port=new GtVirtualCircuit(missing,"world");GtVirtualCircuit.Request request=port.prepare(BLOCK,2);
        check(!port.execute(request,data->{throw new IllegalStateException("未落盘");}).confirmed&&missing.writes==0,"落盘失败零设置");
        Fake cancelled=new Fake();GtVirtualCircuit stop=new GtVirtualCircuit(cancelled,"world");GtVirtualCircuit.Request old=stop.prepare(BLOCK,2);stop.discard();
        reject(()->stop.execute(old,data->{}),"停止后旧配置不派发");check(cancelled.writes==0,"停止零写");
        Fake repeated=new Fake();GtVirtualCircuit same=new GtVirtualCircuit(repeated,"world");
        Map<String,Object> observation=same.observe(BLOCK);
        check(observation.get("station").equals(BLOCK.toData())&&Integer.valueOf(0).equals(observation.get("setting"))&&repeated.writes==0,
                "配置observe只返回原功能方块能力与编号，不设置机器");
        check(same.execute(same.prepare(BLOCK,1),data->{repeated.persisted=true;}).confirmed,"同机首设置");
        check(same.execute(same.prepare(BLOCK,24),data->{}).confirmed&&repeated.setting==24&&repeated.writes==2,"同机不同节点可再次改号");
        check(same.execute(same.prepare(BLOCK,0),data->{}).confirmed&&repeated.setting==0&&repeated.writes==3,"0号可清除此前非零设置");
        check(same.execute(same.prepare(BLOCK,0),data->{}).confirmed&&repeated.writes==3,"已清除相同编号零setter确认");
        System.out.println("GtVirtualCircuitTest: "+checks+" checks passed");
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String message)throws Exception {try{action.run();throw new AssertionError(message);}catch(IllegalStateException expected){checks++;}}
    private static void rejectArgument(Action action,String message)throws Exception {try{action.run();throw new AssertionError(message);}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
    private static final class Fake implements GtVirtualCircuit.Access {
        int setting,writes,items=3,bag=7,failure;boolean persisted;final Object tile=new Object(),meta=new Object();
        @Override public GtVirtualCircuit.State capture(Endpoint endpoint)throws Exception {
            if(failure==2){throw new IllegalStateException("权限拒绝");}
            Map<String,Object> invariant=new LinkedHashMap<>();invariant.put("owner",failure==3?"changed-owner":"owner");
            invariant.put("items",items);invariant.put("bag",bag);
            return new GtVirtualCircuit.State(failure==4?new Object():tile,meta,setting,Collections.unmodifiableMap(invariant),null);
        }
        @Override public boolean stable(GtVirtualCircuit.State state){return true;}
        @Override public void set(GtVirtualCircuit.State state,int value){
            check(persisted,"setter前持久请求已确认");writes++;setting=value;
            if(failure==5){items++;}if(failure==6){setting=value+1;}if(failure==7){throw new IllegalStateException("setter后失败");}
        }
        @Override public void changed(GtVirtualCircuit.State state){ }
    }
}
