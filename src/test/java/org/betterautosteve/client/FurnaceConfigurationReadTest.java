package org.betterautosteve.client;

import org.betterautosteve.inventory.FurnaceReader;
import org.betterautosteve.inventory.FurnaceReaderTest;
import org.betterautosteve.inventory.NearbyInventoryAdapter;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.List;
import java.util.Collections;

public final class FurnaceConfigurationReadTest {
    private static int checks;
    private FurnaceConfigurationReadTest() {}
    public static void main(String[] args) throws Exception {
        ConfigurationRead.Request request=request(ConfigurationRead.Kind.FURNACE);
        Reader access=new Reader(); ConfigurationRead.Result result=ConfigurationRead.capture(request,access);
        check(result.request==request&&result.error.isEmpty()&&!result.workbenchValidated&&result.slots.isEmpty(), "炉结果不能伪装箱或台");
        check(access.chest==0&&access.workbench==0&&access.furnace==1, "只派发一次整炉观察");
        check(result.furnace!=null&&((List<?>)result.furnace.toData().get("slots")).size()==3, "三槽含燃料保留，不补27槽");
        check(result.furnace.toData().get("cookTime").equals(97), "纯观察传递实际计时，不推进进度");
        check(Boolean.FALSE.equals(result.furnace.toData().get("executable")), "配置观察不可执行");
        try { result.furnace.toData().put("executable",true); throw new AssertionError("观察可变"); }
        catch(UnsupportedOperationException expected) { checks++; }
        reject(()->new ConfigurationRead.Result(request,"",Collections.emptyList(),false));
        reject(()->new ConfigurationRead.Result(request,"",Collections.emptyList(),true));
        reject(()->new ConfigurationRead.Result(request,"失败",Collections.emptyList(),false,result.furnace));
        reject(()->new ConfigurationRead.Result(request(ConfigurationRead.Kind.CHEST),"",Collections.emptyList(),false,result.furnace));
        reject(()->new ConfigurationRead.Result(request(ConfigurationRead.Kind.WORKBENCH),"",Collections.emptyList(),true,result.furnace));
        reject(()->new ConfigurationRead.Result(request(ConfigurationRead.Kind.CHEST),"",Collections.emptyList(),true));
        reject(()->new ConfigurationRead.Result(request(ConfigurationRead.Kind.WORKBENCH),"",Collections.emptyList(),false));
        reject(()->request(null));
        reject(()->ConfigurationRead.capture(null,new Reader()));
        reject(()->ConfigurationRead.capture(request,null));
        FurnaceReader.Observation other=FurnaceReaderTest.configurationObservation(Endpoint.block("world",0,2,2,3,FurnaceReader.ADAPTER,1,0,-1));
        reject(()->new ConfigurationRead.Result(request,"",Collections.emptyList(),false,other));
        Reader missing=new Reader(); missing.missing=true;reject(()->ConfigurationRead.capture(request,missing));
        Reader broken=new Reader(); broken.broken=true;
        try { ConfigurationRead.capture(request,broken);throw new AssertionError("异常观察不能伪装成功"); }
        catch(ReflectiveOperationException expected) { checks++; }
        check(broken.furnace==1&&broken.chest==0&&broken.workbench==0,"失败不重试或改读其他类型");
        Reader chest=new Reader();ConfigurationRead.Result chestResult=ConfigurationRead.capture(request(ConfigurationRead.Kind.CHEST),chest);
        check(chest.chest==1&&chest.workbench==0&&chest.furnace==0&&chestResult.furnace==null,"旧单箱路径独立");
        Reader bench=new Reader();ConfigurationRead.Result benchResult=ConfigurationRead.capture(request(ConfigurationRead.Kind.WORKBENCH),bench);
        check(bench.workbench==1&&bench.chest==0&&bench.furnace==0&&benchResult.workbenchValidated&&benchResult.furnace==null,"旧工作台路径独立");
        for(ConfigurationRead.Kind kind:ConfigurationRead.Kind.values()) {
            ConfigurationRead.Result failed=ConfigurationRead.Result.failed(request(kind),"失败原因");
            check(failed.furnace==null&&failed.slots.isEmpty()&&!failed.workbenchValidated,"任意类型失败无可用观察");
        }
        System.out.println("FurnaceConfigurationReadTest: " + checks + " checks passed");
    }
    private static ConfigurationRead.Request request(ConfigurationRead.Kind kind) {
        if(kind==ConfigurationRead.Kind.FLUID_SOURCE_DISCOVERY){
            return new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001",
                    "snapshot",0,1,2,3,7,Collections.singleton("5:water:null"));
        }
        return new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,2,3,7,kind,kind==ConfigurationRead.Kind.FLUID?0:-1);
    }
    private static final class Reader implements ConfigurationRead.Access {
        int chest,workbench,furnace;boolean missing,broken;
        private void endpoint(Endpoint endpoint,String adapter) {
            check(endpoint.slot==0&&endpoint.side==-1&&adapter.equals(endpoint.adapter)&&endpoint.adapterVersion==1,"只读句柄独立于动作侧面");
            check(endpoint.worldKey.equals("world")&&endpoint.dimension==0&&endpoint.x==1&&endpoint.y==2&&endpoint.z==3,"不更改请求的物理身份");
        }
        @Override public List<NearbyInventoryAdapter.Observation> chest(Endpoint endpoint) {
            chest++;endpoint(endpoint,NearbyInventoryAdapter.CHEST);return Collections.emptyList();
        }
        @Override public void workbench(Endpoint endpoint) {workbench++;endpoint(endpoint,"minecraft-workbench");}
        @Override public FurnaceReader.Observation furnace(Endpoint endpoint)throws Exception {
            furnace++;endpoint(endpoint,FurnaceReader.ADAPTER);if(broken){throw new ReflectiveOperationException("读取故障");}
            return missing?null:FurnaceReaderTest.configurationObservation(endpoint);
        }
    }
    private interface Action {void run()throws Exception;}
    private static void reject(Action action)throws Exception {
        try {action.run();throw new AssertionError("不匹配的配置读取应拒绝");}catch(IllegalArgumentException expected){checks++;}
    }
    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}checks++;}
}
