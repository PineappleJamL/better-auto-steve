package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;

/** 只为可见书签请求角标。结果仅供显示，不能作为执行或恢复配置的凭据。 */
final class BookmarkBadges {
    private final LinkedHashMap<String,Set<String>> known=new LinkedHashMap<>(32,.75f,true);
    private final Set<NeiSupplyCatalog.BadgeRow> checks=new java.util.LinkedHashSet<>();
    private Object owner,screen;
    private String episode,world,player,requested,loading;
    private int dimension,delay;
    private FutureTask<Set<String>> pending;

    boolean active(Object gui){return gui!=null&&gui==screen&&owner!=null;}
    void clear(){
        owner=null;screen=null;requested=null;known.clear();checks.clear();discard();
    }
    private void discard(){
        if(pending!=null){pending.cancel(false);}
        pending=null;loading=null;
    }
    private void remember(String scope,Set<String> keys){
        known.put(scope,keys);
        if(known.size()>512){known.remove(known.keySet().iterator().next());}
    }
    void saved(String scope,ExecutionPlan plan,SerialRoute saved){
        if(scope==null||owner==null||saved==null||!world.equals(saved.worldKey)
                ||!player.equals(saved.playerUuid)||dimension!=saved.dimension){return;}
        if(scope.equals(loading)){discard();}
        if(scope.equals(requested)){requested=null;}
        if(plan==null){known.remove(scope);return;}
        remember(scope,SerialRouteStore.configuredRecipes(plan,saved));
    }
    // 绘制只登记可见项，不在渲染线程每帧遍历 NBT。冷门的第三方栈每刻至多序列化一项。
    boolean visible(NeiSupplyCatalog.BadgeRow row){
        if(checks.size()<1024){checks.add(row);}
        return row.valid;
    }
    private void verifyVisible(){
        if(checks.isEmpty()){return;}
        long deadline=System.nanoTime()+500000L;
        java.util.Iterator<NeiSupplyCatalog.BadgeRow> it=checks.iterator();
        for(int i=0;i<16&&it.hasNext();i++){
            NeiSupplyCatalog.BadgeRow row=it.next();it.remove();
            row.check();
            if(row.fallback()||System.nanoTime()>=deadline){break;}
        }
    }
    boolean configured(String scope,String recipe){
        if(scope==null||recipe==null||screen==null){return false;}
        Set<String> keys=known.get(scope);
        if(keys!=null){return keys.contains(recipe);}
        if(requested==null&&pending==null){requested=scope;}
        return false;
    }

    void tick(Object index,String session,String key,String uuid,int dim,Path folder,Object current,Executor files){
        if(index==null||session==null||key==null||uuid==null){clear();return;}
        if(owner!=index||!Objects.equals(session,episode)||!Objects.equals(world,key)||!Objects.equals(player,uuid)||dimension!=dim){
            clear();owner=index;episode=session;world=key;player=uuid;dimension=dim;
        }
        if(screen!=current){screen=current;requested=null;delay=2;checks.clear();}
        if(pending!=null&&pending.isDone()){
            try{remember(loading,pending.get());}
            catch(ExecutionException invalid){remember(loading,Collections.emptySet());}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
            finally{pending=null;loading=null;}
        }
        String scope=requested;requested=null;
        if(current==null||delay>0&&--delay>0){return;}
        verifyVisible();
        if(scope==null||pending!=null){return;}
        // 后台只接收不可变的存档路径与身份，不访问游戏对象或 NEI。
        loading=scope;
        pending=new FutureTask<>(()->SerialRouteStore.configuredRecipes(folder,key,uuid,dim,scope));
        try{files.execute(pending);}
        catch(RejectedExecutionException busy){discard();}
    }
}
