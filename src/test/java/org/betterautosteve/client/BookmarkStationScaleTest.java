package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

/** 书签站点可以共享树形，不能共享仓储授权，也不能沿用上次读取的运行代次。 */
public final class BookmarkStationScaleTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static String scope(int index){return "nei-group:"+new UUID(2L,index);}

    private static void write(Path folder,ExecutionPlan plan,int index,int x)throws Exception {
        ConfigurationDraft.Marker marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,x,4,2,5);
        StationBindings.write(folder,StationBindings.empty(plan,"world","saved",PLAYER,0).addStorageContainer(marker),scope(index));
    }

    private static void check(Path folder,ExecutionPlan plan,int index,int x,String episode)throws Exception {
        StationBindings value=StationBindings.readIndexed(folder,plan,"world",episode,PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),scope(index));
        if(value==null||value.storageContainers.get(0).x!=x||!value.episode.equals(episode)){
            throw new AssertionError("书签站点或运行代次错配 "+index);
        }
    }

    public static void main(String[] args)throws Exception {
        Path folder=Files.createTempDirectory(Paths.get("build"),"station-scale-");
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(
                0,"press","plate",1,1,Collections.singletonMap("ingot",1L),Collections.emptyMap(),
                Collections.emptyList(),true)),Collections.singletonList(0));
        Path groups=folder.resolve("bookmark-groups");
        try{
            int count=0;
            for(int size:new int[]{100,500,1000}){
                for(;count<size;count++){write(folder,plan,count,count);}
                long[] elapsed=new long[5];
                for(int pass=-1;pass<elapsed.length;pass++){
                    String episode="current-"+pass;
                    long start=System.nanoTime();
                    for(int i=0;i<size;i++){check(folder,plan,i,i,episode);}
                    if(pass>=0){elapsed[pass]=System.nanoTime()-start;}
                }
                Arrays.sort(elapsed);
                System.out.println("station_groups="+size+" median_us="+elapsed[2]/1000);
            }
            write(folder,plan,998,997);
            check(folder,plan,998,997,"new");
            check(folder,plan,999,999,"new");
        }finally{
            if(Files.isDirectory(groups)){
                try(java.nio.file.DirectoryStream<Path> files=Files.newDirectoryStream(groups)){
                    for(Path file:files){Files.delete(file);}
                }
                Files.delete(groups);
            }
            Files.delete(folder);
        }
    }
}
