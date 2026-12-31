package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 每次仅派发一个目标，区分普通服务端物流和需要原生窗口的特殊操作。 */
final class RemoteOp {
    enum Kind { BAG, READ, TAKE, FEED, COLLECT, FLUID_TAKE, FLUID_FEED, FLUID_COLLECT, CIRCUIT, CRAFT, INSTALL, RETURN, STOW, FLUID_CLEAR, ITEM_CLEAR, MERGE, BORROW }
    final Kind kind;
    final boolean automaticItemSide;
    final Endpoint item;
    final GenericFluidPort.Address fluid;
    final String identity;
    final long amount;
    final WorkbenchSelection recipe;
    final List<String> acceptedTargetItems;
    Map<String,Long> reservedItems=Collections.emptyMap();
    RemoteCraft craft;
    int installed;
    List<Stack> catalystBefore;
    String carrierFrom,carrierTo;
    boolean inputCleanup,nativeCleanup;
    // 0 是普通搬运。清理只使用原输入罐容量，负号表示同机有输出、必须核实物理分罐。
    int cleanupCapacity,expectedInputAmount;
    boolean separateInput,verifyDisplaced,boundOutput,outputCleanup;
    int outputCapacity;
    org.betterautosteve.network.RemoteProtocol.CarrierNeed borrow;
    int bagSlot=-1,bagCount;
    long bagTotal;
    // 沿用原端点作本地动作记录，服务端仅能操作本人背包。
    static RemoteOp merge(RemoteOp cause){
        if(!cause.write()||cause.kind==Kind.MERGE){throw new IllegalArgumentException("缺少需要腾位的原动作");}
        return new RemoteOp(Kind.MERGE,cause.item,cause.fluid,org.betterautosteve.network.RemoteProtocol.MERGE_EMPTY,1,null);
    }
    static RemoteOp stow(Endpoint store,String identity,int slot,int count,long total){
        return stow(store,identity,slot,count,total,count);
    }
    static RemoteOp stow(Endpoint store,String identity,int slot,int count,long total,int amount){
        if(slot<0||slot>=36||amount<1||amount>count||count>64||total<count||total>2304){
            throw new IllegalArgumentException("暂存原槽数量、同种总量或本次份额无效");
        }
        RemoteOp op=new RemoteOp(Kind.STOW,store,null,identity,amount,null,Collections.emptyList(),
                Collections.emptyList(),Collections.singletonList(identity),false);
        op.bagSlot=slot;op.bagCount=count;op.bagTotal=total;
        return op;
    }
    final List<Integer> readSlots,catalystSlots;

    RemoteOp(Kind kind,Endpoint item,GenericFluidPort.Address fluid,String identity,long amount,WorkbenchSelection recipe){
        this(kind,item,fluid,identity,amount,recipe,kind==Kind.READ&&item!=null?
                Collections.singletonList(item.slot):Collections.emptyList(),Collections.emptyList());
    }
    RemoteOp(Map<Integer,Endpoint> group){this(group,Collections.emptySet());}
    RemoteOp(Map<Integer,Endpoint> group,java.util.Set<String> catalysts){this(group,catalysts,false);}
    RemoteOp(Map<Integer,Endpoint> group,java.util.Set<String> catalysts,boolean machine){
        this(Kind.READ,group.values().iterator().next(),null,null,0,null,
                Collections.unmodifiableList(new ArrayList<>(group.keySet())),catalysts(group,catalysts),Collections.emptyList(),machine);
    }
    static RemoteOp take(Endpoint at,String id,long amount,boolean machine){
        return new RemoteOp(Kind.TAKE,at,null,id,amount,null,Collections.emptyList(),Collections.emptyList(),
                Collections.emptyList(),machine);
    }
    private static List<Integer> catalysts(Map<Integer,Endpoint> group,java.util.Set<String> catalysts){
        List<Integer> slots=new ArrayList<>();
        for(Endpoint e:group.values()){if(catalysts.contains(e.stockSlotId())){slots.add(e.slot);}}
        return Collections.unmodifiableList(slots);
    }
    private RemoteOp(Kind kind,Endpoint item,GenericFluidPort.Address fluid,String identity,long amount,
            WorkbenchSelection recipe,List<Integer> readSlots,List<Integer> catalystSlots){
        this(kind,item,fluid,identity,amount,recipe,readSlots,catalystSlots,
                kind==Kind.FEED?Collections.singletonList(identity):Collections.emptyList());
    }
    RemoteOp(Endpoint item,String identity,long amount,List<String> accepted){
        this(Kind.FEED,item,null,identity,amount,null,Collections.emptyList(),Collections.emptyList(),
                Collections.unmodifiableList(new ArrayList<>(accepted)));
    }
    RemoteOp withAmount(long remaining){
        RemoteOp next=new RemoteOp(kind,item,fluid,identity,remaining,recipe,readSlots,catalystSlots,acceptedTargetItems,automaticItemSide);
        next.outputCapacity=outputCapacity;next.outputCleanup=outputCleanup;next.borrow=borrow;
        next.cleanupCapacity=cleanupCapacity;next.inputCleanup=inputCleanup;next.nativeCleanup=nativeCleanup;
        if(kind==Kind.INSTALL){next.installed=Math.toIntExact(installed+amount-remaining);}
        return next;
    }
    private RemoteOp(Kind kind,Endpoint item,GenericFluidPort.Address fluid,String identity,long amount,
            WorkbenchSelection recipe,List<Integer> readSlots,List<Integer> catalystSlots,List<String> acceptedTargetItems){
        this(kind,item,fluid,identity,amount,recipe,readSlots,catalystSlots,acceptedTargetItems,kind==Kind.FEED||kind==Kind.ITEM_CLEAR||kind==Kind.COLLECT);
    }
    private RemoteOp(Kind kind,Endpoint item,GenericFluidPort.Address fluid,String identity,long amount,
            WorkbenchSelection recipe,List<Integer> readSlots,List<Integer> catalystSlots,List<String> acceptedTargetItems,
            boolean machine){
        this.automaticItemSide=machine&&item!=null&&item.side>=0&&item.doubleChestAxis==0;
        this.acceptedTargetItems=acceptedTargetItems;
        this.readSlots=readSlots;this.catalystSlots=catalystSlots;
        if(kind==null||((item==null?0:1)+(fluid==null?0:1)!=(kind==Kind.BAG?0:1))){
            throw new IllegalArgumentException("联机操作缺少唯一目标");
        }
        this.kind=kind;this.item=item;this.fluid=fluid;this.identity=identity;this.amount=amount;this.recipe=recipe;
    }
    boolean serverMove(){
        switch(kind){
            case MERGE:case ITEM_CLEAR:case FLUID_CLEAR:case STOW:case TAKE:case FEED:case COLLECT:case FLUID_TAKE:case FLUID_FEED:case FLUID_COLLECT:return true;
            default:return false;
        }
    }
    boolean deposit(){return kind==Kind.STOW||kind==Kind.FEED||kind==Kind.FLUID_FEED;}
    boolean write(){return kind!=Kind.BAG&&kind!=Kind.READ;}
    int x(){return item!=null?item.x:fluid.x;}
    int y(){return item!=null?item.y:fluid.y;}
    int z(){return item!=null?item.z:fluid.z;}
    int dimension(){return item!=null?item.dimension:fluid.dimension;}

    static final class Result {
        final List<Stack> bag;
        final Map<Integer,Stack> slots;
        final Map<String,Long> fluids;
        final Map<String,GenericFluidTransfer.Contents> contents;
        final GenericFluidPort.Tank tank;
        final List<String> grid;
        final long moved;
        final String unavailable;
        final boolean noSpace;
        org.betterautosteve.network.RemoteProtocol.CarrierNeed need;
        List<Stack> exchangeBefore;
        boolean borrowRejected;
        final java.util.Set<String> emptyCarriers=new java.util.HashSet<>();
        final int keepSlot;
        static Result noSpace(List<Stack> bag,Map<String,GenericFluidTransfer.Contents> contents){
            return noSpace(bag,contents,-1);
        }
        static Result noSpace(List<Stack> bag,Map<String,GenericFluidTransfer.Contents> contents,int keepSlot){
            if(bag.size()!=36||keepSlot< -1||keepSlot>=36||keepSlot>=0&&bag.get(keepSlot).count==0){
                throw new IllegalStateException("缺空间回执没有完整主背包或保留载体");
            }
            return new Result(bag,Collections.emptyMap(),Collections.emptyMap(),contents,0,null,null,Collections.emptyList(),true,keepSlot);
        }
        Result(List<Stack> bag,Map<Integer,Stack> slots,Map<String,Long> fluids,
                Map<String,GenericFluidTransfer.Contents> contents,long moved,String unavailable){
            this(bag,slots,fluids,contents,moved,unavailable,null);
        }
        Result(List<Stack> bag,Map<Integer,Stack> slots,Map<String,Long> fluids,
                Map<String,GenericFluidTransfer.Contents> contents,long moved,String unavailable,GenericFluidPort.Tank tank){
            this(bag,slots,fluids,contents,moved,unavailable,tank,Collections.emptyList());
        }
        Result(List<Stack> bag,Map<Integer,Stack> slots,Map<String,Long> fluids,
                Map<String,GenericFluidTransfer.Contents> contents,long moved,String unavailable,GenericFluidPort.Tank tank,
                List<String> grid){
            this(bag,slots,fluids,contents,moved,unavailable,tank,grid,false,-1);
        }
        private Result(List<Stack> bag,Map<Integer,Stack> slots,Map<String,Long> fluids,
                Map<String,GenericFluidTransfer.Contents> contents,long moved,String unavailable,GenericFluidPort.Tank tank,
                List<String> grid,boolean noSpace,int keepSlot){
            this.keepSlot=keepSlot;
            this.noSpace=noSpace;
            this.grid=Collections.unmodifiableList(new ArrayList<>(grid));
            this.tank=tank;
            this.bag=Collections.unmodifiableList(new ArrayList<>(bag));
            this.slots=Collections.unmodifiableMap(new LinkedHashMap<>(slots));
            this.fluids=Collections.unmodifiableMap(new LinkedHashMap<>(fluids));
            this.contents=Collections.unmodifiableMap(new LinkedHashMap<>(contents));
            if(moved<0||unavailable!=null&&moved!=0){throw new IllegalArgumentException("联机回执数量不符");}
            this.moved=moved;this.unavailable=unavailable;
        }
    }
}
