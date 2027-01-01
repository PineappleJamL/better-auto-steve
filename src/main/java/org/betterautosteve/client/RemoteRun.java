package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.inventory.InteractionReach;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.network.RemoteProtocol;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.SupplyLink;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import org.betterautosteve.task.WorkbenchTransaction;

/** 机器可以并行加工，角色、步行输入和原生窗口在本轮始终只有一个所有者。 */
final class RemoteRun {
    final String id=UUID.randomUUID().toString();
    private final String episode,worldKey;
    private final int dimension;
    private final Object client,player,world;
    private final Path journal;
    private final ExecutorService files;
    private final RemoteWindow window;
    private final Path stations;
    private final List<WorkbenchSelection> recipes;
    private Job root;
    private RemoteChain chain;
    private Map<String,Object> blockedFacts=Collections.emptyMap();
    private NeiSupplyCatalog.Candidate blockedTreeSource;
    private RemoteFailure stageFailure;
    private String stage="核对主任务和补料链接",operation=stage;
    NeiSupplyCatalog.Candidate failureTreeSource(){return blockedTreeSource;}
    private void step(String next,String action){
        stage=next;operation=action;stageFailure=null;
    }
    private Map<String,List<SupplyLink>> selections=Collections.emptyMap();
    private boolean checked;
    private BindingReview.Check bindings;
    private RemoteBinding probe;
    private java.util.ArrayDeque<org.betterautosteve.network.RemoteScope.Packet> scope;
    private BindingReview reviewed;
    BindingReview takeReview(){
        BindingReview result=reviewed;reviewed=null;return result;
    }
    private RemoteTaskMonitor monitor;
    private RemoteSchedule schedule;
    java.util.Set<String> catalystScopes=Collections.emptySet();
    private RemoteOp op;
    private RemoteDispatch dispatch;
    private BoundedWalkingNavigator walk;
    private final RemoteWalking navigation;
    private boolean awaitingElevator;
    private String phase="NODE",reason="正在核对主任务和补料链接";
    private boolean unknown,onSite,fed;
    private RemoteScheduleStock.Shortage missing;
    private RemoteProtocolClient.Query query;
    private int sequence,confirmed,actionTicks;

    RemoteRun(Object client,Object player,Object world,Path stations,ExecutorService files,String episode,
            ChainPreflight.Job root,List<WorkbenchSelection> recipes){
        this.client=client;this.player=player;this.world=world;this.files=files;this.episode=episode;
        this.root=root;worldKey=root.route.worldKey;dimension=root.route.dimension;
        monitor=new RemoteTaskMonitor(root.plan);
        this.stations=stations;this.recipes=recipes;
        chain=new RemoteChain(stations,files,episode,root,recipes);
        // 补料使用与单人相同的站点目录，执行日志保留在其上级，不能混入配置。
        journal=stations.resolveSibling("remote-"+id+".jsonl");
        window=new RemoteWindow(client);
        navigation=new RemoteWalking(dimension);
    }
    boolean needsPreflight(){return running()&&!checked&&bindings==null&&schedule!=null&&!schedule.stock.findingMolds()&&schedule.initialStockReady();}
    TaskMonitor.Snapshot snapshot(){
        monitor.status(reason,schedule==null?"":schedule.machineName());
        return monitor.snapshot();
    }
    void report(ChainReport value){monitor.report(value);}
    RemoteChain catalog(){return chain;}
    RemoteReportStock reportStock(){
        step("预检整链库存","核对材料与输出");
        return schedule.reportStock();
    }
    private int bagReplans;
    private long surveyAfter;
    private boolean bagVerified;
    boolean verifyBag(RemoteReportStock receipts){
        if(bagVerified){return true;}
        step("预检整链库存","复核背包");
        if(!needsPreflight()||sequence!=0){throw new IllegalStateException("背包复核已不属于本次预检");}
        RemoteOp bag=new RemoteOp(RemoteOp.Kind.BAG,null,null,null,0,null);
        if(query==null){query=RemoteProtocolClient.beginRun(worldKey,dimension,surveyAfter);}
        RemoteProtocol.Snapshot snapshot=query.poll();
        if(snapshot==null){return false;}
        query=null;
        if(!receipts.matchesBag(chain.jobs(),serverRead(snapshot,bag))){
            if(++bagReplans>3){throw new IllegalStateException("背包库存持续变化，多次重查后仍无法确认材料和可用空间");}
            // 只废弃本轮试算及预留。已选链接不变，实物重新取证，未派发任何写动作。
            schedule=null;
            reason="背包库存变化，重新核对材料和空间";
            return false;
        }
        bagVerified=true;
        return true;
    }
    void verified(){
        if(!bagVerified||!needsPreflight()||!chain.problems().isEmpty()){throw new IllegalStateException("盘点未核实，不能授权执行");}
        checked=true;
    }
    void recheck(ChainPreflight.Job root,Map<String,List<SupplyLink>> links){
        if(!needsPreflight()||op!=null||dispatch!=null||query!=null||sequence!=0){
            throw new IllegalStateException("已经开始执行，不能更换本轮链接");
        }
        chain.cancel();
        this.root=root;
        step("核对主任务和补料链接","核对已选补料树");
        selections=Collections.unmodifiableMap(new LinkedHashMap<>(links));
        chain=new RemoteChain(stations,files,episode,root,recipes,selections);
        monitor=new RemoteTaskMonitor(root.plan);
        bagVerified=false;bagReplans=0;schedule=null;reason="正在核对主任务和补料链接";
    }
    boolean running(){return "NODE".equals(phase);}
    boolean windowActive(){return running()&&window.active();}
    boolean hasPulse(){return walk!=null&&walk.hasElevatorPulse();}
    void preparePulse(){
        if(walk==null||!walk.hasElevatorPulse()){return;}
        if(!running()||!RemoteProtocolClient.ready()||!TaskRunInputLock.automaticInputAllowed()){
            stop("电梯输入许可已撤销",false);return;
        }
        walk.prepareLegacyElevatorInput();
    }
    void releasePulse(){
        if(!running()){releaseWalk();}
        else if(walk!=null){walk.releaseElevatorPulse();}
    }
    void stop(String cause,boolean failed){
        if(!running()){return;}
        boolean uncertain=dispatch!=null&&dispatch.uncertain();
        unknown=unknown||uncertain;
        phase=failed||unknown?"BLOCKED":"PAUSED";
        reason=(uncertain?"结果待核实，已暂停整轮，禁止自动重发 · ":"")+target()+cause+" · 已确认 "+confirmed+" 次操作";
        try{
            if("BLOCKED".equals(phase)){freezeFailure(cause,uncertain);}
        }finally{
            RemoteProtocolClient.endRun();query=null;
            chain.cancel();
            releaseWalk();
            window.abandon();
        }
    }
    private void freezeFailure(String cause,boolean uncertain){
        Map<String,Object> facts=new LinkedHashMap<>();
        facts.put("failureReason",cause);
        boolean feedUnknown=uncertain&&(op==null||op.feeds());
        facts.put("feedState",feedUnknown?"UNKNOWN":fed?"CONFIRMED":"NONE");
        facts.put("feedConfirmed",Boolean.toString(fed));
        RemoteFailure site=stageFailure;
        if(site==null&&checked&&schedule!=null){site=schedule.failure(op);}
        if(site==null&&op!=null&&schedule!=null){site=schedule.failure(op);}
        if(site==null){site=new RemoteFailure(root,-1,null,stage,operation,null);}
        if(site.batch!=null){
            facts.put("batchFeedState",feedUnknown?"UNKNOWN":site.batch.waitingReturn()?"COLLECTED":site.batch.fed()?"CONFIRMED":"NONE");
        }
        blockedTreeSource=site.job.source;
        // 名称解析或诊断故障不得阻止撤销执行权，并保留已确认的投料状态。
        try{site.describe(facts);}
        catch(RuntimeException|LinkageError unavailable){
            facts.putIfAbsent("failureTreeScope",site.job.scope);
            facts.putIfAbsent("failureStage",stage);
            facts.putIfAbsent("failureAction",operation);
        }
        if(op!=null&&site.op==op&&dispatch==null&&!operation.equals(stage)||op==null&&site.op!=null){
            facts.put("failureAction",operation);
        }
        blockedFacts=Collections.unmodifiableMap(facts);
    }
    void shortage(RemoteScheduleStock.Shortage cause){
        stop("缺少材料，请核对库存",true);
        if(unknown){return;}
        missing=cause;
        monitor.shortage(cause.identity,cause.fluid,cause.amount);
    }
    boolean hasUnreleasedInput(){return walk!=null;}
    BoundedWalkingNavigator detachRelease(){
        if(running()){throw new IllegalStateException("运行中的导航不能交接");}
        BoundedWalkingNavigator remaining=walk;
        walk=null;
        return remaining;
    }
    private void releaseWalk(){
        navigation.cancel();
        if(walk!=null){
            walk.cancel("联机站点导航结束");
            if(!Boolean.TRUE.equals(walk.status().get("ownsForward"))){walk=null;}
        }
    }
    void tick()throws Exception {
        if(!running()){return;}
        if(!RemoteProtocolClient.ready()){stop(RemoteProtocolClient.status(),false);return;}
        if(schedule==null){
            step("核对主任务和补料链接","核对已选补料树");
            if(!chain.tick()){return;}
            List<ChainPreflight.Job> jobs=chain.jobs();
            step("准备联机盘点","建立本轮盘点范围");
            surveyAfter=RemoteProtocolClient.surveyStart();
            schedule=new RemoteSchedule(jobs,chain.links(),chain.choices(),selections);
            bindings=new BindingReview.Check(episode,jobs);
            scope=schedule.stock.scope(worldKey,dimension,jobs);
            probe=new RemoteBinding();
            schedule.requireServerGuards();
            schedule.monitor(monitor);
        }
        if(bindings!=null){
            step("预检机器和端口绑定","核对机器和端口绑定");
            reason="正在核对机器和端口绑定";
            BindingReview report=probe.poll(bindings);
            if(report==null){return;}
            bindings=null;probe=null;
            reviewed=report;
            if(report.invalid()){
                List<BindingScan.Issue> definite=new java.util.ArrayList<>();
                for(BindingScan.Issue issue:report.issues){if(!issue.unknown){definite.add(issue);}}
                if(definite.size()==1){
                    BindingScan.Issue issue=definite.get(0);
                    stageFailure=new RemoteFailure(issue.job,issue.recipeId,issue.nodeId,stage,operation,issue.position);
                }
                stop("机器或端口已失效，请重新配置，尚未投料",true);
                return;
            }
        }
        if(!scope.isEmpty()){
            step("预检盘点范围","等待服务端核对盘点范围");
            if(query==null){query=RemoteProtocolClient.scope(scope.getFirst());}
            RemoteProtocol.Snapshot reply=query.poll();
            if(reply==null){return;}
            query=null;
            if(reply.status!=1||!reply.rows.isEmpty()||!reply.fluids.isEmpty()){stop("服务端未确认本轮盘点范围",true);return;}
            scope.removeFirst();
            if(!scope.isEmpty()){return;}
        }
        // 首轮最后一份盘点和首个写动作之间必须完成整链预检。等待玩家选择期间不派发。
        if(!checked){step("预检已保存的模具槽","核对模具原槽");}
        if(!schedule.stock.savedMoldsReady()){reason="正在核对已保存的模具槽";return;}
        if(needsPreflight()){return;}
        if(op==null){
            step(checked?"选择执行批次":"盘点任务库存","核对本轮库存");
            if(schedule.done()){RemoteProtocolClient.endRun();phase="COMPLETED";reason=confirmed==0?schedule.status():"任务已完成 · 已确认 "+confirmed+" 次操作";return;}
            RemoteOp approach=schedule.approach();
            if(approach!=null){
                stageFailure=schedule.failure(approach);
                operation="靠近机器以核对端口";
                reason="机器区块未加载，正在靠近 ("+approach.x()+","+approach.y()+","+approach.z()+")";
                if(!arrived(approach)){return;}
                stageFailure=null;
            }
            if(schedule.stock.visits.isEmpty()){
                schedule.stock.position(number(player,"posX","field_70165_t"),number(player,"posY","field_70163_u"),
                        number(player,"posZ","field_70161_v"));
            }
            op=schedule.next();reason=schedule.status();
            if(op==null){return;}
            if(op.kind!=RemoteOp.Kind.BAG&&(!worldKey.equals(op.item==null?op.fluid.worldKey:op.item.worldKey)
                    ||op.dimension()!=dimension)){throw new IllegalStateException("端口不属于本次服务器或维度");}
        }
        operation=op.failureAction();
        RemoteOp.Result result;
        if(!op.write()){
            if(onSite&&query==null){
                operation="靠近目标以"+op.failureAction();
                reason=target()+"正在靠近 · 服务端现场核验";
                if(!arrived(op)){return;}
            }
            operation=op.failureAction();
            reason=target()+"服务端核验库存";
            if(query==null){query=RemoteProtocolClient.query(op,worldKey,dimension,onSite,schedule.survey());}
            RemoteProtocol.Snapshot snapshot=query.poll();
            if(snapshot==null){return;}
            query=null;
            if(snapshot.status==3&&op.kind==RemoteOp.Kind.READ&&!onSite){onSite=true;return;}
            if(schedule.auditing(op)&&(snapshot.status==0||snapshot.status==4)
                    &&!snapshot.nativeCleanup&&snapshot.rows.isEmpty()&&snapshot.fluids.isEmpty()&&!snapshot.reason.isEmpty()){
                skipAudit(snapshot.reason);return;
            }
            if(snapshot.status==RemoteProtocol.Snapshot.INVALID_STORE){
                if(!checked&&schedule.skipInvalidStore(op,snapshot)){op=null;onSite=false;return;}
                stop(snapshot.reason,true);return;
            }
            if(snapshot.status==0&&op.kind==RemoteOp.Kind.READ){
                stop(snapshot.reason,true);return;
            }
            if(snapshot.status==4&&(checked||op.kind!=RemoteOp.Kind.READ||op.item==null)){
                stop(snapshot.reason,true);return;
            }
            // 现场核验和远距核验均由服务端读取。客户端不能把同步显示槽充作真实库存。
            try{result=checked&&!schedule.stock.refreshing(op)?serverRead(snapshot,op):surveyRead(snapshot,op);}
            catch(RuntimeException invalid){unknown=true;stop("UNKNOWN · "+detail(invalid),true);return;}
        }else{
            if(dispatch==null){
                reason="正在靠近 · "+target()+schedule.status();
                if(op.kind!=RemoteOp.Kind.MERGE){
                    operation="靠近目标以"+op.failureAction();
                    if(!arrived(op)){return;}
                    operation="复核原模具槽授权";
                    if(!schedule.stock.recheckMold(op,stations,catalystScopes,files)){reason="正在复核原模具槽授权";return;}
                    operation="复核机器归属和残料";
                    if(!schedule.machine().verify(op)){reason=target()+"正在复核机器归属和残料";return;}
                }
                operation=op.failureAction();
                dispatch=begin(op,++sequence);actionTicks=0;
            }
            reason=target()+schedule.status();
            if(++actionTicks>2400){throw new IllegalStateException("等待服务器同步或记录写入超时");}
            result=dispatch.tick();
            if(result==null){return;}
        }
        if(op.write()&&result.moved>0){
            confirmed++;
            if(op.feeds()){fed=true;}
        }
        schedule.accept(result);op=null;dispatch=null;onSite=false;
        if(!checked&&schedule.initialStockReady()){
            step("预检已保存的模具槽","核对模具原槽");
            schedule.stock.findSavedMolds(stations,catalystScopes,files);
        }
        reason=schedule.status();
    }
    private RemoteDispatch begin(RemoteOp request,int serial)throws Exception {
        boolean circuit=request.kind==RemoteOp.Kind.CIRCUIT;
        RemoteActions actions=request.serverMove()||circuit?null:new RemoteActions(window);
        RemoteMove move=request.serverMove()?new RemoteMove(request):null;
        return new RemoteDispatch(request,new RemoteDispatch.IO(){
            public Future<?> record(String state,long moved){
                Path destination=journal;
                return files.submit(()->{RemoteDispatch.append(destination,request,serial,state,moved);return null;});
            }
            private boolean sent;
            public RemoteOp.Result poll()throws Exception {
                if(!circuit){return move==null?actions.poll(request):move.poll();}
                sent=true;
                return schedule.machine().circuit(request.item,Math.toIntExact(request.amount))?schedule.circuitReceipt():null;
            }
            public boolean dispatched(){return circuit?sent:move==null?actions.dispatched():move.dispatched();}
        });
    }
    // 仅首轮盘点的明确拒绝可转为预检问题。提交回执和未知读数仍按原协议立即中止。
    static RemoteOp.Result surveyRead(RemoteProtocol.Snapshot snapshot,RemoteOp request){
        if(snapshot.status==4&&request.kind==RemoteOp.Kind.READ&&request.item!=null
                &&snapshot.rows.isEmpty()&&snapshot.fluids.isEmpty()&&snapshot.reason!=null&&!snapshot.reason.isEmpty()){
            return new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),
                    Collections.emptyMap(),0,snapshot.reason);
        }
        return serverRead(snapshot,request,true);
    }
    static RemoteOp.Result serverRead(RemoteProtocol.Snapshot snapshot,RemoteOp request){
        return serverRead(snapshot,request,false);
    }
    private static RemoteOp.Result serverRead(RemoteProtocol.Snapshot snapshot,RemoteOp request,boolean survey){
        if(snapshot.status!=1){throw new IllegalStateException(snapshot.reason);}
        if(snapshot.nativeCleanup&&!request.inputCleanup){throw new IllegalStateException("回执不是当前旧输入槽");}
        request.nativeCleanup=snapshot.nativeCleanup;
        Map<Integer,WorkbenchTransaction.Stack> slots=new LinkedHashMap<>();
        Map<String,Contents> contents=new LinkedHashMap<>();
        Map<String,Long> fluids=new LinkedHashMap<>();
        GenericFluidPort.Tank tank=null;
        if(request.kind==RemoteOp.Kind.BAG){
            if(!snapshot.fluids.isEmpty()){throw new IllegalStateException("背包回执混入液罐库存");}
            return new RemoteOp.Result(RemoteMove.bag(snapshot.rows,contents),slots,fluids,contents,0,null);
        }
        if(request.item!=null){
            if(!snapshot.fluids.isEmpty()||snapshot.rows.size()!=request.readSlots.size()){
                throw new IllegalStateException("库存回执的槽位数量不符");
            }
            for(RemoteProtocol.Row row:snapshot.rows){
                Endpoint at=request.item.inventorySlot(request.item.inventorySlots,row.slot,request.item.side);
                WorkbenchTransaction.Stack stack=WorkbenchTransaction.Stack.external(
                        new TaskRuntime.Slot(at,row.item,row.count,row.slotLimit,row.stackLimit));
                if(slots.put(row.slot,stack)!=null){throw new IllegalStateException("库存回执重复槽位");}
                if(row.contents!=null){
                    if(row.item==null){throw new IllegalStateException("空槽不能携液");}
                    row.contents.record(contents,row.item);
                }
            }
            if(!slots.keySet().containsAll(request.readSlots)){throw new IllegalStateException("库存回执与授权槽不符");}
        }else{
            if(!snapshot.rows.isEmpty()||request.identity!=null&&snapshot.fluids.size()!=1){
                throw new IllegalStateException("流体回执未确定输入罐");
            }
            for(RemoteProtocol.FluidRow row:snapshot.fluids){
                GenericFluidPort.Tank value=GenericFluidPort.Tank.fromIdentity(row.identity,row.amount,row.capacity);
                if(value.amountMb!=row.amount||!java.util.Objects.equals(value.identity,row.identity)){
                    throw new IllegalStateException("流体回执身份或数量不符");
                }
                if(request.identity!=null){
                    if(!survey&&!request.boundOutput&&row.identity!=null&&!request.identity.equals(row.identity)){
                        throw new IllegalStateException("输入罐中有其它流体，已停止投料");
                    }
                    request.separateInput=row.separateInput;
                    tank=value;
                }else if(row.separateInput){throw new IllegalStateException("普通来源回执混入机器输入罐");}
                else if(row.identity!=null){fluids.merge(row.identity,(long)row.amount,Math::addExact);}
            }
        }
        RemoteOp.Result result=new RemoteOp.Result(Collections.emptyList(),slots,fluids,contents,0,null,tank);
        for(RemoteProtocol.Row row:snapshot.rows){
            if(!row.emptyCarrier){continue;}
            if(row.item==null||row.contents!=null){throw new IllegalStateException("空容器快照身份冲突");}
            result.emptyCarriers.add(row.item);
        }
        return result;
    }
    private void skipAudit(String reason){
        schedule.accept(new RemoteOp.Result(Collections.emptyList(),Collections.emptyMap(),Collections.emptyMap(),
                Collections.emptyMap(),0,reason));
        op=null;onSite=false;
    }
    private boolean arrived(RemoteOp op)throws Exception {
        if(field(player,"worldObj","field_70170_p")!=world){throw new IllegalStateException("联机导航所属世界已变化");}
        boolean needsWindow=op.kind==RemoteOp.Kind.INSTALL||op.kind==RemoteOp.Kind.RETURN;
        if(walk==null){
            int faces=63;
            if(op.item!=null&&op.item.doubleChestAxis!=0
                    ?RemoteWindow.visibleChestHalf(client,player,op.item)!=null
                    :InteractionReach.canReachClient(client,player,op.x(),op.y(),op.z())){
                if(!needsWindow){return true;}
                // 仅在目标已经加载且进入方块距离后查封面。客户端只引导站位，服务端仍独立授权。
                Object tile=TaskRuntimeHost.coords(world,op.x(),op.y(),op.z(),"getTileEntity","func_147438_o");
                faces=RemoteGt.openingFaces(tile);
                if(faces==63||InteractionReach.canReachFrom(world,number(player,"posX","field_70165_t"),
                        number(player,"posY","field_70163_u"),number(player,"posZ","field_70161_v"),
                        InteractionReach.clientRange(client),op.x(),op.y(),op.z(),faces)){return true;}
            }
            Object box=field(player,"boundingBox","field_70121_D");
            double x=number(player,"posX","field_70165_t"),feet=number(box,"minY","field_72338_b"),z=number(player,"posZ","field_70161_v");
            // 1.7.10 客户端 posY 已是原生射线起点，候选站位只需相对脚底的高度。
            double eyes=number(player,"posY","field_70163_u")-feet;
            double reach=InteractionReach.clientRange(client);
            Endpoint destination=op.item!=null?op.item:Endpoint.inventory(worldKey,dimension,op.x(),op.y(),op.z(),1,0,op.fluid.side);
            List<Endpoint> targets=Collections.singletonList(destination);
            List<int[]> goals=CommonWorkspace.candidates(targets,dimension,x,feet,z,reach,eyes,false);
            walk=new BoundedWalkingNavigator(navigation);
            walk.requestForBlocks(dimension,goals,episode,targets,reach,eyes,x,z,false,faces);
        }
        // 只请求本段按键后的服务端新位置。未收到确认不得前进或再次触发电梯。
        if(awaitingElevator){navigation.position(walk,episode);}
        walk.tick();
        Map<String,Object> status=walk.status();
        Object current=status.get("phase");
        awaitingElevator="ELEVATOR_WAIT".equals(current);
        if(!awaitingElevator){navigation.endPosition();}
        // 仅跳过已穷尽安全路径的候选仓。接管、换世界、门和电梯异常仍按原逻辑停机。
        if(walk.routeExhausted()&&schedule!=null&&schedule.auditing(op)){
            releaseWalk();
            skipAudit("复查仓位没有安全通路");
            return false;
        }
        if(walk.routeExhausted()&&schedule!=null&&dispatch==null&&query==null
                &&Boolean.FALSE.equals(status.get("ownsForward"))&&schedule.skipUnreachable(op)){
            releaseWalk();op=null;onSite=false;return false;
        }
        if("BLOCKED".equals(current)||"IDLE".equals(current)){throw new IllegalStateException("无法到站 · "+status.get("reason"));}
        if(!"ARRIVED".equals(current)||!Boolean.FALSE.equals(status.get("ownsForward"))){return false;}
        walk=null;return !needsWindow;
    }
    private static Object field(Object target,String... names)throws Exception {
        return ConfigurationClient.NativeUi.field(target.getClass(),names).get(target);
    }
    private static double number(Object target,String... names)throws Exception {return ((Number)field(target,names)).doubleValue();}
    static String detail(Throwable e){
        // 先生成诊断再停机。异常原因链出现循环时仍须让出客户端线程、释放输入。
        for(int depth=1;depth<8;depth++){
            Throwable next=e.getCause();
            if(next==null||next==e){break;}
            e=next;
        }
        String message=e.getMessage();
        if(message==null||message.isEmpty()){return e.getClass().getSimpleName();}
        return message.length()>2048?message.substring(0,2048):message;
    }
    private String target(){
        if(op==null){return "";}
        if(op.kind==RemoteOp.Kind.BAG||op.kind==RemoteOp.Kind.MERGE){return op.failureAction()+" · ";}
        String slot=op.failureSlot();
        return op.failureAction()+" ("+op.x()+","+op.y()+","+op.z()+")"+(slot.isEmpty()?"":" "+slot)+" · ";
    }
    Map<String,Object> status(){
        Map<String,Object> value=new LinkedHashMap<>();
        value.put("phase",phase);value.put("running",running());value.put("reason",reason);
        value.put("waiting",running()&&op==null);value.put("unknown",unknown);
        value.putAll(blockedFacts);
        if(missing!=null&&!unknown){
            Map<String,Object> item=new LinkedHashMap<>();
            item.put("identity",missing.identity);item.put("amount",missing.amount);item.put("fluid",missing.fluid);
            value.put("reasonItems",Collections.singletonList(Collections.unmodifiableMap(item)));
            value.putIfAbsent("failureAction","核对材料");
            if(!missing.skipped.isEmpty()){value.put("unverifiedStorage",missing.skipped);}
        }
        value.put("index",confirmed);value.put("nodeCount",confirmed+(running()?1:0));
        return Collections.unmodifiableMap(value);
    }
}
