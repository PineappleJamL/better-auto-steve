package org.betterautosteve.task;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 用真实书签组路线文件复验多层链接。计时只覆盖重读与重绑，不包含生成数据、行走或机器加工。 */
public final class LinkedBookmarkScaleTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final Endpoint SLOT=Endpoint.inventory("world",0,1,64,0,8,5,1);
    private static String scope(int i){return "nei-group:"+new UUID(1L,i);}
    private static ExecutionPlan plan(int i){
        return ExecutionPlan.compile("snapshot-"+i,Collections.singletonList(new ExecutionPlan.Node(0,
                "recipe-"+i,"part-"+i,1,1,Collections.singletonMap("part-"+(i+1),1L),
                Collections.emptyMap(),Collections.emptyList(),true)),Collections.singletonList(0));
    }
    private static SerialRoute route(int i){
        String input="part-"+(i+1);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"recipe-"+i,
                Arrays.asList("feed","collect"),Collections.singletonMap(
                SerialRecipeConfiguration.itemKey(SLOT,input),SerialRecipeConfiguration.Capacity.item(64,64)));
        SerialRoute route=new SerialRoute("world",PLAYER,0,Arrays.asList(
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,input,1,SLOT,null),
                new SerialRoute.Node("collect",SerialRoute.Kind.ITEM_OUTPUT,"part-"+i,1,SLOT.inventorySlot(8,6,1),null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        return i%10==9?route:route.withSupplyLinks(Collections.singletonList(
                new SupplyLink(false,input,input,scope(i+1),"recipe-"+(i+1))));
    }
    private static SerialRoute read(Path folder,ExecutionPlan plan,int i)throws IOException{
        return SerialRouteStore.readForSupply(folder,plan,"world",PLAYER,0,scope(i));
    }
    public static void main(String[] args)throws Exception{
        Path folder=Files.createTempDirectory(Paths.get("build"),"linked-scale-");
        List<Path> files=new ArrayList<>();
        List<ExecutionPlan> plans=new ArrayList<>();
        Set<String> scopes=new LinkedHashSet<>();
        try{
            for(int size:new int[]{100,500,1000}){
                for(int i=plans.size();i<size;i++){
                    plans.add(plan(i));scopes.add(scope(i));
                    files.add(SerialRouteStore.write(folder,plans.get(i),route(i),scope(i)));
                }
                long[] nanos=new long[5];
                for(int pass=-1;pass<nanos.length;pass++){
                    long start=System.nanoTime();
                    for(int i=0;i<size;i++){
                        SerialRoute current=read(folder,plans.get(i),i);
                        if(current.configuredRecipeCount()!=1||current.supplyLinks.size()!=(i%10==9?0:1)
                                ||i%10!=9&&!current.supplyLinks.get(0).treeScope.equals(scope(i+1))){
                            throw new AssertionError("链接错配 "+i);
                        }
                    }
                    if(pass>=0){nanos[pass]=System.nanoTime()-start;}
                }
                Arrays.sort(nanos);
                System.out.println("groups="+size+" links="+size*9/10+" median_us="+nanos[2]/1000);
            }
            Path file=files.get(0);
            FileTime time=Files.getLastModifiedTime(file);
            byte[] original=Files.readAllBytes(file);
            byte[] changed=new String(original,java.nio.charset.StandardCharsets.UTF_8)
                    .replace(scope(1),scope(2)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Files.write(file,changed);Files.setLastModifiedTime(file,time);
            if(!read(folder,plans.get(0),0).supplyLinks.get(0).treeScope.equals(scope(2))){
                throw new AssertionError("同时间同长度的外部改动未生效");
            }
            changed[0]=0;
            Files.write(file,changed);Files.setLastModifiedTime(file,time);
            try{read(folder,plans.get(0),0);throw new AssertionError("损坏配置沿用旧授权");}
            catch(IOException expected){ /* 拒绝损坏文件 */ }
            Files.write(file,original);
            if(!SerialRouteStore.readSavedCatalysts(folder,PLAYER,SLOT,scopes).isEmpty()){
                throw new AssertionError("未设置催化剂");
            }
            System.out.println("LinkedBookmarkScaleTest passed");
        }finally{
            for(Path file:files){Files.deleteIfExists(file);}
            Files.delete(folder);
        }
    }
}
