package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

/** 以临时存档验证共享引用、交叉权限、写冲突和完整副本迁移。 */
public final class StorageProfilesTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String OTHER="00000000-0000-0000-0000-000000000002";
    private static final String WORLD=PLAYER+":"+String.join("",Collections.nCopies(64,"1"));
    private static final String COPY=OTHER+":"+String.join("",Collections.nCopies(64,"2"));
    private static final String A="nei-group:"+PLAYER,B="nei-group:"+OTHER;
    private static final ExecutionPlan PLAN=ExecutionPlan.compile("plan",Collections.singletonList(
            new ExecutionPlan.Node(0,"press","plate",1,1,Collections.singletonMap("ingot",1L),
                    Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
    private static final StationBindings BASE=empty(WORLD,PLAYER,0);
    private static int checks;

    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"profiles-").toRealPath();
        Path folder=Files.createDirectory(root.resolve("stations"));
        SaveBookmarkIndex.load(folder);
        StorageProfiles empty=StorageProfiles.load(folder,BASE);
        check(empty.profiles.isEmpty()&&empty.selected(A).isEmpty(),"首次打开不登记任何仓储");
        check(StorageProfiles.resolve(folder,A,BASE)==BASE,"无引用不写入或扩展现存配置");
        StationBindings one=storage(1),two=storage(2);
        StationBindings both=one.putFluidStore(new GenericFluidPort.Address(WORLD,0,5,64,0,0));
        StorageProfiles added=empty.put(null,"原料",both).put(null,"副仓",two)
                .toggle(A,"原料").toggle(A,"副仓").toggle(B,"原料");
        check(empty.profiles.isEmpty()&&added.references("原料")==2,"加载快照不可变且引用准确");
        check(added.apply(A,one).storageCount()==3,"独立、共享物品和流体仓储合并去重");
        reject(()->added.put(null,"原料",two),"不能以重名覆盖");
        reject(()->added.put("原料","副仓",two),"不能以重命名覆盖");
        reject(()->added.put(null," ",one),"名称不能为空");
        reject(()->added.put(null,"§4原料",one),"名称不能伪造状态颜色");
        reject(()->added.put(null,"断开的代理项\uD800",one),"名称不能在 UTF-8 保存后变成其他内容");
        reject(()->added.put(null,"空配置",BASE),"配置至少含一个可复用仓储");
        StationBindings different=BASE.putStorageContainer(Endpoint.inventory(WORLD,0,1,64,0,8,0,1),8,Arrays.asList(0,4));
        reject(()->added.apply(A,different),"不同槽位授权不能混合");
        reject(()->added.toggle("bad","原料"),"引用必须有可信书签组身份");
        reject(()->added.toggle(A,"不存在"),"不能引用不存在的配置");
        reject(()->added.apply(A,empty(WORLD,OTHER,0)),"禁止跨玩家套用");
        reject(()->added.apply(A,empty(WORLD,PLAYER,1)),"禁止跨维度套用");
        added.save(folder);
        reject(()->empty.put(null,"冲突",one).save(folder),"并发首次写入不能覆盖新文件");
        check(StorageProfiles.load(folder,empty(WORLD,OTHER,0)).profiles.isEmpty(),"玩家隔离");
        check(StorageProfiles.load(folder,empty(WORLD,PLAYER,1)).profiles.isEmpty(),"维度隔离");
        reject(()->StorageProfiles.load(folder,empty(COPY,PLAYER,0)),"世界不匹配时拒绝读取");
        StorageProfiles current=StorageProfiles.load(folder,BASE);
        check(current.selected(A).equals(new java.util.LinkedHashSet<>(Arrays.asList("原料","副仓"))),"同一书签可引用多个配置");
        check(StorageProfiles.resolve(folder,A,one).storageCount()==3,"重载后仍去重");
        check(StorageProfiles.resolve(folder,B,BASE).fluidStores().size()==1,"补料树读取共享流体仓储");
        current.put("原料","主基地",storage(4)).save(folder);
        StorageProfiles stale=current;
        reject(()->stale.delete("原料").save(folder),"迟到删除不能覆盖重命名");
        current=StorageProfiles.load(folder,BASE);
        check(current.references("主基地")==2&&current.selected(B).equals(Collections.singleton("主基地")),"重命名同步更新所有引用");
        check(StorageProfiles.resolve(folder,B,BASE).storageContainers.get(0).x==4,"修改同步到所有引用");
        check(current.toggle(A,"主基地").references("主基地")==1,"单树取消不影响其它树");
        StorageProfiles deleted=current.delete("主基地");
        check(deleted.selected(A).equals(Collections.singleton("副仓"))&&deleted.selected(B).isEmpty(),"删除只解除被删除的引用");
        check(deleted.apply(B,one)==one,"保留书签自有独立仓储");
        StorageProfiles snapshot=current;
        SaveBookmarkIndex.load(folder);
        reject(()->snapshot.delete("主基地").save(folder),"同目录重载后旧代次不能写回");
        StorageProfiles populated=StorageProfiles.load(folder,BASE).put("主基地","主基地",both);
        for(int i=0;i<1000;i++){populated=populated.toggle("nei-group:"+new UUID(8L,i),"主基地");}
        populated.save(folder);
        check(StorageProfiles.load(folder,BASE).references("主基地")==1002,"跨越旧书签组上限仍可计数");
        new SaveConfigurationImport(root).prepare(folder,folder,WORLD,COPY);
        StationBindings copied=StorageProfiles.resolve(folder,B,empty(COPY,PLAYER,0));
        check(copied.storageCount()==2&&COPY.equals(copied.storageContainers.get(0).worldKey)
                &&COPY.equals(copied.fluidStores().get(0).worldKey),"副本内物品、流体与引用都归新世界");
        check(StorageProfiles.load(root.resolve("stations-backup-"+OTHER),BASE).references("主基地")==1002,
                "副本迁移保留原文件和所有引用");
        Path source;
        try(java.nio.file.DirectoryStream<Path> files=Files.newDirectoryStream(folder,"storage-profiles-*.json")){
            source=files.iterator().next();
        }
        byte[] before=Files.readAllBytes(source);
        String data=new String(before,StandardCharsets.UTF_8);
        Files.write(source,("{\"schema\":1,"+data.substring(1)).getBytes(StandardCharsets.UTF_8));
        reject(()->StorageProfiles.resolve(folder,B,empty(COPY,PLAYER,0)),"重复字段不能借缓存恢复旧授权");
        Path stage=Files.createDirectory(root.resolve("stage"));
        int tank=data.indexOf(COPY,data.indexOf("\"tanks\":[{"));
        check(tank>=0,"测试样本含流体位置");
        Files.write(source,(data.substring(0,tank)+WORLD+data.substring(tank+COPY.length())).getBytes(StandardCharsets.UTF_8));
        reject(()->StorageProfiles.copyForWorld(source,stage,COPY,WORLD),"嵌套仓储位置跨世界不能随副本迁移");
        reject(()->StorageProfiles.resolve(folder,B,empty(COPY,PLAYER,0)),"命中缓存后文件损坏不能继续使用原仓储");
        check(Files.notExists(stage.resolve(source.getFileName())),"不发布损坏的配置");
        Files.write(source,before);
        check(StorageProfiles.resolve(folder,B,empty(COPY,PLAYER,0)).storageCount()==2,"配置修复后可重新加载");
        Path global=Files.createDirectories(root.resolve("config/gtnhwalking/stations"));
        Files.copy(source,global.resolve(source.getFileName()));
        Path fresh=Files.createDirectory(root.resolve("fresh")).resolve("stations");
        new SaveConfigurationImport(root).prepare(null,fresh,COPY,COPY);
        check(StorageProfiles.load(fresh,empty(COPY,PLAYER,0)).profiles.isEmpty(),"旧全局目录无权授予共享仓储");
        System.out.println("StorageProfilesTest: "+checks+" checks passed");
    }

    private static StationBindings empty(String world,String player,int dimension){
        return StationBindings.empty(PLAN,world,"episode",player,dimension);
    }
    private static StationBindings storage(int x){
        return BASE.putStorageContainer(Endpoint.inventory(WORLD,0,x,64,0,8,0,1),8,Arrays.asList(0,3));
    }
    private static void check(boolean value,String reason){if(!value){throw new AssertionError(reason);}checks++;}
    private interface Attempt {void run()throws Exception;}
    private static void reject(Attempt attempt,String why)throws Exception {
        try{attempt.run();throw new AssertionError(why);}
        catch(IOException|IllegalArgumentException expected){checks++;}
    }
}
