package org.betterautosteve.client;

import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import java.util.ArrayList;
import java.util.List;

/** 所有子项只修改不可变草稿，确认子项不等于保存节点。 */
final class SerialCollectionEditor {
    private SerialCollectionEditor() { }
    static SerialRoute.Node resource(SerialRoute.Node node,int index,SerialRoute.Resource value){
        List<SerialRoute.Resource> rows=new ArrayList<>(node.collection.resources);
        if(index<0){rows.add(value);}else if(value==null){rows.remove(index);}else{rows.set(index,value);}
        return SerialRoute.Node.collection(node.id,new SerialRoute.CollectionOutput(rows,node.collection.itemSlots,node.collection.fluidPorts));
    }
    static SerialRoute.Node position(SerialRoute.Node node,Endpoint item,Address fluid){
        List<Endpoint> items=new ArrayList<>(node.collection.itemSlots);List<Address> fluids=new ArrayList<>(node.collection.fluidPorts);
        if(fluid!=null&&node.collection.resources.stream().noneMatch(row->row.fluid)){throw new IllegalArgumentException("请先选择流体资源");}
        if(item!=null){items.add(item);}if(fluid!=null){fluids.add(fluid);}
        return SerialRoute.Node.collection(node.id,new SerialRoute.CollectionOutput(node.collection.resources,items,fluids));
    }
    private static int positionIndex(SerialRoute.Node node,Endpoint item,Address fluid){
        if((item==null)==(fluid==null)){throw new IllegalArgumentException("请选择一个物品槽或流体端口");}
        if(item!=null){
            String id=item.physicalSlotId();
            List<Endpoint> items=node.collection.itemSlots;
            for(int i=0;i<items.size();i++){if(id.equals(items.get(i).physicalSlotId())){return i;}}
        }else{
            List<Address> ports=node.collection.fluidPorts;
            for(int i=0;i<ports.size();i++){
                Address at=ports.get(i);
                if(at.dimension==fluid.dimension&&at.x==fluid.x&&at.y==fluid.y&&at.z==fluid.z
                        &&at.side==fluid.side&&at.worldKey.equals(fluid.worldKey)){return i;}
            }
        }
        return -1;
    }
    static boolean containsPosition(SerialRoute.Node node,Endpoint item,Address fluid){
        return positionIndex(node,item,fluid)>=0;
    }
    static SerialRoute.Node togglePosition(SerialRoute.Node node,Endpoint item,Address fluid){
        int index=positionIndex(node,item,fluid);
        if(index>=0){return removePosition(node,fluid!=null,index);}
        if(node.collection.itemSlots.size()+node.collection.fluidPorts.size()>=64){
            throw new IllegalArgumentException("最多绑定 64 个位置，请先移除一个位置");
        }
        return position(node,item,fluid);
    }
    static SerialRoute.Node removePosition(SerialRoute.Node node,boolean fluid,int index){
        List<Endpoint> items=new ArrayList<>(node.collection.itemSlots);List<Address> fluids=new ArrayList<>(node.collection.fluidPorts);
        if(fluid){fluids.remove(index);}else{items.remove(index);}
        return SerialRoute.Node.collection(node.id,new SerialRoute.CollectionOutput(node.collection.resources,items,fluids));
    }
    static boolean same(SerialRoute.CollectionOutput a,SerialRoute.CollectionOutput b){
        if(a==null||b==null){return a==b;}
        if(a.resources.size()!=b.resources.size()||a.itemSlots.size()!=b.itemSlots.size()||a.fluidPorts.size()!=b.fluidPorts.size()){return false;}
        for(int i=0;i<a.resources.size();i++){
            SerialRoute.Resource x=a.resources.get(i),y=b.resources.get(i);
            if(x.fluid!=y.fluid||!x.identity.equals(y.identity)||x.amount!=y.amount){return false;}
        }
        for(int i=0;i<a.itemSlots.size();i++){if(!a.itemSlots.get(i).toData().equals(b.itemSlots.get(i).toData())){return false;}}
        for(int i=0;i<a.fluidPorts.size();i++){if(!a.fluidPorts.get(i).toData().equals(b.fluidPorts.get(i).toData())){return false;}}
        return true;
    }
}
