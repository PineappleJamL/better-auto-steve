package org.betterautosteve.network;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.RemoteGtCarrier;
import org.betterautosteve.inventory.ServerFluidTransfer;
import org.betterautosteve.inventory.ServerItemTransfer;
import org.betterautosteve.inventory.ServerStockReader;
import org.betterautosteve.network.RemoteProtocol.FluidRow;
import org.betterautosteve.network.RemoteProtocol.Move;
import org.betterautosteve.network.RemoteProtocol.Moved;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.network.RemoteProtocol.Row;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import static org.betterautosteve.network.RemoteProtocol.field;

/** 写入后的同刻实物观察。仅读取玩家主背包和已授权的取出端口，投料不获取机器输入库存。 */
final class TransferObservation {
    private TransferObservation(){}

    interface Source {
        List<Stack> bag()throws Exception;
        Contents contents(int index)throws Exception;
        Stack item(Endpoint at,Map<String,Contents> contents)throws Exception;
        Stack input(Endpoint at)throws Exception;
        List<Tank> fluids(Address at)throws Exception;
    }

    static void capture(Object player,Move request,Moved reply)throws Exception {
        try{
            capture(request,reply,live(player,request.target.port,request.target.automaticItemSide));
        }catch(ServerItemTransfer.Blocked|ServerFluidTransfer.Blocked changed){
            // 转移已经执行。终读失败不能降级成明确未写入，更不能据此重试其他仓位。
            throw new IllegalStateException("搬运后无法核实端口，结果待确认",changed);
        }
    }
    static void readBag(Object player,Port port,List<Row> result)throws Exception {
        Source source=live(player,port,false);
        List<Stack> before=source.bag();
        List<Row> rows=bagRows(source,before,new LinkedHashMap<>());
        verifyBag(source,before);
        result.addAll(rows);
    }
    private static Source live(Object player,Port p,boolean automatic)throws Exception {
        Endpoint bag=Endpoint.player(p.worldKey,p.dimension,field(player,"entityUniqueID","field_96093_i").toString(),
                NearbyInventoryAdapter.BACKPACK,1,0);
        GenericInventoryPort inventory=new GenericInventoryPort(player,p.worldKey);
        RemoteGtCarrier carriers=new RemoteGtCarrier();
        return new Source(){
            @Override public List<Stack> bag()throws Exception {return inventory.readPlayer(bag);}
            @Override public Contents contents(int index)throws Exception {
                // readPlayer 已验证 Backhand 的第 37 格是副手，不访问其内容。
                Object owner=field(player,"inventory","field_71071_by");
                Object[] raw=(Object[])field(owner,"mainInventory","field_70462_a");
                return carriers.contents(raw[index]);
            }
            @Override public Stack item(Endpoint at,Map<String,Contents> contents)throws Exception {
                if(automatic){return ServerStockReader.machine(player,at,Collections.singletonList(at.slot),contents,true,false).get(at.slot);}
                return ServerStockReader.items(player,at,Collections.singletonList(at.slot),contents,true).get(at.slot);
            }
            @Override public Stack input(Endpoint at)throws Exception {
                return ServerStockReader.cleanedInput(inventory,at);
            }
            @Override public List<Tank> fluids(Address at)throws Exception {
                return ServerStockReader.fluids(player,at,null,true);
            }
        };
    }

    static void capture(Move request,Moved reply,Source source)throws Exception {
        if(!request.valid()||request.permit==0||reply.state.session!=request.target.session
                ||reply.state.requestId!=request.target.requestId||reply.moved<0||reply.moved>request.amount
                ||!reply.bag.isEmpty()||!reply.state.rows.isEmpty()||!reply.state.fluids.isEmpty()){
            throw new IllegalArgumentException("搬运回执与本次提交不符");
        }
        List<Stack> before=source.bag();
        Map<String,Contents> contents=new LinkedHashMap<>();
        List<Row> bag=bagRows(source,before,contents);
        Port p=request.target.port;
        Row item=null;
        List<FluidRow> fluids=new ArrayList<>();
        if(request.cleanupCapacity==0&&(!request.deposit||request.bagSlot>=0)){
            if(request.inputCleanup){
                // 请求量是清理前原槽的整份实物，允许因背包容量仅取回一部分。
                Stack stack=source.input(p.endpoint());
                if(stack.count!=request.amount-reply.moved||stack.count>0&&!request.identity.equals(stack.item)){
                    throw new IllegalStateException("清理后原输入槽的实物与回执不符");
                }
                item=row(p.slot,stack,null);
            }else if(request.target.kind==0){
                Map<String,Contents> remaining=new LinkedHashMap<>();
                Stack stack=source.item(p.endpoint(),remaining);
                Contents liquid=remaining.get(stack.item);
                if(liquid!=null){liquid.record(contents,stack.item);}
                item=row(p.slot,stack,liquid);
            }else{
                List<Tank> tanks=source.fluids(p.address());
                if(tanks.size()>256){throw new IllegalStateException("液罐数量超过协议上限");}
                for(Tank tank:tanks){fluids.add(new FluidRow(tank.identity,tank.amountMb,tank.capacityMb));}
            }
        }
        verifyBag(source,before);
        reply.bag.addAll(bag);
        if(item!=null){reply.state.rows.add(item);}
        reply.state.fluids.addAll(fluids);
    }

    private static List<Row> bagRows(Source source,List<Stack> before,Map<String,Contents> contents)throws Exception {
        if(before.size()!=36){throw new IllegalStateException("主背包槽数不符");}
        List<Row> bag=new ArrayList<>(36);
        for(int i=0;i<36;i++){
            Stack stack=before.get(i);
            Contents liquid=stack.count==0?null:source.contents(i);
            if(liquid!=null){liquid.record(contents,stack.item);}
            bag.add(row(i,stack,liquid));
        }
        return bag;
    }
    private static void verifyBag(Source source,List<Stack> before)throws Exception {
        // 原生载体探测和库存权限回调都可能改变物品。全部通过后才发布完整回执。
        List<Stack> after=source.bag();
        if(after.size()!=36){throw new IllegalStateException("主背包布局已改变");}
        for(int i=0;i<36;i++){
            if(!before.get(i).sameValue(after.get(i))){throw new IllegalStateException("搬运回执核对期间背包已改变");}
        }
    }
    private static Row row(int index,Stack stack,Contents liquid){
        Row row=new Row(index,stack.item,stack.count,stack.stackLimit,stack.slotLimit);
        row.contents=liquid;
        return row;
    }
}
