package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;

/** 电路分帧准备和确认仍只允许一个真实setter，预算失败不能重放。 */
public final class GtVirtualCircuitPollingTest {
    private static final Endpoint TARGET=Endpoint.block("world",0,1,4,0,GtVirtualCircuit.ADAPTER,1,0,-1);
    private static int checks;
    private GtVirtualCircuitPollingTest(){ }
    public static void main(String[] args)throws Exception {
        Method prepare=GtVirtualCircuit.class.getMethod("pollPrepare",Endpoint.class,int.class);
        Method execute=GtVirtualCircuit.class.getMethod("pollExecute",GtVirtualCircuit.Request.class,GenericFluidTransfer.PendingScope.class);
        Fake f=new Fake();GtVirtualCircuit circuit=new GtVirtualCircuit(f,"world");
        GtVirtualCircuit.Request request=null;
        for(int tick=0;tick<20&&request==null;tick++){
            request=(GtVirtualCircuit.Request)invoke(prepare,circuit,TARGET,3);
            check(f.writes==0,"准备分帧期间不改电路");
        }
        check(request!=null&&f.captures==2,"两份完整观察确认后才建立请求");
        final GtVirtualCircuit.Request durable=request;
        GenericFluidTransfer.PendingScope scope=data->{check(data.equals(durable.toData()),"每次都核当前精确WAL许可");f.persisted=true;};
        GtVirtualCircuit.Result result=null;
        for(int tick=0;tick<30&&result==null;tick++){result=(GtVirtualCircuit.Result)invoke(execute,circuit,request,scope);check(f.writes<=1,"等待前后观察不能再次setter");}
        check(result!=null&&result.confirmed&&f.setting==3&&f.writes==1&&f.captures==6,"原两份写前及两份写后观察全部确认才完成");
        reject(()->invoke(execute,circuit,durable,scope));check(f.writes==1,"完成后不重放");
        Fake cancelled=new Fake();GtVirtualCircuit stopped=new GtVirtualCircuit(cancelled,"world");
        invoke(prepare,stopped,TARGET,2);stopped.discard();reject(()->invoke(prepare,stopped,TARGET,2));
        check(cancelled.writes==0,"取消未完成观察不写");
        Fake failure=new Fake();GtVirtualCircuit uncertain=new GtVirtualCircuit(failure,"world");
        GtVirtualCircuit.Request pending=null;for(int i=0;i<20&&pending==null;i++){pending=(GtVirtualCircuit.Request)invoke(prepare,uncertain,TARGET,4);}
        failure.failAfterWrite=true;final GtVirtualCircuit.Request unknown=pending;
        result=null;for(int i=0;i<30&&result==null;i++){result=(GtVirtualCircuit.Result)invoke(execute,uncertain,pending,(GenericFluidTransfer.PendingScope)data->failure.persisted=true);}
        check(result!=null&&!result.confirmed&&!result.notWritten&&uncertain.needsRescan()&&failure.writes==1,"setter后读取异常保留UNKNOWN");
        reject(()->invoke(execute,uncertain,unknown,(GenericFluidTransfer.PendingScope)data->{}));check(failure.writes==1,"UNKNOWN后不重试");
        Fake revoke=new Fake();GtVirtualCircuit denied=new GtVirtualCircuit(revoke,"world");GtVirtualCircuit.Request r=null;
        for(int i=0;i<20&&r==null;i++){r=(GtVirtualCircuit.Request)invoke(prepare,denied,TARGET,5);}
        result=(GtVirtualCircuit.Result)invoke(execute,denied,r,(GenericFluidTransfer.PendingScope)data->{throw new IllegalStateException("Esc撤销");});
        check(result!=null&&!result.confirmed&&result.notWritten&&!denied.needsRescan()&&revoke.writes==0,"分帧写前许可撤销不写");
        System.out.println("GtVirtualCircuitPollingTest: "+checks+" checks passed");
    }
    private static Object invoke(Method method,Object target,Object... args)throws Exception {
        try{return method.invoke(target,args);}catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw error;}
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();throw new AssertionError("必须拒绝旧电路请求");}catch(IllegalStateException expected){checks++;}}
    private static void check(boolean result,String message){checks++;if(!result){throw new AssertionError(message);}}
    private static final class Fake implements GtVirtualCircuit.Access {
        final Object tile=new Object(),meta=new Object();int setting,writes,captures,polls;boolean persisted,failAfterWrite;
        public GtVirtualCircuit.State capture(Endpoint endpoint){captures++;return new GtVirtualCircuit.State(tile,meta,setting,Collections.<String,Object>singletonMap("bag",7),null);}
        public GtVirtualCircuit.State pollCapture(Endpoint endpoint){if((++polls&1)==1){return null;}if(failAfterWrite&&writes>0){throw new IllegalStateException("读取异常");}return capture(endpoint);}
        public boolean stable(GtVirtualCircuit.State state){return true;}
        public void set(GtVirtualCircuit.State state,int value){check(persisted,"写前记录确认才setter");writes++;setting=value;}
        public void changed(GtVirtualCircuit.State state){ }
    }
}
