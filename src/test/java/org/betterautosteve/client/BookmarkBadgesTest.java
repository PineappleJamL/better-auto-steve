package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class BookmarkBadgesTest {
    private static final String PLAYER=new UUID(0,1).toString();
    private static final String SCOPE="nei-group:"+new UUID(1,1);
    private static void check(boolean ok,String why){if(!ok){throw new AssertionError(why);}}
    public static void main(String[] args)throws Exception {
        Path folder=Files.createTempDirectory("bookmark-badges");
        ExecutionPlan.Node child=new ExecutionPlan.Node(0,
                "recipe-A","same-output",1,1,Collections.singletonMap("ore",1L),Collections.emptyMap(),
                Collections.emptyList(),true);
        ExecutionPlan.Node root=new ExecutionPlan.Node(1,"recipe-final","target",1,1,
                Collections.singletonMap("same-output",1L),Collections.emptyMap(),Collections.singletonList(0),true);
        ExecutionPlan plan=ExecutionPlan.compile("badge",Arrays.asList(child,root),Collections.singletonList(1));
        Endpoint slot=Endpoint.inventory("world",0,1,64,0,8,5,1);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"recipe-A",
                Collections.singletonList("feed"),Collections.singletonMap(SerialRecipeConfiguration.itemKey(slot,"ore"),
                SerialRecipeConfiguration.Capacity.item(64,64)));
        SerialRoute partial=new SerialRoute("world",PLAYER,0,Collections.singletonList(
                new SerialRoute.Node("feed",SerialRoute.Kind.ITEM_INPUT,"ore",1,slot,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        Path file=SerialRouteStore.write(folder,plan,partial,SCOPE);
        check(SerialRouteStore.configuredRecipes(folder,"world",PLAYER,0,SCOPE).equals(Collections.singleton("recipe-final")),
                "仅保存子配方的一步也只标记最终目标");
        check(SerialRouteStore.configuredRecipes(folder,"world",PLAYER,1,SCOPE).isEmpty(),"不同维度不继承");
        List<Runnable> jobs=new ArrayList<>();
        BookmarkBadges badges=new BookmarkBadges();
        Object owner=new Object(),screen=new Object();
        Runnable tick=()->badges.tick(owner,"episode","world",PLAYER,0,folder,screen,jobs::add);
        tick.run();
        for(int i=0;i<1000;i++){check(!badges.configured("nei-group:"+new UUID(1,i+1),"recipe-final"),"冷缓存");}
        check(jobs.isEmpty(),"开界面与绘制不得读文件");
        tick.run();badges.configured(SCOPE,"recipe-final");tick.run();
        check(jobs.size()==1,"只提交一个可见组");
        badges.configured(SCOPE,"recipe-final");tick.run();
        check(jobs.size()==1,"不重复排队");
        jobs.remove(0).run();tick.run();
        check(badges.configured(SCOPE,"recipe-final")&&!badges.configured(SCOPE,"recipe-A")
                &&!badges.configured("nei-group:"+new UUID(1,2),"recipe-final"),"子配方和其他组不显示角标");
        tick.run();
        check(jobs.size()==1,"新组按需查询");
        SerialRecipeConfiguration.Group finalGroup=new SerialRecipeConfiguration.Group(1,"recipe-final",
                Collections.singletonList("finish"),Collections.singletonMap(SerialRecipeConfiguration.itemKey(slot,"same-output"),
                SerialRecipeConfiguration.Capacity.item(64,64)));
        SerialRoute both=new SerialRoute("world",PLAYER,0,Arrays.asList(partial.nodes.get(0),
                new SerialRoute.Node("finish",SerialRoute.Kind.ITEM_INPUT,"same-output",1,slot,null)))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(group,finalGroup)));
        badges.saved(SCOPE,plan,both);
        check(badges.configured(SCOPE,"recipe-final")&&!badges.configured(SCOPE,"recipe-A"),"多个步骤保存后仍只标记目标");
        ExecutionPlan.Node second=new ExecutionPlan.Node(2,"other-root","other",1,1,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan several=ExecutionPlan.compile("several",Arrays.asList(child,root,second),Arrays.asList(2,1));
        check(SerialRouteStore.configuredRecipes(several,both).equals(Collections.singleton("other-root")),
                "多目标组按 NEI 根顺序只标记首个配方目标");
        badges.tick(new Object(),"other","world",PLAYER,0,folder,screen,jobs::add);
        jobs.remove(0).run();
        check(!badges.configured(SCOPE,"recipe-final"),"切档清空旧结果");
        tick.run();badges.configured(SCOPE,"recipe-final");tick.run();badges.configured(SCOPE,"recipe-final");tick.run();
        jobs.remove(0).run();
        SerialRoute empty=new SerialRoute("world",PLAYER,0,Collections.emptyList())
                .withRecipes(partial.recipes.withoutNode("feed"));
        SerialRouteStore.write(folder,plan,empty,SCOPE);
        badges.saved(SCOPE,plan,empty);tick.run();
        check(!badges.configured(SCOPE,"recipe-final")&&SerialRouteStore.configuredRecipes(folder,"world",PLAYER,0,SCOPE).isEmpty(),
                "删除最后一步后，旧读取不能覆盖新结果");
        Files.delete(file);Files.delete(folder);
        System.out.println("BookmarkBadgesTest: single target, partial, multiple roots, delete, isolation, 1000 cold groups OK");
    }
}
