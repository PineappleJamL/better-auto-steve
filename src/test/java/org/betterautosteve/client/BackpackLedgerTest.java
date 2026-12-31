package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskSession.Kind;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 每轮由所有在途端口共用一份额度。完整身份相同才可合并，原背包及外部放入不授予存放权。 */
public final class BackpackLedgerTest {
    private static final Endpoint PLAYER=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000001","player",1,0);
    private static final Endpoint BOX=Endpoint.inventory("world",0,1,2,3,27,0,-1);
    private static int checks;

    private static Stack stack(String id,int count){return new Stack(id,count,64,64);}
    private static List<Stack> bag(Stack... slots){
        List<Stack> result=new ArrayList<>(Collections.nCopies(36,stack(null,0)));
        for(int i=0;i<slots.length;i++){result.set(i,slots[i]);}
        return result;
    }
    private static void check(BackpackLedger ledger,String id,long expected){
        long actual=ledger.movable(id);
        if(expected!=actual){throw new AssertionError(id+" 应可存 "+expected+"，实际 "+actual);}
        checks++;
    }
    private static TransferIntent intent(Kind kind,String item,long prior,long moved){
        boolean into=kind==Kind.COLLECT||kind==Kind.TAKE||kind==Kind.INPUT_CLEANUP;
        return new TransferIntent("task","tree",1,"move"+checks,0,"episode",1,kind,item,moved,
                into?BOX:PLAYER,into?PLAYER:BOX,into?moved:prior,into?prior:0,64,64,0,0);
    }
    public static void main(String[] args){
        BackpackLedger ledger=new BackpackLedger();
        List<Stack> original=bag(stack("ore",4),stack("ore",5),stack("ore{nbt}",1));
        ledger.observe(original);
        check(ledger,"ore",0);check(ledger,"ore{nbt}",0);
        ledger.confirmed(intent(Kind.TAKE,"ore",4,10),original);
        check(ledger,"ore",10);
        ledger.observe(bag(stack("ore",19),stack("ore{nbt}",1)));
        check(ledger,"ore",10);
        // 玩家增加 5 件，随后取走 3 件。无法识别来源，优先从本轮可搬额度扣除。
        ledger.observe(bag(stack("ore",24),stack("ore{nbt}",1)));
        check(ledger,"ore",10);
        ledger.observe(bag(stack("ore",21),stack("ore{nbt}",1)));
        check(ledger,"ore",7);
        ledger.confirmed(intent(Kind.DEPOSIT,"ore",21,4),bag(stack("ore",21),stack("ore{nbt}",1)));
        check(ledger,"ore",3);
        ledger.confirmed(intent(Kind.FEED,"ore",17,3),bag(stack("ore",17),stack("ore{nbt}",1)));
        check(ledger,"ore",0);
        ledger.confirmed(intent(Kind.COLLECT,"ore{nbt}",1,8),bag(stack("ore{nbt}",1),stack("ore",14)));
        check(ledger,"ore",0);check(ledger,"ore{nbt}",8);
        // 交接前恰有外部新增同一物品。回执仅能授权收取的数量。
        ledger.confirmed(intent(Kind.COLLECT,"ore",19,5),bag(stack("ore",19),stack("ore{nbt}",9)));
        check(ledger,"ore",5);check(ledger,"ore{nbt}",8);
        ledger.observe(bag());
        ledger.observe(bag(stack("ore",24)));
        check(ledger,"ore",0);
        BackpackLedger fresh=new BackpackLedger();
        fresh.observe(bag(stack("ore",24)));
        check(fresh,"ore",0);

        // 机器旧料即使与任务已经取出的材料合并，也不能新增入仓权限。
        BackpackLedger cleanup=new BackpackLedger();
        cleanup.confirmed(intent(Kind.TAKE,"ore",2,3),bag(stack("ore",2)));
        cleanup.confirmed(intent(Kind.INPUT_CLEANUP,"ore",5,4),bag(stack("ore",5)));
        check(cleanup,"ore",3);
        cleanup.confirmed(intent(Kind.DEPOSIT,"ore",9,3),bag(stack("ore",9)));
        cleanup.observe(bag(stack("ore",6)));
        check(cleanup,"ore",0);

        // 先用私有容器装液，再用本轮仓储取回的容器装液。只有一件带液容器可以暂存。
        BackpackLedger singleUse=new BackpackLedger();
        singleUse.observe(bag(stack("capsule",1)));
        singleUse.carrier(bag(),"capsule",null);
        singleUse.confirmed(bag(),bag(stack("capsule",1)));
        check(singleUse,"capsule",1);
        singleUse.carrier(bag(stack("empty",2)),"capsule","empty");
        check(singleUse,"empty",1);
        BackpackLedger fluids=new BackpackLedger();
        fluids.confirmed(bag(stack("empty",2)),bag(stack("empty",1),stack("water",1)));
        check(fluids,"water",0);check(fluids,"empty",0);
        fluids.confirmed(intent(Kind.TAKE,"empty",1,2),bag(stack("empty",1),stack("water",1)));
        fluids.confirmed(bag(stack("empty",3),stack("water",1)),bag(stack("empty",2),stack("water",2)));
        check(fluids,"water",1);check(fluids,"empty",1);
        fluids.confirmed(bag(stack("empty",2),stack("water",2)),bag(stack("empty",2),stack("water",1),stack("water-part",1)));
        check(fluids,"water-part",1);check(fluids,"water",0);
        fluids.confirmed(bag(stack("empty",2),stack("water",1),stack("water-part",1)),bag(stack("empty",3),stack("water",1)));
        check(fluids,"empty",2);check(fluids,"water",0);
        fluids.confirmed(bag(stack("empty",3),stack("water",1)),bag(stack("empty",4)));
        check(fluids,"empty",2);
        // 返还的私人工具与声明的工作台产物必须分开处理。
        BackpackLedger craft=new BackpackLedger();
        craft.crafted(bag(stack("private-tool",1),stack("iron",4)),bag(stack("worn-tool",1),stack("plate",4)),"plate",4);
        check(craft,"worn-tool",0);check(craft,"plate",4);
        craft.crafted(bag(stack("worn-tool",1),stack("plate",4)),bag(stack("worn-tool",1),stack("wire",6),stack("plate",1)),"wire",6);
        check(craft,"plate",1);check(craft,"wire",6);
        craft.confirmed(bag(stack("mold",1)),bag());
        craft.confirmed(bag(),bag(stack("mold",1)));
        check(craft,"mold",0);
        // 私人模具暂离背包时，外部又加入同种模具。不能将外部增加误作原模具已经归还。
        craft.confirmed(bag(stack("mold",1)),bag());
        craft.observe(bag(stack("mold",1)));
        craft.confirmed(bag(stack("mold",1)),bag(stack("mold",2)));
        check(craft,"mold",0);
        craft.observe(bag());
        craft.observe(bag(stack("mold",1)));
        craft.confirmed(intent(Kind.TAKE,"mold",1,2),bag(stack("mold",1)));
        check(craft,"mold",2);
        try{
            ledger.confirmed(intent(Kind.COLLECT,"ore",2,4),bag(stack("other",2)));
            throw new AssertionError("错误基线不得产生可移动量");
        }catch(IllegalArgumentException expected){check(ledger,"ore",0);}
        System.out.println("BackpackLedgerTest: "+checks+" checks passed");
    }
}
