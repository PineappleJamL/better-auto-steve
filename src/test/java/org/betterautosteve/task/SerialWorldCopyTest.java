package org.betterautosteve.task;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRecipeConfiguration.Group;
import org.betterautosteve.task.SerialRecipeConfiguration.SlotCandidates;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class SerialWorldCopyTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String TREE="nei-group:00000000-0000-0000-0000-000000000002";
    private static final String OTHER="nei-group:00000000-0000-0000-0000-000000000003";
    private static final SupplyLink LINK=new SupplyLink(true,"water","water",OTHER,"purify");
    private static int checks;

    public static void main(String[] args)throws Exception {
        Path root=Files.createTempDirectory(Paths.get("build"),"serial-world-");
        Path original=Files.createDirectory(root.resolve("original"));
        Path first=Files.createDirectory(root.resolve("first"));
        Path second=Files.createDirectory(root.resolve("second"));
        String a=StableWorldIdentity.loadOrCreate(original);
        String b=StableWorldIdentity.loadOrCreate(first);
        String c=StableWorldIdentity.loadOrCreate(second);
        Files.write(first.resolve(".route-origin"),Arrays.asList(b,a),StandardCharsets.UTF_8);
        Files.write(second.resolve(".route-origin"),Arrays.asList(c,a),StandardCharsets.UTF_8);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",1,1,Collections.singletonMap(a,1L),
                Collections.emptyMap(),Collections.singletonMap("water",1000L),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.singletonMap("mold",1L));
        ExecutionPlan plan=ExecutionPlan.compile("copy",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=route(a);
        Path source=SerialRouteStore.write(original,plan,route,TREE);
        byte[] saved=Files.readAllBytes(source);
        check(SerialRouteStore.copyForWorld(source,first,c,b)==null,"排除其他存档");
        Path same=SerialRouteStore.copyForWorld(source,Files.createDirectory(root.resolve("migrate")),a,a);
        check(Arrays.equals(saved,Files.readAllBytes(same)),"同档迁移原样保留");
        Path copied=SerialRouteStore.copyForWorld(source,first,a,b);
        check(copied.getFileName().equals(source.getFileName()),"副本保持已授权的书签索引");
        SerialRoute read=SerialRouteStore.readForSupply(first,plan,b,PLAYER,0,TREE);
        check(read!=null&&read.worldKey.equals(b)&&read.nodes.get(1).item.worldKey.equals(b)
                &&read.nodes.get(2).fluid.worldKey.equals(b)&&read.receiver.worldKey.equals(b),"机器、流体和收货端点使用新身份");
        check(read.nodes.get(1).identity.equals(a)&&read.supplyLinks.equals(Collections.singletonList(LINK)),
                "材料字符串即使与旧身份相同也不能被改写，任务链接原样保留");
        check(read.recipes.group(0).capacities.keySet().equals(route(b,a).recipes.group(0).capacities.keySet()),
                "物品、流体及其候选容量键切换到副本");
        check(read.recipes.slotCandidates.get(0).item.worldKey.equals(b)
                &&read.recipes.slotCandidates.get(1).fluidAddress.worldKey.equals(b),"槽位候选端点跟随副本");
        check(SerialRouteStore.readSavedCatalysts(first,PLAYER,slot(b,3),Collections.singleton(TREE)).contains("mold"),
                "催化剂查找只认副本槽位");
        check(SerialRouteStore.readForSupply(first,plan,b,PLAYER,0,OTHER)==null,"同一计划不跨书签组");
        SerialRouteStore.saveSupplyLinks(first,plan,read,Collections.emptyList(),TREE);
        check(SerialRouteStore.read(first,plan,b,PLAYER,0,TREE).supplyLinks.isEmpty()
                &&Arrays.equals(saved,Files.readAllBytes(source)),"副本取消链接不影响原档");
        SerialRouteStore.copyForWorld(copied,second,b,c);
        check(SerialRouteStore.openConfiguration(second,plan,c,PLAYER,0,TREE,false).worldKey.equals(c),"复制副本仍可打开原树");
        Path unscoped=SerialRouteStore.write(original,plan,route);
        SerialRouteStore.copyForWorld(unscoped,first,a,b);
        check(SerialRouteStore.read(first,plan,b,PLAYER,0).worldKey.equals(b),"旧无计划文件仍按独立世界验读");
        try{SerialRouteStore.copyForWorld(source,first,a,b);throw new AssertionError("不得覆盖");}
        catch(IOException expected){checks++;}
        check(SerialRouteStore.readForSupply(first,plan,b,PLAYER,0,TREE).supplyLinks.isEmpty(),"拒绝覆盖后保留新修改");
        oldBookmarkCopy(original,first,plan,route,b);
        System.out.println("SerialWorldCopyTest: "+checks+" checks");
    }

    private static void oldBookmarkCopy(Path original,Path first,ExecutionPlan plan,SerialRoute route,String world)throws Exception {
        java.lang.reflect.Method key=SerialRouteStore.class.getDeclaredMethod("oldScopeKey",
                String.class,ExecutionPlan.class,String.class,String.class,int.class);
        key.setAccessible(true);
        String scope=(String)key.invoke(null,OTHER,plan,route.worldKey,PLAYER,0);
        Path file=original.resolve("serial-bookmark-group-"+scope+".json");
        java.lang.reflect.Method write=SerialRouteStore.class.getDeclaredMethod("writeScoped",
                Path.class,String.class,ExecutionPlan.class,SerialRoute.class);
        write.setAccessible(true);
        write.invoke(null,file,scope,plan,route);
        SerialRouteStore.copyForWorld(file,first,route.worldKey,world);
        check(SerialRouteStore.readSavedCatalysts(first,PLAYER,slot(world,3),Collections.singleton(OTHER)).contains("mold"),
                "旧根索引也能核查催化剂");
        SerialRoute read=SerialRouteStore.readForSupply(first,plan,world,PLAYER,0,OTHER);
        check(read!=null&&read.worldKey.equals(world),"旧根索引仍指向当前副本");
        SerialRouteStore.saveSupplyLinks(first,plan,read,Collections.emptyList(),OTHER);
        check(SerialRouteStore.readForSupply(first,plan,world,PLAYER,0,OTHER).supplyLinks.isEmpty(),
                "旧版链接修改发布到副本的新索引");
    }

    private static SerialRoute route(String world){return route(world,world);}
    private static SerialRoute route(String world,String material){
        Endpoint item=slot(world,1);
        Address fluid=new Address(world,0,1,64,0,1);
        Map<String,Capacity> caps=new LinkedHashMap<>();
        caps.put(SerialRecipeConfiguration.itemKey(item,material),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.alternativeItemKey(item,material,"other"),Capacity.item(64,64));
        caps.put(SerialRecipeConfiguration.fluidKey(fluid,"water"),Capacity.fluid(8000));
        caps.put(SerialRecipeConfiguration.alternativeFluidKey(fluid,"water","oil"),Capacity.fluid(8000));
        Group group=new Group(0,"press",Arrays.asList("setup","item","fluid","out"),caps);
        return new SerialRoute(world,PLAYER,0,Arrays.asList(
                new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                new SerialRoute.Node("item",SerialRoute.Kind.ITEM_INPUT,material,1,item,null),
                new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_INPUT,"water",1000,null,fluid),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"plate",1,slot(world,2),null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group),Arrays.asList(
                        new SlotCandidates(0,"item",true,false,item,null,Collections.emptyList()),
                        new SlotCandidates(0,"fluid",true,true,null,fluid,Collections.emptyList()))))
                .withReceiver(slot(world,4),Collections.singletonList(4))
                .withCatalystBindings(Collections.singletonList(CatalystRouteBindings.Binding.forSlots(
                        0,"press",Collections.singletonMap("mold",slot(world,3)),"setup")))
                .withSupplyLinks(Collections.singletonList(LINK));
    }
    private static Endpoint slot(String world,int slot){return Endpoint.inventory(world,0,1,64,0,8,slot,1);}
    private static void check(boolean ok,String message){if(!ok){throw new AssertionError(message);}checks++;}
}
