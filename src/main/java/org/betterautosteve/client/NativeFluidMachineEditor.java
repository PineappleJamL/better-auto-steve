package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 按配方流体编辑可寻址的机器访问面；Forge 的储罐观察序号只能用于读。 */
public final class NativeFluidMachineEditor {
    private final ExecutionPlan.Node node;
    private final List<String> inputs;
    private final Set<String> selected=new LinkedHashSet<String>();
    private boolean output;
    private final Map<String,Integer> inputSides=new LinkedHashMap<String,Integer>();
    private int outputSide=-1;
    private boolean inputAll,outputAll;
    private String notice="选择当前配方流体；接口访问面自动确定";
    public NativeFluidMachineEditor(ExecutionPlan.Node node,Collection<String> configuredInputs,boolean configuredOutput){
        if(node==null||configuredInputs==null||!node.fluidInputsMbPerRun.keySet().containsAll(configuredInputs)
                ||configuredOutput&&node.outputKind!=ExecutionPlan.OutputKind.FLUID_MB){throw new IllegalArgumentException("流体选择越出当前配方");}
        this.node=node;inputs=Collections.unmodifiableList(new ArrayList<String>(node.fluidInputsMbPerRun.keySet()));
        selected.addAll(configuredInputs);output=configuredOutput;
    }
    NativeFluidMachineEditor(ExecutionPlan.Node node,Map<String,Integer> configuredInputs,Integer configuredOutput){
        this(node,node.fluidInputsMbPerRun.keySet(),node.outputKind==ExecutionPlan.OutputKind.FLUID_MB);
        for(Map.Entry<String,Integer> entry:configuredInputs.entrySet()){
            selectSide(entry.getKey(),false,entry.getValue());
        }
        if(configuredOutput!=null){selectSide(outputIdentity(),true,configuredOutput);}
        notice="";
    }
    public boolean all(boolean forOutput){return forOutput?outputAll:inputAll;}
    public void toggleMode(boolean forOutput){
        if(forOutput){outputAll=!outputAll;}
        else{inputAll=!inputAll;}
        notice="";
    }
    public int side(String identity,boolean forOutput){
        requireIdentity(identity,forOutput);
        if(all(forOutput)){return -1;}
        return forOutput?outputSide:inputSides.getOrDefault(identity,-1);
    }
    public void selectSide(String identity,boolean forOutput,int side){
        requireIdentity(identity,forOutput);
        if(side< -1||side>5||all(forOutput)){throw new IllegalArgumentException("请在指定接口模式选择有效访问面");}
        if(forOutput){outputSide=side;}
        else if(side<0){inputSides.remove(identity);}
        else{inputSides.put(identity,side);}
        notice="";
    }
    public List<String> inputs(){return inputs;}
    public Set<String> selectedInputs(){return Collections.unmodifiableSet(new LinkedHashSet<String>(selected));}
    public boolean inputEnabled(String identity){requireInput(identity);return selected.contains(identity);}
    public long inputMb(String identity){requireInput(identity);return node.fluidInputsMbPerRun.get(identity);}
    public void toggleInput(String identity){requireInput(identity);if(!selected.remove(identity)){selected.add(identity);}notice="已更新流体输入选择；完成后一起保存";}
    public boolean hasOutput(){return node.outputKind==ExecutionPlan.OutputKind.FLUID_MB;}
    public String outputIdentity(){return hasOutput()?node.output:null;}
    public long outputMb(){return hasOutput()?node.outputPerRun:0;}
    public boolean outputEnabled(){return output;}
    public void toggleOutput(){if(!hasOutput()){throw new IllegalStateException("当前配方没有流体产物");}output=!output;notice="已更新流体输出选择；完成后一起保存";}
    public boolean validate(){
        if(!selected.containsAll(inputs)){notice="请配置当前配方的全部流体输入";return false;}
        if(hasOutput()&&!output){notice="请配置当前配方的流体输出";return false;}
        // 只有点击完成才把未选侧面的指定模式转换成自动读取。
        if(inputSides.isEmpty()){inputAll=true;}
        if(outputSide<0){outputAll=true;}
        notice="";return true;
    }
    public String notice(){return notice;}
    private void requireIdentity(String identity,boolean forOutput){
        if(!forOutput){requireInput(identity);}
        else if(identity==null||!identity.equals(outputIdentity())){throw new IllegalArgumentException("不是当前配方流体产物");}
    }
    private void requireInput(String identity){if(!inputs.contains(identity)){throw new IllegalArgumentException("不是当前配方流体材料");}}
}
