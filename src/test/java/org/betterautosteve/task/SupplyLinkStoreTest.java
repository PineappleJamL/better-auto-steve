package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 按真实书签组文件验证链接优先级、局部切换及运行时保存冲突。 */
public final class SupplyLinkStoreTest {
    private static final String WORLD="world";
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String TREE="nei-group:00000000-0000-0000-0000-000000000002";
    private static final String OTHER="nei-group:00000000-0000-0000-0000-000000000003";
    private static final String THIRD="nei-group:00000000-0000-0000-0000-000000000004";
    private static final Endpoint INPUT=Endpoint.inventory(WORLD,0,1,64,0,8,5,1);
    private static final Endpoint OUTPUT=INPUT.inventorySlot(8,6,1);
    private static final SupplyLink FIRST=new SupplyLink(false,"wire","wire",OTHER,"draw");
    private static final SupplyLink SECOND=new SupplyLink(false,"wire","alternate",THIRD,"press");
    private static final SupplyLink WATER=new SupplyLink(true,"water","water",THIRD,"purify");
    private static int checks;

    public static void main(String[] args)throws Exception {
        SerialRoute original=route();
        ExecutionPlan plan=plan(3);
        List<SupplyLink> picked=new ArrayList<>(Arrays.asList(SECOND,FIRST,WATER));
        SerialRoute linked=SupplyLink.apply(original,plan,picked,Collections.singleton(1));
        picked.clear();
        check(linked.supplyLinks.equals(Arrays.asList(SECOND,FIRST,WATER)),"链接保留顺序且复制列表");
        check(original.supplyLinks.isEmpty()&&SupplyLink.configured(original,1)&&!SupplyLink.configured(linked,1)
                &&SupplyLink.configured(linked,2),"同料其它已配节点不能被清空");
        check(linked.nodes.size()==1&&"keep".equals(linked.nodes.get(0).id)&&linked.recipes.group(1).nodeIds.isEmpty()
                &&linked.recipes.group(1).capacities.isEmpty()
                &&linked.catalystBindings.isEmpty()&&linked.recipes.slotCandidates.isEmpty(),"步骤、电路、催化剂及逐槽权限一起移除");
        check(linked.receiver==original.receiver&&linked.receivingSlots.equals(original.receivingSlots),"共享接收不变");
        check(linked.withNodes(linked.nodes).withRecipes(linked.recipes).withCatalystBindings(Collections.emptyList())
                .withReceiver(OUTPUT,Collections.singletonList(6)).supplyLinks.equals(linked.supplyLinks),"编辑不丢链接");
        check(SupplyLink.apply(linked,plan,Collections.emptyList(),Collections.emptySet()).nodes.equals(linked.nodes),
                "取消链接不恢复原步骤");
        reject(()->SupplyLink.apply(original,plan,Collections.singletonList(WATER),Collections.singleton(1)),"不相关材料不能清空");
        reject(()->SupplyLink.apply(original,plan,Collections.singletonList(new SupplyLink(true,"wire","wire",OTHER,"r")),
                Collections.singleton(1)),"不同单位不能清空");
        reject(()->original.withSupplyLinks(Arrays.asList(FIRST,FIRST)),"重复链接");
        reject(()->new SupplyLink(false,"wire","wire","invalid","draw"),"无效书签组");
        checkStorage(original,plan);
        checkBatchSave(original,plan);
        checkBatchRollback(original,plan);
        checkLegacySupplySave(original,plan);
        manyLegacyGroups(original,plan);
        System.out.println("SupplyLinkStoreTest: "+checks+" checks passed");
    }

    private static void checkBatchSave(SerialRoute original,ExecutionPlan plan)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"supply-links-batch-");
        try{
            Path first=SerialRouteStore.write(folder,plan,original,TREE);
            SerialRoute changed=original.withSupplyLinks(Collections.singletonList(SECOND));
            Path second=SerialRouteStore.write(folder,plan,changed,OTHER);
            byte[] before=Files.readAllBytes(first),later=Files.readAllBytes(second);
            List<ExecutionPlan> plans=Arrays.asList(plan,plan);
            List<SerialRoute> expected=Arrays.asList(original,changed);
            List<String> scopes=Arrays.asList(TREE,OTHER);
            List<List<SupplyLink>> links=Arrays.asList(Collections.singletonList(FIRST),Collections.singletonList(WATER));
            reject(()->SerialRouteStore.saveSupplyLinks(folder,plans,Arrays.asList(original,original),links,scopes),
                    "后一组链接变化时整批拒绝");
            check(Arrays.equals(before,Files.readAllBytes(first))&&Arrays.equals(later,Files.readAllBytes(second)),
                    "后组冲突不能让前组先保存");
            reject(()->SerialRouteStore.saveSupplyLinks(folder,plans,expected,links,Collections.singletonList(TREE)),"多组参数长度不符");
            reject(()->SerialRouteStore.saveSupplyLinks(folder,plans,Arrays.asList(original,original),links,Arrays.asList(TREE,TREE)),
                    "同组不能重复申请保存");
            reject(()->SerialRouteStore.saveSupplyLinks(folder,plans,expected,
                    Arrays.asList(links.get(0),Arrays.asList(WATER,WATER)),scopes),"后组链接重复时整批拒绝");
            check(Arrays.equals(before,Files.readAllBytes(first))&&Arrays.equals(later,Files.readAllBytes(second)),
                    "整批校验失败保留所有原文件");
            SerialRouteStore.saveSupplyLinks(folder,plans,expected,links,scopes);
            check(read(folder,plan).supplyLinks.equals(links.get(0))
                    &&SerialRouteStore.readForSupply(folder,plan,WORLD,PLAYER,0,OTHER).supplyLinks.equals(links.get(1)),
                    "同一配方不同书签组分别保存玩家选择");
            SerialRouteStore.saveSupplyLinks(folder,Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),Collections.emptyList());
        }finally{deleteFixture(folder);}
    }

    private static void checkBatchRollback(SerialRoute original,ExecutionPlan plan)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"supply-links-rollback-");
        try{
            Path first=SerialRouteStore.write(folder,plan,original,TREE);
            Path second=SerialRouteStore.write(folder,plan,original,OTHER);
            byte[] before=Files.readAllBytes(first),later=Files.readAllBytes(second);
            char[] chars=new char[65536];Arrays.fill(chars,'a');
            String name=new String(chars);
            List<SupplyLink> oversized=new ArrayList<>();
            for(int i=0;i<65;i++){oversized.add(new SupplyLink(false,"wire","output"+i,THIRD,name));}
            try{
                SerialRouteStore.saveSupplyLinks(folder,Arrays.asList(plan,plan),Arrays.asList(original,original),
                        Arrays.asList(Collections.singletonList(FIRST),oversized),Arrays.asList(TREE,OTHER));
                throw new AssertionError("后组写入超出文件限制时必须抛出错误");
            }catch(IOException failure){
                check(failure.getMessage().contains("字节限制"),"透传原始文件写入失败");
            }
            check(Arrays.equals(before,Files.readAllBytes(first))&&Arrays.equals(later,Files.readAllBytes(second)),
                    "后组写入失败撤回本轮已经写入的链接");
            try(java.util.stream.Stream<Path> files=Files.list(folder)){
                check(files.count()==2,"写入失败不残留临时文件");
            }
            java.lang.reflect.Method prepare=SerialRouteStore.class.getDeclaredMethod("prepareSupplyLinks",
                    Path.class,ExecutionPlan.class,SerialRoute.class,List.class,String.class);
            prepare.setAccessible(true);
            Object update=prepare.invoke(null,folder,plan,original,Collections.singletonList(FIRST),TREE);
            java.lang.reflect.Method publish=update.getClass().getDeclaredMethod("publish");
            java.lang.reflect.Method rollback=update.getClass().getDeclaredMethod("rollback");
            publish.setAccessible(true);rollback.setAccessible(true);
            publish.invoke(update);
            SerialRouteStore.write(folder,plan,original.withSupplyLinks(Collections.singletonList(SECOND)),TREE);
            byte[] external=Files.readAllBytes(first);
            try{rollback.invoke(update);throw new AssertionError("回滚不能覆盖后续变更");}
            catch(java.lang.reflect.InvocationTargetException error){
                check(error.getCause() instanceof IOException&&Arrays.equals(external,Files.readAllBytes(first)),
                        "回滚遇到后续变更应报告错误并保留新版本");
            }
        }finally{deleteFixture(folder);}
    }

    private static void checkStorage(SerialRoute original,ExecutionPlan plan)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"supply-links-");
        try{
            Path file=SerialRouteStore.write(folder,plan,original,TREE);
            ExecutionPlan scaled=plan(64);
            SerialRouteStore.saveSupplyLinks(folder,plan,original,Collections.singletonList(FIRST),TREE);
            check(read(folder,plan).supplyLinks.equals(Collections.singletonList(FIRST)),"磁盘配置与运行快照完全相同时可直接保存");
            SerialRouteStore.write(folder,plan,original,TREE);
            SerialRoute expected=read(folder,scaled);
            check(expected.supplyLinks.isEmpty()&&expected.nodes.get(2).amount==1,"旧文件无链接，投入按当前配方重算");
            Map<String,Object> before=TaskSessionStore.readValidated(file,ignored->{});
            List<SupplyLink> ordered=Arrays.asList(SECOND,FIRST,WATER);
            SerialRouteStore.saveSupplyLinks(folder,scaled,expected,ordered,TREE);
            SerialRoute after=read(folder,scaled);
            check(after.supplyLinks.equals(ordered)&&after.supplyLinks.get(1).equals(new SupplyLink(false,"wire","wire",OTHER,"draw")),
                    "保存目标树、原始配方、对应产物及优先顺序");
            Map<String,Object> stored=TaskSessionStore.readValidated(file,ignored->{});
            Map<String,Object> raw=TaskConfiguration.map(stored.get("route"));
            check(before.get("plan").equals(stored.get("plan"))&&TaskConfiguration.map(before.get("route")).get("nodes").equals(raw.get("nodes")),
                    "运行时链接保存不改写磁盘原目标、已保存投入量及端点");
            byte[] saved=Files.readAllBytes(file);
            reject(()->SerialRouteStore.saveSupplyLinks(folder,scaled,expected,Collections.singletonList(FIRST),TREE),"迟到保存不能覆盖新链接");
            reject(()->SerialRouteStore.saveSupplyLinks(folder,scaled,after,ordered,OTHER),"不得创建其它书签组");
            check(Arrays.equals(saved,Files.readAllBytes(file)),"失败不覆盖存档");
            SerialRouteStore.saveSupplyLinks(folder,scaled,after,Collections.singletonList(FIRST),TREE);
            check(read(folder,scaled).supplyLinks.equals(Collections.singletonList(FIRST)),"允许后续修改优先级");
            SerialRoute stale=read(folder,scaled);
            SerialRouteStore.write(folder,plan,original.withReceiver(OUTPUT,Collections.singletonList(6)).withSupplyLinks(stale.supplyLinks),TREE);
            reject(()->SerialRouteStore.saveSupplyLinks(folder,scaled,stale,ordered,TREE),"接收槽变化时拒绝旧快照保存");
            check(read(folder,plan).receivingSlots.equals(Collections.singletonList(6)),"保留新的接收槽授权");
            SerialRouteStore.write(folder,plan,SupplyLink.apply(original,plan,ordered,Collections.singleton(1)),TREE);
            SerialRoute linked=read(folder,scaled);
            check(linked.nodes.size()==1&&linked.supplyLinks.equals(ordered)&&!SupplyLink.configured(linked,1),
                    "正式配置保存和重开只移除选定配方");
            SerialRouteStore.saveSupplyLinks(folder,scaled,linked,Collections.emptyList(),TREE);
            SerialRoute unlinked=read(folder,plan);
            check(unlinked.supplyLinks.isEmpty()&&unlinked.nodes.size()==1&&unlinked.recipes.group(1).nodeIds.isEmpty(),
                    "解除链接后重读仍保留主动清空状态");
            String text=new String(saved,java.nio.charset.StandardCharsets.UTF_8);
            Files.write(file,text.replace("\"fluid\":false,\"material\"","\"fluid\":0,\"material\"")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            reject(()->read(folder,plan),"伪造链接类型不能变成有效授权");
        }finally{
            deleteFixture(folder);
        }
    }

    private static void manyLegacyGroups(SerialRoute original,ExecutionPlan plan)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"many-legacy-groups-");
        try{
            java.util.Set<String> scopes=new java.util.LinkedHashSet<>();
            for(int i=0;i<1000;i++){scopes.add("nei-group:"+new java.util.UUID(2L,i));}
            String last="nei-group:"+new java.util.UUID(2L,999L);
            Endpoint slot=INPUT.inventorySlot(8,7,1);
            Path v2=SerialRouteStore.write(folder,plan,original,last);
            check(SerialRouteStore.readSavedCatalysts(folder,PLAYER,slot,scopes).equals(Collections.singleton("mold")),
                    "第1000组的合法催化剂仍可识别");
            Map<String,Object> legacy=new java.util.LinkedHashMap<>(TaskSessionStore.readValidated(v2,ignored->{}));
            Files.delete(v2);
            java.lang.reflect.Method key=SerialRouteStore.class.getDeclaredMethod("oldScopeKey",
                    String.class,ExecutionPlan.class,String.class,String.class,int.class);
            key.setAccessible(true);
            for(int i=743;i<1000;i++){
                String tree="nei-group:"+new java.util.UUID(2L,i);
                String old=(String)key.invoke(null,tree,plan,WORLD,PLAYER,0);
                legacy.put("scope",old);
                TaskSessionStore.writeValidated(folder.resolve("serial-bookmark-group-"+old+".json"),
                        legacy,TaskSessionStore.MAX_BYTES,ignored->{});
            }
            check(SerialRouteStore.readSavedCatalysts(folder,PLAYER,slot,scopes).equals(Collections.singleton("mold")),
                    "257份同形旧路线仍按活跃组核对催化剂");
            check(SerialRouteStore.readForSupply(folder,plan,WORLD,PLAYER,0,last)!=null,
                    "257份旧路线不阻断唯一归属");
        }finally{deleteFixture(folder);}
    }

    private static void checkLegacySupplySave(SerialRoute original,ExecutionPlan savedPlan)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"supply-links-legacy-");
        try{
            Path v2=SerialRouteStore.write(folder,savedPlan,original,TREE);
            Map<String,Object> saved=TaskSessionStore.readValidated(v2,ignored->{});
            Files.delete(v2);
            java.lang.reflect.Method key=SerialRouteStore.class.getDeclaredMethod("oldScopeKey",
                    String.class,ExecutionPlan.class,String.class,String.class,int.class);
            key.setAccessible(true);
            String old=(String)key.invoke(null,TREE,savedPlan,WORLD,PLAYER,0);
            Path source=folder.resolve("serial-bookmark-group-"+old+".json");
            Map<String,Object> legacy=new java.util.LinkedHashMap<>(saved);
            legacy.put("scope",old);
            TaskSessionStore.writeValidated(source,legacy,TaskSessionStore.MAX_BYTES,ignored->{});
            byte[] before=Files.readAllBytes(source);
            ExecutionPlan live=plan(64);
            SerialRoute expected=read(folder,live);
            List<SupplyLink> ordered=Arrays.asList(SECOND,FIRST,WATER);
            check(expected!=null&&!Files.exists(v2),"补料预览可读取旧文件且不迁移");
            reject(()->SerialRouteStore.saveSupplyLinks(folder,live,expected,ordered,OTHER),"其它书签组不能认领旧路线");
            reject(()->SerialRouteStore.saveSupplyLinks(folder,live,expected.withReceiver(OUTPUT,Collections.singletonList(7)),
                    ordered,TREE),"旧路线与当前运行快照不符时不能认领");
            check(!Files.exists(v2)&&Arrays.equals(before,Files.readAllBytes(source)),"失败不迁移且旧文件不变");
            SerialRouteStore.saveSupplyLinks(folder,live,expected,ordered,TREE);
            Map<String,Object> migrated=TaskSessionStore.readValidated(v2,ignored->{});
            check(saved.get("scope").equals(migrated.get("scope"))&&saved.get("plan").equals(migrated.get("plan"))
                    &&read(folder,live).supplyLinks.equals(ordered),"首次永久链接只在 v2 存入原计划及链接");
            check(Arrays.equals(before,Files.readAllBytes(source)),"旧作用域文件逐字节保留");
            ExecutionPlan reselected=plan(20,"oil");
            SerialRoute inherited=SerialRouteStore.read(folder,reselected,WORLD,PLAYER,0,TREE);
            check(inherited.supplyLinks.equals(ordered)&&read(folder,reselected).supplyLinks.equals(ordered)
                    &&read(folder,savedPlan).supplyLinks.equals(ordered),"变更目标与候选后保留原材料授权及优先级，不改绑给新材料");
            Files.write(v2,new byte[]{0});
            reject(()->SerialRouteStore.saveSupplyLinks(folder,live,expected,ordered,TREE),"损坏的 v2 不得回退覆盖");
            check(Files.size(v2)==1&&Arrays.equals(before,Files.readAllBytes(source)),"身份校验失败不触碰任一代文件");
        }finally{deleteFixture(folder);}
    }

    private static void deleteFixture(Path folder)throws IOException {
        try(java.nio.file.DirectoryStream<Path> files=Files.newDirectoryStream(folder)){
            for(Path path:files){Files.delete(path);}
        }
        Files.delete(folder);
    }

    private static SerialRoute read(Path folder,ExecutionPlan plan)throws IOException {
        return SerialRouteStore.readForSupply(folder,plan,WORLD,PLAYER,0,TREE);
    }

    private static ExecutionPlan plan(long target){
        return plan(target,"water");
    }

    private static ExecutionPlan plan(long target,String fluid){
        String alternate="water".equals(fluid)?"oil":"water";
        ExecutionPlan.Node goal=new ExecutionPlan.Node(0,"assemble","goal",target,1,Collections.singletonMap("wire",2L),
                Collections.emptyMap(),Collections.singletonMap(fluid,"water".equals(fluid)?270L:37L),Arrays.asList(1,2),
                true,ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonList("goal"),Collections.emptyMap(),
                Collections.singletonMap(fluid,Arrays.asList(fluid,alternate)),
                Collections.singletonMap(fluid,Collections.singletonMap(alternate,"water".equals(alternate)?270L:37L)));
        ExecutionPlan.Node first=new ExecutionPlan.Node(1,"wire-a","wire",target,1,Collections.singletonMap("ore",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,
                Collections.singletonMap("mold",1L));
        ExecutionPlan.Node second=new ExecutionPlan.Node(2,"wire-b","wire",target,1,Collections.singletonMap("ingot",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false);
        return ExecutionPlan.compile("test",Arrays.asList(goal,first,second),Collections.singletonList(0));
    }

    private static SerialRoute route(){
        SerialRoute.Node circuit=new SerialRoute.Node("circuit",SerialRoute.Kind.SET_CIRCUIT,null,2,
                Endpoint.block(WORLD,0,1,64,0,"gt-virtual-circuit",1,0,-1),null);
        SerialRoute.Node setup=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRoute.Node feed=new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",7,INPUT,null);
        SerialRoute.Node output=new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"wire",1,OUTPUT,null);
        SerialRoute.Node keep=new SerialRoute.Node("keep",SerialRoute.Kind.ITEM_OUTPUT,"wire",1,OUTPUT,null);
        Group first=new Group(1,"wire-a",Arrays.asList("circuit","setup","feed","output"),Collections.singletonMap(
                SerialRecipeConfiguration.itemKey(INPUT,"ore"),SerialRecipeConfiguration.Capacity.item(64,64)));
        Group second=new Group(2,"wire-b",Collections.singletonList("keep"),Collections.emptyMap());
        SerialRecipeConfiguration.SlotCandidates candidates=new SerialRecipeConfiguration.SlotCandidates(1,"feed",true,false,INPUT,null,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"ore",1,"PLAYER",true)));
        return new SerialRoute(WORLD,PLAYER,0,Arrays.asList(circuit,setup,feed,output,keep))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(first,second),Collections.singletonList(candidates)))
                .withReceiver(OUTPUT,Arrays.asList(1,2)).withCatalystBindings(Collections.singletonList(
                        CatalystRouteBindings.Binding.forSlots(1,"wire-a",Collections.singletonMap("mold",INPUT.inventorySlot(8,7,1)),"setup")));
    }

    private interface Checked {void run()throws Exception;}
    private static void reject(Checked operation,String detail)throws Exception {
        try{operation.run();throw new AssertionError(detail);}
        catch(IOException|IllegalArgumentException expected){checks++;}
    }
    private static void check(boolean condition,String detail){if(!condition){throw new AssertionError(detail);}checks++;}
}
