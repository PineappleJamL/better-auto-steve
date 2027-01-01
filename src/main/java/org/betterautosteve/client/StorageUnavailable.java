package org.betterautosteve.client;

import org.betterautosteve.inventory.InvalidStorageException;
import org.betterautosteve.inventory.GenericInventoryPort.InaccessibleStockSideException;
import org.betterautosteve.inventory.InventoryLogisticsAdapter.ProjectedSourceException;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** 仅识别只读阶段可确定为本地站点的问题。未知异常、权限变化、预算和玩家接管一律交回原路径。 */
final class StorageUnavailable {
    private StorageUnavailable(){}

    /** 只在遇到未知读数时构造影响关系。成品可能已存在时，生产该成品所需的原料数量也未确定。 */
    static final class Impact {
        final Set<String> problems=new LinkedHashSet<>();
        final Set<String> skippedStores=new LinkedHashSet<>();
        void skippedStore(String reason){skippedStores.add(reason);}
        private final Set<String> unknown=new LinkedHashSet<>();
        private boolean all,expanded;
        void store(String reason){
            // 任意物品仓既可能存放材料、成品，也可能存放装液容器。
            problems.add(reason);all=true;
        }
        void output(String reason,Collection<String> identities){
            problems.add(reason);
            for(String item:identities){unknown.add("i:"+item);}
            expanded=false;
        }
        void fluidStores(Set<String> reasons,ExecutionPlan plan){
            if(reasons.isEmpty()){return;}
            problems.addAll(reasons);
            for(ExecutionPlan.Step step:plan.treeSteps){
                ExecutionPlan.Node node=step.node;
                node.fluidInputsMbPerRun.keySet().forEach(id->unknown.add("f:"+id));
                if(node.outputKind==ExecutionPlan.OutputKind.FLUID_MB){unknown.add("f:"+node.output);}
                node.outputFluidsMbPerRun.keySet().forEach(id->unknown.add("f:"+id));
            }
            expanded=false;
        }
        void fluid(String reason,String identity){
            problems.add(reason);unknown.add("f:"+identity);expanded=false;
        }
        boolean affects(ExecutionPlan plan,Collection<WorkbenchSelection> benches,String identity,boolean fluid){
            if(all){return true;}
            if(unknown.isEmpty()){return false;}
            if(!expanded){
                Map<String,Set<String>> edges=new HashMap<>();
                for(ExecutionPlan.Step step:plan.treeSteps){
                    ExecutionPlan.Node node=step.node;
                    String product=(node.outputKind==ExecutionPlan.OutputKind.FLUID_MB?"f:":"i:")+node.output;
                    Set<String> inputs=edges.computeIfAbsent(product,key->new LinkedHashSet<>());
                    node.inputsPerRun.keySet().forEach(id->inputs.add("i:"+id));
                    node.catalysts.keySet().forEach(id->inputs.add("i:"+id));
                    node.fluidInputsMbPerRun.keySet().forEach(id->inputs.add("f:"+id));
                    node.verifiedItemAlternatives.forEach((id,values)->link(edges,"i:"+id,"i:",values));
                    node.verifiedCatalystAlternatives.forEach((id,values)->link(edges,"i:"+id,"i:",values));
                    node.verifiedFluidAlternatives.forEach((id,values)->link(edges,"f:"+id,"f:",values));
                    if(node.outputKind==ExecutionPlan.OutputKind.ITEM_COUNT){
                        link(edges,product,"i:",node.verifiedOutputAlternatives);
                    }
                }
                for(WorkbenchSelection bench:benches){
                    for(int i=0;i<bench.grid.size();i++){
                        if(bench.grid.get(i)!=null){link(edges,"i:"+bench.grid.get(i),"i:",bench.candidates.get(i));}
                    }
                }
                Deque<String> queue=new ArrayDeque<>(unknown);
                while(!queue.isEmpty()){
                    Set<String> next=edges.get(queue.removeFirst());
                    if(next!=null){for(String resource:next){if(unknown.add(resource)){queue.addLast(resource);}}}
                }
                expanded=true;
            }
            return unknown.contains((fluid?"f:":"i:")+identity);
        }
        private static void link(Map<String,Set<String>> edges,String identity,String prefix,Collection<String> candidates){
            for(String candidate:candidates){
                String key=prefix+candidate;
                if(!key.equals(identity)){
                    edges.computeIfAbsent(key,unused->new LinkedHashSet<>()).add(identity);
                    edges.computeIfAbsent(identity,unused->new LinkedHashSet<>()).add(key);
                }
            }
        }
    }

    static boolean walking(RuntimeException failure){
        String text=failure.getMessage();
        if(text==null||failure.getCause()!=null){return false;}
        if(text.equals("巡回站点超出有效楼层范围")
                ||text.equals("无共同操作区：没有同时触及全部站点的位置")){return true;}
        String prefix="真实步行停止：";
        if(!text.startsWith(prefix)){return false;}
        int end=text.indexOf("；站点=",prefix.length());
        String reason=text.substring(prefix.length(),end<0?text.length():end);
        String type="java.lang.IllegalStateException: ";
        if(reason.startsWith(type)){reason=reason.substring(type.length());}
        return reason.equals("有界工作区内没有安全通路，部分门需手动打开")
                ||reason.equals("有界工作区内没有安全通路或可用电梯")
                ||reason.equals("当前移动方向缺少安全实体空间")||reason.equals("台阶两格内没有安全移动方向")
                ||reason.equals("反复绕行未找到安全通路")
                ||reason.equals("前方区块尚未加载，导航暂停")||reason.equals("未接近下一站点")
                ||reason.equals("通路已改变或未加载")||reason.equals("到达时站位已改变或未加载")
                ||reason.startsWith("站立目标未加载或不安全 ")
                ||reason.startsWith("真实角色连续")&&reason.endsWith("次新观察未接近下一站点");
    }

    // 只有明确局限于本候选机器、路线或配方的失败，才允许预检尝试其它链接。
    static boolean localPreflight(Exception failure){
        if(failure instanceof ReflectiveOperationException){
            if(reading((ReflectiveOperationException)failure)){return true;}
            if(failure.getClass()!=ReflectiveOperationException.class||failure.getCause()!=null){return false;}
            // 只限站点本身缺少访问条件或催化剂槽布局不符。读取中权限、机器或实物发生变化仍停止整轮。
            String reason=failure.getMessage();
            return "私有GT机器不属于当前玩家".equals(reason)||"请先正常打开该GT机器完成所有权认领".equals(reason)
                    ||"当前玩家无权使用催化剂机器".equals(reason)||"催化剂输入布局与已绑定机器不符".equals(reason)
                    ||"催化剂需要 GT 基础机器的实体输入槽".equals(reason)||"无法确认 GT 基础机器的输入槽".equals(reason)
                    ||"机器使用自定义输入槽".equals(reason)||"催化剂机器输入范围无效".equals(reason);
        }
        if(failure instanceof SerialRecipePlan.BindingFailure){return true;}
        if(!(failure instanceof RuntimeException)||failure.getCause()!=null||failure.getMessage()==null){return false;}
        if(walking((RuntimeException)failure)){return true;}
        String text=failure.getMessage();
        if(failure instanceof IllegalArgumentException){
            return text.startsWith("配方节点 ")||text.equals("NEI 配方依赖循环")
                    ||text.startsWith("配方 ")&&text.endsWith("缺少可执行的原生机器催化剂绑定");
        }
        return failure instanceof IllegalStateException&&(text.startsWith("绑定容量已改变：")
                ||text.equals("已配置输出槽的地址或侧面变化")||text.equals("流体容量核验的端口、身份或输入方向已变化")
                ||text.equals("流体容量核验期间输入节点已变化")||text.equals("不能确认绑定流体端口的具体物理罐容量"));
    }

    // 配方和绑定错误可切换链接，但不能据此跳过当前读取，避免掩盖真实配置问题。
    static boolean localRead(Exception failure){
        if(failure instanceof ReflectiveOperationException){return localPreflight(failure);}
        return failure instanceof RuntimeException&&walking((RuntimeException)failure)
                ||failure instanceof IllegalStateException&&localPreflight(failure);
    }

    static boolean invalid(Exception failure){
        return failure instanceof InvalidStorageException&&failure.getCause()==null;
    }
    static boolean reading(ReflectiveOperationException failure){
        if(invalid(failure)){return true;}
        if(failure instanceof InaccessibleStockSideException||failure instanceof ProjectedSourceException){return true;}
        if(failure.getClass()!=ReflectiveOperationException.class||failure.getCause()!=null){return false;}
        String text=failure.getMessage();
        return "通用库存站点未加载".equals(text)||"站点没有正规IInventory能力".equals(text)
                ||"流体站点未加载".equals(text)||"原版双箱已拆除或连接已改变".equals(text)
                ||"站点没有正规IFluidHandler能力".equals(text)
                ||"原版箱子被遮挡、邻区未加载或双箱连接已改变".equals(text)
                ||"来源仓储的已选槽或访问面已变化".equals(text)
                ||"箱或邻域未加载".equals(text)||"箱类型或形状未适配".equals(text)
                ||"来源仓储内容持续变化，未能完成核对；请在库存稳定后重试".equals(text);
    }
}
