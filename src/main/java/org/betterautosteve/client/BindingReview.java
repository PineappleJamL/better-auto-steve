package org.betterautosteve.client;

import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 只在本地界面与服务端间传递。报告既不持有执行会话，也不能恢复任务。 */
final class BindingReview {
    static final class Check {
        private final String episode;
        private final List<Job> jobs;
        private final BindingScan scan;
        Check(String episode,Iterable<Job> trees){
            this.episode=episode;
            jobs=new ArrayList<>();
            for(Job job:trees){jobs.add(job);}
            scan=new BindingScan(jobs);
        }
        BindingReview poll(BindingScan.Probe probe)throws Exception{
            return scan.tick(probe)?new BindingReview(this):null;
        }
    }
    final String token=UUID.randomUUID().toString();
    private final String episode;
    private final List<Job> jobs;
    final List<BindingScan.Issue> issues;
    private BindingReview(Check check){
        episode=check.episode;jobs=check.jobs;issues=check.scan.issues();
    }
    boolean invalid(){return issues.stream().anyMatch(row->!row.unknown);}
    boolean current(Map<String,Object> state){
        SerialRoute root=jobs.get(0).route;
        return state.get("bindingReview")==this&&"READY".equals(state.get("hostState"))
                &&episode.equals(state.get("episode"))&&root.worldKey.equals(state.get("worldKey"))
                &&root.playerUuid.equals(state.get("playerUuid"))&&Integer.valueOf(root.dimension).equals(state.get("dimension"))
                &&Boolean.FALSE.equals(state.get("serialRouteRunning"))&&!Boolean.TRUE.equals(state.get("configuredStartPending"))
                &&!TaskControlClient.runningTask(state);
    }
    Map<String,Object> selection(int index,Map<String,Object> state){
        if(!current(state)||index<0||index>=issues.size()){return null;}
        BindingScan.Issue row=issues.get(index);
        if(row.unknown||row.job!=jobs.get(0)&&row.job.source==null){return null;}
        Map<String,Object> result=new LinkedHashMap<>(state);
        result.put("bindingReviewIndex",index);result.put("chainReviewToken",token);
        result.put("problemTreeScope",row.job.scope);result.put("problemRecipeId",row.recipeId);
        result.put("problemNodeId",row.nodeId);
        result.put("supplyBookmarkSource",row.job.source);
        return Collections.unmodifiableMap(result);
    }
    boolean matchesRoute(int index,String scope,SerialRoute route){
        BindingScan.Issue issue=issues.get(index);
        return !issue.unknown&&issue.job.scope.equals(scope)&&SerialRouteStore.sameRoute(issue.job.route,route);
    }
    Check afterSave(int index,String scope,SerialRoute route){
        BindingScan.Issue issue=issues.get(index);
        Job prior=issue.job;
        if(issue.unknown||!prior.scope.equals(scope)||!prior.route.worldKey.equals(route.worldKey)
                ||!prior.route.playerUuid.equals(route.playerUuid)||prior.route.dimension!=route.dimension){
            throw new IllegalStateException("修复的任务或世界已变化");
        }
        List<Job> next=new ArrayList<>(jobs);
        next.set(next.indexOf(prior),new Job(scope,prior.plan,route,prior.source,prior.stations,prior.target));
        return new Check(episode,next);
    }
}
