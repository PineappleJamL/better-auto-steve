package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskRuntime;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;

/** 通过原Adapter编排任意协议库存；假端口不等于实际模组兼容或实机。 */
public final class GenericInventoryLogisticsTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        remoteStockIsReadOnlyAndBounded();
        remoteOutputRequiresFreshPermission();
        serverConfiguredSlots();
        serverCatalystSlots();
        temporaryStorage();
        projectedInventoryStopsBeforeMutation();
        nativeBarrelReceipt();
        groupedSourceScan();
        craftStockProof();
        movingStockProof();
        liveMachineObservation();
        liveBackpackObservation();
        staleCandidateIsReadAgain();
        preflightUsesLiveSearch();
        transferWaits();
        Fake f=new Fake(72);f.store.raw[71]=new Raw("ore",4096);f.store.limit=8192;
        InventoryLogisticsAdapter adapter=adapter(f);
        TaskRuntime.Slot observation=adapter.read(point(71));
        check(observation.count==4096&&observation.slotLimit==8192,"未知72槽实现slot71的4096件库存可经原Adapter读取");
        check(new GenericInventoryPort(f,"world").readAll(point(0)).size()==72,"完整动态布局不截27/36");
        GenericInventoryPort.Layout layout=new GenericInventoryPort(f,"world").capture(point(0));
        check(layout.slots.get(71).endpoint.inventorySlots==72&&layout.accessible.size()==72,"同一次观察同时给明确完整布局与可见角色槽");
        try{layout.accessible.clear();throw new AssertionError("side immutable");}catch(UnsupportedOperationException expected){checks++;}
        reject(()->adapter(f).read(Endpoint.inventory("world",0,1,4,1,73,71,1)));
        for(boolean copies:new boolean[]{false,true}){
            Fake lateRead=new Fake(72);lateRead.copies=copies;lateRead.change="lateResolve";
            reject(()->new GenericInventoryPort(lateRead,"world").readAll(Endpoint.inventory("world",0,1,4,1,72,0,1)));
            check(lateRead.resolves==4&&lateRead.store.raw[70]!=null,"最后权限resolve将空槽换物品时不发布旧完整观察");
        }
        for(boolean copies:new boolean[]{false,true}){
            for(int size:new int[]{54,72}){
                Fake move=new Fake(size);move.copies=copies;move.store.limit=8192;move.store.raw[size-1]=new Raw("ore",4096);move.bag.raw[35]=new Raw("private",1);
                InventoryLogisticsAdapter actor=adapter(move);Endpoint source=point(size-1),target=bag(0);
                actor.transfer(intent(TaskSession.Kind.TAKE,source,target,4096,0,8192,64,64),config(source,target,TaskSession.Kind.TAKE),before(move),reserved(move),"episode",2);
                check(move.store.raw[size-1].count==4032&&move.bag.raw[0].count==64,"大仓储只原生取一批普通背包容量");
                check(move.decrements==1&&move.sets==1&&move.bag.raw[35].count==1,"原decr一次且private完整保留");
                actor.transfer(intent(TaskSession.Kind.DEPOSIT,target,source,64,4032,64,8192,64),config(target,source,TaskSession.Kind.DEPOSIT),before(move),reserved(move),"episode",3);
                check(move.store.raw[size-1].count==4096&&move.bag.raw[0]==null,"正规大堆叠存回与copy型getter均守恒");
                check(!actor.needsRescan(),"确认双端后才清未知");
            }
        }
        for(String change:new String[]{"size","side","nonTarget","permission","secondEnd","subjectCopy"}){
            Fake invalid=new Fake(72);invalid.store.raw[71]=new Raw("ore",5);invalid.change=change;
            InventoryLogisticsAdapter actor=adapter(invalid);Endpoint source=point(71),target=bag(0);
            reject(()->actor.transfer(intent(TaskSession.Kind.TAKE,source,target,5,0,64,64,2),config(source,target,TaskSession.Kind.TAKE),before(invalid),reserved(invalid),"episode",2));
            check(invalid.decrements==0&&invalid.sets==0,"首次写前变化拒绝："+change);
        }
        for(int fault=1;fault<=5;fault++){
            Fake broken=new Fake(72);broken.store.raw[71]=new Raw("ore",5);broken.bag.raw[35]=new Raw("private",1);broken.fault=fault;
            InventoryLogisticsAdapter actor=adapter(broken);Endpoint source=point(71),target=bag(0);TransferIntent tx=intent(TaskSession.Kind.TAKE,source,target,5,0,64,64,2);
            reject(()->actor.transfer(tx,config(source,target,TaskSession.Kind.TAKE),before(broken),reserved(broken),"episode",2));
            check(actor.needsRescan()&&actor.hasAttemptEvidence(),"真实少取/多取/异常/额外槽/归一化未知保留证据："+fault);
            int calls=broken.decrements+broken.sets;reject(()->actor.transfer(tx,config(source,target,TaskSession.Kind.TAKE),before(broken),reserved(broken),"episode",3));
            check(calls==broken.decrements+broken.sets,"未知后零重发："+fault);
        }
        Fake unified=new Fake(72);unified.bag.raw[0]=new Raw("selected",4);unified.fault=5;unified.normalizedItem="same-slot-alias";
        Endpoint input=point(5),player=bag(0);
        TransferIntent feed=new TransferIntent("task","snapshot",1,"feed-normalized",0,"episode",1,
                TaskSession.Kind.FEED,"selected",4,player,input,4,0,64,64,0,0,Arrays.asList("selected","same-slot-alias"));
        check(TransferIntent.fromData(feed.toData()).toData().equals(feed.toData()),"授权目标候选经WAL纯数据往返保持身份");
        TransferReceipt normalized=adapter(unified).transfer(feed,config(player,input,TaskSession.Kind.FEED),before(unified),reserved(unified),"episode",2);
        check(unified.bag.raw[0]==null&&unified.store.raw[5].count==4&&"same-slot-alias".equals(unified.store.raw[5].item),
                "GT setter原地归一化为当前同槽授权候选仍守恒");
        check("same-slot-alias".equals(normalized.targetItemAfter),"回执记录实际归一化身份");
        Fake unauthorized=new Fake(72);unauthorized.bag.raw[0]=new Raw("selected",4);unauthorized.fault=5;unauthorized.normalizedItem="other-slot-item";
        TransferIntent strictFeed=new TransferIntent("task","snapshot",1,"feed-unauthorized",0,"episode",1,
                TaskSession.Kind.FEED,"selected",4,player,input,4,0,64,64,0,0,Arrays.asList("selected","same-slot-alias"));
        InventoryLogisticsAdapter strictAdapter=adapter(unauthorized);
        reject(()->strictAdapter.transfer(strictFeed,config(player,input,TaskSession.Kind.FEED),before(unauthorized),reserved(unauthorized),"episode",2));
        check(strictAdapter.needsRescan()&&unauthorized.bag.raw[0]==null&&unauthorized.store.raw[5].count==4,
                "未授权身份仍保留UNKNOWN且不回滚已写入物品");
        int attemptedSets=unauthorized.sets;
        reject(()->strictAdapter.transfer(strictFeed,config(player,input,TaskSession.Kind.FEED),before(unauthorized),reserved(unauthorized),"episode",3));
        check(unauthorized.sets==attemptedSets,"未授权身份未知后不重复派发");
        for(int[] sides:new int[][]{null,{0,0},{-1},{72},{71}}){
            Fake side=new Fake(72);side.store.raw[71]=new Raw("ore",5);side.visible=sides;
            if(sides!=null&&Arrays.equals(sides,new int[]{71})){check(adapter(side).read(point(71)).count==5,"合法侧面完整观察");}
            else{reject(()->adapter(side).read(point(71)));}
        }
        Fake denied=new Fake(72);denied.store.raw[71]=new Raw("ore",5);denied.extract=false;
        reject(()->adapter(denied).transfer(intent(TaskSession.Kind.TAKE,point(71),bag(0),5,0,64,64,2),config(point(71),bag(0),TaskSession.Kind.TAKE),before(denied),reserved(denied),"episode",2));
        check(denied.decrements==0,"侧面拒绝不拆栈");
        Fake privateInput=new Fake(72);privateInput.bag.raw[0]=new Raw("ore",2);
        List<Integer> privateCounts=reserved(privateInput);privateCounts.set(0,2);
        reject(()->adapter(privateInput).transfer(intent(TaskSession.Kind.DEPOSIT,bag(0),point(71),2,0,64,64,1),config(bag(0),point(71),TaskSession.Kind.DEPOSIT),before(privateInput),privateCounts,"episode",2));
        check(privateInput.decrements==0,"普通主背包私人源没有可搬额度");
        carrierMoves();
        automaticDirectionCandidates();
        virtualCircuitInventory();
        pollingTransfer();
        System.out.println("GenericInventoryLogisticsTest: "+checks+" checks passed");
    }
    private static void remoteStockIsReadOnlyAndBounded()throws Exception {
        Fake compressed=new Fake(243);compressed.store.raw[242]=new Raw("ore",7);
        InventoryLogisticsAdapter scan=remoteAdapter(compressed);
        List<Endpoint> selected=Collections.singletonList(Endpoint.inventory("world",0,1,4,1,243,242,1));
        List<TaskRuntime.Slot> result=null;
        int polls=0;
        while(result==null&&++polls<=100){result=scan.remoteStockSlots(selected);}
        check(result!=null&&result.get(0).count==7&&polls<=4,"243槽远读不应固定逐32操作等一刻，实际 "+polls);
        System.out.println("remote storage slots=243 polls="+polls);
        compressed.readCost=1000000L;compressed.getters=0;
        check(scan.remoteStockSlots(selected)==null&&compressed.getters<=2,"慢读仍按2ms预算让出");
        compressed.readCost=0;compressed.store.raw[0]=new Raw("late",2);
        check(scan.remoteStockSlots(selected)==null,"跨刻来料必须丢弃旧快照");
        for(int poll=0;poll<5;poll++){
            result=scan.remoteStockSlots(selected);
            if(result!=null){break;}
        }
        check(result!=null&&result.get(0).count==7,"跨刻来料重读仍只发布绑定槽");
        scan.discardReads();
        Fake f=new Fake(72);f.store.raw[0]=new Raw("ore",3);f.store.raw[71]=new Raw("ingot",2);
        InventoryLogisticsAdapter actor=remoteAdapter(f);
        List<TaskRuntime.Slot> rows=null;
        for(int tick=0;tick<100&&rows==null;tick++){rows=actor.remoteStockSlots(Arrays.asList(point(0),point(71)));}
        check(rows.size()==2&&rows.get(0).item.equals("ore")&&rows.get(1).count==2,"远端只返回本轮精确绑定端点的完整库存样本");
        check(f.decrements==0&&f.sets==0,"远端盘点不执行拆栈或写入");
        f.remoteAllowed=false;
        try{for(int tick=0;tick<100;tick++){actor.remoteStockSlots(Collections.singletonList(point(0)));}throw new AssertionError("远端权限未知应受控失败");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){checks++;}
        f.remoteAllowed=true;
        f.visible=new int[]{0};
        try{for(int tick=0;tick<100;tick++){actor.remoteStockSlots(Collections.singletonList(point(71)));}throw new AssertionError("侧面不可见槽应受控失败");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){checks++;}
        f.visible=new int[72];for(int i=0;i<72;i++){f.visible[i]=i;}
        try{actor.remoteStockSlots(Collections.singletonList(Endpoint.inventory("other",0,1,4,1,72,0,1)));
            throw new AssertionError("跨世界端点不得走缺料fallback");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException incorrect){throw new AssertionError("配置上下文失效不能转成远端未知",incorrect);}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void serverCatalystSlots()throws Exception {
        Fake machine=new Fake(9){
            @Override public GenericInventoryPort.CatalystInputs catalystInputs(Object inventory){
                boolean replaced="replaced".equals(change)&&getters>0||"late".equals(change)&&getters>1;
                return new GenericInventoryPort.CatalystInputs(replaced?new Object():store,5,7);
            }
            @Override public Object stack(Object inventory,int slot){
                if(slot!=6){throw new AssertionError("不得提前读取未授权的非输入槽");}
                if("deny".equals(change)){remoteAllowed=false;}
                return super.stack(inventory,slot);
            }
        };
        machine.store.raw[6]=new Raw("mold",1);machine.extract=false;
        Endpoint anchor=Endpoint.inventory("world",0,1,4,1,9,6,3);
        GenericInventoryPort port=new GenericInventoryPort(machine,"world",false,true);
        List<Integer> slots=Collections.singletonList(6);
        Map<String,GenericFluidTransfer.Contents> contents=new LinkedHashMap<>();
        reject(()->ServerStockReader.items(port,anchor,slots,contents,subject->null));
        check(machine.extractChecks==1,"取料仍须通过抽取许可");
        Map<Integer,Stack> verified=ServerStockReader.catalyst(port,anchor,slots);
        check(verified.get(6).count==1&&"mold".equals(verified.get(6).item),"已安装模具无需抽出即可确认");
        check(verified.size()==1&&machine.extractChecks==1,"催化剂核验不可调用抽取判定或公布其它槽");
        reject(()->ServerStockReader.items(port,anchor,slots,contents,subject->null));
        Endpoint output=anchor.inventorySlot(9,7,3);
        check(ServerStockReader.catalyst(port,output,slots).get(6).count==1,"产物和模具同批时只核实模具子集");
        int reads=machine.getters;
        reject(()->ServerStockReader.catalyst(port,anchor,Arrays.asList(6,7)));
        reject(()->ServerStockReader.catalyst(port,anchor,Arrays.asList(6,4)));
        reject(()->ServerStockReader.catalyst(port,anchor,Arrays.asList(6,6)));
        reject(()->ServerStockReader.catalyst(new GenericInventoryPort(new Fake(9),"world",false,true),anchor,slots));
        machine.visible=new int[]{5,7};
        reject(()->ServerStockReader.catalyst(port,anchor,slots));
        machine.visible=new int[]{5,6,7};machine.virtual=6;
        reject(()->ServerStockReader.catalyst(port,anchor,slots));
        check(reads==machine.getters,"侧面、虚拟、非输入或重复槽必须在读物品前整组拒绝");
        machine.virtual=-1;machine.getters=0;machine.change="replaced";
        reject(()->ServerStockReader.catalyst(port,anchor,slots));
        machine.getters=0;machine.change="late";
        reject(()->ServerStockReader.catalyst(port,anchor,slots));
        machine.change="deny";
        reject(()->ServerStockReader.catalyst(port,anchor,slots));
        machine.change="";machine.remoteAllowed=true;machine.store.raw[6]=null;
        check(ServerStockReader.catalyst(port,anchor,slots).get(6).count==0,"空的催化剂实体槽仍可核实");
        check(machine.decrements==0&&machine.sets==0,"只读催化剂核实不移动物品");
    }
    private static void serverConfiguredSlots()throws Exception {
        Endpoint pair=Endpoint.doubleChest("world",0,1,4,1,1,0);
        List<Integer> slots=Arrays.asList(4,30);
        Fake f=new Fake(54){
            @Override public Object stack(Object inventory,int slot){
                if(!slots.contains(slot)){throw new AssertionError("访问未授权槽");}
                return super.stack(inventory,slot);
            }
            @Override public boolean extractAllowed(Object inventory,Endpoint e,Object subject)throws ReflectiveOperationException {
                check(e.doubleChestAxis==1&&e.slot==30&&e.side==-1,"核验时保留双箱方向与第二半槽");
                return super.extractAllowed(inventory,e,subject);
            }
        };
        GenericInventoryPort port=new GenericInventoryPort(f,"world",false,true);
        f.store.raw[30]=new Raw("filled",3);
        Map<String,GenericFluidTransfer.Contents> contents=new LinkedHashMap<>();
        Map<Integer,Stack> result=ServerStockReader.items(port,pair,slots,contents,subject->{
            check(subject!=f.store.raw[30]&&((Raw)subject).count==1,"只在单件副本上检查携液");
            return new GenericFluidTransfer.Contents("5:water:none",1000,false);
        });
        check(result.size()==2&&result.get(4).count==0&&result.get(30).count==3
                &&contents.get("filled").amountMb==1000&&f.getters==4,"只双读授权槽，保留空槽与单件携液证据");
        contents.clear();
        f.remoteAllowed=false;
        reject(()->ServerStockReader.items(port,pair,slots,contents,subject->null));
        GenericInventoryPort local=new GenericInventoryPort(f,"world");
        check(ServerStockReader.items(local,pair,slots,contents,subject->null).get(30).count==3,
                "远距不能授权的容器在现场只核实指定的物理槽");
        f.remoteAllowed=true;f.visible=new int[]{4};
        reject(()->ServerStockReader.items(port,pair,slots,contents,subject->null));
        f.visible=new int[]{4,30};f.virtual=30;
        reject(()->ServerStockReader.items(port,pair,slots,contents,subject->null));
        f.virtual=-1;
        reject(()->ServerStockReader.items(port,pair,Arrays.asList(4,4),contents,subject->null));
        f.extract=false;
        reject(()->ServerStockReader.items(port,pair,slots,contents,subject->{throw new AssertionError("抽取拒绝后不得检查携液");}));
        f.extract=true;
        reject(()->ServerStockReader.items(port,pair,slots,contents,subject->{
            f.remoteAllowed=false;return new GenericFluidTransfer.Contents("5:water:none",1000,false);
        }));
        f.remoteAllowed=true;
        reject(()->ServerStockReader.items(port,pair,slots,contents,subject->{
            f.store.raw[4]=new Raw("stale",1);return new GenericFluidTransfer.Contents("5:water:none",1000,false);
        }));
        check(contents.isEmpty()&&f.decrements==0&&f.sets==0,"重验失败没有泄漏半份证据或写入");
    }
    private static void remoteOutputRequiresFreshPermission()throws Exception {
        Fake f=new Fake(54);f.store.raw[53]=new Raw("ingot",3);
        InventoryLogisticsAdapter actor=remoteAdapter(f);
        Endpoint output=point(53);
        List<TaskRuntime.Slot> rows=Collections.singletonList(actor.remoteOutputSlot(output));
        check(rows.get(0).endpoint.sameInventorySlot(output)&&rows.get(0).count==3,"远端观察精确输出槽");
        check(actor.pollRemoteOutputAllowed(rows).equals(rows),"原生提取许可通过才统计远端产物");
        f.extract=false;
        check(actor.pollRemoteOutputAllowed(rows).isEmpty(),"原生拒绝提取的产物不抵扣");
        f.extract=true;f.visible=new int[]{0};
        try{actor.pollRemoteOutputAllowed(rows);throw new AssertionError("输出面不通应允许按原配置换面");}
        catch(GenericInventoryPort.InaccessibleStockSideException expected){checks++;}
        try{actor.pollRemoteStockAllowed(rows,null,null);throw new AssertionError("仓储面不通仍需到站");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){checks++;}
        f.visible=new int[]{53};f.remoteAllowed=false;
        for(Action action:Arrays.<Action>asList(()->actor.remoteOutputSlot(output),()->actor.pollRemoteOutputAllowed(rows),
                ()->actor.pollRemoteStockAllowed(rows,null,null))){
            try{action.run();throw new AssertionError("远端权限变化不可算作空仓或允许换面");}
            catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){checks++;}
        }
        f.remoteAllowed=true;f.store.raw[53].count++;
        try{actor.pollRemoteOutputAllowed(rows);throw new AssertionError("读取到变化的数量不可沿用旧产物");}
        catch(InventoryLogisticsAdapter.CandidateChangedException expected){checks++;}
        reject(()->actor.remoteOutputSlot(Endpoint.inventory("other",0,1,4,1,54,53,1)));
        reject(()->actor.remoteOutputSlot(bag(0)));
        check(f.sets==0&&f.decrements==0&&!actor.needsRescan(),"输出观察及许可核验均无写入");
        Fake large=new Fake(72);large.store.raw[71]=new Raw("ingot",4);
        InventoryLogisticsAdapter sliced=remoteAdapter(large);
        check(sliced.remoteOutputSlot(point(71))==null,"大库存远端输出首轮需让出");
        List<TaskRuntime.Slot> pending=Collections.singletonList(sliced.remoteOutputSlot(point(71)));
        check(sliced.pollCraftStockAllowed(pending)==null,"大库存近距许可仍在分片读取");
        large.remoteAllowed=false;
        try{sliced.pollRemoteStockAllowed(pending,null,null);throw new AssertionError("远读不得沿用近距许可分片");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){checks++;}
        Fake exact=new Fake(4096){
            @Override public Object stack(Object inventory,int slot){
                if(slot!=4095){throw new AssertionError("不得查询未授权的机器槽 "+slot);}
                return super.stack(inventory,slot);
            }
        };
        exact.store.raw[4095]=new Raw("ingot",7);exact.copies=true;
        InventoryLogisticsAdapter reader=remoteAdapter(exact);
        Endpoint selected=Endpoint.inventory("world",0,1,4,1,4096,4095,1);
        check(reader.remoteOutputSlot(selected)==null&&exact.getters==0,"4096 槽机器首轮只核对结构与权限");
        reader.discardReads();
        check(reader.remoteOutputSlot(selected)==null,"取消后不能沿用既有远读分片");
        exact.remoteAllowed=false;
        try{reader.remoteOutputSlot(selected);throw new AssertionError("分片中途失去权限不得读取产物");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){check(exact.getters==0,"权限失效后无读取");}
        exact.remoteAllowed=true;
        check(reader.remoteOutputSlot(selected)==null,"权限恢复重新读取");
        List<TaskRuntime.Slot> result=Collections.singletonList(reader.remoteOutputSlot(selected));
        check(result.get(0).count==7&&exact.getters==2,"只双读指定输出槽");
        check(reader.pollRemoteOutputAllowed(result)==null,"大库存许可核验也分片");
        check(reader.pollRemoteOutputAllowed(result).equals(result)&&exact.getters==4&&exact.extractChecks==1,
                "权限核验只双读指定槽并检查隔离副本");
        check(reader.pollRemoteOutputAllowed(result)==null,"再次许可从头核验");
        exact.remoteAllowed=false;
        try{reader.pollRemoteOutputAllowed(result);throw new AssertionError("换刻后权限变化不得发布旧许可");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){check(exact.getters==4,"失权不读取");}
        exact.remoteAllowed=true;exact.virtual=4095;
        reject(()->reader.remoteOutputSlot(selected));
        check(exact.getters==4,"虚拟槽不读取实际物品");
        Fake late=new Fake(54){
            @Override public Object stack(Object inventory,int slot){
                Object value=super.stack(inventory,slot);
                if(getters==2){remoteAllowed=false;}
                return value;
            }
        };
        try{remoteAdapter(late).remoteOutputSlot(output);throw new AssertionError("终读回调撤权不得发布结果");}
        catch(InventoryLogisticsAdapter.RemoteStockUnavailableException expected){checks++;}
    }
    private static InventoryLogisticsAdapter remoteAdapter(Fake f){
        InventoryLogisticsAdapter.Access old=(InventoryLogisticsAdapter.Access)Proxy.newProxyInstance(InventoryLogisticsAdapter.Access.class.getClassLoader(),new Class<?>[]{InventoryLogisticsAdapter.Access.class},(proxy,method,args)->{throw new AssertionError("remote endpoint reached legacy access: "+method.getName());});
        return new InventoryLogisticsAdapter(old,"world",new GenericInventoryPort(f,"world"),new GenericInventoryPort(f,"world",false,true));
    }
    private static void preflightUsesLiveSearch()throws Exception {
        Fake live=new Fake(72);live.store.raw[71]=new Raw("ore",1);
        Endpoint source=point(71),target=bag(5);
        InventoryLogisticsAdapter actor=adapter(live);
        GenericInventoryPort.PlayerRead search=new GenericInventoryPort(live,"world").beginBackpackSearch(bag(0));
        List<Stack> observed=null;
        for(int poll=0;poll<128&&observed==null;poll++){observed=search.poll();}
        check(observed!=null,"背包候选完成完整检索");
        TaskConfiguration scope=config(source,target,TaskSession.Kind.COLLECT);
        TransferIntent candidate=intent(TaskSession.Kind.COLLECT,source,target,1,0,64,64,1);
        check(actor.transferAllowedFromSearch(candidate,scope,observed,reserved(live),"episode",search)
                &&live.decrements==0&&live.sets==0,"复用整包候选但在所选5号槽核真实许可，且零搬运");
        live.bag.raw[5]=new Raw("new",1);
        try{
            actor.transferAllowedFromSearch(candidate,scope,observed,reserved(live),"episode",search);
            throw new AssertionError("旧背包不能授权");
        }catch(GenericInventoryPort.BackpackChangedException expected){checks++;}
        check(live.decrements==0&&live.sets==0,"背包改变只要求重新规划");
    }
    private static void staleCandidateIsReadAgain()throws Exception {
        Fake live=new Fake(72);live.readCost=1000000L;live.store.raw[71]=new Raw("ore",1);
        InventoryLogisticsAdapter actor=adapter(live);List<Stack> baseline=before(live);List<Integer> privateCounts=reserved(live);
        TransferIntent old=intent(TaskSession.Kind.COLLECT,point(71),bag(0),1,0,64,64,1);
        TaskConfiguration scope=config(point(71),bag(0),TaskSession.Kind.COLLECT);
        check(actor.pollTransferAllowed(old,scope,baseline,privateCounts,"episode")==null,"候选首先等待完整背包，尚无WAL或搬运");
        live.store.raw[71].count=2;
        try{
            for(int tick=0;tick<1000;tick++){actor.pollTransferAllowed(old,scope,baseline,privateCounts,"episode");}
            throw new AssertionError("旧候选须失效后重新观察");
        }catch(ReflectiveOperationException changed){
            check("CandidateChangedException".equals(changed.getClass().getSimpleName()),"普通出料数量变化应通知重新观察候选，不能当权限或私人额度失败");
        }
        check(live.decrements==0&&live.sets==0&&!actor.needsRescan(),"未落盘候选变化零实物动作，允许新鲜规划");
        TransferIntent fresh=intent(TaskSession.Kind.COLLECT,point(71),bag(0),2,0,64,64,2);
        Boolean allowed=null;
        for(int tick=0;tick<1000&&allowed==null;tick++){allowed=actor.pollTransferAllowed(fresh,scope,baseline,privateCounts,"episode");}
        check(Boolean.TRUE.equals(allowed),"新候选按实际2件重新完整核验");
    }
    private static void liveBackpackObservation()throws Exception {
        for(boolean feed:new boolean[]{false,true}){
            Fake live=new Fake(72);live.readCost=1000000L;live.bag.raw[7]=new Raw("clock-0",1);
            (feed?live.bag:live.store).raw[feed?0:71]=new Raw("ore",5);
            InventoryLogisticsAdapter actor=adapter(live);
            TransferIntent tx=intent(feed?TaskSession.Kind.FEED:TaskSession.Kind.COLLECT,
                    feed?bag(0):point(71),feed?point(71):bag(0),5,0,64,64,2);
            TaskConfiguration scope=config(tx.source,tx.target,tx.kind);
            List<Stack> original=before(live);List<Integer> privateCounts=reserved(live);
            Boolean allowed=null;TransferReceipt receipt=null;
            for(int tick=1;tick<=1000&&receipt==null;tick++){
                live.bag.raw[7]=new Raw("clock-"+tick,1);
                if(allowed==null){allowed=actor.pollTransferAllowed(tx,scope,original,privateCounts,"episode");}
                else{receipt=actor.pollTransfer(tx,scope,original,privateCounts,"episode",2);}
            }
            check(Boolean.TRUE.equals(allowed)&&receipt!=null&&live.decrements==1&&live.sets==1&&!actor.needsRescan(),
                    "无关背包物品每刻更新时，许可及写前复核仍只提交一次");
            for(int slot:new int[]{0,7,35}){
                Fake stale=new Fake(72);stale.readCost=1000000L;stale.bag.raw[35]=new Raw("private",1);
                (feed?stale.bag:stale.store).raw[feed?0:71]=new Raw("ore",5);
                InventoryLogisticsAdapter blocked=adapter(stale);List<Stack> before=before(stale);List<Integer> held=reserved(stale);
                check(blocked.pollTransfer(tx,scope,before,held,"episode",2)==null,"先分片等待");
                stale.bag.raw[slot]=new Raw(slot==35?"changed-private":"ore",2);
                try{
                    for(int i=0;i<1000;i++){blocked.pollTransfer(tx,scope,before,held,"episode",2);}
                    throw new AssertionError("相关库存变化不得执行原请求");
                }catch(InventoryLogisticsAdapter.CandidateChangedException expected){checks++;}
                check(stale.decrements==0&&stale.sets==0&&!blocked.needsRescan(),"原槽、同料及受保护物品变化均在零写入时重新核实");
            }
        }
    }
    private static void liveMachineObservation()throws Exception {
        for(boolean copies:new boolean[]{false,true}){
            Fake reading=new Fake(72);reading.copies=copies;reading.readCost=1000000L;
            InventoryLogisticsAdapter observer=adapter(reading);boolean produced=false,grew=false;
            for(int tick=0;tick<160;tick++){
                reading.store.raw[0]=new Raw("input",1+tick%8);
                if(tick==5){reading.store.raw[71]=new Raw("ore",2);}
                if(tick==8){reading.store.raw[71]=new Raw("ore",4);}
                TaskRuntime.Slot output=observer.pollRead(point(71));
                if(output!=null){produced|=output.count==2;grew|=output.count==4;}
            }
            check(produced&&grew&&reading.decrements==0&&reading.sets==0,
                    "正常加工期间空输出出现产物并继续增加，当前完整观察持续有效");

            Fake moving=new Fake(72);moving.copies=copies;moving.readCost=1000000L;moving.store.raw[71]=new Raw("ore",5);
            InventoryLogisticsAdapter actor=adapter(moving);
            TransferIntent request=intent(TaskSession.Kind.COLLECT,point(71),bag(0),5,0,64,64,2);
            TaskConfiguration scope=config(point(71),bag(0),TaskSession.Kind.COLLECT);
            List<Stack> baseline=before(moving);List<Integer> privateCounts=reserved(moving);
            Boolean allowed=null;
            for(int tick=0;tick<1000&&allowed==null;tick++){
                moving.store.raw[0]=new Raw("input",1+tick%8);
                allowed=actor.pollTransferAllowed(request,scope,baseline,privateCounts,"episode");
            }
            check(Boolean.TRUE.equals(allowed)&&moving.decrements==0,"其它机器槽在分片准备期间正常加工，仍核本次选中输出许可");
            org.betterautosteve.task.TransferReceipt receipt=null;
            for(int tick=0;tick<1000&&receipt==null;tick++){
                moving.store.raw[0]=new Raw("input",1+tick%8);
                receipt=actor.pollTransfer(request,scope,baseline,privateCounts,"episode",2);
            }
            check(receipt!=null&&moving.decrements==1&&moving.sets==1&&moving.store.raw[71].count==3,
                    "写前等待期间其它机器槽变化后仍同tick完整守恒收取一次");

            Fake changed=new Fake(72);changed.readCost=1000000L;changed.store.raw[71]=new Raw("ore",5);
            InventoryLogisticsAdapter fixed=adapter(changed);List<Stack> original=before(changed);List<Integer> reserved=reserved(changed);
            check(fixed.pollTransfer(request,scope,original,reserved,"episode",2)==null,"已落盘选中计数反例先等待写前核验");
            changed.store.raw[71].count=6;
            try{
                for(int tick=0;tick<1000;tick++){fixed.pollTransfer(request,scope,original,reserved,"episode",2);}
                throw new AssertionError("已落盘旧请求不能执行");
            }catch(ReflectiveOperationException changedBeforeWrite){
                check("CandidateChangedException".equals(changedBeforeWrite.getClass().getSimpleName()),"原生动作前发现已落盘数量过时，返回明确未执行结果");
            }
            check(changed.decrements==0&&changed.sets==0,"已落盘选中输出数量变化仍拒绝原请求，零重发");
        }
        for(String change:new String[]{"permission","station","virtualOwner","circuit","side","size"}){
            Fake changed=new Fake(72);changed.readCost=1000000L;changed.store.raw[71]=new Raw("ore",5);
            if("circuit".equals(change)){changed.virtual=4;changed.store.raw[4]=new Raw("circuit:1",0);}
            InventoryLogisticsAdapter actor=adapter(changed);
            TransferIntent request=intent(TaskSession.Kind.COLLECT,point(71),bag(0),5,0,64,64,2);
            TaskConfiguration scope=config(point(71),bag(0),TaskSession.Kind.COLLECT);
            List<Stack> baseline=before(changed);List<Integer> privateCounts=reserved(changed);
            check(actor.pollTransfer(request,scope,baseline,privateCounts,"episode",2)==null,"机器身份反例先等待背包观察");
            if("permission".equals(change)){changed.allowed=false;}
            if("station".equals(change)){changed.replacement=new Store(72);changed.replacement.raw[71]=new Raw("ore",5);}
            if("virtualOwner".equals(change)){changed.virtualOwner=new Object();changed.virtual=4;}
            if("circuit".equals(change)){changed.store.raw[4]=new Raw("circuit:2",0);}
            if("side".equals(change)){changed.visible=new int[]{71};}
            if("size".equals(change)){changed.store.raw=Arrays.copyOf(changed.store.raw,73);}
            reject(()->{for(int tick=0;tick<1000;tick++){actor.pollTransfer(request,scope,baseline,privateCounts,"episode",2);}});
            check(changed.decrements==0&&changed.sets==0,"内容可更新但机器、所属、布局和权限变化仍拒绝："+change);
        }
    }
    private static void virtualCircuitInventory()throws Exception {
        Fake f=new Fake(72);f.virtual=4;f.store.raw[4]=new Raw("circuit:1",0);f.bag.raw[0]=new Raw("ore",2);
        GenericInventoryPort port=new GenericInventoryPort(f,"world");
        check(port.read(point(71)).count==0,"设置虚拟电路后仍可读真实输入槽");
        check(!port.capture(point(0)).accessible.contains(4),"虚拟槽不成为物流候选");
        f.store.raw[4]=null;
        check(!port.capture(point(0)).accessible.contains(4),"清除电路后的虚拟槽仍不能存实体材料");
        f.store.raw[4]=new Raw("circuit:1",0);
        InventoryLogisticsAdapter actor=adapter(f);
        actor.transfer(intent(TaskSession.Kind.FEED,bag(0),point(71),2,0,64,64,1),
                config(bag(0),point(71),TaskSession.Kind.FEED),before(f),reserved(f),"episode",2);
        check(f.store.raw[71].count==1&&f.bag.raw[0].count==1&&f.store.raw[4].count==0
                &&f.store.raw[4].item.equals("circuit:1"),"虚拟电路保留且真实投料守恒");
        actor.transfer(intent(TaskSession.Kind.COLLECT,point(71),bag(0),1,1,64,64,1),
                config(point(71),bag(0),TaskSession.Kind.COLLECT),before(f),reserved(f),"episode",3);
        check(f.store.raw[71]==null&&f.bag.raw[0].count==2&&f.store.raw[4].item.equals("circuit:1"),
                "电路仍在虚拟槽时后续产物可按正规收取路径入包");
        reject(()->port.read(point(4)));
        int writes=f.decrements+f.sets;
        reject(()->actor.transfer(intent(TaskSession.Kind.FEED,bag(0),point(4),1,0,64,64,1),
                config(bag(0),point(4),TaskSession.Kind.FEED),before(f),reserved(f),"episode",3));
        check(f.decrements+f.sets==writes,"旧配置选择虚拟槽时拒绝且不扣材料");
        GenericInventoryPort.Frame frozen=port.frame(point(0));f.store.raw[4]=new Raw("circuit:2",0);
        check(!port.matches(frozen,-1,null),"虚拟号变化使冻结库存失效");
        f.store.raw[4]=new Raw("circuit:1",0);
        frozen=port.frame(point(0));f.virtualOwner=new Object();
        check(!port.matches(frozen,-1,null),"相同槽号与库存的新元机器不能继承旧观察");
        f.virtual=-1;
        GenericInventoryPort.Frame last=frozen;
        reject(()->port.matches(last,-1,null));
        Fake unknown=new Fake(72);unknown.store.raw[4]=new Raw("circuit:1",0);
        reject(()->new GenericInventoryPort(unknown,"world").read(point(71)));
        Fake real=new Fake(72);real.virtual=4;real.store.raw[4]=new Raw("circuit:1",1);
        reject(()->new GenericInventoryPort(real,"world").read(point(71)));
    }
    private static void automaticDirectionCandidates()throws Exception {
        Fake f=new Fake(72);f.store.raw[71]=new Raw("ore",5);f.extractSide=3;InventoryLogisticsAdapter adapter=adapter(f);
        Endpoint wrong=point(71),right=Endpoint.inventory("world",0,1,4,1,72,71,3);
        List<TaskConfiguration.Binding> bindings=new ArrayList<TaskConfiguration.Binding>(config(wrong,bag(0),TaskSession.Kind.TAKE).bindings);
        bindings.add(new TaskConfiguration.Binding(0,Role.SOURCE,right));TaskConfiguration configured=new TaskConfiguration("world",0,bindings);
        check(!adapter.transferAllowed(intent(TaskSession.Kind.TAKE,wrong,bag(0),5,0,64,64,1),configured,before(f),reserved(f),"episode"),"相同accessible槽表也服从实际提取面拒绝");
        check(adapter.transferAllowed(intent(TaskSession.Kind.TAKE,right,bag(0),5,0,64,64,1),configured,before(f),reserved(f),"episode"),"真实提取允许面可在pending前选择");
        check(f.decrements==0&&f.sets==0&&!adapter.needsRescan()&&!adapter.hasAttemptEvidence(),"只读候选无搬运、不造未知动作证据");
        reject(()->adapter.transferAllowed(intent(TaskSession.Kind.TAKE,right,bag(0),5,0,64,64,1),config(wrong,bag(0),TaskSession.Kind.TAKE),before(f),reserved(f),"episode"));
        f.bag.raw[0]=new Raw("ore",1);f.store.raw[71]=null;f.insertSide=3;
        TaskConfiguration feed=config(bag(0),right,TaskSession.Kind.FEED);
        check(adapter.transferAllowed(intent(TaskSession.Kind.FEED,bag(0),right,1,0,64,64,1),feed,before(f),reserved(f),"episode"),"空目标用真实背包源栈核输入面");
        f.insertSide=2;check(!adapter.transferAllowed(intent(TaskSession.Kind.FEED,bag(0),right,1,0,64,64,1),feed,before(f),reserved(f),"episode"),"空槽未知权限不按accessible猜允许");
        for(String effect:new String[]{"mutation","throw"}){
            Fake bad=new Fake(72);bad.store.raw[71]=new Raw("ore",5);bad.extract=false;bad.permissionEffect=effect;
            reject(()->adapter(bad).transferAllowed(intent(TaskSession.Kind.TAKE,point(71),bag(0),5,0,64,64,1),config(point(71),bag(0),TaskSession.Kind.TAKE),before(bad),reserved(bad),"episode"));
            check(bad.decrements==0&&bad.sets==0,"拒绝回调异常、漂移或超时均零写："+effect);
        }
        Fake slow=new Fake(72);slow.store.raw[71]=new Raw("ore",5);slow.extract=false;slow.permissionEffect="budget";
        check(!adapter(slow).transferAllowed(intent(TaskSession.Kind.TAKE,point(71),bag(0),5,0,64,64,1),config(point(71),bag(0),TaskSession.Kind.TAKE),before(slow),reserved(slow),"episode")
                &&slow.decrements==0&&slow.sets==0,"慢许可正常返回false，仍完整复核且零写");
    }
    private static void transferWaits()throws Exception {
        Fake live=new Fake(72);live.store.raw[71]=new Raw("ore",8);live.bag.raw[35]=new Raw("private",1);
        InventoryLogisticsAdapter actor=adapter(live);
        TaskConfiguration scope=config(point(71),bag(0),TaskSession.Kind.TAKE);
        int waits=0;
        for(int i=0;i<8;i++){
            TransferIntent action=new TransferIntent("task","snapshot",1,"take-"+i,0,"episode",1,
                    TaskSession.Kind.TAKE,"ore",1,point(71),bag(0),8-i,i,64,64,0,0);
            List<Stack> baseline=before(live);List<Integer> counts=reserved(live);
            for(int poll=0;actor.pollTransfer(action,scope,baseline,counts,"episode",2+i)==null;poll++){
                waits++;
                check(poll<12&&live.decrements==i&&live.sets==i,"背包未读完不能派发物品动作");
            }
        }
        System.out.println("8 item transfers waits="+waits+" takes="+live.decrements);
        check(live.decrements==8&&live.sets==8&&live.bag.raw[0].count==8&&live.bag.raw[35].count==1,"连续取料实际守恒且只执行一次");
        check(waits<=32,"完整写前背包终检不应再等同一批守卫的第二遍扫描");
    }
    private static void pollingTransfer()throws Exception {
        Fake fake=new Fake(72);fake.store.raw[71]=new Raw("ore",5);fake.readCost=1000000L;
        InventoryLogisticsAdapter actor=adapter(fake);TransferIntent action=intent(TaskSession.Kind.TAKE,point(71),bag(0),5,0,64,64,2);
        TaskConfiguration scope=config(point(71),bag(0),TaskSession.Kind.TAKE);List<Stack> baseline=before(fake);List<Integer> privateCounts=reserved(fake);
        Boolean allowed=null;for(int i=0;i<3000&&allowed==null;i++){allowed=actor.pollTransferAllowed(action,scope,baseline,privateCounts,"episode");check(fake.decrements==0&&fake.sets==0,"准备阶段分片不写");}
        check(Boolean.TRUE.equals(allowed)&&fake.now>50000000L,"慢读取超过50ms后仍能确认许可");
        org.betterautosteve.task.TransferReceipt receipt=null;
        for(int i=0;i<3000&&receipt==null;i++){
            receipt=actor.pollTransfer(action,scope,baseline,privateCounts,"episode",2);
            if(fake.decrements>0){check(receipt!=null&&fake.sets==1&&fake.store.raw[71].count==3&&fake.bag.raw[0].count==2,"联合提交与完整即时确认不跨tick，避免自然加工误判");}
            check(fake.decrements<=1&&fake.sets<=1,"跨帧等待确认不重放mutation");
        }
        check(receipt!=null&&!actor.needsRescan(),"写前读取分片，提交当tick完整确认才清未知");
        for(boolean stop:new boolean[]{false,true}){
            Fake invalid=new Fake(72);invalid.store.raw[71]=new Raw("ore",5);invalid.readCost=1000000L;
            InventoryLogisticsAdapter live=adapter(invalid);TransferIntent tx=intent(TaskSession.Kind.TAKE,point(71),bag(0),5,0,64,64,2);
            List<Stack> initial=before(invalid);List<Integer> privateBaseline=reserved(invalid);
            check(live.pollTransfer(tx,scope,initial,privateBaseline,"episode",2)==null&&invalid.decrements==0,"完整写前观察尚在分片，零mutation");
            if(stop){live.discardReads();}else{
                invalid.allowed=false;reject(()->{for(int i=0;i<3000;i++){live.pollTransfer(tx,scope,initial,privateBaseline,"episode",2);}});
            }
            check(invalid.decrements==0&&invalid.sets==0,"停止或写前权限变化零mutation");
        }
    }
    private static void carrierMoves()throws Exception {
        for(boolean copies:new boolean[]{false,true}){
            Fake f=new Fake(72);f.copies=copies;f.store.raw[71]=new Raw("ore",2);f.bag.raw[35]=new Raw("private",1);
            InventoryLogisticsAdapter actor=adapter(f);Endpoint source=point(71),target=bag(0);
            actor.transfer(intent(TaskSession.Kind.CARRIER_TAKE,source,target,2,0,64,64,1),config(source,target,TaskSession.Kind.CARRIER_TAKE),before(f),reserved(f),"episode",2);
            check(f.store.raw[71].count==1&&f.bag.raw[0].count==1,"载体经原通用权限及decr路径单件借出");
            actor.transfer(intent(TaskSession.Kind.CARRIER_RETURN,target,source,1,1,64,64,1),config(target,source,TaskSession.Kind.CARRIER_RETURN),before(f),reserved(f),"episode",3);
            check(f.store.raw[71].count==2&&f.bag.raw[0]==null&&f.bag.raw[35].count==1,"载体返共享SOURCE原槽，完整私人背包保持");
        }
        Fake denied=new Fake(72);denied.store.raw[71]=new Raw("ore",1);denied.extract=false;
        reject(()->adapter(denied).transfer(intent(TaskSession.Kind.CARRIER_TAKE,point(71),bag(0),1,0,64,64,1),
                config(point(71),bag(0),TaskSession.Kind.CARRIER_TAKE),before(denied),reserved(denied),"episode",2));
        check(denied.decrements==0&&denied.sets==0,"借载体不绕过当前侧面提取拒绝");
        Fake held=new Fake(72);held.bag.raw[0]=new Raw("ore",1);List<Integer> counts=reserved(held);counts.set(0,1);
        reject(()->adapter(held).transfer(intent(TaskSession.Kind.CARRIER_RETURN,bag(0),point(71),1,0,64,64,1),
                config(bag(0),point(71),TaskSession.Kind.CARRIER_RETURN),before(held),counts,"episode",2));
        check(held.decrements==0&&held.sets==0,"归还载体不取得原私人桶额度");
    }
    private static void projectedInventoryStopsBeforeMutation()throws Exception {
        for(int total:new int[]{63,64,65,128}){
            Fake f=new Fake(72);f.projected=true;int shown=Math.min(total,64);f.store.raw[71]=new Raw("ore",shown);
            InventoryLogisticsAdapter actor=adapter(f);Endpoint source=point(71),target=bag(0);
            TransferIntent take=intent(TaskSession.Kind.TAKE,source,target,shown,0,64,64,1);
            TaskConfiguration scope=config(source,target,TaskSession.Kind.TAKE);
            check(!actor.transferAllowed(take,scope,before(f),reserved(f),"episode"),"投影库存不能授予实体槽取出许可");
            reject(()->actor.transfer(take,scope,before(f),reserved(f),"episode",2));
            check(!actor.needsRescan()&&f.decrements==0&&f.sets==0&&f.store.raw[71].count==shown,"未知投影写入前停止，桶和背包均未写");
            f.bag.raw[0]=new Raw("ore",1);f.store.raw[71]=null;
            TransferIntent put=intent(TaskSession.Kind.FEED,target,source,1,0,64,64,1);
            reject(()->actor.transfer(put,config(target,source,TaskSession.Kind.FEED),before(f),reserved(f),"episode",3));
            check(f.bag.raw[0].count==1&&f.decrements==0&&f.sets==0,"禁止向投影槽插入时先扣背包");
        }
    }
    private static void craftStockProof()throws Exception {
        Fake small=new Fake(27);
        Endpoint first=Endpoint.inventory("world",0,1,4,1,27,0,1);
        Endpoint second=first.inventorySlot(27,1,1);
        small.store.raw[0]=new Raw("ore",3);small.store.raw[1]=new Raw("ore",5);
        InventoryLogisticsAdapter adapter=adapter(small);
        List<TaskRuntime.Slot> observed=adapter.pollSourceSlots(Arrays.asList(first,second),null);
        small.deniedSlot=0;
        Map<String,Object> samples=new LinkedHashMap<>();
        List<TaskRuntime.Slot> allowed=adapter.pollCraftStockAllowed(observed,samples,Collections.singleton("ore"));
        check(allowed.size()==1&&allowed.get(0).endpoint.slot==1&&allowed.get(0).count==5,"仓储足量证明只统计允许取出的真实槽");
        check(samples.size()==1&&samples.get("ore")!=small.store.raw[1]&&((Raw)samples.get("ore")).count==1,
                "原生预览样本是有取出许可的单件隔离副本");
        check(small.decrements==0&&small.sets==0,"来源资格观察不写入仓储或背包");
        small.store.raw[1].count--;
        samples.clear();
        try{adapter.pollCraftStockAllowed(observed,samples,Collections.singleton("ore"));throw new AssertionError("候选变化未拒绝");}
        catch(InventoryLogisticsAdapter.CandidateChangedException expected){check(samples.isEmpty(),"来源变化时不发布样本");}
        small.projected=true;
        try{adapter.pollSourceSlots(Arrays.asList(first,second),null);throw new AssertionError("显示仓储不能参与容量核对");}
        catch(InventoryLogisticsAdapter.ProjectedSourceException expected){checks++;}

        Fake large=new Fake(72);
        for(int slot=0;slot<24;slot++){large.store.raw[slot]=new Raw("ore",1);}
        InventoryLogisticsAdapter phased=adapter(large);
        List<TaskRuntime.Slot> all=new ArrayList<>();
        for(int slot=0;slot<24;slot++){all.add(new TaskRuntime.Slot(point(slot),"ore",1,64,64));}
        check(phased.pollCraftStockAllowed(all)==null,"大仓储读取跨刻，首刻不能发布许可");
        phased.discardReads();
        List<TaskRuntime.Slot> result=null;
        for(int poll=0;poll<100&&result==null;poll++){result=phased.pollCraftStockAllowed(all);}
        check(result!=null&&result.size()==24&&large.extractChecks==24,"大仓储按组核对，一槽一次原生许可");
        large.permissionEffect="mutation";
        reject(()->{for(int poll=0;poll<100;poll++){if(phased.pollCraftStockAllowed(all)!=null){break;}}});
        check(large.decrements==0&&large.sets==0,"跨刻许可回调改非目标槽时不发布证明");
    }


    private static final class MovingAccess extends Fake {
        final InteractionReachTest.Player player=new InteractionReachTest.Player();
        InteractionReach.Pose pose;
        int moveAt;
        MovingAccess(int size){super(size);}
        @Override public Object resolve(Endpoint e)throws ReflectiveOperationException {
            if(e.playerUuid!=null){return super.resolve(e);}
            pose=InteractionReach.pose(player);
            if(!InteractionReach.canReach(player,e)){throw new ReflectiveOperationException("reach");}
            return super.resolve(e);
        }
        @Override public boolean passiveScope(Object inventory,Endpoint e)throws ReflectiveOperationException {
            return e.playerUuid!=null||pose.unchanged(player);
        }
        @Override public boolean moved()throws ReflectiveOperationException {
            return pose.movedWithinContext(player);
        }
        @Override public boolean extractAllowed(Object inventory,Endpoint e,Object subject)throws ReflectiveOperationException {
            boolean allowed=super.extractAllowed(inventory,e,subject);
            if(extractChecks==moveAt){player.posX+=.01;}
            return allowed;
        }
    }
    private static List<TaskRuntime.Slot> movingRows(MovingAccess f){
        List<TaskRuntime.Slot> rows=new ArrayList<>();
        int size=f.store.raw.length;
        for(int i=0;i<51;i++){
            f.store.raw[i]=new Raw("ore",1);
            rows.add(new TaskRuntime.Slot(Endpoint.inventory("world",0,5,65,0,size,i,1),"ore",1,64,64));
        }
        return rows;
    }
    private static void movingStockProof()throws Exception {
        for(int size:new int[]{54,108}){
            MovingAccess f=new MovingAccess(size);
            InventoryLogisticsAdapter actor=adapter(f);
            List<TaskRuntime.Slot> rows=movingRows(f),result=null;
            for(int i=0;i<100&&result==null;i++){
                int checksBefore=f.extractChecks;
                result=actor.pollCraftStockAllowed(rows);
                check(f.extractChecks-checksBefore<=16,"移动时仍按每片至多16槽核许可");
                f.player.posX+=.0001;
            }
            check(result!=null&&result.size()==51&&f.extractChecks==51,"持续微移仍能完成同源预检且不重复取出许可");
            GenericInventoryPort.FrameRead frame=new GenericInventoryPort(f,"world").beginFrameRead(rows.get(0).endpoint);
            for(int i=0;i<100&&frame.poll()==null;i++){f.player.posX+=.02;}
            check(frame.completedFrame().values.size()==size&&f.sets+f.decrements==0,"移动中完整库存观察按原规模只读完成");
        }
        for(String change:new String[]{"range","unloaded","permission","inventory","controller"}){
            MovingAccess f=new MovingAccess(54);
            InventoryLogisticsAdapter actor=adapter(f);
            List<TaskRuntime.Slot> rows=movingRows(f);
            check(actor.pollCraftStockAllowed(rows)==null,"首片保持未发布");
            f.player.posX+="range".equals(change)?-1:.01;
            f.player.worldObj.loaded=!"unloaded".equals(change);
            f.allowed=!"permission".equals(change);
            if("inventory".equals(change)){f.replacement=new Store(54);}
            if("controller".equals(change)){f.player.theItemInWorldManager=new InteractionReachTest.Manager();}
            reject(()->actor.pollCraftStockAllowed(rows));
            check(f.extractChecks==16&&f.sets+f.decrements==0,"续读失败不能沿用原许可或再探下一个槽"+change);
            f.player.posX=.5;f.player.worldObj.loaded=true;f.player.worldObj.blocked=true;f.allowed=true;f.replacement=null;f.deniedSlot=0;
            List<TaskRuntime.Slot> result=null;
            for(int i=0;i<10&&result==null;i++){result=actor.pollCraftStockAllowed(rows);}
            check(result!=null&&result.size()==50&&f.extractChecks==67,"恢复后即使被墙遮挡也从头核验，不发布旧草稿");
        }
        MovingAccess live=new MovingAccess(54);
        Endpoint source=movingRows(live).get(0).endpoint;
        InventoryLogisticsAdapter tx=adapter(live);
        TransferIntent take=intent(TaskSession.Kind.TAKE,source,bag(0),1,0,64,64,1);
        TaskConfiguration scope=config(source,bag(0),TaskSession.Kind.TAKE);
        List<Stack> baseline=before(live);List<Integer> counts=reserved(live);
        for(int poll=0;tx.pollTransfer(take,scope,baseline,counts,"episode",2)==null;poll++){
            check(poll<12&&live.decrements+live.sets==0,"移动时跨刻准备不得提前写入");
            live.player.posX+=.0001;
        }
        check(live.decrements==1&&live.sets==1&&live.store.raw[0]==null&&live.bag.raw[0].count==1,
                "持续移动中提交当刻重读真实机器，物品只搬一次");
        for(int moveAt:new int[]{16,51}){
            MovingAccess f=new MovingAccess(54);f.moveAt=moveAt;
            InventoryLogisticsAdapter actor=adapter(f);
            List<TaskRuntime.Slot> rows=movingRows(f);
            reject(()->{for(int i=0;i<4;i++){actor.pollCraftStockAllowed(rows);}});
            check(f.extractChecks==moveAt&&f.sets+f.decrements==0,"原生回调中的同刻位移不得被下一次主动核验掩盖");
        }
    }
    private static void groupedSourceScan()throws Exception {
        for(int size:new int[]{27,54,108,128}){
            Fake f=new Fake(size);InventoryLogisticsAdapter actor=adapter(f);
            List<Endpoint> selected=new ArrayList<>();
            for(int slot=0;slot<size;slot++){selected.add(Endpoint.inventory("world",0,1,4,1,size,slot,1));}
            List<TaskRuntime.Slot> rows=null;int polls=0;
            while(rows==null&&polls++<200){rows=actor.pollSourceSlots(selected,"ore");}
            check(rows!=null&&rows.size()==size&&rows.get(size-1).endpoint.slot==size-1,"同箱同面保留全部已选槽");
            check(size<=64||polls>1,"大仓储候选读取按预算分片");
            check(f.getters<=8*size,"空仓储读取次数随槽数线性增长");
            System.out.println("shared source slots="+size+" getterCalls="+f.getters+" polls="+polls);
        }
        Fake changed=new Fake(72);changed.visible=new int[]{0,2};InventoryLogisticsAdapter actor=adapter(changed);
        reject(()->{
            List<Endpoint> slots=Arrays.asList(point(0),point(1));
            for(int poll=0;poll<100;poll++){if(actor.pollSourceSlots(slots,"ore")!=null){break;}}
        });
        check(changed.decrements==0&&changed.sets==0,"配置好的槽若后来在当前面消失则写前停止");
        Fake live=new Fake(72);live.store.raw[1]=new Raw("old",1);
        InventoryLogisticsAdapter liveActor=adapter(live);List<Endpoint> chosen=Arrays.asList(point(2),point(3));
        check(liveActor.pollSourceSlots(chosen,"ore")==null,"大箱首刻只记录一次完整观察");
        live.store.raw[1]=new Raw("old",2);live.store.raw[2]=new Raw("ore",3);
        List<TaskRuntime.Slot> current=null;
        for(int i=0;i<100&&current==null;i++){current=liveActor.pollSourceSlots(chosen,"ore");}
        check(current!=null&&current.get(0).count==3&&"ore".equals(current.get(0).item),"跨刻到货与其它槽自然变化，发布最新完整事实");
        Fake rebind=new Fake(72);InventoryLogisticsAdapter rebindActor=adapter(rebind);
        check(rebindActor.pollSourceSlots(chosen,"ore")==null,"先观察原物理大箱");
        rebind.replacement=new Store(72);
        reject(()->{for(int i=0;i<100;i++){if(rebindActor.pollSourceSlots(chosen,"ore")!=null){break;}}});
        for(boolean matches:new boolean[]{false,true}){
            Fake projected=new Fake(27);projected.projected=true;projected.store.raw[0]=new Raw("ore",1);
            List<Endpoint> slots=Arrays.asList(Endpoint.inventory("world",0,1,4,1,27,0,1));
            try{
                List<TaskRuntime.Slot> rows=adapter(projected).pollSourceSlots(slots,matches?"ore":"other");
                check(!matches&&rows.size()==1,"没有所需材料的投影箱允许继续其它来源");
            }catch(InventoryLogisticsAdapter.ProjectedSourceException expected){
                check(matches&&expected.getMessage().contains("深储桶或抽屉"),"仅授权槽显示匹配材料时报告投影限制");
            }
            check(projected.sets==0&&projected.decrements==0,"说明投影限制前后无写入");
        }
        Fake churn=new Fake(72);InventoryLogisticsAdapter churnActor=adapter(churn);
        try{
            for(int poll=0;poll<200;poll++){
                churn.store.raw[0]=new Raw("switch-"+poll,1);
                check(churnActor.pollSourceSlots(chosen,"ore")==null,"持续变化期间不能发布旧候选");
            }
            throw new AssertionError("持续变化必须有界停止");
        }catch(ReflectiveOperationException expected){
            check(expected.getMessage().contains("持续变化")&&churn.sets==0&&churn.decrements==0,"有界重试只针对跨刻物品变化");
        }
        Fake callback=new Fake(72);callback.store.raw[1]=new Raw("ore",1);callback.change="describeSubject";
        InventoryLogisticsAdapter callbackActor=adapter(callback);
        try{
            for(int poll=0;poll<100;poll++){if(callbackActor.pollSourceSlots(chosen,"ore")!=null){break;}}
            throw new AssertionError("描述回调直接修改正在读取的物品须立即失败");
        }catch(ReflectiveOperationException expected){
            check(expected.getMessage().contains("回调改变原栈")||expected.getMessage().contains("描述改变原栈"),"直接修改原堆栈不能归为正常来料");
        }
        for(boolean copies:new boolean[]{false,true}){
            for(String effect:new String[]{"nonTarget","incrementOther","lateOther"}){
                Fake sideEffect=new Fake(72);sideEffect.copies=copies;sideEffect.change=effect;
                if("incrementOther".equals(effect)){sideEffect.store.raw[70]=new Raw("existing",1);}
                InventoryLogisticsAdapter sideActor=adapter(sideEffect);
                try{
                    for(int poll=0;poll<200;poll++){if(sideActor.pollSourceSlots(chosen,"ore")!=null){break;}}
                    throw new AssertionError("描述回调改变另一槽必须在原观察内拒绝："+effect+", copies="+copies);
                }catch(ReflectiveOperationException expected){
                    check(sideEffect.changed&&!expected.getMessage().contains("持续变化")&&sideEffect.sets==0&&sideEffect.decrements==0,"跨槽回调不能刷新成正常到货");
                }
            }
        }
    }
    private static void temporaryStorage()throws Exception{
        Endpoint source=bag(0),target=point(0);
        TaskConfiguration scope=config(source,target,TaskSession.Kind.DEPOSIT);
        for(boolean sameMaterial:new boolean[]{false,true}){
            Fake f=new Fake(72);f.bag.raw[0]=new Raw("ore",48);f.bag.raw[35]=new Raw("watch",1);
            InventoryLogisticsAdapter actor=adapter(f);
            TransferIntent request=intent(TaskSession.Kind.DEPOSIT,source,target,48,0,64,64,48);
            List<Stack> baseline=before(f);List<Integer> counts=reserved(f);
            try{
                for(int tick=2;tick<100;tick++){
                    f.bag.raw[35]=new Raw(sameMaterial?"ore":"watch-"+tick,1);
                    org.betterautosteve.task.TransferReceipt actual=actor.pollTemporaryStorage(request,scope,baseline,counts,"episode",tick);
                    if(actual!=null){
                        check(actual.operationBefore!=null&&f.bag.raw[35].item.equals(actual.operationBefore.get(35).item),
                                "腾位记账必须按真实提交时的完整背包观察外部变化");
                        break;
                    }
                }
                check(!sameMaterial&&f.decrements==1&&f.store.raw[0].count==48&&f.bag.raw[35].item.startsWith("watch-"),
                        "腾位时其余整槽保护的无关物品可以更新，仍只移动本轮份额");
            }catch(InventoryLogisticsAdapter.CandidateChangedException changed){
                check(sameMaterial&&f.decrements==0,"只有同料变化才应取消此候选");
            }
        }
        for(int existing:new int[]{0,16}){
            Fake f=new Fake(72);f.bag.raw[0]=new Raw("ore",48);
            if(existing>0){f.store.raw[0]=new Raw("ore",existing);}
            InventoryLogisticsAdapter actor=adapter(f);
            TransferIntent request=intent(TaskSession.Kind.DEPOSIT,source,target,48,existing,64,64,48);
            f.deniedSlot=0;
            check(actor.transferAllowed(request,scope,before(f),reserved(f),"episode"),"普通存入仍按原权限");
            check(!actor.temporaryStorageAllowed(request,scope,before(f),reserved(f),"episode",null),
                    "超级缸输入槽允许插入但禁止取出，不能用来暂存");
            check(f.decrements==0&&f.sets==0&&f.bag.raw[0].count==48,"拒绝暂存不应改变背包");
            f.deniedSlot=-1;f.extractSide=2;
            check(!actor.temporaryStorageAllowed(request,scope,before(f),reserved(f),"episode",null),"其它面可取不能放行当前面");
            f.extractSide=1;f.requiredAmount=48;
            check(actor.temporaryStorageAllowed(request,scope,before(f),reserved(f),"episode",null),"抽取按本次暂存量而非堆叠总量");
            f.deniedSlot=0;
            try{
                store(actor,request,scope,f);
                throw new AssertionError("写前权限变更后不能拆栈");
            }catch(InventoryLogisticsAdapter.StorageRejectedException expected){
                check(f.decrements==0&&f.sets==0&&!actor.needsRescan(),"稳定拒绝可换其它授权槽");
            }
            f.deniedSlot=-1;store(actor,request,scope,f);
            check(f.decrements==1&&f.sets==1&&f.store.raw[0].count==existing+48&&f.bag.raw[0]==null,
                    "双向槽一次存入且守恒");
            actor.transfer(intent(TaskSession.Kind.TAKE,target,source,existing+48,0,64,64,48),
                    config(target,source,TaskSession.Kind.TAKE),before(f),reserved(f),"episode",4);
            check(f.bag.raw[0].count==48&&(existing==0?f.store.raw[0]==null:f.store.raw[0].count==existing),"可按同侧同量取回");
        }
        for(boolean change:new boolean[]{false,true}){
            Fake f=new Fake(72);f.bag.raw[0]=new Raw("ore",48);
            InventoryLogisticsAdapter actor=adapter(f);
            TransferIntent request=intent(TaskSession.Kind.DEPOSIT,source,target,48,0,64,64,48);
            if(change){f.rejectAndChange=true;}else{f.fault=3;}
            try{
                store(actor,request,scope,f);
                throw new AssertionError("许可回调篡改或拆栈中断必须停止");
            }catch(InventoryLogisticsAdapter.StorageRejectedException incorrect){
                throw new AssertionError("不能把变化或未知结果当成安全拒绝",incorrect);
            }catch(ReflectiveOperationException expected){
                check(change?f.decrements==0&&f.store.raw[70]!=null:f.decrements==1&&actor.needsRescan(),"不明结果保留保护");
            }
        }
    }
    private static void store(InventoryLogisticsAdapter actor,TransferIntent request,TaskConfiguration scope,Fake f)throws Exception{
        List<Stack> baseline=before(f);List<Integer> counts=reserved(f);
        for(int tick=2;tick<100;tick++){
            if(actor.pollTemporaryStorage(request,scope,baseline,counts,"episode",tick)!=null){return;}
        }
        throw new AssertionError("暂存未在限时内完成");
    }
    private static InventoryLogisticsAdapter adapter(Fake f){
        InventoryLogisticsAdapter.Access old=(InventoryLogisticsAdapter.Access)Proxy.newProxyInstance(InventoryLogisticsAdapter.Access.class.getClassLoader(),new Class<?>[]{InventoryLogisticsAdapter.Access.class},(proxy,method,args)->{throw new AssertionError("通用端点不能落回旧型号分支："+method.getName());});
        return new InventoryLogisticsAdapter(old,"world",new GenericInventoryPort(f,"world"));
    }
    private static Endpoint point(int slot){return Endpoint.inventory("world",0,1,4,1,slot==53?54:72,slot,1);}
    private static Endpoint bag(int slot){return Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001",NearbyInventoryAdapter.BACKPACK,1,slot);}
    private static TransferIntent intent(TaskSession.Kind kind,Endpoint source,Endpoint target,int from,int to,int fromLimit,int toLimit,int count){return new TransferIntent("task","snapshot",1,"action",0,"episode",1,kind,"ore",count,source,target,from,to,fromLimit,toLimit,0,0);}
    private static TaskConfiguration config(Endpoint source,Endpoint target,TaskSession.Kind kind){
        boolean take=kind==TaskSession.Kind.TAKE||kind==TaskSession.Kind.CARRIER_TAKE||kind==TaskSession.Kind.COLLECT;
        List<TaskConfiguration.Binding> all=new ArrayList<TaskConfiguration.Binding>();Role a=take?(kind==TaskSession.Kind.COLLECT?Role.OUTPUT:Role.SOURCE):Role.BACKPACK,b=take?Role.BACKPACK:kind==TaskSession.Kind.CARRIER_RETURN?Role.SOURCE:kind==TaskSession.Kind.FEED?Role.INPUT:Role.DEPOSIT;
        if(a!=Role.BACKPACK){all.add(new TaskConfiguration.Binding(0,a,source));}if(b!=Role.BACKPACK){all.add(new TaskConfiguration.Binding(0,b,target));}
        for(int i=0;i<36;i++){all.add(new TaskConfiguration.Binding(0,Role.BACKPACK,bag(i)));}return new TaskConfiguration("world",0,all);
    }
    private static List<Stack> before(Fake f){List<Stack> result=new ArrayList<Stack>();for(Raw raw:f.bag.raw){result.add(new Stack(raw==null?null:raw.item,raw==null?0:raw.count,64,64));}return result;}
    private static List<Integer> reserved(Fake f){List<Integer> result=new ArrayList<Integer>();for(int i=0;i<36;i++){result.add(i==35&&f.bag.raw[i]!=null?f.bag.raw[i].count:0);}return result;}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝");}catch(ReflectiveOperationException|IllegalArgumentException expected){checks++;}}
    private static final class Raw{String item;int count;Raw(String item,int count){this.item=item;this.count=count;}}
    private static class Store{Raw[] raw;int limit=64;Store(int size){raw=new Raw[size];}}
    private static final class UnrelatedStore extends Store{UnrelatedStore(int size){super(size);}}
    private static final class OtherStore extends Store{OtherStore(){super(36);}}
    /** 经正式联合事务核对桶总量、背包、写前许可与写后不明，原生可见输出栈始终仅为一组。 */
    private static void nativeBarrelReceipt() throws Exception {
        for(boolean missedDebit:new boolean[]{false,true}){
            BarrelAccess f=new BarrelAccess();f.barrel.store.failDebit=missedDebit;f.bag.raw[35]=new Raw("private",2);
            InventoryLogisticsAdapter actor=adapter(f);
            Endpoint source=Endpoint.inventory("world",0,1,4,1,2,1,1),target=bag(0);
            TransferIntent take=intent(TaskSession.Kind.TAKE,source,target,128,0,Integer.MAX_VALUE,64,1);
            TaskConfiguration scope=config(source,target,TaskSession.Kind.TAKE);
            List<TaskRuntime.Slot> rows=actor.pollSourceSlots(Arrays.asList(source), "ore");
            check(rows.size()==1&&rows.get(0).count==128,"搜料理解桶真实库存128");
            f.extract=false;
            check(!actor.transferAllowed(take,scope,before(f),reserved(f),"episode")&&f.barrel.store.takes==0,"原生侧面拒绝时不扣桶");
            f.extract=true;
            if(missedDebit){
                reject(()->actor.transfer(take,scope,before(f),reserved(f),"episode",2));
                check(actor.needsRescan()&&f.barrel.store.takes==1&&f.sets==0,"原生产出与总量不一致保留未知且不放入背包");
                reject(()->actor.transfer(take,scope,before(f),reserved(f),"episode",2));
                check(f.barrel.store.takes==1,"待核对的桶不再次扣料");
            }else{
                org.betterautosteve.task.TransferReceipt receipt=actor.transfer(take,scope,before(f),reserved(f),"episode",2);
                check(receipt.sourceAfter==127&&receipt.targetAfter==1&&!actor.needsRescan(),"回执与桶和背包的真实数量一致");
                check(f.barrel.store.takes==1&&f.bag.raw[0].count==1&&f.bag.raw[35].count==2,"有限桶取一件，私人基线不变");
            }
        }
    }
    private static final class BarrelAccess extends Fake {
        final DeepStorageSlotTest.Barrel barrel=new DeepStorageSlotTest.Barrel();
        BarrelAccess(){super(2);store.limit=Integer.MAX_VALUE;barrel.store.item=new Raw("ore",1);}
        @Override public Object stack(Object inventory,int slot){
            if(inventory!=store) return super.stack(inventory,slot);
            try{return DeepStorageSlot.barrel(barrel,slot);}catch(ReflectiveOperationException error){throw new AssertionError(error);}
        }
        private Raw sample(Object value){
            if(!(value instanceof DeepStorageSlot))return (Raw)value;
            DeepStorageSlot slot=(DeepStorageSlot)value;return slot.count==0?null:new Raw(((Raw)slot.prototype).item,slot.count);
        }
        @Override public Object freeze(Object raw){return super.freeze(sample(raw));}
        @Override public Object copy(Object raw,int count){return super.copy(sample(raw),count);}
        @Override public GenericInventoryPort.Value describe(Object raw,int limit){return super.describe(sample(raw),limit);}
    }
    private static class Fake implements GenericInventoryPort.Access {
        Store replacement;boolean projected,remoteAllowed=true;int getters;
        public boolean projectedInventory(Object inventory){return inventory==store&&projected;}
        final Store store;final OtherStore bag=new OtherStore();boolean copies,allowed=true,extract=true;int[] visible;int decrements,sets,describes,resolves,fault;String change="",normalizedItem="normalized";boolean changed;int extractSide=-2,insertSide=-2;String permissionEffect="";long now;
        int virtual=-1,deniedSlot=-1,extractChecks,requiredAmount;long readCost;boolean rejectAndChange;
        Object virtualOwner=new Object();
        public Object virtualOwner(Object inventory){return inventory==store?virtualOwner:inventory;}
        Fake(int size){store=size==54?new UnrelatedStore(size):new Store(size);visible=new int[size];for(int i=0;i<size;i++){visible[i]=i;}}
        public int virtualSlot(Object inv){return inv==store?virtual:-1;}
        public GenericInventoryPort.Value describeVirtual(Object value,int limit){
            Raw raw=(Raw)value;
            if(raw!=null&&raw.count!=0){throw new IllegalArgumentException("ghost实体不可覆盖");}
            return GenericInventoryPort.Value.virtual(raw==null?"clear":raw.item,limit);
        }
        public Object resolve(Endpoint e)throws ReflectiveOperationException{resolves++;if(!allowed){throw new ReflectiveOperationException("permission");}if("secondEnd".equals(change)&&e.playerUuid!=null&&!changed||"lateResolve".equals(change)&&resolves==4){changed=true;store.raw[70]=new Raw("late",1);}return e.playerUuid==null?(replacement==null?store:replacement):bag;}
        public Object resolveRemote(Endpoint e)throws ReflectiveOperationException{if(!remoteAllowed){throw new GenericInventoryPort.RemoteUnavailableException("permission unavailable");}return resolve(e);}
        public boolean passiveRemoteScope(Object inventory,Endpoint e)throws ReflectiveOperationException{return remoteAllowed&&resolveRemote(e)==inventory;}
        public int size(Object inv){return ((Store)inv).raw.length;}
        public int limit(Object inv){return ((Store)inv).limit;}
        public Object playerArray(Object inv){return ((Store)inv).raw;}
        public boolean playerSlotsSame(Object inv,Object array,Object[] expected){
            Raw[] current=((Store)inv).raw;if(array!=current||expected.length!=current.length){return false;}
            for(int i=0;i<current.length;i++){if(current[i]!=expected[i]){return false;}}return true;
        }
        public int[] accessible(Object inv,int side,int size){if(inv==store){return visible==null?null:visible.clone();}int[] result=new int[size];for(int i=0;i<size;i++){result[i]=i;}return result;}
        public Object stack(Object inv,int slot){getters++;now+=readCost;Raw value=((Store)inv).raw[slot];return copies&&value!=null?new Raw(value.item,value.count):value;}
        public GenericInventoryPort.Value describe(Object value,int limit){describes++;if(!changed&&describes>1&&(!"lateOther".equals(change)||describes==72)&&!change.isEmpty()&&!"secondEnd".equals(change)&&!"subjectCopy".equals(change)&&!"lateResolve".equals(change)){
            changed=true;if("describeSubject".equals(change)&&value!=null){((Raw)value).count++;}if("size".equals(change)){store.raw=Arrays.copyOf(store.raw,73);}if("side".equals(change)){visible=new int[]{0};}if("nonTarget".equals(change)){store.raw[70]=new Raw("late",1);}if("incrementOther".equals(change)){store.raw[70].count++;}if("lateOther".equals(change)){store.raw[0]=new Raw("late",1);}if("permission".equals(change)){allowed=false;}}
            Raw raw=(Raw)value;return new GenericInventoryPort.Value(raw==null?null:raw.item,raw==null?0:raw.count,64,limit);}
        public Object freeze(Object value){if(value==null){return null;}Raw raw=(Raw)value;return new Object[]{raw,raw.item,raw.count};}
        public boolean sameFrozenContents(Object first,Object last){
            if(first==null||last==null){return first==last;}
            Object[] a=(Object[])first,b=(Object[])last;return a[1].equals(b[1])&&a[2].equals(b[2]);
        }
        public boolean stable(Object guard){if(guard==null){return true;}Object[] state=(Object[])guard;Raw raw=(Raw)state[0];return raw.item.equals(state[1])&&Integer.valueOf(raw.count).equals(state[2]);}
        public Object copy(Object value,int count){Raw raw=(Raw)value;Raw result=new Raw(raw.item,count);if("subjectCopy".equals(change)){result.item="bad";}return result;}
        public boolean extractAllowed(Object inv,Endpoint e,Object subject)throws ReflectiveOperationException {
            extractChecks++;
            if(inv==store&&rejectAndChange){store.raw[70]=new Raw("changed",1);return false;}
            if(inv==store&&requiredAmount>0&&((Raw)subject).count!=requiredAmount){return false;}
            if("mutation".equals(permissionEffect)){store.raw[70]=new Raw("late",1);}if("throw".equals(permissionEffect)){throw new ReflectiveOperationException("probe");}
            if("budget".equals(permissionEffect)){now=50000001L;}
            return extract&&(inv!=store||e.slot!=deniedSlot&&(extractSide== -2||extractSide==e.side));
        }
        public boolean insertAllowed(Object inv,Endpoint e,Object subject){return inv!=store||insertSide== -2||insertSide==e.side;}
        public Object decr(Object inv,int slot,int count)throws ReflectiveOperationException {decrements++;Raw[] raw=((Store)inv).raw;Raw source=raw[slot];int actual=fault==1?count-1:fault==2?count+1:count;Raw picked=new Raw(source.item,actual);source.count-=actual;if(source.count==0){raw[slot]=null;}if(fault==3){throw new ReflectiveOperationException("decr");}if(fault==4){bag.raw[34]=new Raw("extra",1);}return picked;}
        public void put(Object inv,int slot,Object value){sets++;Raw raw=(Raw)value;if(fault==5&&raw!=null){raw.item=normalizedItem;}((Store)inv).raw[slot]=raw;}
        public void dirty(Object inv){}
        public long nanoTime(){return now;}
    }
}
