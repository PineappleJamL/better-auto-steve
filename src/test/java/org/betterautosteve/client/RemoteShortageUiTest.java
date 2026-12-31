package org.betterautosteve.client;

import java.lang.reflect.Field;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.SerialRouteStore;

/** 从四棵原树的联机盘点回执进入真实运行宿主和单人弹窗，禁止把内部编号异常当作缺料验收。 */
public final class RemoteShortageUiTest {
    private static void set(Object object,String name,Object value)throws Exception{
        Field field=object.getClass().getDeclaredField(name);
        field.setAccessible(true);field.set(object,value);
    }
    static void verify(Path stations,RemoteChain chain,RemoteSchedule schedule,int available,String action,List<Stack> bag)throws Exception{
        ChainPreflight.Job root=chain.jobs().get(0);
        try(TaskRuntimeHost host=new TaskRuntimeHost(stations.getParent())){
            RemoteRun run=new RemoteRun(null,null,null,stations,null,"episode",root,chain.choices().get(root.scope));
            set(run,"chain",chain);set(run,"schedule",schedule);
            set(host,"remoteRun",run);set(host,"episode","episode");set(host,"publishedEpisode","episode");
            set(host,"serialMainRoute",root.route);set(host,"serialMainScope",root.scope);set(host,"serialMainPlan",root.plan);
            set(host,"serialSupplyRunId",run.id);
            host.confirmSerialInputLock("episode",run.id,true);
            Method service=TaskRuntimeHost.class.getDeclaredMethod("serviceRemoteRun");
            Method publish=TaskRuntimeHost.class.getDeclaredMethod("publish",Object.class);
            service.setAccessible(true);publish.setAccessible(true);
            // 注入一次完整的服务端背包回执。仍由真实的 Query.poll 和整链复核决定是否允许派发。
            RemoteProtocolClient.Query query=new RemoteProtocolClient.Query(1,false);
            RemoteProtocol.Snapshot snapshot=new RemoteProtocol.Snapshot();snapshot.status=1;
            java.lang.reflect.Constructor<RemoteProtocol.Row> rowConstructor=RemoteProtocol.Row.class.getDeclaredConstructor(
                    int.class,String.class,int.class,int.class,int.class);
            rowConstructor.setAccessible(true);
            for(Stack stack:bag){snapshot.rows.add(rowConstructor.newInstance(snapshot.rows.size(),stack.item,stack.count,stack.stackLimit,stack.slotLimit));}
            set(query,"reply",snapshot);set(run,"query",query);
            Field pending=RemoteProtocolClient.class.getDeclaredField("pending"),state=RemoteProtocolClient.class.getDeclaredField("state");
            pending.setAccessible(true);state.setAccessible(true);
            int prior=state.getInt(null);Object original=pending.get(null);
            pending.set(null,query);state.setInt(null,1);
            Map<?,?> prompt=null;
            try{
            for(int i=0;i<256;i++){
                service.invoke(host);publish.invoke(host,(Object)null);
                assert run.running():run.status();
                prompt=TaskRunInputLock.activePrompt(host.supplyUiSnapshot());
                if(prompt!=null||!run.needsPreflight()){break;}
            }
            assert pending.get(null)==null:"必须消费最新背包回执";
            }finally{pending.set(null,original);state.setInt(null,prior);}
            if(available>1){
                assert prompt==null&&!run.needsPreflight():host.snapshot();
                return;
            }
            assert prompt!=null&&Boolean.TRUE.equals(prompt.get("chainPreflight"))&&"CHOOSE".equals(prompt.get("phase")):host.snapshot();
            assert !((Map<?,?>)host.snapshot().get("serialSupply")).containsKey("chainReport");
            ChainReport report=(ChainReport)prompt.get("chainReport");
            assert report.totals.size()==1:report.totals;
            SupplyMaterial missing=report.totals.get(0);
            assert missing.identity.endsWith(":11303:null")&&missing.required==8&&missing.amount==7:missing.identity;
            assert "需 8 · 可用 1 · 缺 7 件".equals(ChainReportDialog.quantities(missing));
            assert !report.usages.isEmpty()&&report.groups.size()>1;
            TaskMonitor.Snapshot monitor=(TaskMonitor.Snapshot)host.supplyUiSnapshot().get("taskMonitor");
            assert monitor.rows.stream().anyMatch(row->row.identity.equals(missing.identity)&&row.missing==7&&row.stock==1);
            String token=(String)prompt.get("token");
            assert !host.respondToSerialSupply("old","cancel",-1);
            for(int i=0;i<5;i++){service.invoke(host);}
            assert run.running()&&run.needsPreflight()&&schedule.initialStockReady();
            if(!"cancel".equals(action)){
                boolean save="save".equals(action);
                java.lang.reflect.Constructor<?> files=Class.forName(TaskRuntimeHost.class.getName()+"$WorldFiles")
                        .getDeclaredConstructor(Path.class,String.class,Path.class);
                files.setAccessible(true);
                set(host,"ready",files.newInstance(stations.getParent(),root.route.worldKey,stations.getParent()));
                List<SupplyLink> changed=new ArrayList<>(root.route.supplyLinks);
                changed.remove(0);
                Map<String,List<SupplyLink>> edit=Collections.singletonMap(root.scope,changed);
                assert !host.respondToChainLinks("old",save,edit);
                assert host.respondToChainLinks(token,save,edit);
                service.invoke(host);publish.invoke(host,(Object)null);
                if(save){
                    assert "SAVING".equals(((Map<?,?>)host.snapshot().get("serialSupply")).get("phase")):run.status();
                    for(int i=0;i<500&&run.needsPreflight();i++){Thread.sleep(5);service.invoke(host);}
                    publish.invoke(host,(Object)null);
                }
                assert run.running()&&!run.needsPreflight()&&run.catalog()!=chain:run.status();
                assert TaskRunInputLock.activePrompt(host.supplyUiSnapshot())==null;
                assert !host.respondToChainLinks(token,save,edit);
                assert SerialRouteStore.readForSupply(stations,root.plan,root.route.worldKey,root.route.playerUuid,
                        root.route.dimension,root.scope).supplyLinks.equals(save?changed:root.route.supplyLinks);
                return;
            }
            assert host.respondToSerialSupply(token,"cancel",-1);
            service.invoke(host);publish.invoke(host,(Object)null);
            assert !run.running()&&TaskRunInputLock.activePrompt(host.supplyUiSnapshot())==null;
            assert !host.respondToSerialSupply(token,"cancel",-1);
        }
    }
    public static void main(String[] args)throws Exception{
        RemoteSupplyParityTest.main(args);
        System.out.println("RemoteShortageUiTest OK");
    }
}
