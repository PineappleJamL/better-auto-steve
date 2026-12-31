package org.betterautosteve.inventory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.betterautosteve.inventory.GenericInventoryPort.Frame;
import org.betterautosteve.inventory.GenericInventoryPort.Value;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Binding;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskSession;
import org.betterautosteve.task.TransferIntent;
import org.betterautosteve.task.TransferReceipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 专服主线程在连接、原生访问证据和写前记录核实后调用。每条回执只对应一次单人物品转移。 */
public final class ServerItemTransfer {
    private ServerItemTransfer(){}

    /** 只用于确认尚未尝试写入的物资阻塞。拆栈后的未知异常绝不能折叠为此类。 */
    public static class Blocked extends ReflectiveOperationException {
        private static final long serialVersionUID=1L;
        Blocked(String reason){super(reason);}
    }
    public static final class NoSpace extends Blocked {
        private static final long serialVersionUID=1L;
        NoSpace(){super("背包没有接收物品的空间");}
    }

    public static long move(Object player,Endpoint point,String identity,long amount,boolean intoMachine,
            List<String> acceptedTargetItems,boolean automatic,java.util.function.Consumer<TransferIntent> record)throws Exception {
        String owner=checkedOwner(player,point);
        return move(new GenericInventoryPort(player,point.worldKey),new InventoryLogisticsAdapter(player,point.worldKey),
                owner,point,identity,amount,intoMachine,acceptedTargetItems,automatic,record);
    }

    public static long cleanup(Object player,Endpoint point,String identity,long amount,
            java.util.function.Consumer<TransferIntent> record)throws Exception {
        String owner=checkedOwner(player,point);
        return cleanup(new GenericInventoryPort(player,point.worldKey),new InventoryLogisticsAdapter(player,point.worldKey),
                owner,point,identity,amount,record);
    }

    public static long stow(Object player,Endpoint point,String identity,long amount,int bagSlot,int bagCount,
            long bagTotal,java.util.function.Consumer<TransferIntent> record)throws Exception {
        String owner=checkedOwner(player,point);
        return stow(new GenericInventoryPort(player,point.worldKey),new InventoryLogisticsAdapter(player,point.worldKey),
                owner,point,identity,amount,bagSlot,bagCount,bagTotal,record);
    }

    private static String checkedOwner(Object player,Endpoint point)throws ReflectiveOperationException {
        if(!GenericInventoryPort.endpoint(point)||point.inventorySlots<1||point.hasDrawerSource()){
            throw new IllegalArgumentException("联机搬运缺少明确的物理库存槽");
        }
        UUID uuid=(UUID)GenericInventoryPort.field(player,"entityUniqueID","field_96093_i");
        if(!Integer.valueOf(point.dimension).equals(GenericInventoryPort.field(player,"dimension","field_71093_bK"))
                ||!InteractionReach.canReach(player,point)){
            throw new ReflectiveOperationException("当前维度或实际触及范围不符");
        }
        Object world=GenericInventoryPort.field(player,"worldObj","field_70170_p");
        Class<?>[] xyz={int.class,int.class,int.class};
        Object[] position={point.x,point.y,point.z};
        if(!Boolean.TRUE.equals(GenericInventoryPort.call(world,xyz,position,"blockExists","func_72899_e"))){
            throw new ReflectiveOperationException("物品端口已卸载");
        }
        Object tile=GenericInventoryPort.call(world,xyz,position,"getTileEntity","func_147438_o");
        if(tile==null||point.doubleChestAxis==0&&VanillaDoubleChest.find(world,tile,point)!=null){
            throw new ReflectiveOperationException("物品端口已移除或单箱已连接双箱");
        }
        // GT 原生可用性回调可能认领无主机器，在进入该回调前先核对原始所有权。
        Class<?> gtType;
        try{gtType=Class.forName("gregtech.api.interfaces.tileentity.IGregTechTileEntity",false,tile.getClass().getClassLoader());}
        catch(ClassNotFoundException absent){gtType=null;}
        if(gtType!=null&&gtType.isInstance(tile)){
            GenericInventoryPort.requireRemoteGtOwner(tile,player,uuid);
        }
        return uuid.toString();
    }

    /** 客户端只能缩小可接受范围。额外身份必须由本机 GT 对真实来源的隔离副本给出。 */
    static List<String> authorized(String identity,String unified,List<String> accepted)throws Blocked {
        if(accepted==null||accepted.size()>64||!accepted.contains(identity)||unified==null||!accepted.contains(unified)){
            throw new Blocked("GT 原生归一化身份不在当前同槽等量候选内");
        }
        return identity.equals(unified)?Collections.singletonList(identity):Arrays.asList(identity,unified);
    }

    static long move(GenericInventoryPort port,InventoryLogisticsAdapter adapter,String player,Endpoint point,
            String identity,long amount,boolean intoMachine,List<String> acceptedTargetItems,boolean automatic,
            java.util.function.Consumer<TransferIntent> record)throws ReflectiveOperationException {
        return transfer(port,adapter,player,point,identity,amount,intoMachine?TaskSession.Kind.FEED:TaskSession.Kind.TAKE,
                acceptedTargetItems,automatic,-1,0,0,record);
    }

    static long cleanup(GenericInventoryPort port,InventoryLogisticsAdapter adapter,String player,Endpoint point,String identity,
            long amount,java.util.function.Consumer<TransferIntent> record)throws ReflectiveOperationException {
        if(ServerStockReader.nativeCleanup(port,point)){throw new Blocked("GT 基础机器输入槽须通过原生窗口清理");}
        return transfer(port,adapter,player,point,identity,amount,TaskSession.Kind.INPUT_CLEANUP,
                Collections.singletonList(identity),true,-1,0,0,record);
    }

    static long stow(GenericInventoryPort port,InventoryLogisticsAdapter adapter,String player,Endpoint point,String identity,
            long amount,int bagSlot,int bagCount,long bagTotal,java.util.function.Consumer<TransferIntent> record)
            throws ReflectiveOperationException {
        if(bagSlot<0||bagSlot>=36||amount<1||bagCount<amount||bagCount>64||bagTotal<bagCount){
            throw new Blocked("暂存必须指定原背包栈、可动数量和同种物品总量");
        }
        return transfer(port,adapter,player,point,identity,amount,TaskSession.Kind.DEPOSIT,Collections.singletonList(identity),false,
                bagSlot,bagCount,bagTotal,record);
    }

    private static long transfer(GenericInventoryPort port,InventoryLogisticsAdapter adapter,String player,Endpoint point,
            String identity,long amount,TaskSession.Kind kind,List<String> acceptedTargetItems,boolean automatic,
            int stowSlot,int stowCount,long bagTotal,java.util.function.Consumer<TransferIntent> record)throws ReflectiveOperationException {
        if(identity==null||identity.isEmpty()||amount<1){throw new IllegalArgumentException("缺少物品身份或正数需求");}
        boolean temporary=kind==TaskSession.Kind.DEPOSIT;
        boolean cleanup=kind==TaskSession.Kind.INPUT_CLEANUP;
        boolean intoMachine=temporary||kind==TaskSession.Kind.FEED;
        List<Binding> bindings=new ArrayList<>(37);
        for(int i=0;i<36;i++){
            Endpoint slot=Endpoint.player(point.worldKey,point.dimension,player,NearbyInventoryAdapter.BACKPACK,1,i);
            bindings.add(new Binding(0,Role.BACKPACK,slot));
        }
        if(automatic){point=ServerItemAccess.visible(port,point);}
        port.begin();
        Frame machine=port.frame(point);
        if(!DeepStorageSlot.matchesSource(point,machine.raw[point.slot])){
            throw new Blocked("抽屉控制器的实物来源尚未核实，请直接绑定抽屉");
        }
        Value cell=machine.values.get(point.slot);
        boolean visible=false;
        for(int slot:machine.accessible){if(slot==point.slot){visible=true;break;}}
        if(!visible||cell.virtualIdentity!=null){throw new Blocked("当前侧面无法访问指定物品槽");}
        if(cleanup&&(!identity.equals(cell.item)||cell.count!=amount)){throw new Blocked("清理前原输入槽物品或数量已变化");}
        if(!intoMachine&&!identity.equals(cell.item)){return 0;}
        Frame bag=port.frame(bindings.get(0).endpoint);
        List<Stack> before=new ArrayList<>(36);
        List<Integer> reserved=new ArrayList<>(36);
        for(Value v:bag.values){
            before.add(new Stack(v.item,v.count,v.stackLimit,v.slotLimit));
            reserved.add(v.count);
        }
        if(temporary){
            Value selected=bag.values.get(stowSlot);
            long total=0;
            for(Value value:bag.values){if(identity.equals(value.item)){total+=value.count;}}
            if(!identity.equals(selected.item)||selected.count!=stowCount||bagTotal!=total){
                throw new Blocked("暂存前背包槽位或物品总量已变化");
            }
        }
        // 与单人清槽一致，优先选择一次能收下最多旧输入的背包槽。
        int cleanupSlot=-1;
        if(cleanup){
            int best=0;
            for(int i=0;i<36;i++){
                Value held=bag.values.get(i);
                if(held.count>0&&!identity.equals(held.item)){continue;}
                int limit=Math.min(cell.stackLimit,held.slotLimit);
                if(held.count>0){limit=Math.min(limit,held.stackLimit);}
                int available=Math.min(cell.count,limit-held.count);
                if(available>best){cleanupSlot=i;best=available;}
            }
        }
        // 收货先合堆后空格。只释放这次实际待投的数量，其余背包存量保留。
        for(int pass=0;pass<(intoMachine?1:2);pass++){
            for(int i=0;i<36;i++){
                if(temporary&&i!=stowSlot||cleanup&&i!=cleanupSlot){continue;}
                Value held=bag.values.get(i);
                if(pass==0?!identity.equals(held.item):held.item!=null){continue;}
                Value source=intoMachine?held:cell,target=intoMachine?cell:held;
                int limit=Math.min(source.stackLimit,target.slotLimit);
                if(target.count>0){limit=Math.min(limit,target.stackLimit);}
                int count=(int)Math.min(amount,Math.min(source.count,limit-target.count));
                if(temporary&&count!=amount){throw new Blocked("仓储槽不足以容纳本次暂存量");}
                if(count<=0){
                    if(intoMachine){throw new Blocked("已绑定输入槽没有可用空间");}
                    continue;
                }
                Endpoint slot=bindings.get(i).endpoint;
                if(intoMachine){reserved.set(i,held.count-count);}
                List<String> targets=Collections.singletonList(identity);
                String feedItem=null;
                if(intoMachine){
                    String unified=identity;
                    if(acceptedTargetItems!=null&&acceptedTargetItems.size()>1){
                        int expected=cell.count+count;
                        Object copy=port.copy(bag.raw[i],expected,held);
                        Object normalized=GenericInventoryPort.unifyFeedCopy(machine.inventory,copy,copy.getClass());
                        Value preview=port.describe(normalized,machine.limit);
                        if(preview.count!=expected||!port.stableFrames(bag,-1,machine,-1)){
                            throw new Blocked("投料统一预览时数量或物品已改变");
                        }
                        unified=preview.item;
                    }
                    targets=authorized(identity,unified,acceptedTargetItems);
                    // 只合入本机预览得到的相同余量，不能把槽内旧物随本批一起转换。
                    if(cell.item!=null&&!cell.item.equals(unified)){
                        throw new Blocked("已绑定输入槽被其它物品占用");
                    }
                    feedItem=unified;
                }
                if(automatic){point=ServerItemAccess.transfer(port,machine,bag,i,count,intoMachine,feedItem);}
                bindings.add(new Binding(0,temporary?Role.DEPOSIT:intoMachine||cleanup?Role.INPUT:Role.SOURCE,point));
                TaskConfiguration scope=new TaskConfiguration(point.worldKey,0,bindings);
                String action=UUID.randomUUID().toString();
                TransferIntent intent=new TransferIntent(action,action,1,action,scope.bindingRevision,action,0,
                        kind,identity,count,
                        intoMachine?slot:point,intoMachine?point:slot,source.count,target.count,
                        source.slotLimit,target.slotLimit,intoMachine?reserved.get(i):0,0,targets);
                // 暂存和单人一致，原仓储槽与原面必须同时可存可取，提交时再次核验。
                if(temporary&&!adapter.temporaryStorageAllowed(intent,scope,before,reserved,action,null)){
                    throw new Blocked("仓储槽不允许在同一面暂存和取回");
                }
                record.accept(intent);
                TransferReceipt receipt=adapter.transfer(intent,scope,before,reserved,action,1,temporary,temporary?null:feedItem);
                return receipt.targetAfter-intent.targetBefore;
            }
        }
        if(intoMachine){throw new Blocked("背包缺少本次投入物");}
        throw new NoSpace();
    }
}
