package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.StableWorldIdentity;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.Callable;

public final class SaveLocalConfigurationTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String TREE="nei-group:00000000-0000-0000-0000-000000000002";
    private static final ExecutionPlan PLAN=ExecutionPlan.compile("plan",Collections.singletonList(
            new ExecutionPlan.Node(0,"press","plate",1,1,Collections.singletonMap("iron",1L),
                    Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));

    private static Object load(Path instance,Path save)throws Exception {
        Class<?> type=Class.forName(TaskRuntimeHost.class.getName()+"$LoadWorld");
        Constructor<?> constructor=type.getDeclaredConstructor(Path.class,Path.class);
        constructor.setAccessible(true);
        return ((Callable<?>)constructor.newInstance(save,instance)).call();
    }
    private static Object get(Object files,String name)throws Exception {
        Field f=files.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(files);
    }
    private static String key(Object files)throws Exception {return (String)get(files,"worldKey");}
    private static Path data(Object files)throws Exception {return ((Path)get(files,"taskPath")).getParent();}
    private static Path stations(Object files)throws Exception {return data(files).resolve("stations");}
    private static SerialRoute route(String world,int x){
        Endpoint slot=Endpoint.inventory(world,0,x,64,1,4,1,0);
        SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",1,slot,null);
        return new SerialRoute(world,PLAYER,0,Collections.singletonList(input)).withRecipes(
                new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                0,"press",Collections.singletonList(input.id),Collections.singletonMap(
                SerialRecipeConfiguration.itemKey(slot,"iron"),SerialRecipeConfiguration.Capacity.item(64,4))))));
    }
    private static void check(boolean ok,String reason){if(!ok){throw new AssertionError(reason);}}
    private static void expect(Object files,int x)throws Exception {
        String world=key(files);
        SerialRoute stored=SerialRouteStore.readForSupply(stations(files),PLAN,world,PLAYER,0,TREE);
        if(x<0){check(stored==null,"新存档应为空");return;}
        check(stored!=null&&world.equals(stored.worldKey)&&stored.nodes.get(0).item.x==x,"读取存档内的路线和坐标 "+x);
        Endpoint slot=stored.nodes.get(0).item;
        check(world.equals(slot.worldKey)&&stored.recipes.group(0).capacities.containsKey(SerialRecipeConfiguration.itemKey(slot,"iron")),
                "槽位和容量必须属于副本");
        StationBindings saved=StationBindings.readIndexed(stations(files),PLAN,world,"new",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),TREE);
        check(saved!=null&&world.equals(saved.worldKey),"同一书签组的站点索引应随存档");
    }
    private static Path copy(Path source,Path target)throws Exception {
        Files.createDirectories(target);
        try(java.nio.file.DirectoryStream<Path> entries=Files.newDirectoryStream(source)){
            for(Path entry:entries){
                Path to=target.resolve(entry.getFileName());
                if(Files.isDirectory(entry)){copy(entry,to);}else{Files.copy(entry,to);}
            }
        }
        return target;
    }
    public static void main(String[] args)throws Exception {
        Path instance=Files.createTempDirectory(Paths.get("build"),"save-local-").toRealPath();
        Path saves=Files.createDirectory(instance.resolve("saves"));
        Path first=Files.createDirectory(saves.resolve("first")),other=Files.createDirectory(saves.resolve("other"));
        String world=StableWorldIdentity.loadOrCreate(first);
        Path global=Files.createDirectories(instance.resolve("config/gtnhwalking/stations"));
        Path source=SerialRouteStore.write(global,PLAN,route(world,12),TREE);
        StationBindings.write(global,StationBindings.empty(PLAN,world,"old",PLAYER,0),TREE);
        byte[] original=Files.readAllBytes(source);
        Path empty=Files.createDirectory(saves.resolve("empty"));
        StableWorldIdentity.loadOrCreate(empty);
        Files.write(global.resolve("bookmark-index.json"),new byte[]{1});
        Object noMatch=load(instance,empty);
        expect(noMatch,-1);
        check(!Files.exists(stations(noMatch).resolve(source.getFileName()))
                &&!Files.exists(stations(noMatch).resolve("bookmark-index.json")),"不得认领唯一的其他世界或无归属索引");
        Path peer=Files.createDirectory(saves.resolve("peer"));
        String peerKey=StableWorldIdentity.loadOrCreate(peer);
        SerialRouteStore.write(global,PLAN,route(peerKey,88),TREE);
        StationBindings.write(global,StationBindings.empty(PLAN,peerKey,"old",PLAYER,0),TREE);
        expect(load(instance,peer),88);
        Object base=load(instance,first);
        expect(base,12);
        check(Arrays.equals(original,Files.readAllBytes(source)),"原始文件不可改写");
        Object fresh=load(instance,other);expect(fresh,-1);
        check(!Files.exists(stations(fresh).resolve(source.getFileName())),"不能把其他存档的配置复制给新档");
        Files.write(data(base).resolve("task-runtime.json"),new byte[]{1});
        Files.write(data(base).resolve("serial-route-run-old.json"),new byte[]{1});
        Files.write(data(base).resolve("catalyst-run-old.json"),new byte[]{1});
        Files.write(data(base).resolve("serial-route-runtime.json"),new byte[]{2});
        Files.write(data(base).resolve("serial-route-count-1.json"),new byte[]{3});
        Files.write(Files.createDirectory(data(base).resolve("history")).resolve("old"),new byte[]{4});
        Path partial=copy(first,saves.resolve("partial"));
        try{
            StableWorldIdentity.open(partial,(src,dst,from,to)->{
                new SaveConfigurationImport(instance).prepare(src,dst,from,to);
                Path root=dst.getParent();
                Path archive=Files.createDirectory(root.resolve("runtime-backup-"+to.substring(0,36)));
                Files.move(root.resolve("task-runtime.json"),archive.resolve("task-runtime.json"));
                throw new java.io.IOException("模拟部分归档");
            });
        }catch(java.io.IOException stopped){check("模拟部分归档".equals(stopped.getMessage()),stopped.toString());}
        Object resumed=load(instance,partial);
        expect(resumed,12);
        Path archived=data(resumed).resolve("runtime-backup-"+key(resumed).substring(0,36));
        check(Files.readAllBytes(archived.resolve("task-runtime.json"))[0]==1
                &&Files.readAllBytes(archived.resolve("history/old"))[0]==4,"部分归档重试保留全部记录");
        Path second=copy(first,saves.resolve("second"));
        Path backup=copy(first,instance.resolve("backup"));
        for(boolean published:new boolean[]{false,true}){
            Path interruptedCopy=copy(first,saves.resolve("phase-"+published));
            try{
                StableWorldIdentity.open(interruptedCopy,(src,dst,from,to)->{
                    if(published){new SaveConfigurationImport(instance).prepare(src,dst,from,to);}
                    else{Files.move(src,src.resolveSibling("stations-backup-"+to.substring(0,36)));}
                    throw new java.io.IOException("模拟中断");
                });
                throw new AssertionError("预期中断");
            }catch(java.io.IOException interrupted){check("模拟中断".equals(interrupted.getMessage()),interrupted.toString());}
            expect(load(instance,interruptedCopy),12);
        }
        Path retry=copy(first,saves.resolve("retry"));
        Path copiedRoute=retry.resolve("data/gtnhwalking/stations").resolve(source.getFileName());
        Files.write(copiedRoute,new byte[]{1});
        for(int i=0;i<2;i++){
            try{load(instance,retry);throw new AssertionError("损坏路线不应发布半份配置");}
            catch(java.io.IOException|IllegalArgumentException expectedFailure){/* 保留旧身份等待恢复。 */}
        }
        try(java.util.stream.Stream<Path> entries=Files.list(retry.resolve("data/gtnhwalking"))){
            check(entries.noneMatch(path->path.getFileName().toString().startsWith("copy-")),"配置不得落到存档外的副本目录");
        }
        check(Files.isDirectory(retry.resolve("data/gtnhwalking/stations")),"中断后保留当前存档配置目录");
        Files.write(copiedRoute,original);
        expect(load(instance,retry),12);
        SerialRouteStore.write(stations(base),PLAN,route(world,33),TREE);
        expect(load(instance,first),33);
        Object clone=load(instance,second);
        check(!key(clone).equals(world),"复制存档必须获得独立身份");
        expect(clone,12);
        check(get(clone,"saved")==null&&"".equals(get(clone,"legacyLoadError"))&&Boolean.FALSE.equals(get(clone,"serialNeedsReview"))
                &&!Files.exists(data(clone).resolve("catalyst-run-old.json")),"副本不继承活动任务、未决动作和借还记录");
        check(!Files.exists(data(clone).resolve("task-runtime.json"))
                &&!Files.exists(data(clone).resolve("serial-route-runtime.json"))
                &&!Files.exists(data(clone).resolve("serial-route-run-old.json"))
                &&!Files.exists(data(clone).resolve("history")),"副本活动目录不加载旧运行现场");
        try(java.util.stream.Stream<Path> entries=Files.list(data(clone))){
            check(entries.anyMatch(path->path.getFileName().toString().startsWith("stations-backup-")),"副本保留原配置备份");
        }
        Path archive=data(clone).resolve("runtime-backup-"+key(clone).substring(0,36));
        for(String name:Arrays.asList("task-runtime.json","serial-route-run-old.json","serial-route-runtime.json",
                "serial-route-count-1.json","catalyst-run-old.json","history/old")){
            check(Arrays.equals(Files.readAllBytes(data(base).resolve(name)),Files.readAllBytes(archive.resolve(name))),
                    "副本运行历史必须逐字节保留 "+name);
        }
        SerialRouteStore.write(stations(clone),PLAN,route(key(clone),55),TREE);
        expect(load(instance,second),55);expect(load(instance,first),33);
        Object third=load(instance,copy(second,saves.resolve("third")));
        expect(third,55);
        check(!key(third).equals(key(clone))&&!key(third).equals(world),"再次复制仍独立");
        Files.delete(stations(base).resolve(source.getFileName()));
        expect(load(instance,first),-1);
        check(Arrays.equals(original,Files.readAllBytes(source)),"不得从全局备份复活已移除配置");
        Files.move(first,instance.resolve("retired-first"));
        Files.move(backup,first);
        SerialRouteStore.write(global,PLAN,route(world,99),TREE);
        expect(load(instance,first),12);
        expect(load(instance,second),55);
        Path interrupted=Files.createDirectory(saves.resolve("interrupted"));
        Files.createDirectories(interrupted.resolve("data/gtnhwalking/stations"));
        Object recovered=load(instance,interrupted);
        check(key(load(instance,interrupted)).equals(key(recovered)),"新存档创建空目录后中断仍可重开");
        expect(recovered,-1);
        try(TaskRuntimeHost host=new TaskRuntimeHost(instance)){
            Field ready=TaskRuntimeHost.class.getDeclaredField("ready");
            ready.setAccessible(true);
            ready.set(host,recovered);
            SaveBookmarkIndex.load(stations(recovered));
            try{
                host.writeSerialRoute(PLAN,route(key(recovered),44)).get();
                throw new AssertionError("过期写入不应落盘");
            }catch(java.util.concurrent.ExecutionException stale){
                check(stale.getCause() instanceof java.io.IOException,stale.toString());
            }
            check(SerialRouteStore.read(stations(recovered),PLAN,key(recovered),PLAYER,0)==null,"不得改写重开的存档");
        }
        System.out.println("SaveLocalConfigurationTest passed");
    }
}
