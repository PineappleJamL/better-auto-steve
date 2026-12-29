package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class NeiRecipeTreePickerTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        fluidIdentityAndDrawTiming();
        fluidStockOnlyNodeUsesFluidIdentity();
        recipeLessStockOnlyNodeUsesIdentity();
        delayedReleaseAndPhysicalDrag();
        stockOnlyNodeKeepsNativePosition();
        searchKeysUseOnlyTreeSearch();
        Fake access=new Fake();Object first=new Object(),raw=new Object(),last=new Object();
        access.nodes.addAll(Arrays.asList(first,raw,last));access.recipes.put(first,"A");access.recipes.put(last,"B");
        access.positions.put(first,new Point(0,0));access.positions.put(raw,new Point(36,0));access.positions.put(last,new Point(72,0));
        ExecutionPlan.Node a=node(0,"A"),b=node(2,"B");
        ExecutionPlan plan=ExecutionPlan.compile("tree",Arrays.asList(a,b),Arrays.asList(0,2));
        NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access);
        check(picker.mouse(20,60,0,true,0,false,false)==-1&&picker.mouse(20,60,0,false,0,false,false)==-1,"首次绘制前没有画布就不能选择");
        ConfigurationGraphLayout.Rect viewport=new ConfigurationGraphLayout.Rect(13,54,200,120);
        SerialRoute empty=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        picker.draw(empty,new Point2D.Double(20,60),viewport);
        check(access.draws==1&&access.colors.contains(NeiRecipeTreePicker.BLUE)&&access.colors.contains(NeiRecipeTreePicker.GRAY),"原生画布绘制后给产物蓝框、原料灰框");
        access.hit=raw;picker.mouse(50,60,0,true,0,false,false);
        check(picker.mouse(50,60,0,false,0,false,false)==-1,"原料不能映射到父配方");
        access.hit=last;picker.mouse(90,60,0,true,0,false,false);
        check(picker.mouse(90,60,0,false,0,false,false)==2,"同产物不同配方按节点身份进入");
        access.hit=first;picker.mouse(20,60,0,true,0,false,false);
        check(access.starts==0&&picker.mouse(22,61,0,false,0,false,false)==0&&access.starts==0,"小于阈值的点击抖动不启动原生拖动");
        access.hit=first;picker.mouse(20,60,0,true,0,false,false);picker.mouse(30,60,-1,false,0,false,false);
        check(picker.mouse(30,60,0,false,0,false,false)==-1&&access.drags>0,"图标拖动平移，不误触配方");
        picker.mouse(20,60,0,true,0,false,false);check(picker.mouse(220,60,0,false,0,false,false)==-1,"画布外释放不选择");
        picker.mouse(20,60,-1,false,120,true,true);check(access.scrolls==1&&access.shift&&access.zoom&&access.delta==1,"原始+120滚轮按原生流程规一到+1，避免一次跳最大缩放");
        picker.mouse(20,60,-1,false,-120,false,false);check(access.scrolls==2&&access.delta==-1&&access.zoom,"助手配方选择页滚轮直接缩放一步，无需 Ctrl");
        picker.mouse(2,2,-1,false,120,false,false);check(access.scrolls==2,"画布外滚轮不转发");
        access.hit=first;picker.mouse(20,60,0,true,0,false,false);
        check(picker.mouse(20,60,0,false,0,false,false)==-1,"缩放后尚未重绘的新节点不能按旧屏幕点击");
        SerialRoute.Node saved=new SerialRoute.Node("partial",SerialRoute.Kind.ITEM_INPUT,"raw",1,null,null);
        SerialRoute partial=empty.withNodes(Collections.singletonList(saved)).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                new SerialRecipeConfiguration.Group(2,"B",Collections.singletonList("partial"),Collections.emptyMap()))));
        access.colors.clear();picker.draw(partial,new Point2D.Double(90,60),viewport);
        check(access.colors.contains(NeiRecipeTreePicker.RED),"有保存步骤但必需材料未绑定时显示红框");
        access.hit=first;picker.mouse(20,60,0,true,0,false,false);
        check(picker.mouse(20,60,0,false,0,false,false)==0,"缩放后已重绘可恢复准确选择");
        access.colors.clear();picker.draw(empty,new Point2D.Double(90,60),viewport);
        check(!access.colors.contains(NeiRecipeTreePicker.GREEN),"删除最后保存步骤后恢复蓝框，草稿不计已保存状态");
        access.camera.scrollX=5;access.camera.zoomLevel=2;access.positions.put(first,new Point(0,0));access.rects.clear();
        picker.draw(empty,new Point2D.Double(20,60),viewport);
        check(access.rects.stream().allMatch(rect->viewport.encloses(rect))&&access.rects.stream().anyMatch(rect->rect.x==13),"裁剪一半的节点边框仍画且不越画布");
        check(access.draws==4&&picker.hoveredRecipeNodeId()==0,"hover按原生节点身份发布，不读库存");
        check(access.colors.contains(MonitorStyle.HOVER)&&access.colors.contains(NeiRecipeTreePicker.BLUE),"悬停外描边保留节点原状态");
        access.positions.remove(first);access.rects.clear();picker.draw(empty,new Point2D.Double(20,60),viewport);
        check(access.rects.stream().noneMatch(rect->rect.x==13),"折叠后不在pointByNode的节点没有悬空边框");
        access.positions.put(first,new Point(0,0));
        ConfigurationGraphLayout.Rect resized=new ConfigurationGraphLayout.Rect(13,54,300,160);
        Point2D resizedPointer=NeiRecipeTreePicker.coordinates(300,600,900,500,1200,800);
        access.hit=first;picker.mouse(20,60,0,true,0,false,false);
        picker.draw(empty,resizedPointer,resized);
        check(access.camera.widgetW==300&&resizedPointer.getX()==225&&resizedPointer.getY()==125,"隐藏原树无需init即可用当前新屏尺寸变换并重设画布");
        check(picker.mouse(20,60,0,false,0,false,false)==-1,"尺寸改变取消旧坐标按下，不跨新视口选配方");
        picker.close();check(access.camera.widgetX==1&&access.camera.widgetY==2&&access.camera.widgetW==300&&access.camera.widgetH==200,"关闭还原原视口");
        check(access.camera.scrollX==5&&access.camera.zoomLevel==2,"关闭不重置平移或缩放");
        Point2D pointer=NeiRecipeTreePicker.coordinates(300,600,600,400,1200,800);
        check(pointer.getX()==150&&pointer.getY()==100,"使用NEI原生无减1的精确坐标");
        NeiRecipeTreePicker scoped=new NeiRecipeTreePicker(access.screen,plan.selectConfiguredNodes(Collections.singletonList(0)),access);
        scoped.draw(empty,new Point2D.Double(90,60),viewport);access.hit=last;scoped.mouse(90,60,0,true,0,false,false);
        check(scoped.mouse(90,60,0,false,0,false,false)==2,"选择映射用完整treeSteps，不把旧执行scope误当可配置节点范围");
        scoped.close();
        picker.draw(empty,new Point2D.Double(20,60),viewport);
        access.nodes.set(0,new Object());check(!picker.valid(),"原树实例列表替换立即失效");
        picker.close();check(access.camera.widgetW==300&&access.camera.widgetY==2,"原节点失效仍可还原自己拥有的原viewport");
        System.out.println("NeiRecipeTreePickerTest: "+checks+" checks passed");
    }
    private static void searchKeysUseOnlyTreeSearch()throws Exception {
        Fake access=new Fake();Object root=new Object(),ingredient=new Object();
        access.nodes.addAll(Arrays.asList(root,ingredient));access.recipes.put(root,"A");access.hit=root;
        access.positions.put(root,new Point(0,0));access.positions.put(ingredient,new Point(36,0));
        ExecutionPlan plan=ExecutionPlan.compile("search",Collections.singletonList(node(0,"A")),Collections.singletonList(0));
        ConfigurationGraphLayout.Rect search=new ConfigurationGraphLayout.Rect(165,31,100,14);
        Point2D mouse=new Point2D.Double(21,61);
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access)){
            check(!picker.searchKey('r',19,false)&&!picker.searchMouse(170,35,0,true,0,search),"未启用搜索时查配方快捷键和鼠标由原层处理");
            picker.drawSearch(search);
            check(access.searchDraws==0,"原生搜索框初始隐藏");
            picker.draw(null,mouse,new ConfigurationGraphLayout.Rect(13,54,200,120));
            access.hit=ingredient;
            check(picker.itemAt(mouse)==ingredient&&picker.itemAt(new Point2D.Double(7,12))==null,"查询使用按键时的画布实际命中，包括原料");
            picker.focusSearch();picker.drawSearch(search);
            check(access.searchFocused&&access.searchDraws==1,"搜索快捷键聚焦并绘制原生搜索框");
            check(picker.searchKey('r',19,false)&&picker.searchKey('\r',28,true)&&access.searchKeys.equals(Arrays.asList("r:19:false","\r:28:true")),
                    "搜索焦点内的 R 作为文字，Shift+Enter 使用原生反向匹配");
            check(picker.searchMouse(170,35,1,true,0,search)&&picker.searchMouse(20,60,1,false,0,search)&&access.searchClicks==1,
                    "搜索框按下及画布外抬起不冒充节点点击，原生右键收到清空手势");
            check(picker.searchKey('\0',1,false)&&!access.searchFocused&&!picker.searchKey('\0',1,false),"第一次 Esc 结束搜索焦点，第二次才交还配置页");
            picker.focusSearch();
            check(!picker.searchMouse(20,60,0,true,0,search)&&!access.searchFocused,"点画布时搜索放开焦点，让节点接收点击");
            picker.focusSearch();
        }
        check(!access.searchFocused&&access.nodes.equals(Arrays.asList(root,ingredient)),"关闭折返搜索原始焦点，冻结路线保持不变");
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(LogisticsConfigurationGraph.from(
                StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0)),320,220,1,true);
        ConfigurationGraphLayout.Rect searchRect=ConfigurationGraphPanel.recipeTreeSearchRect(layout);
        check(!searchRect.overlaps(ConfigurationGraphPanel.recipeTreeReturnRect(layout))
                &&!searchRect.overlaps(ConfigurationGraphPanel.recipeTreeCanvasRect(layout)),"紧凑配置界面的搜索框不与返回按钮或画布重叠");
    }
    private static void stockOnlyNodeKeepsNativePosition()throws Exception {
        Fake access=new Fake();Object root=new Object(),stock=new Object();
        access.nodes.addAll(Arrays.asList(root,stock));access.recipes.put(root,"A");access.recipes.put(stock,"random");
        access.positions.put(root,new Point(0,0));access.positions.put(stock,new Point(36,0));
        access.identities.put(stock,"raw");access.hit=stock;
        ExecutionPlan plan=ExecutionPlan.compile("stock",Collections.singletonList(node(0,"A")),
                Collections.singletonList(0),Collections.singletonMap(1,"raw"));
        try(NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access)){
            picker.draw(null,new Point2D.Double(50,60),new ConfigurationGraphLayout.Rect(13,54,200,120));
            check(access.colors.contains(NeiRecipeTreePicker.GRAY)&&access.colors.contains(NeiRecipeTreePicker.BLUE),
                    "仅现货节点保留原位置及灰框，其余产物按配置状态着色");
            check(picker.hoveredStockOnly()&&picker.hoveredItemStack()==stock,"悬停保留真实图标和仅现货身份");
            picker.mouse(50,60,0,true,0,false,false);
            check(picker.mouse(50,60,0,false,0,false,false)==-1&&access.nodes.get(1)==stock,"仅现货节点禁点且未改原树");
        }
    }
    private static void fluidStockOnlyNodeUsesFluidIdentity()throws Exception {
        Fake access=new Fake();Object root=new Object(),stock=new Object();
        access.nodes.addAll(Arrays.asList(root,stock));access.recipes.put(root,"A");access.recipes.put(stock,"water-recipe");
        access.positions.put(root,new Point(0,0));access.positions.put(stock,new Point(36,0));
        access.identities.put(stock,"wrong-item");access.fluids.put(stock,Boolean.TRUE);access.hit=stock;
        ExecutionPlan.Node fluidInputRecipe=new ExecutionPlan.Node(0,"A","same",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap("5:water:null",1L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compileConfigurationProjection("fluid-stock",Collections.singletonList(fluidInputRecipe),
                Collections.singletonList(0),Collections.singletonMap(1,"5:water:null"),Collections.emptyMap(),
                "0000000000000000000000000000000000000000000000000000000000000000");
        NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access);
        check(access.fluidReads==1&&access.itemReads==1,"仅现货流体叶按流体身份核验，不按物品身份误拒");
        picker.close();
    }
    private static void recipeLessStockOnlyNodeUsesIdentity()throws Exception {
        Fake access=new Fake();Object root=new Object(),stock=new Object();
        access.nodes.addAll(Arrays.asList(root,stock));access.recipes.put(root,"A");
        access.positions.put(root,new Point(0,0));access.positions.put(stock,new Point(36,0));
        access.identities.put(stock,"raw");access.hit=stock;
        ExecutionPlan plan=ExecutionPlan.compile("recipe-less-stock",Collections.singletonList(node(0,"A")),
                Collections.singletonList(0),Collections.singletonMap(1,"raw"));
        NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access);
        check(access.itemReads==2,"无配方现货叶按物品身份核验");
        picker.close();
    }
    private static void delayedReleaseAndPhysicalDrag()throws Exception {
        Fake access=new Fake();Object node=new Object();access.nodes.add(node);access.recipes.put(node,"A");
        access.positions.put(node,new Point(0,0));access.hit=node;
        NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,
                ExecutionPlan.compile("release",Collections.singletonList(node(0,"A")),Collections.singletonList(0)),access);
        ConfigurationGraphLayout.Rect view=new ConfigurationGraphLayout.Rect(13,54,200,120);
        Point2D mouse=new Point2D.Double(20,60);picker.draw(null,mouse,view);
        picker.mouse(20,60,0,true,0,false,false);
        picker.releaseDraggingButton();picker.draw(null,new Point2D.Double(60,60),view);
        check(access.starts==0&&picker.mouse(20,60,0,false,0,false,false)==0,
                "物理松手后移动绘制光标不能伪造拖动，迟到的真实释放仍按原事件进入配方");
        picker.mouse(20,60,0,true,0,false,false);picker.mouse(30,60,-1,false,0,false,false);
        picker.releaseDraggingButton();
        check(picker.mouse(30,60,0,false,0,false,false)==-1&&access.drags>0,
                "物理松手只释放真正拖动，不生成点击或继续拖动画布");
        picker.close();
    }
    private static void fluidIdentityAndDrawTiming()throws Exception {
        Fake access=new Fake();Object output=new Object();access.nodes.add(output);access.recipes.put(output,"water-recipe");
        access.positions.put(output,new Point(5,5));access.hit=output;
        ExecutionPlan.Node fluid=new ExecutionPlan.Node(0,"water-recipe","5:water:null",1000,1000,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan plan=ExecutionPlan.compile("fluid",Collections.singletonList(fluid),Collections.singletonList(0));
        NeiRecipeTreePicker picker=new NeiRecipeTreePicker(access.screen,plan,access);
        access.onDraw=()->access.camera.zoomLevel=2;
        picker.draw(null,new Point2D.Double(26,67),new ConfigurationGraphLayout.Rect(13,54,200,120));
        check(access.fluidReads==1&&access.itemReads==0,"流体产物用完整流体身份，不把NEI显示物当普通item");
        check(access.rects.stream().anyMatch(rect->rect.width==38),"边框采用canvas.draw之后的真实相机缩放");
        picker.mouse(26,67,0,true,0,false,false);
        check(picker.mouse(26,67,0,false,0,false,false)==0,"流体中间或最终产物可左键选择");
        picker.close();access.fluidIdentity="different";
        try{new NeiRecipeTreePicker(access.screen,plan,access);throw new AssertionError("错误流体身份不可绑定");}
        catch(ReflectiveOperationException expected){checks++;}
        access.fluidIdentity="5:water:null";access.recipes.put(output,"wrong-recipe");
        try{new NeiRecipeTreePicker(access.screen,plan,access);throw new AssertionError("错误配方不可绑定");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static ExecutionPlan.Node node(int id,String key){return new ExecutionPlan.Node(id,key,"same",1,1,
            Collections.singletonMap("raw",1L),Collections.emptyMap(),Collections.emptyList(),true);}
    static final class Camera {int widgetX=1,widgetY=2,widgetW=300,widgetH=200;float scrollX,scrollY,zoomLevel=1;}
    static final class Fake implements NeiRecipeTreePicker.Access {
        final Object screen=new Object(),math=new Object(),canvas=new Object(),state=new Object();final Camera camera=new Camera();
        final List<Object> nodes=new ArrayList<>();final Map<Object,String> recipes=new IdentityHashMap<>();
        final Map<Object,String> identities=new IdentityHashMap<>();final Map<Object,Boolean> fluids=new IdentityHashMap<>();
        final Map<Object,Point> positions=new IdentityHashMap<>();final List<Integer> colors=new ArrayList<>();
        final List<ConfigurationGraphLayout.Rect> rects=new ArrayList<>();Object hit;int draws,drags,scrolls,starts,itemReads,fluidReads,delta;boolean shift,zoom;
        String fluidIdentity="5:water:null";Runnable onDraw;
        boolean hoveredFrame(int color){
            return colors.size()==8&&colors.subList(0,4).equals(Collections.nCopies(4,MonitorStyle.HOVER))
                    &&colors.subList(4,8).equals(Collections.nCopies(4,color));
        }
        boolean searchFocused;int searchDraws,searchClicks;final List<String> searchKeys=new ArrayList<>();
        public boolean tree(Object value){return value==screen;}
        public Object field(Object owner,String name)throws ReflectiveOperationException {
            if(owner==screen){if(name.equals("math")){return math;}if(name.equals("canvas")){return canvas;}if(name.equals("uiState")){return state;}}
            if(owner==math&&name.equals("items")){return nodes;}if(owner==canvas){if(name.equals("camera")){return camera;}if(name.equals("pointByNode")){return positions;}}
            if(nodes.contains(owner)){if(name.equals("prefItem")){return recipes.containsKey(owner)?owner:null;}if(name.equals("ingrItem")){return identities.containsKey(owner)?owner:null;}if(name.equals("recipeId")){return recipes.get(owner);}if(name.equals("itemStack")){return owner;}if(name.equals("isFluidDisplay")){return fluids.getOrDefault(owner,Boolean.FALSE);}}
            if(owner==camera){java.lang.reflect.Field field=Camera.class.getDeclaredField(name);return field.get(camera);}
            throw new NoSuchFieldException(name);
        }
        public String recipeKey(Object recipe){return (String)recipe;}
        public String identity(Object bookmark,boolean fluid){if(fluid){fluidReads++;return fluidIdentity;}itemReads++;return identities.getOrDefault(bookmark,"same");}
        public void viewport(Object canvas,int x,int y,int width,int height){camera.widgetX=x;camera.widgetY=y;camera.widgetW=width;camera.widgetH=height;}
        public Object hit(Object canvas,Point2D pointer){return hit;}
        public void draw(Object canvas,Object state,Point2D pointer,Object hovered){draws++;if(onDraw!=null){onDraw.run();}}
        public void startDrag(Object canvas,Point2D pointer){starts++;}
        public void drag(Object canvas,Point2D pointer){drags++;}
        public void endDrag(Object canvas){ }
        public void scroll(Object canvas,int x,int y,int delta,boolean shift,boolean zoom){scrolls++;this.shift=shift;this.zoom=zoom;this.delta=delta;}
        public Point2D pointer(Object tree){return new Point2D.Double(20,60);}
        public void rectangle(int left,int top,int right,int bottom,int color){colors.add(color);rects.add(new ConfigurationGraphLayout.Rect(left,top,right-left,bottom-top));}
        public boolean searchFocused(Object tree){return searchFocused;}
        public void searchFocus(Object tree,boolean focused){searchFocused=focused;}
        public void searchInput(Object tree,char character,int key,boolean shift){searchKeys.add(character+":"+key+":"+shift);}
        public void searchClick(Object tree,ConfigurationGraphLayout.Rect area,int x,int y,int button){searchClicks++;}
        public void searchDraw(Object tree,ConfigurationGraphLayout.Rect area){searchDraws++;}
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
