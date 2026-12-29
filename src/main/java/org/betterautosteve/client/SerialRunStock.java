package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.FluidBinding;
import org.betterautosteve.task.TaskConfiguration.Role;
import org.betterautosteve.task.TaskRuntime.Slot;
import org.betterautosteve.task.TransferIntent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/** 只给本轮的盘点排序。历史数量不能作为本次实物、授权、缺料或完成的依据。 */
final class SerialRunStock {
    private static final class Item {
        final String id;
        final long count;
        Item(String id,long count){this.id=id;this.count=count;}
    }
    private final Map<String,Item> items=new HashMap<>();
    private final Map<String,Long> tanks=new HashMap<>();
    Endpoint last;

    void observe(List<Endpoint> group,List<Slot> rows){
        for(Endpoint endpoint:group){items.remove(endpoint.physicalSlotId());}
        for(Slot row:rows){item(row.endpoint,row.item,row.count);}
    }
    private void item(Endpoint endpoint,String id,long count){
        if(endpoint.playerUuid!=null){return;}
        String key=endpoint.physicalSlotId();
        if(count<=0){items.remove(key);}
        else if(items.size()<65536||items.containsKey(key)){items.put(key,new Item(id,count));}
    }
    void tank(GenericFluidPort.Address address,String id,long count){
        String key=address.physicalOwnerId()+"|fluid|"+id+"|side|"+address.side;
        if(count<=0){tanks.remove(key);}
        else if(tanks.size()<16384||tanks.containsKey(key)){tanks.put(key,count);}
    }
    void confirmed(TransferIntent transfer,GenericFluidTransfer.Result fluid){
        if(transfer!=null){
            item(transfer.source,transfer.item,transfer.sourceExpectedAfter);
            item(transfer.target,transfer.item,transfer.targetExpectedAfter);
        }
        if(fluid!=null&&fluid.confirmed){
            long total=0;
            for(GenericFluidPort.Tank row:fluid.tanksAfter){
                if(fluid.request.fluidIdentity.equals(row.identity)){total+=row.amountMb;}
            }
            tank(fluid.request.address,fluid.request.fluidIdentity,total);
        }
    }

    int firstStore(List<List<Endpoint>> sources,int stores,Set<String> goals){
        int preferred=-1;
        long best=0;
        for(int i=0;i<stores;i++){
            for(Endpoint endpoint:sources.get(i)){
                Item item=items.get(endpoint.physicalSlotId());
                if(item!=null&&item.count>best&&goals.contains(item.id)){preferred=i;best=item.count;}
            }
        }
        return preferred;
    }
    // 一个目标可能分散在几个仓库。先核实本轮见过目标的所有仓库，再扩大到剩余仓。
    // 只使用当前仍获授权的组和槽，历史数量既不计入现货，也不能用于推断缺料。
    private void prioritizeKnown(int[] order,int stores,List<List<Endpoint>> sources,Set<String> goals){
        if(stores<3||stores>256||items.isEmpty()||goals.isEmpty()){return;}
        int[] other=new int[stores];
        int next=0,deferred=0;
        for(int i=0;i<stores;i++){
            int group=order[i];
            boolean known=false;
            for(Endpoint point:sources.get(group)){
                Item seen=items.get(point.physicalSlotId());
                if(seen!=null&&goals.contains(seen.id)){known=true;break;}
            }
            if(known){order[next++]=group;}else{other[deferred++]=group;}
        }
        System.arraycopy(other,0,order,next,deferred);
    }

    int firstTank(List<FluidBinding> sources,String goal){
        int preferred=-1;
        long best=0;
        for(int i=0;i<sources.size();i++){
            FluidBinding binding=sources.get(i);
            if(binding.role!=Role.SOURCE||!goal.equals(binding.fluidIdentity)){continue;}
            long amount=tanks.getOrDefault(binding.address.physicalOwnerId()+"|fluid|"+goal+"|side|"+binding.address.side,0L);
            if(amount>best){preferred=i;best=amount;}
        }
        return preferred;
    }
    // 只重排本次读取，不修改绑定、候选顺序或投料路线。相邻输出尽量连续核对。
    static int[] order(int size,int preferred){
        int[] order=new int[size];
        for(int i=0;i<size;i++){order[i]=i>preferred?i:i==0?preferred:i-1;}
        return order;
    }
    void nearbyOutputs(int[] order,int start,List<List<Endpoint>> sources){
        nearby(order,start,order.length,idx->sources.get(idx).get(0),false);
    }

    // 优先位置只影响行走顺序。保留同距时的原顺序，避免同位置多面相互换位。
    void nearby(int[] order,int start,int end,IntFunction<Endpoint> point,boolean keepFirst){
        if(end-start<2||end-start>256||last==null&&!keepFirst){return;}
        Endpoint from=keepFirst?point.apply(order[start++]):last;
        for(int i=start;i<end-1;i++){
            double nearest=Double.POSITIVE_INFINITY;
            int next=i;
            for(int j=i;j<end;j++){
                Endpoint at=point.apply(order[j]);
                double x=(double)at.x-from.x,y=(double)at.y-from.y,z=(double)at.z-from.z;
                double distance=x*x+y*y+z*z;
                if(distance<nearest){nearest=distance;next=j;}
            }
            int chosen=order[next];
            System.arraycopy(order,i,order,i+1,next-i);
            order[i]=chosen;
            from=point.apply(chosen);
        }
    }

    // 只用需要实际走到的仓库排路线。复用项仍由原盘点逐组处理，不把它们当作已走到的位置。
    int stores(int[] order,int stores,List<List<Endpoint>> sources,int preferred,IntPredicate local,Set<String> goals){
        if(stores==0||stores>256){return stores;}
        int[] visits=new int[stores];
        boolean[] cached=new boolean[stores];
        int count=0;
        boolean doubleChest=false;
        for(int i=0;i<stores;i++){
            int group=order[i];
            cached[group]=local.test(group);
            if(!cached[group]){visits[count++]=group;}
            doubleChest|=sources.get(group).get(0).doubleChestAxis!=0;
        }
        nearby(visits,0,count,i->sources.get(i).get(0),count>0&&visits[0]==preferred);
        if(preferred>=0){prioritizeKnown(visits,count,sources,goals);}
        int next=0;
        for(int i=0;i<stores;i++){if(!cached[order[i]]){order[i]=visits[next++];}}
        // 同址输出紧跟本站最后一组仓储。只合并行程，权限仍逐组核验。双箱跨方块映射，保留先仓后输出。
        if(count==0||doubleChest||stores==order.length||order.length>256){return stores;}
        Map<String,Integer> stops=new HashMap<>();
        for(int i=0;i<count;i++){stops.put(sources.get(visits[i]).get(0).physicalInventoryId(),-1);}
        for(int i=0;i<stores;i++){stops.replace(sources.get(order[i]).get(0).physicalInventoryId(),i);}
        int[] original=order.clone();
        Map<Integer,List<Integer>> after=new HashMap<>();
        for(int i=stores;i<order.length;i++){
            int stop=stops.getOrDefault(sources.get(original[i]).get(0).physicalInventoryId(),stores);
            after.computeIfAbsent(stop,k->new java.util.ArrayList<>()).add(original[i]);
        }
        next=0;
        for(int i=0;i<stores;i++){
            order[next++]=original[i];
            if(after.containsKey(i)){for(int output:after.get(i)){order[next++]=output;}}
        }
        int tail=next;
        if(after.containsKey(stores)){for(int output:after.get(stores)){order[next++]=output;}}
        return tail;
    }

    // 仅把已授权、与物品仓同址的取液口插入本次访问。保留每个面的独立读数和原索引。
    static int[] pairTanks(int[] order,int end,int[] fluids,List<List<Endpoint>> sources,
            List<FluidBinding> tanks,IntPredicate unavailable,int preferred){
        if(end==0||fluids.length==0||end>256||fluids.length>256){return null;}
        Map<String,List<Integer>> byBlock=new HashMap<>();
        for(int i=0;i<end;i++){
            int group=order[i];
            Endpoint at=sources.get(group).get(0);
            if(at.doubleChestAxis==0&&!unavailable.test(group)){
                byBlock.put(at.physicalInventoryId(),new java.util.ArrayList<>());
            }
        }
        int[] remaining=new int[fluids.length];
        int count=0;
        boolean firstTank=false;
        for(int index:fluids){
            FluidBinding binding=tanks.get(index);
            GenericFluidPort.Address at=binding.address;
            List<Integer> matched=binding.role==Role.SOURCE?byBlock.get(
                    Endpoint.block(at.worldKey,at.dimension,at.x,at.y,at.z,"fluid-api",1,0,at.side).physicalInventoryId()):null;
            if(index==preferred){firstTank=true;}
            else if(matched==null){remaining[count++]=index;}else{matched.add(index);}
        }
        if(count==fluids.length){return null;}
        int[] through=new int[end+1];
        int next=0;
        // 纯流体目标已知有货时，先去原液源实查。若不够，仍会核全其余仓储和输出。
        if(firstTank){fluids[next++]=preferred;through[0]=next;}
        for(int i=0;i<end;i++){
            List<Integer> matched=byBlock.remove(sources.get(order[i]).get(0).physicalInventoryId());
            if(matched!=null){for(int index:matched){fluids[next++]=index;}}
            through[i+1]=next;
        }
        System.arraycopy(remaining,0,fluids,next,count);
        return through;
    }

    // 剩余的独立物品输出和流体端口按位置混排。
    boolean[] ports(int[] items,int start,int[] fluids,List<List<Endpoint>> sources,List<FluidBinding> tanks,
            boolean preferTank,IntPredicate skipItem,IntPredicate skipTank,IntPredicate goalItem){
        int size=items.length-start+fluids.length;
        if(size>256){nearbyOutputs(items,start,sources);return null;}
        if(size<2||last==null&&!preferTank){return null;}
        Endpoint[] points=new Endpoint[size];
        int count=0;
        for(int i=start;i<items.length;i++){points[count++]=sources.get(items[i]).get(0);}
        for(int index:fluids){
            GenericFluidPort.Address a=tanks.get(index).address;
            points[count++]=Endpoint.block(a.worldKey,a.dimension,a.x,a.y,a.z,"fluid-api",1,0,a.side);
        }
        int split=items.length-start;
        int[] path=order(size,preferTank?split:-1);
        // 不会实际行走的端口先处理，不能把缓存命中的远端当成玩家下一站。
        int local=0;
        for(int i=0;i<size;i++){
            int index=path[i];
            if(index<split?skipItem.test(items[start+index]):skipTank.test(fluids[index-split])){
                System.arraycopy(path,local,path,local+1,i-local);
                path[local++]=index;
            }
        }
        nearby(path,local,size,i->points[i],preferTank&&local<size&&path[local]==split);
        if(!preferTank){groupAisle(path,local,points,i->i>=split||goalItem.test(items[start+i]));}
        int[] originalItems=java.util.Arrays.copyOfRange(items,start,items.length),originalFluids=fluids.clone();
        boolean[] liquid=new boolean[size];
        int item=start,tank=0;
        for(int i=0;i<size;i++){
            int position=path[i];
            if(position<split){items[item++]=originalItems[position];}
            else{liquid[i]=true;fluids[tank++]=originalFluids[position-split];}
        }
        return liquid;
    }

    // 连续三个同高度、相邻的直排端口先靠近中间。普通过道常能同时触及两侧；
    // 遇到墙、楼梯或实际距离不足时，后续端口仍独立发起原来的到站检查。
    private static void groupAisle(int[] path,int start,Endpoint[] points,IntPredicate keep){
        for(int i=start;i+2<path.length;){
            int middle=i+1;
            Endpoint a=points[path[i]];
            while(middle<path.length&&sameBlock(a,points[path[middle]])){middle++;}
            if(middle==path.length){break;}
            // 首站可能直接满足目标，或含需要优先取用的流体。不能为拼行程让它后移。
            boolean fixed=false;
            for(int j=i;j<middle;j++){if(keep.test(path[j])){fixed=true;break;}}
            if(fixed){i=middle;continue;}
            Endpoint b=points[path[middle]];
            int end=middle+1;
            while(end<path.length&&sameBlock(b,points[path[end]])){end++;}
            if(end==path.length){break;}
            Endpoint c=points[path[end]];
            long x=(long)b.x-a.x,z=(long)b.z-a.z;
            if(a.y!=b.y||b.y!=c.y||Math.abs(x)+Math.abs(z)!=1||c.x-b.x!=x||c.z-b.z!=z
                    ||a.doubleChestAxis!=0||b.doubleChestAxis!=0||c.doubleChestAxis!=0){i=middle;continue;}
            int[] first=java.util.Arrays.copyOfRange(path,i,middle);
            System.arraycopy(path,middle,path,i,end-middle);
            System.arraycopy(first,0,path,i+end-middle,first.length);
            i=end+1;
            while(i<path.length&&sameBlock(c,points[path[i]])){i++;}
        }
    }
    private static boolean sameBlock(Endpoint a,Endpoint b){return a.x==b.x&&a.y==b.y&&a.z==b.z;}
}
