package org.betterautosteve.client;

import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialSlotCatalystLedgerTest;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** 从库存核对进入正式逐槽批次，异步检查点须先于每次真实接口调用落盘。 */
public final class SerialSlotCatalystWorldPortTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        SerialSlotCatalystLedgerTest fixture=new SerialSlotCatalystLedgerTest(3);
        SerialRoute route=fixture.route;
        SerialRoute.Node first=route.nodes.get(0),second=route.nodes.get(1),output=route.nodes.get(2);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.bag.set(0,new Stack(fixture.selected.get(first.id),2,64,64));
        access.bag.set(1,new Stack(fixture.selected.get(second.id),8,64,64));
        access.bag.set(2,new Stack("mold",1,64,64));
        access.autoProduce=false;access.allowedSide=4;
        CatalystLedger ledger=new CatalystLedger(access.file.getParent(),route,fixture.plan);
        access.catalystLedger=ledger;
        ExecutorService files=Executors.newSingleThreadExecutor();
        try{
            CatalystRunFile checkpoint=new CatalystRunFile(ledger,files);
            SerialRouteWorldPort.CatalystOperations operations=new SerialRouteWorldPort.CatalystOperations(){
                @Override public SerialRouteRun.Progress prepare(CatalystRouteBindings.Stage stage,CatalystRunFile file,
                        SerialRouteWorldPort.CatalystSupply supply){return SerialRouteRun.Progress.blocked("本批不应操作下游催化剂");}
                @Override public void requireInPlace(CatalystRouteBindings.Stage stage){}
                @Override public SerialRouteRun.Progress returnCatalysts(CatalystLedger.Snapshot snapshot,CatalystRunFile file,
                        SerialRouteWorldPort.CatalystSupply supply){return SerialRouteRun.Progress.done();}
            };
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,fixture.plan,"episode",null,
                    Collections.emptyList(),checkpoint,operations);
            SerialRouteRun run=SerialRouteRun.withCatalysts(route,port);
            long revision=0;int writes=0;boolean supplied=false;
            for(int tick=0;tick<300&&run.running();tick++){
                access.sequence++;run.tick();
                // 文件线程真实落盘后，在下一次世界线程轮询前检查本次写入。
                files.submit(()->null).get(5,TimeUnit.SECONDS);
                CatalystLedger.Snapshot saved=ledger.read();
                if(saved.revision==revision){continue;}
                revision=saved.revision;
                if(saved.rounds==1){break;}
                check(saved.batchRecipeNodeId==20&&saved.batchRuns==2&&saved.batch.slotInputs.equals(fixture.selected),
                        "首批须持久保留两个候选身份");
                if(saved.pending!=null){
                    TransferIntent request=TransferIntent.fromData(saved.pending);
                    check(access.actions.size()==writes++,"写前记录先于实物动作");
                    if(saved.nextNode<2){
                        SerialRoute.Node input=route.nodes.get(saved.nextNode);
                        check(input.item.sameInventorySlot(request.target)&&request.target.side==4
                                &&fixture.selected.get(input.id).equals(request.item)&&request.count==input.amount*2,
                                "只向真实许可面投入两份所需的准确身份与数量");
                    }
                }
                if(!supplied&&saved.nextNode==1&&saved.remaining==0&&saved.pending==null){
                    check(access.values.get(first.item.physicalSlotId()).count==2&&access.values.get(second.item.physicalSlotId()).count==8,
                            "两个物理槽均已收到对应材料");
                    access.values.put(output.item.physicalSlotId(),new Stack(output.identity,2,64,64));supplied=true;
                }
            }
            CatalystLedger.Snapshot done=ledger.read();
            check(done.rounds==1&&done.batch==null&&done.pending==null,"完整确认合金炉一批："+run.status());
            check(supplied&&writes==3&&access.actions.equals(Arrays.asList("FEED","FEED","COLLECT"))
                    &&access.executedSides.equals(Arrays.asList(4,4,4)),"两槽各投一次并一次收齐");
        }finally{files.shutdownNow();}
        System.out.println("SerialSlotCatalystWorldPortTest: "+checks+" checks passed");
    }
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}checks++;}
}
