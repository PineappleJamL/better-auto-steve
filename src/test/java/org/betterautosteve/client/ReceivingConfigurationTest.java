package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class ReceivingConfigurationTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static int checks;
    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("receiving",Collections.singletonList(node),Collections.singletonList(0));
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        Endpoint box=Endpoint.inventory("world",0,1,4,2,9,0,5);
        List<Integer> visible=Arrays.asList(0,3,8);
        StationBindings all=empty.putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.ALL,Collections.<Integer>emptyList());
        check(all.bindings.size()==3,"全部接收模式必须展开当前允许的三槽，不能把空选择解释为删除");
        check(all.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL&&all.receivingRange(0,box).selected.isEmpty(),"全部模式显式记录且无残留选槽");
        check(empty.bindings.isEmpty()&&empty.receivingRange(0,box)==null,"保存新编辑不改先前不可变配置");
        check(all.revision==empty.revision+1&&all.configuredNodeIds().equals(Collections.singletonList(0)),"一次保存只推进一次revision，配置仅本节点");
        Path directory=Files.createTempDirectory(Files.createDirectories(Paths.get("build/reports")),"receiving-modes-");
        Path file=StationBindings.write(directory,all);
        StationBindings restored=read(file,plan);
        check(restored.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL,"保存读回必须保留全部模式，不能仅内存有效");
        check(restored.bindings.size()==3&&restored.episode.equals("next")&&restored.revision==all.revision,"读回绑定当前代次但保原实际范围与revision");
        check(all.toData().get("schema").equals(9)&&all.toData().get("baseSchema").equals(5),"显式接收模式独立schema9，基础布局不改");
        StationBindings specified=all.putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(3));
        check(specified.bindings.size()==1&&specified.bindings.get(0).endpoint.slot==3,"指定槽位仅展开允许选择");
        check(read(StationBindings.write(directory,specified),plan).receivingRange(0,box).selected.equals(Collections.singletonList(3)),"指定模式与选择均持久化");
        StationBindings specifiedEmpty=all.putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.SPECIFIED,Collections.<Integer>emptyList());
        check(specifiedEmpty.bindings.size()==3&&specifiedEmpty.receivingRange(0,box).mode==SlotSelectionRange.Mode.SPECIFIED,"指定空仍全部但保空指定模式以显示提示");
        check(read(StationBindings.write(directory,specifiedEmpty),plan).receivingRange(0,box).selected.isEmpty(),"指定空读回不变成全部或固定模式");
        StationBindings legacy=empty.replaceSlots(0,Role.DEPOSIT,box,9,visible,Collections.singletonList(3));
        check(legacy.toData().get("schema").equals(8)&&legacy.receivingRange(0,box).mode==SlotSelectionRange.Mode.FIXED,"旧显式槽仍旧schema8与固定范围");
        StationBindings oldAgain=read(StationBindings.write(directory,legacy),plan);
        check(oldAgain.receivingRange(0,box).selected.equals(Collections.singletonList(3))&&oldAgain.bindings.size()==1,"旧保存恢复不扩大为整容器");
        mutations(plan,all,box,visible,directory);
        pureEditing(visible);
        rejectedMetadata(all,plan,directory);
        reject(()->empty.putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.ALL,Collections.singletonList(3)));
        reject(()->empty.putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(4)));
        reject(()->empty.putReceivingConfiguration(0,box,9,Collections.<Integer>emptyList(),SlotSelectionRange.Mode.ALL,Collections.<Integer>emptyList()));
        reject(()->empty.putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.FIXED,Collections.<Integer>emptyList()));
        reject(()->empty.putReceivingConfiguration(0,box,9,Arrays.asList(0,3,3),SlotSelectionRange.Mode.ALL,Collections.<Integer>emptyList()));
        System.out.println("ReceivingConfigurationTest: "+checks+" checks");
    }
    private static void mutations(ExecutionPlan plan,StationBindings all,Endpoint box,List<Integer> visible,Path directory)throws Exception {
        Endpoint other=Endpoint.inventory("world",0,2,4,2,9,0,5);
        StationBindings changed=all.replaceSlots(0,Role.SOURCE,other,9,visible,Collections.singletonList(0));
        check(changed.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL,"其他角色逐槽编辑保接收模式");
        changed=changed.putStorageContainer(box,9,visible);
        check(changed.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL&&changed.storageContainers.size()==1,"同箱共享仓储用途不丢接收模式");
        Endpoint furnace=Endpoint.block("world",0,7,4,2,"minecraft-furnace",1,0,-1);
        changed=changed.putFurnace(FurnaceSelection.fromCapturedNode(plan,0),furnace);
        check(changed.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL,"新增机器保接收模式");
        check(changed.executionBindings().receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL,"冻结执行子集仍保模式及展开范围");
        changed=changed.removeNodeStation(0);
        check(changed.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL,"删除机器不删除同节点接收用途");
        changed=changed.removeStorageContainer(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,0));
        check(changed.receivingRange(0,box).mode==SlotSelectionRange.Mode.ALL,"移出共享仓储保同箱接收模式");
        StationBindings removed=changed.removeReceivingContainer(0,box);
        check(removed.receivingRange(0,box)==null&&removed.bindings.isEmpty()&&!removed.toData().containsKey("receivingRanges"),"删除最后接收不留孤儿模式或复活旧槽");
        check(read(StationBindings.write(directory,removed),plan).receivingRange(0,box)==null,"保存恢复删除结果仍无接收模式");
        check(all.clear().receivingRange(0,box)==null&&!all.clear().toData().containsKey("receivingRanges"),"清空彻底撤销接收模式");
        StationBindings fixed=all.replaceSlots(0,Role.DEPOSIT,box,9,visible,Collections.singletonList(3));
        check(fixed.receivingRange(0,box).mode==SlotSelectionRange.Mode.FIXED&&fixed.bindings.size()==1,"旧显式替槽重置本用途固定范围，不遗留ALL");
        StationBindings deleted=all.replaceSlots(0,Role.DEPOSIT,box,9,visible,Collections.<Integer>emptyList());
        check(deleted.receivingRange(0,box)==null,"旧空槽删除保持删除，不被模式解释为ALL");
        Endpoint oldBox=Endpoint.block("world",0,3,4,2,"minecraft-chest",1,0,-1);
        List<Integer> oldAccess=new java.util.ArrayList<Integer>();for(int slot=0;slot<27;slot++){oldAccess.add(slot);}
        StationBindings oldAll=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putReceivingConfiguration(0,oldBox,27,oldAccess,SlotSelectionRange.Mode.ALL,Collections.<Integer>emptyList());
        StationBindings oldFixed=oldAll.replaceSlots(0,Role.DEPOSIT,new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,3,4,2,0),Collections.singletonList(5));
        check(oldFixed.receivingRange(0,oldBox).mode==SlotSelectionRange.Mode.FIXED&&oldFixed.bindings.size()==1,"旧Marker替槽也清除原ALL元数据，保本次固定范围");
        ExecutionPlan.Node second=new ExecutionPlan.Node(1,"recipe-two","second",1,1,Collections.singletonMap("input",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true);
        ExecutionPlan two=ExecutionPlan.compile("two",Arrays.asList(plan.steps.get(0).node,second),Arrays.asList(0,1));
        StationBindings pair=StationBindings.empty(two,"world","episode",PLAYER,0)
                .putReceivingConfiguration(0,box,9,visible,SlotSelectionRange.Mode.ALL,Collections.<Integer>emptyList())
                .putReceivingConfiguration(1,box,9,visible,SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(3));
        StationBindings one=pair.removeReceivingContainer(0,box);
        check(one.receivingRange(0,box)==null&&one.receivingRange(1,box).mode==SlotSelectionRange.Mode.SPECIFIED,"同箱不同配方接收模式独立删除");
        check(read(StationBindings.write(directory,one),two).receivingRange(1,box).selected.equals(Collections.singletonList(3)),"删除同箱另一用途后剩余模式仍能读回");
    }
    private static void pureEditing(List<Integer> visible)throws Exception {
        SlotSelectionRange selected=SlotSelectionRange.of(SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(3));
        SlotSelectionRange all=selected.toggleMode(),empty=all.toggleMode();
        check(all.mode==SlotSelectionRange.Mode.ALL&&all.selected.isEmpty(),"切全部立即清选槽");
        check(empty.mode==SlotSelectionRange.Mode.SPECIFIED&&empty.selected.isEmpty(),"再切指定不记忆旧选槽");
        check(empty.effective(visible,9).equals(visible),"指定空与全部均仅用可访问槽");
        check(selected.selected.equals(Collections.singletonList(3)),"纯编辑不改旧草稿或已保存范围");
        check(empty.select(3).selected.equals(Collections.singletonList(3))&&empty.select(3).select(3).selected.isEmpty(),"指定可多选与取消选择");
        check(SlotSelectionRange.of(SlotSelectionRange.Mode.FIXED,Collections.singletonList(3)).effective(visible,9).size()==1,"历史固定模式不按指定空降级扩权");
        reject(()->SlotSelectionRange.of(SlotSelectionRange.Mode.SPECIFIED,Arrays.asList(3,3)));
        reject(()->SlotSelectionRange.of(SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(9)).effective(visible,9));
        try{empty.select(3).selected.clear();throw new AssertionError("selected mutable");}catch(UnsupportedOperationException expected){checks++;}
    }
    private static void rejectedMetadata(StationBindings all,ExecutionPlan plan,Path directory)throws Exception {
        JsonObject original=JsonParser.parseString(new String(Files.readAllBytes(StationBindings.write(directory,all)),StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject expanded=original.deepCopy();expanded.getAsJsonArray("bindings").remove(0);rejectFile(directory,expanded,plan,"missing-expanded-slot");
        JsonObject duplicate=original.deepCopy();duplicate.getAsJsonArray("receivingRanges").add(duplicate.getAsJsonArray("receivingRanges").get(0).deepCopy());rejectFile(directory,duplicate,plan,"duplicate-mode");
        JsonObject missing=original.deepCopy();missing.getAsJsonArray("receivingRanges").remove(0);rejectFile(directory,missing,plan,"missing-mode");
        JsonObject orphan=original.deepCopy();orphan.getAsJsonArray("receivingRanges").get(0).getAsJsonObject().addProperty("inventoryId","another-physical-inventory");rejectFile(directory,orphan,plan,"orphan-mode");
        JsonObject layout=original.deepCopy();layout.getAsJsonArray("receivingRanges").get(0).getAsJsonObject().getAsJsonArray("accessibleSlots").add(1);rejectFile(directory,layout,plan,"altered-range-layout");
        JsonObject selected=original.deepCopy();selected.getAsJsonArray("receivingRanges").get(0).getAsJsonObject().getAsJsonArray("selectedSlots").add(3);rejectFile(directory,selected,plan,"all-carries-selection");
        JsonObject count=original.deepCopy();count.getAsJsonArray("receivingRanges").get(0).getAsJsonObject().addProperty("slotCount",10);rejectFile(directory,count,plan,"altered-slot-count");
        JsonObject downgrade=original.deepCopy();downgrade.addProperty("schema",8);rejectFile(directory,downgrade,plan,"downgrade-with-modes");
        Map<String,Object> unchanged=all.toData();check(all.toData().equals(unchanged),"失败解析不修改原配置");
    }
    private static StationBindings read(Path path,ExecutionPlan plan)throws IOException {return StationBindings.read(path,plan,"world","next",PLAYER,0,Collections.<WorkbenchSelection>emptyList());}
    private static void rejectFile(Path directory,JsonObject value,ExecutionPlan plan,String name)throws Exception {
        Path file=directory.resolve(name+".json");Files.write(file,value.toString().getBytes(StandardCharsets.UTF_8));reject(()->read(file,plan));
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();}catch(IllegalArgumentException|IllegalStateException|IOException expected){checks++;return;}throw new AssertionError("非法接收槽位模式必须拒绝");}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
