package org.betterautosteve.network;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.network.RemoteProtocol.Port;
import org.betterautosteve.network.RemoteProtocol.Row;
import org.betterautosteve.network.RemoteProtocol.Snapshot;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction;
import org.betterautosteve.task.WorkbenchTransaction.Intent;
import org.betterautosteve.task.WorkbenchTransaction.Receipt;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import static org.betterautosteve.network.RemoteProtocol.*;

/** 一次请求只做一份原生合成。客户端只提交冻结的材料身份、结果和固定返还，服务端定位实物并核对。 */
public final class ServerCraft implements IMessage {
    public long session,id;
    private Port port;
    private String recipe,output;
    private int count;
    private final List<String> grid=new ArrayList<>(9);
    private final Map<String,Long> required=new LinkedHashMap<>();
    private boolean attempted;
    private List<Stack> initialBag;
    private WorkbenchAdapter.ResultMismatchException mismatch;

    public ServerCraft(){}
    public ServerCraft(Endpoint at,String recipe,List<String> grid,String output,long count,Map<String,Long> required){
        port=Port.item(at);this.recipe=recipe;this.grid.addAll(grid);this.output=output;
        this.count=Math.toIntExact(count);this.required.putAll(required);
        station();
    }
    @Override public void toBytes(ByteBuf b){
        b.writeLong(session).writeLong(id);port.write(b);
        writeText(b,recipe);writeText(b,output);b.writeInt(count);
        for(String material:grid){writeNullable(b,material);}
        b.writeByte(required.size());
        required.forEach((item,amount)->{writeText(b,item);b.writeLong(amount);});
    }
    @Override public void fromBytes(ByteBuf b){
        session=b.readLong();id=b.readLong();port=Port.read(b);
        recipe=readText(b);output=readText(b);count=b.readInt();
        for(int i=0;i<9;i++){grid.add(nullableText(b));}
        int n=b.readUnsignedByte();
        if(n>9){throw new IllegalArgumentException("工作台返还项目过多");}
        for(int i=0;i<n;i++){
            if(required.put(readText(b),b.readLong())!=null){throw new IllegalArgumentException("工作台返还项目重复");}
        }
    }
    private Endpoint station(){
        if(!WorkbenchAdapter.WORKBENCH.equals(port.adapter)||port.adapterVersion!=1||port.slot!=0
                ||port.side!=-1||port.axis!=0||port.inventorySlots!=0||port.y<0||port.y>255
                ||Math.abs((long)port.x)>29999984||Math.abs((long)port.z)>29999984
                ||recipe.isEmpty()||output.isEmpty()||count<1||count>64||grid.size()!=9
                ||grid.contains("")||grid.stream().allMatch(java.util.Objects::isNull)
                ||required.size()>9||required.containsKey("")||required.values().stream().anyMatch(n->n<1||n>576)){
            throw new IllegalArgumentException("工作台、配方或加工数量无效");
        }
        return Endpoint.block(port.worldKey,port.dimension,port.x,port.y,port.z,port.adapter,1,0,-1);
    }
    public interface Permission {boolean allowed(Port point,Object tile)throws Exception;}
    private Snapshot reply(int status,String reason){
        Snapshot result=new Snapshot();result.session=session;result.requestId=id;result.status=status;result.reason=reason;
        return result;
    }
    public Snapshot handle(Object player,Object world,Permission permission){
        try{
            Endpoint at=station();
            if(id<=0||field(player,"worldObj","field_70170_p")!=world
                    ||Boolean.TRUE.equals(field(player,"isDead","field_70128_L"))){
                return reply(4,"工作台会话或玩家状态已变化");
            }
            WorkbenchAdapter adapter=new WorkbenchAdapter(player,at.worldKey);
            Path file=ServerMoveJournal.file(Paths.get("config","gtnhwalking","server-moves"),
                    (UUID)field(player,"entityUniqueID","field_96093_i"));
            Receipt receipt;
            try{receipt=execute(adapter,permission,file);}
            catch(WorkbenchAdapter.BackpackFullException|WorkbenchAdapter.ResultMismatchException rejected){
                if(attempted){throw rejected;}
                List<Row> rows=new ArrayList<>(36);
                TransferObservation.readBag(player,port,rows);
                return rejection(rejected,rows);
            }
            Snapshot result=reply(1,"");
            TransferObservation.readBag(player,port,result.rows);
            verifyBag(receipt.after,result.rows);
            return fits(result)?result:reply(0,"合成回执超过协议容量，禁止重发");
        }catch(Exception|LinkageError failure){
            if(attempted){return reply(0,"工作台操作已尝试，请核对九宫格和背包，禁止重发");}
            String reason=failure.getMessage();
            return reply(4,reason==null?"无法核实工作台或配方":reason.substring(0,Math.min(180,reason.length())));
        }
    }
    Snapshot rejection(ReflectiveOperationException rejected,List<Row> rows){
        if(attempted||initialBag==null){throw new IllegalStateException("工作台已尝试操作或缺少实物基线");}
        if(rejected==null||rejected!=mismatch&&!(rejected instanceof WorkbenchAdapter.BackpackFullException)){
            throw new IllegalStateException("工作台没有可重排的原生预演回执");
        }
        verifyBag(initialBag,rows);
        Snapshot result=reply(rejected==mismatch?CRAFT_MISMATCH:NO_SPACE,rejected.getMessage());
        result.rows.addAll(rows);
        return fits(result)?result:reply(4,"工作台背包回执超过协议容量");
    }
    static void verifyBag(List<Stack> expected,List<Row> actual){
        if(actual.size()!=36){throw new IllegalStateException("加工背包槽数不符");}
        for(int i=0;i<36;i++){
            Row row=actual.get(i);
            if(row.slot!=i||!expected.get(i).sameValue(new Stack(row.item,row.count,row.stackLimit,row.slotLimit))){
                throw new IllegalStateException("加工回执核验期间背包发生变化");
            }
        }
    }
    private void record(Path file,String state,Map<String,Object> details)throws IOException {
        Map<String,Object> row=new LinkedHashMap<>();
        row.put("state",state);row.put("session",session);row.put("requestId",id);row.put("craft",details);
        ServerMoveJournal.append(file,row);
    }
    private Intent intent(Endpoint at,List<Stack> bag,List<Stack> returns){
        List<Integer> reserved=Collections.nCopies(36,0);
        List<Integer> sources=WorkbenchTransaction.selectGrid(grid,null,bag,reserved);
        for(int i=0;i<9;i++){
            if(grid.get(i)!=null&&sources.get(i)<0){throw new IllegalStateException("背包缺少合成第 "+(i+1)+" 格已分配的材料");}
        }
        String episode="remote-"+session;
        return new Intent(episode,episode,1,"craft-"+id,0,episode,0,0,at,recipe,sources,bag,reserved,output,count,grid,returns);
    }
    private void verifyReturns(List<Stack> returns){
        for(Map.Entry<String,Long> entry:required.entrySet()){
            if(WorkbenchTransaction.guaranteedReturn(returns,entry.getKey())<entry.getValue()){
                throw new IllegalStateException("合成固定返还物数量不足");
            }
        }
    }
    private List<Stack> preview(WorkbenchAdapter adapter,Intent plan,WorkbenchAdapter.GridReturn cleanup)throws ReflectiveOperationException {
        try{return adapter.preflight(plan,cleanup);}
        catch(WorkbenchAdapter.ResultMismatchException rejected){
            // 仅接受本次真实预览返回的错配。合成站退料后出现的任何失败都不能再次派发。
            if(!attempted){mismatch=rejected;}
            throw rejected;
        }
    }
    Receipt execute(WorkbenchAdapter adapter,Permission permission,Path file)throws Exception {
        if(attempted||initialBag!=null||id<=0){throw new IllegalStateException("工作台请求不可重复执行");}
        Endpoint at=station();
        Object origin=adapter.validatedStation(at);
        if(!permission.allowed(port,origin)||adapter.validatedStation(at)!=origin){
            throw new IllegalStateException("工作台权限或方块已变化");
        }
        List<Stack> bag=adapter.stationBackpack(at);
        initialBag=bag;
        // 先确认本批材料已经在背包中，不能靠退回合成站中的原物凑够本轮材料。
        Intent plan=intent(at,bag,Collections.emptyList());
        WorkbenchAdapter.GridReturn cleanup=adapter.planGridReturn(at,bag);
        if(cleanup!=null){
            // 退料后才发现格位不足时本请求已经写入，不能再请求自动腾位。先联合预演。
            verifyReturns(preview(adapter,plan,cleanup));
            if(!permission.allowed(port,origin)||adapter.validatedStation(at)!=origin){
                throw new IllegalStateException("退料前合成站权限或方块已变化");
            }
            record(file,"GRID_INTENT",cleanup.request());
            attempted=true;
            record(file,"GRID_CONFIRMED",adapter.returnGrid(cleanup));
            bag=adapter.stationBackpack(at);
            plan=intent(at,bag,Collections.emptyList());
        }
        List<Stack> returns=preview(adapter,plan,null);
        verifyReturns(returns);
        Intent actual=intent(at,bag,returns);
        if(!permission.allowed(port,origin)||adapter.validatedStation(at)!=origin){
            throw new IllegalStateException("合成前工作台权限或方块已变化");
        }
        record(file,"CRAFT_INTENT",actual.toData());
        attempted=true;
        Receipt receipt=adapter.craftCurrent(actual,actual.episode,1);
        record(file,"CRAFT_CONFIRMED",receipt.toData());
        return receipt;
    }
}
