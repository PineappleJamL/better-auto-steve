package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** 第 43 步同一激光蚀刻机的另一棵树仅保存过催化剂槽，无需授权执行其配方。 */
public final class SavedCatalystTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String TREE="nei-group:00000000-0000-0000-0000-000000000019";
    static final Set<String> SCOPES=Collections.singleton(TREE);
    private static final String DIAMOND="23:gregtech:gt.metaitem.01:24500:null";
    private static final String ALTERNATIVE="23:gregtech:gt.metaitem.01:24515:null";
    private static final Endpoint LENS=Endpoint.inventory("world",180,14,65,27,11,6,2);

    private SavedCatalystTest() { }

    static Path save(Path folder,Endpoint slot,String item)throws Exception {
        String key=DIAMOND.equals(item)?"gt.recipe.laserengraver":"gt.recipe.fluidsolidifier";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(19,key,"product",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap(item,1L),1,false,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonList("product"),DIAMOND.equals(item)?
                Collections.singletonMap(item,Arrays.asList(item,ALTERNATIVE)):Collections.emptyMap());
        ExecutionPlan plan=ExecutionPlan.compile("other",Collections.singletonList(recipe),Collections.singletonList(19));
        SerialRoute.Node setup=new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(19,key,Collections.singletonList(setup.id),
                Collections.emptyMap());
        SerialRoute route=new SerialRoute(slot.worldKey,PLAYER,slot.dimension,Collections.singletonList(setup))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(
                        19,key,Collections.singletonMap(item,slot),setup.id)));
        return SerialRouteStore.write(folder,plan,route,TREE);
    }

    public static void main(String[] args)throws Exception {
        Path folder=Files.createTempDirectory("saved-catalyst");
        Path file=save(folder,LENS,DIAMOND);
        byte[] original=Files.readAllBytes(file);
        Set<String> expected=new HashSet<>(Arrays.asList(DIAMOND,ALTERNATIVE));
        if(!expected.equals(SerialRouteStore.readSavedCatalysts(folder,PLAYER,LENS,SCOPES))
                ||!SerialRouteStore.readSavedCatalysts(folder,"00000000-0000-0000-0000-000000000002",LENS,SCOPES).isEmpty()){
            throw new AssertionError("同玩家的完整绑定和候选才可取回，普通投入和产物不可取回");
        }
        for(Endpoint other:Arrays.asList(LENS.inventorySlot(11,6,3),LENS.inventorySlot(11,5,2),
                LENS.inventorySlot(12,6,2),Endpoint.inventory("world",180,15,65,27,11,6,2),
                Endpoint.inventory("world",0,14,65,27,11,6,2),Endpoint.inventory("other",180,14,65,27,11,6,2))){
            if(!SerialRouteStore.readSavedCatalysts(folder,PLAYER,other,SCOPES).isEmpty()){throw new AssertionError(other.toData());}
        }
        if(!SerialRouteStore.readSavedCatalysts(folder,PLAYER,LENS,Collections.emptySet()).isEmpty()){
            throw new AssertionError("删除书签组后残留文件不得授权");
        }
        if(!Arrays.equals(original,Files.readAllBytes(file))){throw new AssertionError("查询不得回写");}
        Files.copy(file,folder.resolve(file.getFileName()+".bak"));
        Files.copy(file,folder.resolve(file.getFileName().toString().replace("-v2-","-")));
        Files.copy(file,folder.resolve("serial-bookmark-group-v2-"+String.join("",Collections.nCopies(64,"a"))+".json"));
        save(folder,LENS.inventorySlot(11,5,2),DIAMOND);
        if(!SerialRouteStore.readSavedCatalysts(folder,PLAYER,LENS,SCOPES).isEmpty()){throw new AssertionError("旧槽许可不得复活");}
        Files.write(file,new byte[]{123});
        if(!SerialRouteStore.readSavedCatalysts(folder,PLAYER,LENS.inventorySlot(11,5,2),SCOPES).isEmpty()){
            throw new AssertionError("损坏文件不得授权");
        }
        System.out.println("SavedCatalystTest passed");
    }
}
