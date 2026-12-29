package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class StationBindingsTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] arguments)throws Exception {
        ExecutionPlan.Node first=node(1,"first",5,Collections.<Integer>emptyList());
        ExecutionPlan.Node second=node(2,"second",7,Collections.singletonList(1));
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Arrays.asList(first,second),Collections.singletonList(2));
        bookmarkGroupsOwnStationBindings(plan);
        bookmarkGroupFluidSources();
        StationBindings empty=StationBindings.empty(plan,"world","episode",PLAYER,0);
        check(empty.plan==plan&&empty.revision==0&&empty.bindings.isEmpty()&&empty.workbenches.isEmpty(),"保留冻结计划身份与空配置");
        reject(()->StationBindings.empty(null,"world","episode",PLAYER,0));
        reject(()->StationBindings.empty(plan,"world","",PLAYER,0));
        reject(()->StationBindings.empty(plan,"world","episode","bad",0));
        unboundNodes(empty);
        ConfigurationDraft.Marker chest=marker(1,0);
        List<Integer> chosen=new ArrayList<Integer>(Arrays.asList(0,26));
        StationBindings source=empty.replaceSlots(1,Role.SOURCE,chest,chosen);chosen.clear();
        check(empty.bindings.isEmpty()&&source.bindings.size()==2&&source.revision==1,"不可变编辑且不持有调用方槽列表");
        check(source.bindings.get(0).endpoint.side==-1&&source.bindings.get(0).endpoint.adapter.equals("minecraft-chest"),"命中面不制造新物理槽");
        StationBindings multi=source.replaceSlots(1,Role.DEPOSIT,chest,Arrays.asList(0,26))
                .replaceSlots(2,Role.SOURCE,chest,Collections.singletonList(0));
        check(multi.bindings.size()==5,"同箱同槽跨角色与节点保留独立绑定");
        check(new TaskConfiguration("world",multi.revision,multi.bindings).endpoints().size()==2,"跨角色物理槽只计数一次");
        StationBindings replaced=multi.replaceSlots(1,Role.SOURCE,chest,Collections.singletonList(3));
        check(replaced.bindings.size()==4&&count(replaced,1,Role.DEPOSIT)==2&&count(replaced,2,Role.SOURCE)==1,"替换仅影响当前节点角色与箱位置");
        StationBindings another=replaced.replaceSlots(1,Role.SOURCE,marker(9,0),Collections.singletonList(4));
        check(another.replaceSlots(1,Role.SOURCE,chest,Collections.<Integer>emptyList()).bindings.size()==4,"清空scope不删同角色另一箱");
        reject(()->empty.replaceSlots(99,Role.SOURCE,chest,Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,Role.INPUT,chest,Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,Role.OUTPUT,chest,Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,Role.RETURN,chest,Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,Role.BACKPACK,chest,Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,null,chest,Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,Role.SOURCE,marker(1,1),Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,Role.SOURCE,null,Collections.singletonList(0)));
        reject(()->empty.replaceSlots(1,Role.SOURCE,chest,null));
        reject(()->empty.replaceSlots(1,Role.SOURCE,chest,Arrays.asList(0,0)));
        reject(()->empty.replaceSlots(1,Role.SOURCE,chest,Arrays.asList(0,null)));
        reject(()->empty.replaceSlots(1,Role.SOURCE,chest,Collections.singletonList(-1)));
        reject(()->empty.replaceSlots(1,Role.SOURCE,chest,Collections.singletonList(27)));
        try{multi.bindings.clear();throw new AssertionError("绑定列表可变");}catch(UnsupportedOperationException expected){checks++;}

        WorkbenchSelection choice=choice(first);
        Endpoint station=station("world",0,20,0,-1,"minecraft-workbench",1);
        StationBindings work=multi.putWorkbench(choice,station);
        check(work.workbenches.get(1)==station&&work.bindings.size()==5&&work.revision==multi.revision+1,"工作台独立于持久槽位映射");
        check(work.putWorkbench(choice,station("world",0,21,0,-1,"minecraft-workbench",1)).workbenches.size()==1,"同节点替换站点不添加伪库存");
        reject(()->multi.putWorkbench(null,station));
        reject(()->multi.putWorkbench(choice,null));
        reject(()->multi.putWorkbench(choice,station("other",0,20,0,-1,"minecraft-workbench",1)));
        reject(()->multi.putWorkbench(choice,station("world",1,20,0,-1,"minecraft-workbench",1)));
        reject(()->multi.putWorkbench(choice,station("world",0,20,1,-1,"minecraft-workbench",1)));
        reject(()->multi.putWorkbench(choice,station("world",0,20,0,2,"minecraft-workbench",1)));
        reject(()->multi.putWorkbench(choice,station("world",0,20,0,-1,"minecraft-chest",1)));
        reject(()->multi.putWorkbench(choice,station("world",0,20,0,-1,"minecraft-workbench",2)));
        reject(()->multi.putWorkbench(choice(node(1,"different",5,Collections.<Integer>emptyList())),station));
        reject(()->multi.putWorkbench(choice(node(1,"first",6,Collections.<Integer>emptyList())),station));
        reject(()->multi.putWorkbench(choice,station("world",0,1,0,-1,"minecraft-workbench",1)));
        reject(()->work.replaceSlots(1,Role.SOURCE,marker(20,0),Collections.singletonList(0)));
        try{work.workbenches.clear();throw new AssertionError("站点列表可变");}catch(UnsupportedOperationException expected){checks++;}
        check(work.clear().bindings.isEmpty()&&work.clear().workbenches.isEmpty()&&work.clear().plan==plan,"清空不改计划路线与数量");

        StationBindings maximum=empty;
        for(int box=0;box<9;box++){maximum=maximum.replaceSlots(1,Role.SOURCE,marker(100+box,0),slots(27));}
        maximum=maximum.replaceSlots(1,Role.SOURCE,marker(109,0),slots(13));
        check(maximum.bindings.size()==256,"允许完整256个不同物理槽");
        final StationBindings limit=maximum;
        reject(()->limit.replaceSlots(1,Role.SOURCE,marker(110,0),Collections.singletonList(0)));
        check(limit.replaceSlots(2,Role.SOURCE,marker(100,0),slots(27)).bindings.size()==283,"角色别名不重复消耗物理槽预算");
        List<ExecutionPlan.Node> manyNodes=new ArrayList<ExecutionPlan.Node>();List<Integer> manyRoots=new ArrayList<Integer>();
        for(int id=0;id<17;id++){manyNodes.add(node(id,"recipe-"+id,1,Collections.<Integer>emptyList()));manyRoots.add(id);}
        StationBindings many=StationBindings.empty(ExecutionPlan.compile("many",manyNodes,manyRoots),"world","episode",PLAYER,0);
        for(int id=0;id<16;id++){
            for(int box=0;box<9;box++){many=many.replaceSlots(id,Role.SOURCE,marker(100+box,0),slots(27));}
            many=many.replaceSlots(id,Role.SOURCE,marker(109,0),slots(13));
        }
        check(many.bindings.size()==4096,"不同节点角色可共享256物理槽直到总绑定4096");
        final StationBindings bindingLimit=many;
        reject(()->bindingLimit.replaceSlots(16,Role.SOURCE,marker(100,0),Collections.singletonList(0)));

        Map<String,Object> data=work.toData();
        check(Boolean.FALSE.equals(data.get("autoStart"))&&Boolean.FALSE.equals(data.get("executable"))&&"station-bindings".equals(data.get("kind")),"保存配置不是任务执行权限");
        check(((Map<?,?>)data.get("plan")).get("snapshotId").equals("snapshot")&&((List<?>)((Map<?,?>)data.get("plan")).get("nodes")).size()==2,"完整冻结计划随配置保存");
        check(!data.containsKey("observations")&&!data.containsKey("receipts")&&!data.containsKey("taskId"),"不夹带库存事实、任务或回执");
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"station-bindings-test-");
        Path one=StationBindings.write(directory,work),two=StationBindings.write(directory,work);
        check(!one.equals(two)&&one.getFileName().toString().startsWith("station-bindings-"),"每次原子新建独立UUID文件");
        String contents=new String(Files.readAllBytes(one),StandardCharsets.UTF_8);
        check(com.google.gson.JsonParser.parseString(contents).equals(new com.google.gson.GsonBuilder().serializeNulls().create().toJsonTree(work.toData())),"持久JSON结构完整等于toData，保留方块端点playerUuid空字段");
        check(contents.contains("\"autoStart\": false")&&contents.contains("\"target\": 5")&&contents.contains("\"target\": 7"),"文件保留原计划目标且不自动启动");
        checkPublishedFiles(directory,"原子发布保留两份UUID历史和一份索引，无残留临时文件");
        try{StationBindings.write(directory.resolve("missing"),work);throw new AssertionError("接受缺失可信目录");}catch(java.io.IOException expected){checks++;}
        char[] text=new char[65536];Arrays.fill(text,'r');String largeKey=new String(text);
        List<ExecutionPlan.Node> largeNodes=new ArrayList<ExecutionPlan.Node>();List<Integer> largeRoots=new ArrayList<Integer>();
        for(int id=0;id<33;id++){largeNodes.add(node(id,largeKey,1,Collections.<Integer>emptyList()));largeRoots.add(id);}
        StationBindings large=StationBindings.empty(ExecutionPlan.compile("large",largeNodes,largeRoots),"world","episode",PLAYER,0);
        try{StationBindings.write(directory,large);throw new AssertionError("接受超过2MiB配置");}catch(java.io.IOException expected){checks++;}
        checkPublishedFiles(directory,"超预算拒绝不改变历史、索引或留下临时文件");
        restoredFiles(directory,one,work,plan,choice);
        latestFiles(work,plan,choice);
        System.out.println("StationBindingsTest: "+checks+" checks");
    }

    private static void bookmarkGroupsOwnStationBindings(ExecutionPlan plan)throws Exception {
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"bookmark-stations-");
        String firstGroup="nei-group:00000000-0000-0000-0000-000000000011";
        String secondGroup="nei-group:00000000-0000-0000-0000-000000000012";
        String unusedGroup="nei-group:00000000-0000-0000-0000-000000000013";
        StationBindings left=StationBindings.empty(plan,"world","episode",PLAYER,0).addStorageContainer(marker(10,0));
        List<ExecutionPlan.Node> sameNodes=new ArrayList<>();
        for(ExecutionPlan.Step step:plan.treeSteps){sameNodes.add(step.node);}
        ExecutionPlan copy=ExecutionPlan.compile("copied-tree",sameNodes,plan.treeRoots);
        StationBindings right=StationBindings.empty(copy,"world","episode",PLAYER,0).addStorageContainer(marker(20,0));
        StationBindings.write(directory,right);
        check(scopedStations(directory,plan,firstGroup)==null,"书签组不能从相同树形认领旧仓储");
        StationBindings.write(directory,left,firstGroup);
        check(scopedStations(directory,plan,secondGroup)==null,"同形副本不能读另一书签组仓储");
        Path rightFile=StationBindings.write(directory,right,secondGroup);
        check(scopedStations(directory,plan,firstGroup).storageContainers.get(0).x==10,
                "后保存的同形树不会改写原树仓储索引");
        check(scopedStations(directory,plan,secondGroup).storageContainers.get(0).x==20,
                "第二棵树读回自己的仓储");
        check(scopedStations(directory,plan,unusedGroup)==null,"未配置组的索引读取不扫描历史");
        check(StationBindings.readIndexed(directory,plan,"world","episode",PLAYER,0,Collections.emptyList(),Collections.emptyList(),
                Collections.emptyList()).storageContainers.get(0).x==20,"独立索引保留旧入口存档");
        rejectRead(()->StationBindings.read(rightFile,plan,"world","episode",PLAYER,0,Collections.emptyList()));
        reject(()->scopedStations(directory,plan,null));

        ExecutionPlan edited=ExecutionPlan.compile("edited",Collections.singletonList(node(1,"replacement",1,Collections.emptyList())),
                Collections.singletonList(1));
        check(scopedStations(directory,edited,firstGroup).storageContainers.get(0).x==10,
                "同一书签组移除或替换配方后仍可读取共享仓储");
        StationBindings.Latest latest=StationBindings.readLatest(directory,edited,"world","episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),firstGroup);
        check(latest!=null&&latest.bindings.plan==edited,"书签组仓储绑定到编辑后的当前计划");
        StationBindings nodeSpecific=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .replaceSlots(1,Role.SOURCE,marker(30,0),Collections.singletonList(0));
        StationBindings.write(directory,nodeSpecific,unusedGroup);
        check(scopedStations(directory,plan,unusedGroup).bindings.size()==1
                &&scopedStations(directory,edited,unusedGroup).bindings.isEmpty(),"同数字节点编号不可沿用替换配方的逐节点取料许可");
        Endpoint source=Endpoint.inventory("world",0,40,64,0,4,0,2);
        Map<Integer,List<Integer>> allowed=Collections.singletonMap(2,Arrays.asList(0,2));
        StationBindings generic=StationBindings.empty(plan,"world","episode",PLAYER,0)
                .putStorageContainer(source,4,Arrays.asList(0,2)).withAutomaticAccess(-1,Role.SOURCE,source,allowed);
        StationBindings.write(directory,generic,unusedGroup);
        StationBindings restoredGeneric=scopedStations(directory,edited,unusedGroup);
        check(restoredGeneric.storageContainers.get(0).side==2
                &&restoredGeneric.storageAccessibleSlots(source).equals(Arrays.asList(0,2))
                &&restoredGeneric.toData().get("automaticAccess").equals(generic.toData().get("automaticAccess")),
                "同组改树保留已确认的来源面与槽清单");
        Files.copy(rightFile,rightFile.getParent().resolve(latest.name),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        rejectRead(()->scopedStations(directory,plan,firstGroup));
    }

    private static StationBindings scopedStations(Path directory,ExecutionPlan plan,String scope)throws Exception {
        return StationBindings.readIndexed(directory,plan,"world","episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),scope);
    }

    private static void bookmarkGroupFluidSources()throws Exception {
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"bookmark-fluid-stations-");
        String scope="nei-group:00000000-0000-0000-0000-000000000014";
        String water="5:water:null";
        org.betterautosteve.inventory.GenericFluidPort.Address address=
                new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,40,64,0,2);
        ExecutionPlan original=ExecutionPlan.compile("original",Collections.singletonList(fluidNode(0,"mix",water)),
                Collections.singletonList(0));
        StationBindings originalBindings=StationBindings.empty(original,"world","episode",PLAYER,0)
                .putFluidPort(0,Role.SOURCE,water,address);
        StationBindings.write(directory,originalBindings,scope);
        ExecutionPlan edited=ExecutionPlan.compile("edited",Arrays.asList(fluidNode(1,"mix",water),fluidNode(2,"separate-mix",water)),
                Arrays.asList(1,2));
        StationBindings projected=scopedStations(directory,edited,scope);
        check(projected.fluidBindings.size()==2&&projected.fluidBindings.get(0).stepNodeId==1
                &&projected.fluidBindings.get(1).stepNodeId==2
                &&projected.fluidBindings.get(0).address.toData().equals(address.toData()),
                "同一书签组唯一对应原消费配方时，精确流体来源继续作为共享池");
        ExecutionPlan replaced=ExecutionPlan.compile("replaced",Collections.singletonList(fluidNode(1,"unrelated-mix",water)),
                Collections.singletonList(1));
        check(scopedStations(directory,replaced,scope).fluidBindings.isEmpty(),"仅共同消耗流体的无关新配方不能认领旧来源");
        ExecutionPlan ambiguous=ExecutionPlan.compile("duplicates",Arrays.asList(fluidNode(1,"mix",water),fluidNode(2,"mix",water)),
                Arrays.asList(1,2));
        check(scopedStations(directory,ambiguous,scope).fluidBindings.isEmpty(),"无法唯一对应消费配方时不可继承旧来源");
        StationBindings.write(directory,projected.removeFluidPort(1,Role.SOURCE,water,address),scope);
        check(scopedStations(directory,original,scope).fluidBindings.isEmpty(),"回到原树时不会复活已从最新组配置删除的储罐");
    }

    private static ExecutionPlan.Node fluidNode(int id,String key,String fluid){
        return new ExecutionPlan.Node(id,key,"mixed",1,1,Collections.singletonMap("dust",1L),
                Collections.emptyMap(),Collections.singletonMap(fluid,100L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
    }
    private static void unboundNodes(StationBindings empty)throws Exception {
        StationBindings first=empty.addUnboundNode(StationBindings.UnboundKind.MACHINE);
        StationBindings added=first.addUnboundNode(StationBindings.UnboundKind.MACHINE)
                .addUnboundNode(StationBindings.UnboundKind.STORAGE)
                .addUnboundNode(StationBindings.UnboundKind.CRAFTING);
        String firstId=first.unboundNodes.get(0).id;
        String secondId=added.unboundNodes.get(1).id;
        check(empty.unboundNodes.isEmpty()&&first.unboundNodes.size()==1&&added.unboundNodes.size()==4
                &&!firstId.equals(secondId),"相同种类的未配置节点可独立新增");
        check(added.configuredNodeIds().isEmpty()&&added.backpackConfiguredNodeIds().isEmpty(),"未配置节点不授予执行范围");
        check(added.unboundStartReason().contains("加工机器 1")&&added.unboundStartReason().contains("另有 3 个"),"开始前列出第一个待配置节点及剩余数量");
        reject(added::backpackExecutionBindings);
        reject(() -> added.addUnboundNode(null));
        try{added.unboundNodes.clear();throw new AssertionError("未配置节点列表可变");}
        catch(UnsupportedOperationException expected){checks++;}
        StationBindings edited=added.replaceSlots(1,Role.SOURCE,marker(1,0),Collections.singletonList(0));
        check(edited.unboundNodes.get(0).id.equals(firstId)&&edited.unboundNodes.size()==4,"普通槽位编辑保留独立节点");
        StationBindings removed=edited.removeUnboundNode(firstId);
        check(removed.unboundNodes.size()==3&&removed.unboundNodes.get(0).id.equals(secondId)
                &&removed.bindings.equals(edited.bindings)&&removed.removeUnboundNode(firstId)==removed,"删除只影响指明的独立节点");
        Path folder=Files.createTempDirectory(java.nio.file.Paths.get("build"),"unbound-stations-test-");
        Path saved=StationBindings.write(folder,removed);
        StationBindings restored=StationBindings.read(saved,empty.plan,"world","new-episode",PLAYER,0,Collections.emptyList());
        check(restored.unboundNodes.get(0).id.equals(secondId)&&restored.unboundNodes.get(0).kind==StationBindings.UnboundKind.MACHINE
                &&restored.unboundNodes.get(1).kind==StationBindings.UnboundKind.STORAGE
                &&restored.unboundNodes.get(2).kind==StationBindings.UnboundKind.CRAFTING,"重开保留节点身份、种类与顺序");
        check(restored.removeUnboundNode(secondId).unboundNodes.size()==2&&restored.clear().unboundNodes.isEmpty(),"重开后仍可删除独立节点与清空配置");
        com.google.gson.JsonObject malformed=com.google.gson.JsonParser.parseString(
                new String(Files.readAllBytes(saved),StandardCharsets.UTF_8)).getAsJsonObject();
        com.google.gson.JsonArray stored=malformed.getAsJsonArray("unboundNodes");
        stored.add(stored.get(0).deepCopy());
        rejectJson(folder,malformed,empty.plan,Collections.emptyList());
        stored.remove(stored.size()-1);
        stored.get(0).getAsJsonObject().addProperty("kind","UNKNOWN");
        rejectJson(folder,malformed,empty.plan,Collections.emptyList());
    }

    private static void latestFiles(StationBindings work,ExecutionPlan plan,WorkbenchSelection choice)throws Exception {
        Path reports=Files.createDirectories(java.nio.file.Paths.get("build/reports/tree-configuration/restore-selection"));
        List<WorkbenchSelection> choices=Collections.singletonList(choice);
        Path directory=Files.createTempDirectory(reports,"latest-");
        Path older=StationBindings.write(directory,work);modified(older,1000);
        ExecutionPlan other=ExecutionPlan.compile("other",Collections.singletonList(node(1,"other",1,Collections.<Integer>emptyList())),Collections.singletonList(1));
        Path unrelated=StationBindings.write(directory,StationBindings.empty(other,"world","episode",PLAYER,0));modified(unrelated,2000);
        StationBindings.Latest indexed=StationBindings.readLatest(directory,plan,"world","episode",PLAYER,0,choices);
        check(indexed.name.startsWith("station-latest-")&&indexed.bindings.toData().equals(work.toData()),"固定索引严格返回当前完整配置，不受其它树较新历史影响");
        removeLatestSnapshots(directory);
        byte[] before=Files.readAllBytes(older);
        StationBindings.Latest selected=StationBindings.readLatest(directory,plan,"world","new-episode",PLAYER,0,choices);
        check(selected.name.equals(older.getFileName().toString())&&selected.bindings.bindings.size()==work.bindings.size(),"较新无关计划不能挡住旧匹配配置恢复");
        check(selected.bindings.plan==plan&&selected.bindings.episode.equals("new-episode"),"最近匹配配置仍核对当前计划并更新代次");
        Path newer=StationBindings.write(directory,work.clear());modified(newer,3000);
        StationBindings.Latest cleared=StationBindings.readLatest(directory,plan,"world","episode",PLAYER,0,choices);
        check(cleared.name.startsWith("station-latest-")&&cleared.bindings.toData().equals(work.clear().toData()),"固定索引保留最新清空配置，不复活原配置");
        // 以下专门验证旧版本没有索引的目录，保留原有界扫描、坏文件和确定性排序契约。
        removeLatestSnapshots(directory);
        check(StationBindings.readLatest(directory,plan,"world","episode",PLAYER,0,choices).name.equals(newer.getFileName().toString()),"多个匹配配置选择修改时间最新者");
        Path broken=directory.resolve("station-bindings-00000000-0000-0000-0000-000000000003.json");
        Files.write(broken,"{broken".getBytes(StandardCharsets.UTF_8));modified(broken,4000);
        check(StationBindings.readLatest(directory,plan,"world","episode",PLAYER,0,choices).name.equals(newer.getFileName().toString()),"较新损坏配置不阻断匹配配置");
        Path malformedName=directory.resolve("station-bindings-------------------------------------.json");
        Files.write(malformedName,Files.readAllBytes(older));modified(malformedName,5000);
        check(StationBindings.readLatest(directory,plan,"world","episode",PLAYER,0,choices).name.equals(newer.getFileName().toString()),"只接受正规UUID配置名称");
        Path sameTime=directory.resolve("station-bindings-00000000-0000-0000-0000-000000000004.json");
        Files.write(sameTime,Files.readAllBytes(older));modified(sameTime,3000);
        String deterministic=newer.getFileName().toString().compareTo(sameTime.getFileName().toString())<0?newer.getFileName().toString():sameTime.getFileName().toString();
        check(StationBindings.readLatest(directory,plan,"world","episode",PLAYER,0,choices).name.equals(deterministic),"同修改时间按文件名升序确定性选择");
        check(Arrays.equals(before,Files.readAllBytes(older)),"选择恢复不改写原配置");
        rejectRead(()->StationBindings.readLatest(directory,plan,"other-world","episode",PLAYER,0,choices));
        Path empty=Files.createTempDirectory(reports,"none-");
        rejectRead(()->StationBindings.readLatest(empty,plan,"world","episode",PLAYER,0,choices));
        rejectRead(()->StationBindings.readLatest(directory.resolve("missing"),plan,"world","episode",PLAYER,0,choices));
        Path crowded=Files.createTempDirectory(reports,"crowded-");
        for(int i=0;i<255;i++){Files.write(crowded.resolve("ignored-"+i),new byte[0]);}
        Path limitMatch=StationBindings.write(crowded,work);
        removeLatestSnapshots(crowded);
        check(StationBindings.readLatest(crowded,plan,"world","episode",PLAYER,0,choices).name.equals(limitMatch.getFileName().toString()),"目录恰好256项仍可恢复");
        Files.write(crowded.resolve("ignored-256"),new byte[0]);
        rejectMessage(()->StationBindings.readLatest(crowded,plan,"world","episode",PLAYER,0,choices),"256");
        Path budget=Files.createTempDirectory(reports,"budget-");
        byte[] oversized=new byte[2*1024*1024];Arrays.fill(oversized,(byte)' ');
        for(int i=1;i<=9;i++){
            Path candidate=budget.resolve(String.format(java.util.Locale.ROOT,"station-bindings-00000000-0000-0000-0000-%012d.json",i));
            Files.write(candidate,oversized);modified(candidate,10000-i);
        }
        rejectMessage(()->StationBindings.readLatest(budget,plan,"world","episode",PLAYER,0,choices),"16MiB");
        Path linked=Files.createTempDirectory(reports,"linked-");
        Path link=linked.resolve("station-bindings-00000000-0000-0000-0000-000000000005.json");boolean created=false;
        try{Files.createSymbolicLink(link,older.toAbsolutePath());created=true;}
        catch(UnsupportedOperationException|java.nio.file.FileSystemException unsupported){System.out.println("StationBindingsTest: latest symlink creation unavailable; NOFOLLOW branch not exercised");}
        if(created){rejectRead(()->StationBindings.readLatest(linked,plan,"world","episode",PLAYER,0,choices));}
    }
    private static void removeLatestSnapshots(Path directory)throws java.io.IOException {
        List<Path> indexes;
        try(java.util.stream.Stream<Path> files=Files.list(directory)){
            indexes=files.filter(path->path.getFileName().toString().matches("station-latest-[0-9a-f]{64}\\.json")).collect(java.util.stream.Collectors.toList());
        }
        for(Path index:indexes){Files.delete(index);}
    }
    private static void modified(Path path,long millis)throws Exception{Files.setLastModifiedTime(path,java.nio.file.attribute.FileTime.fromMillis(millis));}
    private static void rejectMessage(Action action,String part)throws Exception{
        try{action.run();throw new AssertionError("应拒绝恢复选择预算超限");}
        catch(java.io.IOException expected){check(expected.getMessage().contains(part),"预算失败说明原因："+part);}
    }
    private static void restoredFiles(Path directory,Path original,StationBindings work,ExecutionPlan plan,WorkbenchSelection choice)throws Exception {
        List<WorkbenchSelection> choices=Collections.singletonList(choice);
        List<ExecutionPlan.Node> sameNodes=new ArrayList<ExecutionPlan.Node>();for(ExecutionPlan.Step step:plan.steps){sameNodes.add(step.node);}
        ExecutionPlan current=ExecutionPlan.compile("new-snapshot",sameNodes,plan.roots);
        byte[] before=Files.readAllBytes(original);
        StationBindings restored=StationBindings.read(original,current,"world","new-episode",PLAYER,0,choices);
        check(restored.plan==current&&restored.episode.equals("new-episode")&&restored.revision==work.revision,"恢复基于当前真实计划及代次，保留绑定修订");
        check(restored.bindings.size()==work.bindings.size()&&restored.workbenches.size()==1&&Arrays.equals(before,Files.readAllBytes(original)),"恢复完整槽及工作台，不改源文件");
        try{restored.bindings.clear();throw new AssertionError("恢复绑定可变");}catch(UnsupportedOperationException expected){checks++;}
        com.google.gson.JsonObject json=com.google.gson.JsonParser.parseString(new String(before,StandardCharsets.UTF_8)).getAsJsonObject();
        com.google.gson.JsonObject legacy=json.deepCopy();
        for(com.google.gson.JsonElement binding:legacy.getAsJsonArray("bindings")){binding.getAsJsonObject().getAsJsonObject("endpoint").remove("playerUuid");}
        for(com.google.gson.JsonElement station:legacy.getAsJsonArray("workbenches")){station.getAsJsonObject().getAsJsonObject("endpoint").remove("playerUuid");}
        Path old=saveJson(directory,legacy.toString());
        check(StationBindings.read(old,current,"world","new-episode",PLAYER,0,choices).bindings.size()==work.bindings.size(),"只兼容旧BLOCK端点遗漏playerUuid空字段");
        rejectRead(()->StationBindings.read(original,current,"other","new-episode",PLAYER,0,choices));
        rejectRead(()->StationBindings.read(original,current,"world","new-episode","00000000-0000-0000-0000-000000000002",0,choices));
        rejectRead(()->StationBindings.read(original,current,"world","new-episode",PLAYER,1,choices));
        List<ExecutionPlan.Node> changedNodes=new ArrayList<ExecutionPlan.Node>(sameNodes);
        changedNodes.set(0,node(1,"first",6,Collections.<Integer>emptyList()));
        ExecutionPlan changedTarget=ExecutionPlan.compile("snapshot",changedNodes,plan.roots);
        List<WorkbenchSelection> currentChoices=Collections.singletonList(choice(changedTarget.steps.get(0).node));
        StationBindings retargeted=StationBindings.read(original,changedTarget,"world","episode",PLAYER,0,currentChoices);
        check(retargeted.plan==changedTarget&&retargeted.workbenches.get(1).toData().equals(work.workbenches.get(1).toData())
                &&retargeted.revision==work.revision,"书签目标变化仍加载同一机器/工作台配置");
        check(work.forCurrentTarget(changedTarget).toData().equals(retargeted.toData()),"开始按钮与磁盘恢复以同一个当前目标绑定");
        check(StationBindings.readLatest(directory,changedTarget,"world","episode",PLAYER,0,currentChoices).name.startsWith("station-latest-"),
                "新索引跨书签目标数量共用");
        changedNodes.set(0,node(1,"another-recipe",5,Collections.<Integer>emptyList()));
        ExecutionPlan wrongRoute=ExecutionPlan.compile("snapshot",changedNodes,plan.roots);
        rejectRead(()->StationBindings.read(original,wrongRoute,"world","episode",PLAYER,0,choices));
        rejectRead(()->StationBindings.read(original,current,"world","episode",PLAYER,0,Collections.<WorkbenchSelection>emptyList()));
        com.google.gson.JsonObject changed=json.deepCopy();changed.addProperty("surprise",true);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.remove("worldKey");rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.addProperty("autoStart",true);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.addProperty("executable",true);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.addProperty("schema",2);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.addProperty("kind","task-runtime");rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.addProperty("revision",-1);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.addProperty("revision",1.5);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().addProperty("extra",true);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().getAsJsonObject("endpoint").remove("slot");rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().getAsJsonObject("endpoint").addProperty("extra",true);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().addProperty("role","INPUT");rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.getAsJsonArray("bindings").get(0).getAsJsonObject().addProperty("stepNodeId",99);rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.getAsJsonArray("workbenches").get(0).getAsJsonObject().getAsJsonArray("grid").set(0,new com.google.gson.JsonPrimitive("wrong"));rejectJson(directory,changed,current,choices);
        changed=json.deepCopy();changed.getAsJsonArray("workbenches").add(changed.getAsJsonArray("workbenches").get(0).deepCopy());rejectJson(directory,changed,current,choices);
        String duplicate=json.toString().replaceFirst("\\{","{\"schema\":1,");Path duplicated=saveJson(directory,duplicate);
        rejectRead(()->StationBindings.read(duplicated,current,"world","episode",PLAYER,0,choices));
        Path trailing=saveJson(directory,json.toString()+" true");rejectRead(()->StationBindings.read(trailing,current,"world","episode",PLAYER,0,choices));
        Path oversized=directory.resolve("oversized.json");Files.write(oversized,new byte[2*1024*1024+1]);rejectRead(()->StationBindings.read(oversized,current,"world","episode",PLAYER,0,choices));
        rejectRead(()->StationBindings.read(directory,current,"world","episode",PLAYER,0,choices));
        Path symbolic=directory.resolve("link.json");boolean linkCreated=false;
        try{Files.createSymbolicLink(symbolic,original.toAbsolutePath());linkCreated=true;}
        catch(UnsupportedOperationException|java.nio.file.FileSystemException unsupported){System.out.println("StationBindingsTest: symlink creation unavailable; NOFOLLOW branch not exercised");}
        if(linkCreated){rejectRead(()->StationBindings.read(symbolic,current,"world","episode",PLAYER,0,choices));}
        check(Arrays.equals(before,Files.readAllBytes(original)),"所有恢复拒绝路径均不改写源文件");
    }
    private static Path saveJson(Path directory,String json)throws Exception{Path path=Files.createTempFile(directory,"edited-",".json");Files.write(path,json.getBytes(StandardCharsets.UTF_8));return path;}
    private static void rejectJson(Path directory,com.google.gson.JsonObject json,ExecutionPlan plan,List<WorkbenchSelection> choices)throws Exception{Path path=saveJson(directory,json.toString());rejectRead(()->StationBindings.read(path,plan,"world","episode",PLAYER,0,choices));}
    private static void rejectRead(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝不匹配或无效配置文件");}catch(java.io.IOException expected){checks++;}}
    private static ExecutionPlan.Node node(int id,String key,long target,List<Integer> dependencies){return new ExecutionPlan.Node(id,key,"result",target,1,Collections.singletonMap("input",9L),Collections.<String,Long>emptyMap(),dependencies,true);}
    private static ConfigurationDraft.Marker marker(int x,int dimension){return new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,dimension,x,4,2,5);}
    private static Endpoint station(String world,int dimension,int x,int slot,int side,String adapter,int version){return Endpoint.block(world,dimension,x,4,2,adapter,version,slot,side);}
    private static List<Integer> slots(int size){List<Integer> values=new ArrayList<Integer>();for(int i=0;i<size;i++){values.add(i);}return values;}
    private static WorkbenchSelection choice(ExecutionPlan.Node node)throws Exception{return WorkbenchSelection.select(node,Collections.nCopies(9,"original"),Collections.singletonList(new WorkbenchSelection.Material("input",Collections.singletonList("original"),"original")));}
    private static int count(StationBindings value,int node,Role role){int count=0;for(TaskConfiguration.Binding binding:value.bindings){if(binding.stepNodeId==node&&binding.role==role){count++;}}return count;}
    private interface Action {void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝无效配置");}catch(IllegalArgumentException expected){checks++;}}
    private static void checkPublishedFiles(Path directory,String message)throws java.io.IOException {
        List<Path> paths;
        try(java.util.stream.Stream<Path> files=Files.list(directory)){paths=files.collect(java.util.stream.Collectors.toList());}
        long history=paths.stream().filter(path->path.getFileName().toString().startsWith("station-bindings-")).count();
        long indexes=paths.stream().filter(path->path.getFileName().toString().startsWith("station-latest-")).count();
        check(paths.size()==3&&history==2&&indexes==1&&paths.stream().noneMatch(path->path.getFileName().toString().endsWith(".tmp")),message);
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
}
