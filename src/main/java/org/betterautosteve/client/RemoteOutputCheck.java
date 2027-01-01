package org.betterautosteve.client;

import java.util.Collections;
import java.util.Map;
import java.util.HashMap;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.RemoteOp.Kind;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.task.SerialRecipePlan.Batch;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** 持有本批机器许可后，逐一复核已绑定的输出位置。清理回执不计本批产量，也不能推进投料。 */
final class RemoteOutputCheck {
    private final Job job;
    private final Batch batch;
    private final RemoteScheduleStock stock;
    private ChainStock reserved;
    private final Map<String,Long> demand;
    private final Map<String,Long> own=new HashMap<>();
    private int node,port;
    private RemoteOp pending;
    private String previous;
    private long remaining;

    RemoteOutputCheck(Job job,Batch batch,RemoteScheduleStock stock,Map<String,Long> demand){
        this.job=job;this.batch=batch;this.stock=stock;this.demand=demand;
    }
    void reserve(ChainStock ledger){reserved=ledger.unclaimed()?null:ledger;}

    RemoteOp next(){
        if(pending!=null){return pending;}
        while(node<batch.nodes.size()){
            Node n=batch.nodes.get(node);
            int items=n.kind.collection()?n.collection.itemSlots.size():n.kind==SerialRoute.Kind.ITEM_OUTPUT?1:0;
            if(port<items){
                Endpoint at=n.kind.collection()?n.collection.itemSlots.get(port):n.item;
                pending=new RemoteOp(Collections.singletonMap(at.slot,at),Collections.emptySet(),true);
            }else if(n.kind==SerialRoute.Kind.FLUID_OUTPUT&&port==0){
                pending=read(n.fluid,n.identity);
            }else if(n.kind.collection()&&port-items<n.collection.fluidPorts.size()){
                for(SerialRoute.Resource r:n.collection.resources){
                    if(r.fluid){pending=read(n.collection.fluidPorts.get(port-items),r.identity);break;}
                }
            }
            if(pending!=null){pending.outputCleanup=true;return pending.forNode(n.id);}
            node++;port=0;
        }
        return null;
    }
    private static RemoteOp read(Address at,String identity){
        RemoteOp request=new RemoteOp(Kind.READ,null,at,identity,0,null);
        request.boundOutput=true;
        return request;
    }
    boolean accept(RemoteOp op,RemoteOp.Result result){
        if(!op.outputCleanup){return false;}
        if(op!=pending){throw new IllegalStateException("清理回执与本批输出端口不符");}
        if(result.unavailable!=null){throw new IllegalStateException(RemoteScheduleStock.where(op)+" "+result.unavailable);}
        pending=null;
        if(op.write()){
            if(result.moved<=0||result.moved>op.amount){throw new IllegalStateException("投料前输出清理未确认，已停止投料");}
            previous=op.identity;
            remaining-=result.moved;
            return true;
        }
        Node n=batch.nodes.get(node);
        SerialRecipeConfiguration.Group group=job.route.recipes.group(batch.recipeNodeId);
        if(op.item!=null){
            Stack seen=result.slots.get(op.item.slot);
            if(seen==null){throw new IllegalStateException("未核实授权输出槽");}
            String prefix="item:"+op.item.physicalSlotId()+":";
            group.capacities.forEach((key,saved)->{
                if(!key.startsWith(prefix)){return;}
                String identity=key.substring(prefix.length());
                SerialRecipeCapacity.requireItem(saved,op.item,identity,seen.slotLimit,
                        identity.equals(seen.item)?seen.stackLimit:(int)saved.stackLimit);
            });
            unchanged(seen.item,seen.count);
            String slot=op.item.stockSlotId();
            long held=reserved==null||seen.count==0?0:reserved.carried.heldItem(slot,seen.item);
            if(RecipeOutputSources.clearBeforeFeed(job.plan,job.route,n,seen.item,seen.count,seen.stackLimit,seen.slotLimit,
                    Math.max(0L,seen.count-held))){
                if(held>seen.count||reserved!=null&&(reserved.carried.hasLiquidClaim(slot,seen.item)
                        ||reserved.carried.hasLiquidClaim("item:"+seen.item,seen.item))){
                    throw new IllegalStateException("输出槽实物不足或其中液体已预留，保留原物");
                }
                pending=new RemoteOp(Kind.COLLECT,op.item,null,seen.item,seen.count,null);
            }
        }else{
            Tank seen=result.tank;
            if(seen==null||seen.capacityMb<=0){throw new IllegalStateException("未核实绑定的实体输出罐");}
            Capacity saved=group.capacities.get(SerialRecipeConfiguration.fluidKey(op.fluid,op.identity));
            if(saved==null||!saved.fluid||saved.tankCapacity!=seen.capacityMb){
                throw new IllegalStateException("绑定输出罐容量已改变，保留原液");
            }
            unchanged(seen.identity,seen.amountMb);
            long available=seen.amountMb;
            if(reserved!=null&&available>0){
                available=reserved.availableTank(ChainStock.inputKey(op.fluid,seen.identity,false),available);
                if(stock.hasPhysicalFluid(op.fluid,seen.identity)){
                    long total=stock.storedFluids().getOrDefault(seen.identity,0L);
                    long held=reserved.carried.heldFluid("tank:"+seen.identity);
                    if(held>0){
                        // 只有所有其它来源合计仍不够时，本批才确定要取这格的液体。首轮额度按身份冻结，
                        // 之后仅随仓储余量递减，不按新罐或分次装桶再次增加。原位输入罐的预留始终不释放。
                        long known=stock.at(op.fluid).getOrDefault(seen.identity,0L);
                        if(known==seen.amountMb&&demand.containsKey(seen.identity)&&!own.containsKey(seen.identity)){
                            long all=stock.fluids(stock.items(),false,job).getOrDefault(seen.identity,0L);
                            own.put(seen.identity,Math.max(0L,demand.get(seen.identity)-(all-known)));
                        }
                        long protectedAmount=Math.max(0L,held-own.getOrDefault(seen.identity,0L));
                        available=Math.min(available,Math.max(0L,total-protectedAmount));
                    }
                }
            }
            long amount=RecipeOutputSources.oldFluidAmount(n,seen,true,available);
            if(amount<0){throw new IllegalStateException("输出罐中的其他流体仍有预留份额，已保留原液");}
            if(amount>0){
                pending=new RemoteOp(Kind.FLUID_COLLECT,null,op.fluid,seen.identity,amount,null);
                pending.outputCapacity=seen.capacityMb;
            }
        }
        if(pending==null){previous=null;port++;}
        else{pending.outputCleanup=true;pending.forNode(n.id);}
        return true;
    }
    private void unchanged(String identity,long count){
        if(previous!=null&&count>0&&(!previous.equals(identity)||count>remaining)){
            throw new IllegalStateException("清理期间输出内容已变化，已停止投料");
        }
        remaining=count;
    }
}
