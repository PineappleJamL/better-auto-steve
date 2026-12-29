package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** 配置历史增长不能遮住最新配置；索引仍须经过完整身份校验。 */
public final class StationBindingsLatestIndexTest {
    private static int checks;
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    public static void main(String[] args)throws Exception {
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"station-latest-index-");
        ExecutionPlan plan=plan("snapshot",1);
        StationBindings initial=StationBindings.empty(plan,"world","episode",PLAYER,0).replaceSlots(0,org.betterautosteve.task.TaskConfiguration.Role.SOURCE,
                new ConfigurationDraft.Marker(ConfigurationDraft.Role.SOURCE,0,0,1,4,2,1),Collections.singletonList(0));
        Path first=null,last=null;
        for(int i=0;i<257;i++){last=StationBindings.write(directory,initial);if(first==null){first=last;}}
        byte[] history=Files.readAllBytes(first);
        check(latest(directory,plan("new-snapshot",1),"world","next-episode",PLAYER,0).bindings.episode.equals("next-episode"),"257份历史后直接加载当前身份，新快照及代次不被旧身份阻挡");
        check(Files.exists(last)&&java.util.Arrays.equals(history,Files.readAllBytes(first)),"所有历史原样保留");
        StationBindings changed=initial.clear();StationBindings.write(directory,changed);
        StationBindings cleared=latest(directory,plan,"world","episode",PLAYER,0).bindings;
        check(cleared.revision==changed.revision&&cleared.bindings.isEmpty(),"清空范围仍是最新配置，不能复活历史配置");
        StationBindings other=StationBindings.empty(plan,"other","episode",PLAYER,0);StationBindings.write(directory,other);
        check(latest(directory,plan,"world","episode",PLAYER,0).bindings.worldKey.equals("world"),"其它世界索引不覆盖当前身份");
        ExecutionPlan quantity=plan("quantity",2);StationBindings.write(directory,StationBindings.empty(quantity,"world","episode",PLAYER,0));
        check(latest(directory,plan,"world","episode",PLAYER,0).bindings.plan.steps.get(0).node.target==1,"共用配置索引仍采用此次读取的树目标");
        StationBindings.write(directory,StationBindings.empty(plan,"world","episode",PLAYER,1));
        check(latest(directory,plan,"world","episode",PLAYER,0).bindings.dimension==0,"维度隔离");
        StationBindings.write(directory,StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000002",0));
        check(latest(directory,plan,"world","episode",PLAYER,0).bindings.playerUuid.equals(PLAYER),"玩家隔离");
        String currentIndex=latest(directory,plan,"world","episode",PLAYER,0).name;
        List<Path> indexes;
        try(java.util.stream.Stream<Path> stream=Files.list(directory)){indexes=stream.filter(path->path.getFileName().toString().startsWith("station-latest-")).collect(Collectors.toList());}
        check(indexes.size()==4,"每个配置身份一个固定索引，数量变化不新建索引");
        for(Path index:indexes){Files.write(index,"{}".getBytes(StandardCharsets.UTF_8));}
        try{latest(directory,plan,"world","episode",PLAYER,0);throw new AssertionError("坏索引不得回退历史");}
        catch(IOException expected){checks++;}
        check(java.util.Arrays.equals(history,Files.readAllBytes(first)),"损坏索引不会改写历史副本");
        Path legacy=Files.createTempDirectory(java.nio.file.Paths.get("build"),"station-latest-legacy-");
        Files.copy(first,legacy.resolve(first.getFileName()));
        check(latest(legacy,plan,"world","episode",PLAYER,0).bindings.worldKey.equals("world"),"无索引旧目录继续严格有界兼容加载");
        unrelatedHistory(legacy);
        matchingCorruption(initial,history);
        retryLockedIndex(initial);
        Path occupied=Files.createTempDirectory(java.nio.file.Paths.get("build"),"station-latest-failed-");
        Files.createDirectory(occupied.resolve(currentIndex));
        try{StationBindings.write(occupied,initial);throw new AssertionError("索引发布失败必须报告保存失败");}
        catch(IOException expected){checks++;}
        try(java.util.stream.Stream<Path> stream=Files.list(occupied)){
            check(stream.noneMatch(path->path.getFileName().toString().startsWith("station-bindings-")||path.getFileName().toString().endsWith(".tmp")),"失败候选不残留历史或临时文件");
        }
        Files.delete(occupied.resolve(currentIndex));
        try{latest(occupied,plan,"world","episode",PLAYER,0);throw new AssertionError("失败候选不得被回退加载");}
        catch(IOException expected){checks++;}
        System.out.println("StationBindingsLatestIndexTest: "+checks+" checks passed");
    }
    private static void unrelatedHistory(Path legacy)throws IOException {
        ExecutionPlan hydrogen=ExecutionPlan.compile("hydrogen",Collections.singletonList(new ExecutionPlan.Node(
                0,"gt.recipe.electrolyzer","8:hydrogen:null",1000,1000,
                Collections.singletonMap("17:IC2:itemCellEmpty:0:null",1L),Collections.emptyMap(),
                Collections.singletonMap("9:saltwater:null",1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB)),
                Collections.singletonList(0));
        StationBindings current=StationBindings.empty(hydrogen,"world","episode",PLAYER,0);
        check(ConfigurationClient.readSavedConfiguration(legacy,current,Collections.emptyList(),Collections.emptyList(),Collections.emptyList())==null,
                "首次配置电解树时其它配方的旧站点文件只表示本树尚未配置");
        for(StationBindings other:new StationBindings[]{
                StationBindings.empty(hydrogen,"other","episode",PLAYER,0),
                StationBindings.empty(hydrogen,"world","episode","00000000-0000-0000-0000-000000000002",0),
                StationBindings.empty(hydrogen,"world","episode",PLAYER,1)}){
            StationBindings.write(legacy,other);
        }
        check(ConfigurationClient.readSavedConfiguration(legacy,current,Collections.emptyList(),Collections.emptyList(),Collections.emptyList())==null,
                "相同配方的其它世界、玩家和维度不被报告为本树坏配置");
    }
    private static void matchingCorruption(StationBindings initial,byte[] history)throws IOException {
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"station-latest-identity-");
        Path same=StationBindings.write(directory,initial);
        Path index=directory.resolve(latest(directory,initial.plan,"world","episode",PLAYER,0).name);
        Path unrelated=StationBindings.write(directory,StationBindings.empty(initial.plan,"other","episode",PLAYER,0));
        Files.write(index,Files.readAllBytes(unrelated));
        try{latest(directory,initial.plan,"world","episode",PLAYER,0);throw new AssertionError("当前索引内容错属身份时不得回退同树旧版本");}
        catch(IOException expected){check(expected.getCause()!=null,"当前索引内容错属仍报告核验失败");}
        Files.delete(index);
        String valid=new String(history,StandardCharsets.UTF_8);
        String invalid=valid.replaceFirst("\"revision\"\\s*:\\s*[0-9]+","\"revision\":null");
        check(!valid.equals(invalid),"构造保留身份的历史配置损坏");
        Files.write(same,invalid.getBytes(StandardCharsets.UTF_8));
        try{latest(directory,initial.plan,"world","episode",PLAYER,0);throw new AssertionError("本树历史配置损坏仍须报告");}
        catch(IOException expected){check(expected.getMessage().startsWith("最近保存配置未能匹配"),"本树历史配置损坏不能当作未保存");}
    }
    private static void retryLockedIndex(StationBindings initial)throws Exception {
        if(!System.getProperty("os.name","").startsWith("Windows")){return;}
        // 模拟扫描器短暂用禁止删除共享的句柄读索引。
        java.nio.file.OpenOption denyDelete=(java.nio.file.OpenOption)Class.forName("com.sun.nio.file.ExtendedOpenOption")
                .getField("NOSHARE_DELETE").get(null);
        Path directory=Files.createTempDirectory(java.nio.file.Paths.get("build"),"station-locked-index-");
        StationBindings.write(directory,initial);
        Path index=directory.resolve(latest(directory,initial.plan,"world","episode",PLAYER,0).name);
        StationBindings cleared=initial.clear();
        java.nio.channels.FileChannel locked=java.nio.channels.FileChannel.open(index,java.nio.file.StandardOpenOption.READ,denyDelete);
        try{
            java.util.concurrent.FutureTask<Void> unlock=new java.util.concurrent.FutureTask<>(()->{
                Thread.sleep(55);locked.close();return null;
            });
            Thread release=new Thread(unlock,"station-index-test-release");
            release.start();
            try{StationBindings.write(directory,cleared);}
            finally{unlock.get();}
        }finally{locked.close();}
        StationBindings read=latest(directory,initial.plan,"world","episode",PLAYER,0).bindings;
        check(read.revision==cleared.revision&&read.bindings.isEmpty(),"短时占用解除后原子发布当前配置");
    }
    private static StationBindings.Latest latest(Path directory,ExecutionPlan plan,String world,String episode,String player,int dimension)throws IOException {
        return StationBindings.readLatest(directory,plan,world,episode,player,dimension,Collections.<WorkbenchSelection>emptyList());
    }
    private static ExecutionPlan plan(String snapshot,long quantity){
        return ExecutionPlan.compile(snapshot,Collections.singletonList(new ExecutionPlan.Node(0,"recipe","plate",quantity,1,
                Collections.singletonMap("ore",1L),Collections.<String,Long>emptyMap(),Collections.<Integer>emptyList(),true)),Collections.singletonList(0));
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
}
