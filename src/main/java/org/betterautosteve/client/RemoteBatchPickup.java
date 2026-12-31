package org.betterautosteve.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.task.RemoteMachineRoute;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 仅按本批冻结的实际用量预取。每次只返回一个仓储动作，下一步以服务器实收后的整包重算。 */
final class RemoteBatchPickup {
    private BatchPickup demand;
    private boolean started;
    void fed(){started=true;}

    RemoteOp next(RemoteOp op,SerialRecipePlan.Batch batch,Iterable<RemoteOp> feed,RemoteScheduleStock stock,
            Map<String,Long> held,RemoteMachineRoute scope){
        if(started||stock.bag.size()!=36||op.kind!=Kind.FEED&&op.kind!=Kind.FLUID_FEED){return null;}
        if(demand==null){
            // 不跨尚未安装的模具或电路去预取，避免提前占用它们需要的背包位置。
            int inputs=0;
            for(RemoteOp step:feed){
                if(step.kind!=Kind.FEED&&step.kind!=Kind.FLUID_FEED){return null;}
                inputs++;
            }
            if(inputs<2){return null;}
            demand=new BatchPickup(batch.nodes,null,node->scope.credits.getOrDefault(node,0));
        }
        Map<String,Long> carried=stock.carried();
        int spare=BatchPickup.spare(stock.bag,demand.items,id->carried.getOrDefault(id,0L));
        if(!BatchPickup.allowItems(op.kind==Kind.FLUID_FEED,spare,demand.itemReserve)){return null;}
        Map<String,Long> needed=new LinkedHashMap<>();
        for(Map.Entry<String,Long> item:demand.items.entrySet()){
            long have=carried.getOrDefault(item.getKey(),0L);
            long missing=item.getValue()-have;
            if(missing>0){needed.put(item.getKey(),missing);}
        }
        if(!needed.isEmpty()){return items(stock,needed,op.kind==Kind.FLUID_FEED?demand.itemReserve:0);}
        if(!demand.groupFluids()||!BatchPickup.allowFluids(stock.bag,demand.fluidReserve)){return null;}

        // 整件原料不能再次当作可排液单元。仍需借空桶或换装的输入交给逐入口执行。
        Map<String,Long> available=new LinkedHashMap<>(carried);
        stock.protectedBag(held).forEach((id,n)->available.compute(id,(key,have)->Math.subtractExact(have,n)));
        Map<String,Long> liquids=stock.fluids(available,true);
        for(Map.Entry<String,Long> fluid:demand.fluids.entrySet()){
            String id=fluid.getKey();
            long missing=fluid.getValue()-liquids.getOrDefault(id,0L);
            if(missing>0){return carrier(stock,held,carried,id,missing,demand.units.get(id));}
        }
        return null;
    }

    // 物品收发仍由原服务端执行。不能把机器输出、模具、被撤销或失去实物证明的槽改作共享仓。
    private static RemoteOp items(RemoteScheduleStock stock,Map<String,Long> needed,int reserve){
        if(needed.size()>16){return null;}
        String first=needed.keySet().iterator().next();
        Map<String,Map<String,Long>> remaining=new LinkedHashMap<>();
        Map<String,Endpoint> starts=new LinkedHashMap<>();
        Endpoint nearest=null,best=null;
        int budget=4096;
        for(Endpoint at:stock.pickupStores()){
            if(--budget<0){return null;}
            if(!stock.pickupStore(at)){continue;}
            Stack stack=stock.at(at);
            if(stack==null||stack.count==0||!needed.containsKey(stack.item)){continue;}
            String group=at.physicalInventoryId();
            if(first.equals(stack.item)){
                starts.putIfAbsent(group,at);
                if(nearest==null||stock.distance(at)<stock.distance(nearest)){nearest=at;}
            }
            if(needed.size()==1){continue;}
            Map<String,Long> left=remaining.computeIfAbsent(group,key->new LinkedHashMap<>(needed));
            left.computeIfPresent(stack.item,(key,n)->n>stack.count?n-stack.count:null);
            if(left.isEmpty()&&(best==null||stock.distance(at)<stock.distance(best))){best=starts.get(group);}
        }
        Endpoint source=best==null?nearest:best;
        if(source==null){return null;}
        Stack stack=stock.at(source);
        long count=Math.min(stack.count,needed.get(first));
        return fits(stock.bag,stack,count,reserve)?RemoteOp.take(source,first,count,false):null;
    }

    // 深仓的一格可能拆成多件不可堆叠载体。先合堆，再排空格，不能动用预留格。
    private static boolean fits(List<Stack> bag,Stack stack,long count,int reserve){
        int free=0;
        for(Stack target:bag){
            if(target.count==0){free++;}
            else{count-=RemoteActions.room(stack,target);}
        }
        for(Stack target:bag){
            if(count<=0||free<=reserve){break;}
            if(target.count==0){count-=RemoteActions.room(stack,target);free--;}
        }
        return count<=0;
    }

    private RemoteOp carrier(RemoteScheduleStock stock,Map<String,Long> held,Map<String,Long> carried,
            String fluid,long missing,long unit){
        Map<String,Long> total=stock.items();
        RemoteOp best=null;
        int budget=4096;
        for(Endpoint at:stock.pickupStores()){
            if(--budget<0){return null;}
            if(!stock.pickupStore(at)){continue;}
            Stack stack=stock.at(at);
            if(stack==null||stack.count==0){continue;}
            Contents liquid=stock.contents.get(stack.item);
            if(liquid==null||!fluid.equals(liquid.identity)){continue;}
            if(!liquid.partial&&(!BatchPickup.fitsUnit(unit,liquid.amountMb)||missing%liquid.amountMb!=0)){continue;}
            long free=total.get(stack.item)-held.getOrDefault(stack.item,0L)-carried.getOrDefault(stack.item,0L);
            if(free<=0){continue;}
            long count=Math.min(free,Math.min(stack.count,1+(missing-1)/liquid.amountMb));
            if(best!=null&&(!best.identity.equals(stack.item)||stock.distance(best.item)<=stock.distance(at))){continue;}
            if(fits(stock.bag,stack,count,demand.fluidReserve)){best=RemoteOp.take(at,stack.item,count,false);}
        }
        return best;
    }
}
