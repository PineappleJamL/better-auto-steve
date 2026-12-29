package org.betterautosteve.client;

import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.GtSteamFurnaceInventory;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class GtConfigurationReadTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Reader reader=new Reader();ConfigurationRead.Request request=request(ConfigurationRead.Kind.GT_STEAM_FURNACE);
        ConfigurationRead.Result result=ConfigurationRead.capture(request,reader);
        check(reader.gt==1&&reader.others==0&&result.furnace==null&&result.slots.isEmpty()&&!result.workbenchValidated,"GT单独派发完整库存不冒充原炉");
        check(result.gtInventory!=null&&((List<?>)result.gtInventory.get("slots")).size()==8,"完整八槽保留");
        reader.data.put("kind","mutated");reader.items.clear();check("gt-steam-furnace-inventory-observation".equals(result.gtInventory.get("kind"))
                &&((List<?>)result.gtInventory.get("slots")).size()==8,"结果深度冻结不传可变回调引用");
        try{result.gtInventory.clear();throw new AssertionError("应不可变");}catch(UnsupportedOperationException expected){checks++;}
        for(int mode=0;mode<11;mode++){
            Reader broken=new Reader();broken.mode=mode+1;
            reject(()->ConfigurationRead.capture(request,broken));check(broken.gt==1&&broken.others==0,"失败不改读或重发 "+mode);
        }
        for(ConfigurationRead.Kind kind:ConfigurationRead.Kind.values()){
            ConfigurationRead.Result failed=ConfigurationRead.Result.failed(request(kind),"失败");
            check(failed.gtInventory==null&&failed.furnace==null&&failed.slots.isEmpty(),"失败不能携带站点权限 "+kind);
            if(kind!=ConfigurationRead.Kind.GT_STEAM_FURNACE){reject(()->new ConfigurationRead.Result(request(kind),"",Collections.emptyList(),false,null,data(request)));}
        }
        reject(()->new ConfigurationRead.Result(request,"故障",Collections.emptyList(),false,null,data(request)));
        System.out.println("GtConfigurationReadTest: "+checks+" checks passed");
    }
    private static ConfigurationRead.Request request(ConfigurationRead.Kind kind){
        if(kind==ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY){
            return new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                    "snapshot",0,1,2,3,0,Collections.singleton("5:water:null"));
        }
        return new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,2,3,0,kind,kind==ConfigurationRead.Kind.FLUID?0:-1);
    }
    private static Map<String,Object> data(ConfigurationRead.Request request){
        Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("kind","gt-steam-furnace-inventory-observation");result.put("executable",false);
        result.put("station",Endpoint.block(request.worldKey,0,1,2,3,GtSteamFurnaceInventory.ADAPTER,1,0,-1).toData());
        List<Object> items=new ArrayList<Object>();for(int i=0;i<8;i++){Map<String,Object> item=new LinkedHashMap<String,Object>();item.put("slot",i);item.put("identity",null);item.put("count",0);item.put("slotLimit",64);item.put("stackLimit",64);items.add(item);}result.put("slots",items);return result;
    }
    private static final class Reader implements ConfigurationRead.Access {
        int gt,others,mode;Map<String,Object> data;List<?> items;
        public List<NearbyInventoryAdapter.Observation> chest(Endpoint endpoint){others++;throw new AssertionError("不能读箱");}
        public void workbench(Endpoint endpoint){others++;throw new AssertionError("不能读台");}
        public FurnaceReader.Observation furnace(Endpoint endpoint){others++;throw new AssertionError("不能读原炉");}
        public Map<String,Object> gtFurnace(Endpoint endpoint){
            gt++;check(endpoint.adapter.equals(GtSteamFurnaceInventory.ADAPTER)&&endpoint.slot==0&&endpoint.side==-1,"只读整机锚");
            data=data(request(ConfigurationRead.Kind.GT_STEAM_FURNACE));items=(List<?>)data.get("slots");
            if(mode==1){return null;}if(mode==2){data.put("kind","furnace-observation");}if(mode==3){data.put("executable",true);}
            if(mode==4){data.put("station",Endpoint.block("world",0,2,2,3,GtSteamFurnaceInventory.ADAPTER,1,0,-1).toData());}
            if(mode==5){data.put("slots",Collections.emptyList());}if(mode==6){data.put("slots",new Object());}
            if(mode==7){data.put("extra",true);}if(mode==8){data.put("station",Endpoint.block("world",0,1,2,3,FurnaceReader.ADAPTER,1,0,-1).toData());}
            if(mode==9){Map<String,Object> wrong=new LinkedHashMap<String,Object>();wrong.put("slot",36);List<Object> replaced=new ArrayList<Object>(items);replaced.set(7,wrong);data.put("slots",replaced);}
            if(mode==10){Map<String,Object> cycle=new LinkedHashMap<String,Object>();cycle.put("cycle",cycle);data.put("slots",cycle);}
            if(mode==11){data.put("station",null);}return data;
        }
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("错误纯观察应拒绝");}catch(IllegalArgumentException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
