package org.betterautosteve.client;

import org.betterautosteve.task.MachineInputConfiguration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 只编辑已核物理槽与材料，单份需求取自当前配方。 */
final class NativeMachineEditor {
    private MachineInputConfiguration input;
    private final Set<Integer> outputs=new TreeSet<Integer>(),allowedInput,allowedOutput;
    private final List<String> materials;
    private int selected=-1;
    private boolean outputMode,automaticSides;
    private Map<Integer,List<Integer>> sideSlots=Collections.emptyMap();
    private int inputSide=-1,outputSide=-1;
    private String outputIdentity;
    private SlotSelectionRange outputRange;
    private String notice="点击原生输入槽选材料；切换输出检测可标记产物槽";
    NativeMachineEditor(MachineInputConfiguration initial,Set<Integer> outputs,List<Integer> inputs,List<Integer> detected) {
        input=initial.recipeAmounts();this.outputs.addAll(outputs);allowedInput=new HashSet<Integer>(inputs);allowedOutput=new HashSet<Integer>(detected);
        if(!allowedInput.containsAll(initial.materials.keySet())||!allowedOutput.containsAll(outputs)){throw new IllegalArgumentException("旧配置槽位不属于当前原生布局");}
        materials=new ArrayList<String>(initial.node.inputsPerRun.keySet());
        outputIdentity=initial.node.output;
        outputRange=outputs.isEmpty()?null:SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,new ArrayList<Integer>(outputs));
    }
    MachineInputConfiguration input(){return input;}
    Set<Integer> outputs(){
        Set<Integer> effective=new TreeSet<Integer>();
        if(outputRange==null){return Collections.unmodifiableSet(effective);}
        if(outputRange.mode==SlotSelectionRange.Mode.ALL||outputRange.mode==SlotSelectionRange.Mode.SPECIFIED&&outputRange.selected.isEmpty()){
            effective.addAll(allowedOutput);effective.removeAll(input.materials.keySet());
        }else{effective.addAll(outputRange.selected);}
        return Collections.unmodifiableSet(effective);
    }
    String outputIdentity(){return outputIdentity;}
    SlotSelectionRange outputRange(){return outputRange;}
    void outputSelection(String identity,SlotSelectionRange range){
        if(identity==null||identity.isEmpty()||identity.length()>65536||range!=null&&!allowedOutput.containsAll(range.selected)){
            throw new IllegalArgumentException("输出检测身份或范围无效");
        }
        if(range!=null){for(Integer slot:range.selected){if(input.materials.containsKey(slot)){throw new IllegalArgumentException("输出检测不能覆盖已配输入槽");}}}
        outputIdentity=identity;outputRange=range;outputs.clear();if(range!=null){outputs.addAll(range.selected);}
    }
    void selectOutputIdentity(String identity){outputSelection(identity,outputRange);notice="已选择检测物品；不会改变配方产物与目标";}
    void toggleOutputRange(){
        outputSelection(outputIdentity,outputRange==null?SlotSelectionRange.all():outputRange.toggleMode());
        notice=outputRange.mode==SlotSelectionRange.Mode.ALL?"使用全部可提取产物位置；输入槽除外":"点击原生产物槽指定范围，留空后完成则使用全部";
    }
    void finishSlotRanges(int certifiedInputSlot){
        if(certifiedInputSlot>=0&&allowedInput.contains(certifiedInputSlot)&&!outputs.contains(certifiedInputSlot)
                &&input.materials.isEmpty()&&materials.size()==1){
            // 只有全部可用槽经核验能唯一对应单一材料时，才把自动范围落为具体投料槽。
            input=input.assign(certifiedInputSlot,materials.get(0));
        }
        if(outputRange!=null&&outputRange.mode==SlotSelectionRange.Mode.SPECIFIED&&outputRange.selected.isEmpty()){
            outputSelection(outputIdentity,SlotSelectionRange.all());
        }
    }
    int selected(){return selected;}
    boolean outputMode(){return outputMode;}
    String notice(){return notice;}
    int inputSide(){return inputSide;}
    int outputSide(){return outputSide;}
    void accessSides(Map<Integer,List<Integer>> slots,int inputFace,int outputFace){
        if(!slots.containsKey(inputFace)||!slots.containsKey(outputFace)
                ||!slots.get(inputFace).containsAll(input.materials.keySet())||!slots.get(outputFace).containsAll(outputs)){
            throw new IllegalArgumentException("原配置的访问面或物理槽已变化，请重新选择");
        }
        sideSlots=slots;inputSide=inputFace;outputSide=outputFace;automaticSides=false;
        allowedInput.clear();allowedInput.addAll(slots.get(inputFace));
        allowedOutput.clear();allowedOutput.addAll(slots.get(outputFace));
    }
    /** 自动模式保留各物理槽的全部候选面；真正搬运前按实际物品核插取权限。 */
    void automaticAccessSides(Map<Integer,List<Integer>> slots,int inputFace,int outputFace){
        Set<Integer> union=new TreeSet<Integer>();for(List<Integer> side:slots.values()){union.addAll(side);}
        if(!slots.containsKey(inputFace)||!slots.containsKey(outputFace)||!union.containsAll(input.materials.keySet())||!union.containsAll(outputs)){
            throw new IllegalArgumentException("原配置物理槽已无正规访问面");
        }
        sideSlots=slots;inputSide=inputFace;outputSide=outputFace;automaticSides=true;
        allowedInput.clear();allowedInput.addAll(union);allowedOutput.clear();allowedOutput.addAll(union);
    }
    List<String> materials(){return Collections.unmodifiableList(materials);}
    String unassignedMaterial(){return input.materials.isEmpty()&&materials.size()==1?materials.get(0):null;}
    boolean fallbackInputCandidate(int physical){return allowedInput.contains(physical)&&!outputs.contains(physical);}
    List<Integer> fallbackInputSides(int physical){
        if(!automaticSides){return Collections.singletonList(inputSide);}
        List<Integer> sides=new ArrayList<Integer>();
        for(Map.Entry<Integer,List<Integer>> side:sideSlots.entrySet()){
            if(side.getValue().contains(physical)){sides.add(side.getKey());}
        }
        return sides;
    }
    List<Integer> sides(){List<Integer> sides=new ArrayList<Integer>(sideSlots.keySet());Collections.sort(sides);return Collections.unmodifiableList(sides);}
    boolean multipleSides(){return sideSlots.size()>1;}
    boolean sideAvailable(int side){return sideSlots.containsKey(side)&&sideSlots.get(side).containsAll(outputMode?outputs:input.materials.keySet());}
    boolean selectSide(int side){
        if(!sideAvailable(side)){notice="此访问面不包含已标记的槽；请先清除冲突槽标记";return false;}
        accessSides(sideSlots,outputMode?inputSide:side,outputMode?side:outputSide);
        selected=-1;notice="已选择"+sideLabel();return true;
    }
    String sideLabel(){
        int side=outputMode?outputSide:inputSide;
        String[] names={"底面","顶面","北面","南面","西面","东面"};
        return (outputMode?"输出面：":"输入面：")+(side<0?"库存接口":names[side]);
    }
    void nextSide(){
        if(!multipleSides()){return;}
        List<Integer> sides=sides();int current=outputMode?outputSide:inputSide,start=sides.indexOf(current);
        for(int offset=1;offset<sides.size();offset++){int next=sides.get((start+offset)%sides.size());if(sideAvailable(next)){selectSide(next);return;}}
        notice="其余访问面不包含已标记的槽，请先取消对应标记";
    }
    void outputMode(boolean value){outputMode=value;selected=-1;notice=value?"点击原生产物槽切换输出检测标记":"点击原生输入槽选择材料";}
    void slot(int physical) {
        if(outputMode){
            if(input.materials.containsKey(physical)){notice="该槽已配置为输入，请先清除输入标记";return;}
            if(allowedOutput.contains(physical)){
                if(outputRange!=null&&outputRange.mode==SlotSelectionRange.Mode.ALL){notice="全部模式无需选槽；切到指定槽位后选择";return;}
                if(!outputs.remove(physical)){outputs.add(physical);}
                outputRange=SlotSelectionRange.of(SlotSelectionRange.Mode.SPECIFIED,new ArrayList<Integer>(outputs));
                notice="已更新输出检测标记";
            }
            else{notice="该槽不在当前输出面";}
            return;
        }
        if(outputs.contains(physical)){notice="该槽已配置为输出，请先清除输出标记";return;}
        if(!allowedInput.contains(physical)){selected=-1;notice="此槽不是当前认证的配方输入槽";return;}
        selected=physical;
        notice=input.materials.containsKey(physical)?"输入槽已标记，按配方自动分配":"请选择此输入槽的材料";
    }
    boolean selectMaterial(String material) {
        if(selected<0||!materials.contains(material)){notice="先点输入槽，再选择当前配方的材料";return false;}
        input=input.assign(selected,material);
        notice="已选择当前配方材料";
        return true;
    }
    void nextMaterial() {
        if(selected<0||materials.isEmpty()){return;}
        String current=input.materials.get(selected);if(current==null){notice="请先从材料列表选择当前输入槽材料";return;}int at=materials.indexOf(current);selectMaterial(materials.get((at+1)%materials.size()));
    }
    void clearSlot(){if(selected>=0){input=input.remove(selected);selected=-1;notice="已清除此输入槽";}}
}
