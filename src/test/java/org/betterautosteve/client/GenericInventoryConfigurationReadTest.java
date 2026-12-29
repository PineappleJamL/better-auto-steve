package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime;

public final class GenericInventoryConfigurationReadTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        ConfigurationRead.Kind kind;
        try{kind=ConfigurationRead.Kind.valueOf("INVENTORY");}
        catch(IllegalArgumentException absent){throw new AssertionError("正规通用库存必须能进入配置读取，不受27槽箱限制",absent);}
        ConfigurationRead.Request request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,3,0,kind,2);
        final List<TaskRuntime.Slot> slots=new ArrayList<TaskRuntime.Slot>();
        for(int i=0;i<72;i++){slots.add(new TaskRuntime.Slot(Endpoint.inventory("world",0,1,4,3,72,i,2),null,0,4096,64));}
        ConfigurationRead.Access reader=new ConfigurationRead.Access(){
            public List<org.betterautosteve.inventory.NearbyInventoryAdapter.Observation> chest(Endpoint e){throw new AssertionError("不能降级成27槽箱");}
            public void workbench(Endpoint e){throw new AssertionError("不能冒充台");}
            public org.betterautosteve.inventory.FurnaceReader.Observation furnace(Endpoint e){throw new AssertionError("不能冒充炉");}
            public ConfigurationRead.InventoryLayout inventory(Endpoint e){check(e.side==2&&e.slot==0&&"inventory-api".equals(e.adapter),"完整当前侧面及正规端点");return new ConfigurationRead.InventoryLayout(slots,Collections.singletonList(71));}
        };
        ConfigurationRead.Result result=ConfigurationRead.capture(request,reader);
        check(result.inventorySlots.size()==72&&result.inventorySlots.get(71).endpoint.slot==71,"返回完整动态布局");
        slots.clear();check(result.inventorySlots.size()==72,"冻结列表不受回调引用污染");
        try{result.inventorySlots.clear();throw new AssertionError("必须不可变");}catch(UnsupportedOperationException expected){checks++;}
        check(ConfigurationRead.Result.failed(request,"失败").inventorySlots.isEmpty(),"失败不带布局");
        System.out.println("GenericInventoryConfigurationReadTest: "+checks+" checks");
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
