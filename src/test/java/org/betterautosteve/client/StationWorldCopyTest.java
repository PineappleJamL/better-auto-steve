package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskConfiguration.Role;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

public final class StationWorldCopyTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String GROUP="nei-group:00000000-0000-0000-0000-000000000002";
    private static final String FROM="old",TO="new-world";
    private StationWorldCopyTest(){}

    private static StationBindings fixture(ExecutionPlan plan,String world){
        Endpoint chest=Endpoint.doubleChest(world,0,3,72,5,1,0);
        Address tank=new Address(world,0,9,64,2,0);
        return StationBindings.empty(plan,world,"episode",PLAYER,0)
                .putStorageContainer(chest,54,Arrays.asList(0,53))
                .withAutomaticAccess(-1,Role.SOURCE,chest,Collections.singletonMap(-1,Arrays.asList(0,53)))
                .putReceivingConfiguration(0,Endpoint.inventory(world,0,8,64,3,4,0,2),4,Arrays.asList(1,3),
                        SlotSelectionRange.Mode.SPECIFIED,Collections.singletonList(3))
                .putFluidPort(0,Role.SOURCE,"5:water:null",new Address(world,0,2,64,4,3))
                .putFluidStore(tank)
                .withGraphOrder(Arrays.asList(LogisticsConfigurationGraph.fluidSourceId(tank),"storage:"+chest.physicalInventoryId()));
    }

    private static Path index(Path directory,ExecutionPlan plan,String world,boolean legacy)throws Exception{
        Method method=StationBindings.class.getDeclaredMethod("latestPath",Path.class,ExecutionPlan.class,
                String.class,String.class,int.class,boolean.class);
        method.setAccessible(true);
        return (Path)method.invoke(null,directory,plan,world,PLAYER,0,legacy);
    }

    public static void main(String[] args)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,FROM,"product",1,1,
                Collections.singletonMap("worldKey",1L),Collections.emptyMap(),Collections.singletonMap("5:water:null",144L),
                Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        Path base=Files.createTempDirectory(Paths.get("build"),"station-copy-");
        Path source=Files.createDirectory(base.resolve("source")),target=Files.createDirectory(base.resolve("target"));
        Path copiedGroups=Files.createDirectory(target.resolve("bookmark-groups"));
        StationBindings original=fixture(plan,FROM),expected=fixture(plan,TO);
        Path history=StationBindings.write(source,original,GROUP);
        Path latest=history.resolveSibling(StationBindings.readLatest(source,plan,FROM,"episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),GROUP).name);
        byte[] before=Files.readAllBytes(latest);
        assert StationBindings.copyForWorld(latest,copiedGroups,"unrelated",TO)==null;
        Path copy=StationBindings.copyForWorld(latest,copiedGroups,FROM,TO);
        assert !copy.getFileName().equals(latest.getFileName());
        StationBindings read=StationBindings.readIndexed(target,plan,TO,"episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),GROUP);
        assert expected.toData().equals(read.toData()):"双箱、授权、流体仓储、图顺序及同名配方字段必须精确保留";
        assert StationBindings.readIndexed(target,plan,FROM,"episode",PLAYER,0,
                Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),GROUP)==null;
        assert history.getFileName().equals(StationBindings.copyForWorld(history,copiedGroups,FROM,TO).getFileName());
        assert Arrays.equals(before,Files.readAllBytes(latest));
        Path migrated=StationBindings.copyForWorld(latest,base,FROM,FROM);
        assert Arrays.equals(before,Files.readAllBytes(migrated))&&!Files.isSameFile(latest,migrated);
        Path unscoped=StationBindings.write(source,original);
        assert unscoped.getFileName().equals(StationBindings.copyForWorld(unscoped,target,FROM,TO).getFileName());
        for(boolean legacy:new boolean[]{false,true}){
            Path from=index(source,plan,FROM,legacy);
            if(legacy){Files.copy(unscoped,from);}
            Path result=StationBindings.copyForWorld(from,target,FROM,TO);
            assert result.equals(index(target,plan,TO,legacy));
            assert expected.toData().equals(StationBindings.read(result,plan,TO,"episode",PLAYER,0,Collections.emptyList()).toData());
        }
        Path bad=Files.copy(latest,latest.resolveSibling("station-group-latest-"+String.format("%064d",0)+".json"));
        reject(bad,base);
        String malformed=new String(before,StandardCharsets.UTF_8);
        int last=malformed.lastIndexOf("\"worldKey\"");
        Files.write(latest,(malformed.substring(0,last)+malformed.substring(last).replace("\"old\"","\"foreign\"")).getBytes(StandardCharsets.UTF_8));
        reject(latest,base);
        System.out.println("StationWorldCopyTest passed");
    }
    private static void reject(Path source,Path directory)throws Exception{
        try{StationBindings.copyForWorld(source,directory,FROM,TO);throw new AssertionError("不允许迁移身份不符的配置");}
        catch(IOException expected){ /* 不迁移无效绑定 */ }
    }
}
