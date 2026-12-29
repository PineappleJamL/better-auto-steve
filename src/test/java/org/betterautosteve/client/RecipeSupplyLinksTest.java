package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.SupplyLink;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 同料同配方的两个分支独立决定是否使用本地生产。 */
public final class RecipeSupplyLinksTest {
    private static int checks;
    private static final String SCOPE="nei-group:00000000-0000-0000-0000-000000000067";
    private static final SupplyLink WIRE=new SupplyLink(false,"wire","wire",SCOPE,"wire-source");
    private static final SupplyLink RAW=new SupplyLink(false,"raw","raw",SCOPE,"raw-source");

    public static void main(String[] args) throws Exception {
        ExecutionPlan.Node root=new ExecutionPlan.Node(0,"consumer","motor",1,1,Collections.singletonMap("wire",2L),
                Collections.emptyMap(),Arrays.asList(1,3),true);
        ExecutionPlan plan=ExecutionPlan.compile("tree",Arrays.asList(root,producer(1),producer(3)),Collections.singletonList(0));
        SerialRoute.Node input=new SerialRoute.Node("n1",SerialRoute.Kind.ITEM_INPUT,"raw",1,null,null);
        SerialRecipeConfiguration.Group producer=new SerialRecipeConfiguration.Group(1,"wire-recipe",
                Collections.singletonList(input.id),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap());
        SerialRoute base=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(input))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(producer)));
        SerialRoute linked=base.withSupplyLinks(Arrays.asList(WIRE,RAW));
        check(!SerialEditorDraft.sameRoute(base,linked),"链接保存失败不能把旧生产配置误报为成功");
        check(!SerialEditorDraft.sameRoute(linked,base.withSupplyLinks(Arrays.asList(RAW,WIRE))),"读回须核对链接顺序");
        check(SerialEditorDraft.sameRoute(linked,linked.withNodes(linked.nodes)),"复制路线不丢链接");
        SerialRoute synced=SerialRecipeEditor.synchronizeIdenticalRecipes(plan,linked,1);
        check(synced.recipes.group(3)==null&&synced.nodes.size()==1,"编辑本地同配方不得为已链接分支重建生产步骤");
        check(SerialRecipeEditor.synchronizeIdenticalRecipes(plan,base,1).recipes.group(3)!=null,
                "未链接的相同配方仍按原方式同步");
        check(!SerialRecipeEditor.linked(plan,linked,producer(1),Collections.emptyList())
                &&SerialRecipeEditor.linked(plan,linked,producer(3),Collections.emptyList()),
                "同料本地分支仍可编辑，已链接分支须先解除");
        check(!SerialRecipeEditor.linked(plan,base,producer(3),Collections.emptyList()),"取消链接后可重新配置");
        SerialRoute both=SerialRecipeEditor.synchronizeIdenticalRecipes(plan,base,1);
        SerialRoute switched=SupplyLink.apply(both,plan,Collections.singletonList(WIRE),Collections.singleton(3));
        SerialRoute unlinked=SupplyLink.apply(switched,plan,Collections.emptyList(),Collections.emptySet());
        SerialRoute later=SerialRecipeEditor.synchronizeIdenticalRecipes(plan,unlinked,1);
        check(!SupplyLink.configured(later,3)&&later.nodes.size()==1,
                "解除链接后，编辑同配方的另一分支也不能自动重建曾清空的生产配置");
        check(both.configuredRecipeCount()==2&&switched.configuredRecipeCount()==1&&later.configuredRecipeCount()==1,
                "任务页和日志不把已清空的分组计入生产配方数");
        SerialRoute explicit=SerialRecipeEditor.associate(plan,later.withNodes(both.nodes),3,both.recipes.group(3).nodeIds);
        check(SupplyLink.configured(explicit,3),"玩家主动重新配置仍可恢复本地生产");
        checkConsumerPermissions(plan,base,root);
        firstSave(plan,base);
        picker(plan,linked);
        exactLeaf(linked);
        missingMaterial(plan,linked);
        for(int width:new int[]{320,480,960}){
            ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(LogisticsConfigurationGraph.from(
                    StationBindings.empty(plan,"world","episode",linked.playerUuid,0)),width,228,1,true);
            ConfigurationGraphLayout.Rect button=ConfigurationGraphPanel.recipeLinksRect(layout);
            check(button.width>=80&&!button.overlaps(layout.returnRect)
                    &&!button.overlaps(ConfigurationGraphPanel.recipeTreeSearchRect(layout))
                    &&!button.overlaps(ConfigurationGraphPanel.recipeTreeCanvasRect(layout)),"链接按钮不遮挡原操作 "+width);
        }
        System.out.println("RecipeSupplyLinksTest: "+checks+" checks");
    }

    private static void missingMaterial(ExecutionPlan plan,SerialRoute base){
        SupplyLink absent=new SupplyLink(true,"wire","old-water",SCOPE,"old");
        SerialRoute withOld=base.withSupplyLinks(Arrays.asList(WIRE,absent));
        RecipeSupplyLinks links=new RecipeSupplyLinks(plan,withOld,Collections.emptyList());
        List<SupplyMaterial> rows=links.editorRows(null);
        SupplyMaterial old=rows.get(rows.size()-1);
        check(rows.size()==links.materials.size()+1&&old.fluid&&old.outputs.isEmpty()&&old.identity.equals("wire"),
                "旧流体链接不能迁移到同名物品，管理页保留只可移除的旧链接");
        SupplyLinkEditor editor=new SupplyLinkEditor(rows,withOld.supplyLinks,Collections.emptyMap(),false,old);
        ConfigurationGraphLayout.Rect toggle=editor.layout(640,480).toggle(0);
        editor.mouse((int)toggle.x+1,(int)toggle.y+1,0,true,0);
        check(editor.links().equals(Collections.singletonList(WIRE))&&editor.cleared().isEmpty(),
                "管理页可单独移除失去材料的旧链接，不影响同名物品或生产配置");
    }

    private static void checkConsumerPermissions(ExecutionPlan plan,SerialRoute base,ExecutionPlan.Node root)throws Exception{
        SupplyLink cable=new SupplyLink(false,"wire","cable",SCOPE,"cable-source");
        SerialRoute withCable=base.withSupplyLinks(Collections.singletonList(cable));
        check(!SerialRecipeEditor.linked(plan,withCable,producer(3),Collections.emptyList()),
                "不接受替代线缆的配方仍能配置");
        check(SerialRecipeEditor.synchronizeIdenticalRecipes(plan,withCable,1).recipes.group(3)!=null,
                "不适用的同名链接不阻止同步");
        WorkbenchSelection.Material material=new WorkbenchSelection.Material("wire",Arrays.asList("wire","cable"),"wire");
        WorkbenchSelection bench=WorkbenchSelection.select(root,Arrays.asList("wire","wire",null,null,null,null,null,null,null),
                Collections.singletonList(material),Collections.nCopies(9,new java.util.LinkedHashSet<>(Arrays.asList("wire","cable"))));
        check(SerialRecipeEditor.linked(plan,withCable,producer(3),Collections.singletonList(bench)),
                "当前工作台两个格位均接受的来源需要先解除链接");
        SerialRecipeCapacity cursor=SerialRecipeCapacity.forEdit(plan,withCable,withCable,1,null,Collections.singletonList(bench));
        check(cursor.poll().recipes.group(3)==null,"保存时工作台候选授权不能被同配方同步覆盖");
    }

    private static void exactLeaf(SerialRoute base){
        ExecutionPlan.Node flexible=new ExecutionPlan.Node(0,"flex","chip",2,1,Collections.singletonMap("diamond",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),1,false,
                Collections.singletonMap("diamond",Arrays.asList("diamond","industrial")),Collections.emptyMap());
        ExecutionPlan.Node strict=new ExecutionPlan.Node(1,"strict","motor",1,1,Collections.singletonMap("diamond",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("two-inputs",Arrays.asList(flexible,strict),Arrays.asList(0,1));
        SupplyLink industrial=new SupplyLink(false,"diamond","industrial",SCOPE,"factory");
        SerialRoute route=new SerialRoute(base.worldKey,base.playerUuid,0,Collections.emptyList())
                .withSupplyLinks(Collections.singletonList(industrial));
        RecipeSupplyLinks links=new RecipeSupplyLinks(plan,route,Collections.emptyList());
        SupplyMaterial allowed=links.leaf(flexible,"diamond",false),denied=links.leaf(strict,"diamond",false);
        check(links.linked(allowed)&&!links.broken(allowed),"接受工业钻石的配方可使用此链接");
        check(!links.linked(denied)&&!links.broken(denied),"严格配方不能借用另一配方的合法候选");
        check(!links.editorRows(denied).get(0).outputs.containsKey("industrial")
                &&links.editorRows(null).get(0).outputs.containsKey("industrial"),"右键限当前配方，全树管理保留全部合法候选");
        check(links.leaf(strict,"diamond",true)==null&&links.leaf(null,"diamond",false)==null,
                "未知父配方或单位不符时不显示链接");
    }

    private static void firstSave(ExecutionPlan plan,SerialRoute base)throws Exception {
        Path folder=Files.createTempDirectory("recipe-supply-links");
        Path file=null;
        try{
            SerialRoute empty=base.withNodes(Collections.emptyList()).withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
            SerialRoute next=SupplyLink.apply(empty,plan,Collections.singletonList(WIRE),Collections.emptySet());
            next.recipes.verify(plan,next);
            SerialRecipeCapacity cursor=SerialRecipeCapacity.forEdit(plan,empty,next,-1);
            check(cursor.sampleRequirements().isEmpty()&&cursor.poll()==next,"仅建链接不读取世界或写入机器步骤");
            String tree="nei-group:00000000-0000-0000-0000-000000000011";
            file=SerialRouteStore.write(folder,plan,next,tree);
            SerialRoute reopened=SerialRouteStore.openConfiguration(folder,plan,base.worldKey,base.playerUuid,0,tree,false);
            check(SerialEditorDraft.sameRoute(reopened,next)&&reopened.nodes.isEmpty(),"空配置首次保存后仅恢复链接");
            SerialRoute unlinked=SupplyLink.apply(reopened,plan,Collections.emptyList(),Collections.emptySet());
            SerialRouteStore.write(folder,plan,unlinked,tree);
            check(SerialEditorDraft.sameRoute(empty,SerialRouteStore.openConfiguration(folder,plan,base.worldKey,
                    base.playerUuid,0,tree,false)),"解除最后一条链接后恢复空配置");
        }finally{
            if(file!=null){Files.deleteIfExists(file);}
            Files.deleteIfExists(folder);
        }
    }

    private static void picker(ExecutionPlan plan,SerialRoute linked)throws Exception{
        NeiRecipeTreePickerTest.Fake access=new NeiRecipeTreePickerTest.Fake();
        Object goal=new Object(),local=new Object(),leaf=new Object(),external=new Object();
        access.nodes.addAll(Arrays.asList(goal,local,leaf,external));
        access.recipes.put(goal,"consumer");access.recipes.put(local,"wire-recipe");access.recipes.put(external,"wire-recipe");
        access.identities.put(goal,"motor");access.identities.put(local,"wire");
        access.identities.put(leaf,"raw");access.identities.put(external,"wire");
        access.hit=external;access.positions.put(external,new Point(4,4));
        ConfigurationGraphLayout.Rect viewport=new ConfigurationGraphLayout.Rect(13,54,210,120);
        Point2D mouse=new Point2D.Double(21,61);
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access)){
            RecipeSupplyLinks links=new RecipeSupplyLinks(plan,linked,Collections.emptyList());
            picker.bindMaterials(links);
            check(picker.materialAt(mouse)==null,"绘制前不可操作");
            picker.draw(linked,mouse,viewport);
            check(picker.materialAt(mouse).recipeId==3&&picker.hoveredMaterial()==picker.materialAt(mouse),"直接命中同料未配置分支");
            int purple=NeiRecipeTreePicker.LINKED;
            check((purple>>16&255)>210&&(purple>>8&255)<155&&(purple&255)>235,"链接使用亮紫，未配置保持蓝色");
            check(Collections.frequency(access.colors,purple)>8,"有效链接有双层框和链条图标");
            int n=access.colors.size();
            check(access.colors.subList(n-8,n).equals(Collections.nCopies(8,purple))
                    &&access.rects.get(n-8).width==22&&access.rects.get(n-4).width==20
                    &&access.rects.get(n-12).width==24,"亮紫粗框向外扩展，外层保留独立悬停提示");
            access.camera.zoomLevel=0.4f;access.colors.clear();access.rects.clear();
            access.positions.put(external,new Point(10,10));
            picker.draw(linked,mouse,viewport);
            check(Collections.frequency(access.colors,purple)==9,"缩小后保留两层紫框与链条色块");
            access.camera.zoomLevel=1;access.positions.put(external,new Point(4,4));
            check(picker.materialAt(new Point2D.Double(0,0))==null,"画布外不可操作");
            access.colors.clear();
            links.verified(Collections.emptyMap());
            picker.draw(linked,mouse,viewport);
            check(access.colors.contains(NeiRecipeTreePicker.BROKEN)&&access.colors.size()>4,"失效链接画橙框和断链图标");
            access.hit=local;
            check(picker.materialAt(mouse).configured,"配置过的同料节点仍可右键主动切换");
            access.hit=goal;
            check(picker.materialAt(mouse)==null,"主目标不允许被供料链接替换");
        }
    }

    private static ExecutionPlan.Node producer(int id){
        return new ExecutionPlan.Node(id,"wire-recipe","wire",1,1,Collections.singletonMap("raw",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
    }
    private static void check(boolean valid,String reason){if(!valid){throw new AssertionError(reason);}checks++;}
}
