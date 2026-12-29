package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.io.IOException;
import java.nio.file.Path;

/** 文件队列上的一次仓储操作。执行快照只给本轮任务，绝不作为书签独立配置回写。 */
final class StorageProfileOperation {
    final StorageProfiles library;
    final StationBindings independent;
    final Path converted;

    StorageProfileOperation(StorageProfiles library,StationBindings independent,Path converted){
        this.library=library;this.independent=independent;this.converted=converted;
    }

    static StationBindings resolve(Path folder,ExecutionPlan plan,String world,String episode,String player,
            int dimension,String scope,StationBindings local)throws IOException {
        StationBindings base=local==null?StationBindings.empty(plan,world,episode,player,dimension):local;
        if(!world.equals(base.worldKey)||!episode.equals(base.episode)||!player.equals(base.playerUuid)
                ||dimension!=base.dimension||base.plan!=plan&&!StationBindings.sameConfigurationTree(base.plan,plan)){
            throw new IOException("仓储配置不属于当前玩家、世界或合成树");
        }
        StationBindings resolved=StorageProfiles.resolve(folder,scope,base);
        return resolved==base?local:resolved;
    }

    static StorageProfileOperation save(Path folder,String scope,StationBindings local,StorageProfiles previous,
            StorageProfiles edited,boolean convert)throws IOException {
        StationBindings after=convert?local.withoutStorage():local;
        // 只有本书签引入新许可才预核合并。删除、撤销引用和纯改名不能被原有冲突卡住。
        java.util.Set<StationBindings> prior=new java.util.HashSet<>();
        for(String name:previous.selected(scope)){prior.add(previous.profiles.get(name));}
        for(String name:edited.selected(scope)){
            if(!prior.contains(edited.profiles.get(name))){edited.apply(scope,after);break;}
        }
        synchronized(SaveBookmarkIndex.class){
            StorageProfiles saved=edited.save(folder);
            if(!convert){return new StorageProfileOperation(saved,local,null);}
            // 先确保持久引用，再移出独立仓储。中断时最多保留两份相同许可，执行端按物理位置去重。
            try{return new StorageProfileOperation(saved,after,StationBindings.write(folder,after,scope));}
            catch(IOException|RuntimeException failure){
                try{saved.restore(folder,previous);}
                catch(IOException|RuntimeException rollback){
                    IOException unknown=new IOException("转换结果未确认，请重新打开仓储配置核对两份保存",rollback);
                    unknown.addSuppressed(failure);throw unknown;
                }
                throw failure;
            }
        }
    }
}
