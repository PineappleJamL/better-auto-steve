package org.betterautosteve.client;

import java.util.List;

/** 正常配置路径的动作合并与失败恢复，不触碰世界或执行任务。 */
public final class ConfigurationSimplificationTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        List<WorldConfigurationPanel.Action> one=ConfigurationClient.detailActions(false,1);
        check(!one.contains(WorldConfigurationPanel.Action.PREVIOUS_PAGE)&&!one.contains(WorldConfigurationPanel.Action.NEXT_PAGE),"单页不显示翻页");
        check(one.contains(WorldConfigurationPanel.Action.BACK_OBJECT)&&one.contains(WorldConfigurationPanel.Action.CONFIRM),"子页完成或返回同一对象");
        List<WorldConfigurationPanel.Action> many=ConfigurationClient.detailActions(false,19);
        check(many.contains(WorldConfigurationPanel.Action.PREVIOUS_PAGE)&&many.contains(WorldConfigurationPanel.Action.NEXT_PAGE),"多页保留全部导航");
        check(!ConfigurationClient.detailActions(true,1).contains(WorldConfigurationPanel.Action.NEXT_FLUID),"单流体无无效切换");
        check(ConfigurationClient.detailActions(true,2).contains(WorldConfigurationPanel.Action.NEXT_FLUID),"多流体可切换");
        check(ConfigurationClient.readFailureNotice("距离太远").contains("距离太远")&&ConfigurationClient.readFailureNotice("距离太远").contains("重新检查"),"只读失败给原处重查及真实原因");
        check(WorldConfigurationPanel.label(WorldConfigurationPanel.Action.CONFIRM).equals("完成"),"细节完成文案不再二次确认");
        check(WorldConfigurationPanel.label(WorldConfigurationPanel.Action.BACK_OBJECT).equals("取消"),"取消回对象不退出整份配置");
        java.nio.file.Path directory=java.nio.file.Files.createTempDirectory(java.nio.file.Files.createDirectories(java.nio.file.Paths.get("build/reports/configuration-simplification/files")),"case-");
        org.betterautosteve.plan.ExecutionPlan plan=plan("old",1);
        StationBindings empty=StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0);
        check(ConfigurationClient.readSavedConfiguration(directory.resolve("absent"),empty,java.util.Collections.<WorkbenchSelection>emptyList(),java.util.Collections.<FurnaceSelection>emptyList(),java.util.Collections.<GenericMachineSelection>emptyList())==null,"首次无保存目录只显示未配置");
        ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,1,4,2,1);
        StationBindings saved=empty.addStorageContainer(marker).replaceSlots(0,org.betterautosteve.task.TaskConfiguration.Role.DEPOSIT,marker,java.util.Collections.singletonList(26))
            .putFurnace(FurnaceSelection.fromCapturedPlan(plan),org.betterautosteve.task.TaskConfiguration.Endpoint.block("world",0,2,4,2,"minecraft-furnace",1,0,-1));
        java.nio.file.Path file=StationBindings.write(directory,saved);byte[] before=java.nio.file.Files.readAllBytes(file);
        org.betterautosteve.plan.ExecutionPlan current=plan("new",1);StationBindings expected=StationBindings.empty(current,"world","new-episode",empty.playerUuid,0);
        StationBindings.Latest loaded=ConfigurationClient.readSavedConfiguration(directory,expected,java.util.Collections.<WorkbenchSelection>emptyList(),java.util.Collections.singletonList(FurnaceSelection.fromCapturedPlan(current)),java.util.Collections.<GenericMachineSelection>emptyList());
        check(loaded!=null&&loaded.bindings.plan==current&&loaded.bindings.episode.equals("new-episode")&&loaded.bindings.configuredNodeIds().equals(saved.configuredNodeIds()),"同树自动显示保留明确范围，绑定当前快照与代次");
        org.betterautosteve.plan.ExecutionPlan changed=plan("changed",2);StationBindings changedExpected=StationBindings.empty(changed,"world","new-episode",empty.playerUuid,0);
        StationBindings.Latest resized=ConfigurationClient.readSavedConfiguration(directory,changedExpected,java.util.Collections.<WorkbenchSelection>emptyList(),java.util.Collections.singletonList(FurnaceSelection.fromCapturedPlan(changed)),java.util.Collections.<GenericMachineSelection>emptyList());
        check(resized!=null&&resized.bindings.plan==changed&&resized.bindings.revision==saved.revision,"书签数量变化保留配置并使用当前目标");
        java.nio.file.Path broken=directory.resolve("station-bindings-00000000-0000-0000-0000-000000000002.json");java.nio.file.Files.write(broken,"{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));java.nio.file.Files.setLastModifiedTime(broken,java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()+10000));
        StationBindings.Latest selected=ConfigurationClient.readSavedConfiguration(directory,expected,java.util.Collections.<WorkbenchSelection>emptyList(),java.util.Collections.singletonList(FurnaceSelection.fromCapturedPlan(current)),java.util.Collections.<GenericMachineSelection>emptyList());
        check(selected.name.startsWith("station-latest-")&&selected.bindings.plan.sameTreeAndScope(expected.plan)
                &&selected.bindings.revision==saved.revision,"最新身份索引不受无关坏历史文件影响且保留原树修订");
        check(java.util.Arrays.equals(before,java.nio.file.Files.readAllBytes(file)),"自动显示只读配置文件，不保存、不启动、不写WAL");
        java.util.List<String> detail=new java.util.ArrayList<String>(java.util.Collections.singletonList("原始错误"));
        java.util.Map<WorldConfigurationPanel.Action,String> reasons=new java.util.EnumMap<WorldConfigurationPanel.Action,String>(WorldConfigurationPanel.Action.class);reasons.put(WorldConfigurationPanel.Action.CONFIRM,"请选择实际槽位");
        WorldConfigurationPanel.View view=new WorldConfigurationPanel.View("对象",null,"产物","悬停详情",java.util.Collections.<String>emptyList(),"失败",java.util.Collections.singletonList(WorldConfigurationPanel.Action.CONFIRM),java.util.Collections.<WorldConfigurationPanel.Action>emptySet(),java.util.Collections.<WorldConfigurationPanel.Slot>emptyList(),java.util.Collections.<Integer>emptySet(),detail,reasons);
        detail.clear();reasons.clear();check(view.details.size()==1&&view.disabledReasons.get(WorldConfigurationPanel.Action.CONFIRM).contains("槽位"),"完整错误及禁用修复原因冻结，不依赖被截断的主文案");
        System.out.println("ConfigurationSimplificationTest: "+checks+" checks passed");
    }
    private static org.betterautosteve.plan.ExecutionPlan plan(String snapshot,long target){
        org.betterautosteve.plan.ExecutionPlan.Node node=new org.betterautosteve.plan.ExecutionPlan.Node(0,"{\"handlerName\":\"codechicken.nei.recipe.FurnaceRecipeHandler\"}","cooked",target,1,java.util.Collections.singletonMap("raw",1L),java.util.Collections.<String,Long>emptyMap(),java.util.Collections.<Integer>emptyList(),true);
        return org.betterautosteve.plan.ExecutionPlan.compile(snapshot,java.util.Collections.singletonList(node),java.util.Collections.singletonList(0));
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
