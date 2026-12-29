package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
public final class GenericInventoryHostAnchorTest {
    public static void main(String[] args){
        for(int slot:new int[]{0,53,71}){
            Endpoint selected=Endpoint.inventory("world",0,1,4,3,72,slot,2),anchor=TaskRuntimeHost.inventoryAnchor(selected);
            if(anchor.slot!=0||anchor.inventorySlots!=72||anchor.side!=2||!anchor.physicalInventoryId().equals(selected.physicalInventoryId())){
                throw new AssertionError("稀疏角色槽只归一读取锚点，不改当前布局与访问面");
            }
        }
        boolean rejected=false;try{TaskRuntimeHost.inventoryAnchor(Endpoint.block("world",0,1,4,3,"inventory-api",1,0,2));}
        catch(IllegalArgumentException expected){rejected=true;}
        if(!rejected){throw new AssertionError("无布局发现端点不授批量扫描执行权");}
        System.out.println("GenericInventoryHostAnchorTest: 4 checks");
    }
}
