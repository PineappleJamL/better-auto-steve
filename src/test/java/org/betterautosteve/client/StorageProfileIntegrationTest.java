package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

/** 真实书签索引、共享库和独立站点文件一起读写，验证执行快照不会反写书签。 */
public final class StorageProfileIntegrationTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WORLD=PLAYER+":"+String.join("",Collections.nCopies(64,"1"));
    private static final String ROOT="nei-group:"+PLAYER,CHILD="nei-group:00000000-0000-0000-0000-000000000002";
    private static final ExecutionPlan PLAN=ExecutionPlan.compile("plan",Collections.singletonList(
            new ExecutionPlan.Node(0,"press","plate",1,1,Collections.singletonMap("ingot",1L),
            Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
    private static final StationBindings EMPTY=StationBindings.empty(PLAN,WORLD,"episode",PLAYER,0);
    private static int checks;
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    private static StationBindings read(Path folder,String scope,StationBindings local)throws Exception {
        return StorageProfileOperation.resolve(folder,PLAN,WORLD,"episode",PLAYER,0,scope,local);
    }
    public static void main(String[] args)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"profile-integration-").toRealPath();
        SaveBookmarkIndex.load(folder);
        StationBindings one=EMPTY.putStorageContainer(Endpoint.inventory(WORLD,0,1,64,1,8,0,1),8,Arrays.asList(0,2));
        StationBindings two=EMPTY.putStorageContainer(Endpoint.inventory(WORLD,0,2,64,1,8,0,1),8,Arrays.asList(1,3));
        check(read(folder,ROOT,null)==null,"无站点和引用时保持原行为");
        StorageProfiles before=StorageProfiles.load(folder,one);
        StorageProfiles edited=before.put(null,"原料",one).toggle(ROOT,"原料").toggle(CHILD,"原料");
        Path conflict=Files.createFile(folder.resolve("bookmark-groups"));
        try{
            StorageProfileOperation.save(folder,ROOT,one,before,edited,true);
            throw new AssertionError("独立仓储写入失败应中止转换");
        }catch(java.io.IOException expected){
            check(read(folder,ROOT,null)==null,"转换失败回滚共享引用");
        }
        Files.delete(conflict);
        StationBindings.write(folder,one,ROOT);
        StorageProfileOperation result=StorageProfileOperation.save(folder,ROOT,one,before,edited,true);
        StationBindings local=StationBindings.readIndexed(folder,PLAN,WORLD,"episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),ROOT);
        check(local.storageCount()==0&&result.independent.storageCount()==0,"转换成功才从独立文件移出");
        check(read(folder,ROOT,local).storageCount()==1&&read(folder,CHILD,null).storageCount()==1,"主树和无独立仓储补料树都能读");
        check(read(folder,CHILD,one).storageCount()==1&&read(folder,ROOT,two).storageCount()==2,"同址去重，不同址合并");
        StorageProfiles changed=result.library.put("原料","基地",two).save(folder);
        check(read(folder,ROOT,local).storageContainers.get(0).x==2&&read(folder,CHILD,null).storageContainers.get(0).x==2,
                "下一轮读取最新成员");
        changed.delete("基地").save(folder);
        check(read(folder,ROOT,local)==local&&read(folder,CHILD,null)==null,"删除后两棵树均无残留，保留独立配置");
        StorageProfiles pair=StorageProfiles.load(folder,EMPTY).put(null,"甲",one).put(null,"乙",two)
                .put(null,"丙",two).toggle(ROOT,"甲").toggle(ROOT,"乙").toggle(ROOT,"丙").save(folder);
        StationBindings conflictLocal=EMPTY.putStorageContainer(Endpoint.inventory(WORLD,0,2,64,1,8,0,1),8,Arrays.asList(0,3));
        pair=pair.put(null,"未引用",one).save(folder);
        StorageProfileOperation unrelated=StorageProfileOperation.save(folder,ROOT,conflictLocal,pair,pair.delete("未引用"),false);
        check(!unrelated.library.profiles.containsKey("未引用"),"当前书签冲突不阻止删除无关仓储");
        pair=unrelated.library;
        StorageProfiles rename=pair.put("甲","主库",pair.profiles.get("甲"));
        pair=StorageProfileOperation.save(folder,ROOT,conflictLocal,pair,rename,false).library;
        check(pair.selected(ROOT).contains("主库"),"冲突时仍能仅改名");
        StorageProfileOperation unlinked=StorageProfileOperation.save(folder,ROOT,conflictLocal,pair,pair.toggle(ROOT,"乙"),false);
        check(unlinked.library.selected(ROOT).size()==2,"其他配置仍冲突时可以先逐套取消");
        StorageProfiles last=unlinked.library.toggle(ROOT,"丙").save(folder);
        StationBindings legacy=EMPTY.replaceSlots(0,org.betterautosteve.task.TaskConfiguration.Role.SOURCE,
                Endpoint.inventory(WORLD,0,2,64,1,8,0,1),8,Collections.singletonList(3));
        StationBindings combined=read(folder,ROOT,legacy);
        check(combined.bindings.size()==1&&combined.bindings.get(0).endpoint.slot==3&&combined.storageCount()==1,
                "异址旧来源保留原槽位，允许另行引用共享仓储");
        try{combined.toData();throw new AssertionError("不能把本轮叠加仓储反写旧配置");}
        catch(IllegalStateException expected){checks++;}
        check(last.references("主库",Collections.singleton(CHILD))==0,"已删除书签不计入影响数量");
        System.out.println("StorageProfileIntegrationTest: "+checks+" checks passed");
    }
}
