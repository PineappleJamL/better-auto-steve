package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.client.ConfigurationRead.Result;
import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericInventoryPort;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.inventory.WorkbenchAdapter;
import org.betterautosteve.task.RemoteMachineRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;

/** 只传单人能力检查的三项结果和失败原因，不传真实库存或端口快照。 */
final class RemoteCapabilityRead {
    private static final String[] KINDS={"inventory","fluid","workbench"};
    private static final int MAX_REASON=256;
    private RemoteCapabilityRead(){}

    static void write(ByteBuf out,Object player,Request request)throws Exception {
        capture(out,request,new ConfigurationRead.Access(){
            @Override public ConfigurationRead.InventoryLayout inventory(Endpoint endpoint)throws Exception {
                GenericInventoryPort.Layout layout=new GenericInventoryPort(player,request.worldKey).capture(endpoint);
                return new ConfigurationRead.InventoryLayout(layout.slots,layout.accessible);
            }
            @Override public GenericFluidPort.Observation fluid(GenericFluidPort.Address address)throws Exception {
                return new GenericFluidPort(player,request.worldKey).capture(address);
            }
            @Override public void workbench(Endpoint endpoint)throws Exception {
                new WorkbenchAdapter(player,request.worldKey).validate(endpoint);
            }
            @Override public List<NearbyInventoryAdapter.Observation> chest(Endpoint endpoint){throw new UnsupportedOperationException();}
            @Override public FurnaceReader.Observation furnace(Endpoint endpoint){throw new UnsupportedOperationException();}
        });
    }

    static void capture(ByteBuf out,Request request,ConfigurationRead.Access access)throws Exception {
        check(request);
        Result result=ConfigurationRead.capture(request,access);
        int mask=0;
        for(int i=0;i<KINDS.length;i++){if(result.capabilities.contains(KINDS[i])){mask|=1<<i;}}
        out.writeByte(mask);
        for(String name:KINDS){
            if(result.capabilities.contains(name)){continue;}
            String reason=result.capabilityReasons.get(name);
            if(reason.length()>MAX_REASON){
                reason=reason.substring(0,Character.isHighSurrogate(reason.charAt(MAX_REASON-1))?MAX_REASON-1:MAX_REASON);
            }
            RemoteMachineRoute.text(out,reason);
        }
    }

    static Result read(ByteBuf in,Request request){
        check(request);
        int mask=in.readUnsignedByte();
        if(mask>=1<<KINDS.length||request.side<0&&(mask&2)!=0){throw new IllegalArgumentException("联机能力标记无效");}
        List<String> supported=new ArrayList<>();
        Map<String,String> reasons=new LinkedHashMap<>();
        for(int i=0;i<KINDS.length;i++){
            if((mask&(1<<i))!=0){supported.add(KINDS[i]);continue;}
            if(in.getUnsignedShort(in.readerIndex())>MAX_REASON*3){throw new IllegalArgumentException("联机能力原因过长");}
            String reason=RemoteMachineRoute.text(in);
            if(reason.length()>MAX_REASON){throw new IllegalArgumentException("联机能力原因过长");}
            reasons.put(KINDS[i],reason);
        }
        return Result.capabilities(request,supported,reasons);
    }

    private static void check(Request request){
        if(request==null||request.kind!=ConfigurationRead.Kind.CAPABILITIES){throw new IllegalArgumentException("仅允许读取配置能力");}
    }
}
