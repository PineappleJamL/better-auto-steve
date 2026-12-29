package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystRouteBindings;
import org.betterautosteve.task.RecipeCapacityIssue;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 原 NEI 画布的只读配方选择视图。 */
final class NeiRecipeTreePicker implements AutoCloseable {
    static final int GRAY=0xFF858585,BLUE=0xFF559EFF,GREEN=0xFF62CE85,RED=0xFFFF5555;
    static final int LINKED=0xFFEB76FF,BROKEN=0xFFFFA84D;
    private static final int[] CHAIN={0x0E,0x11,0x15,0x2A,0x54,0x44,0x38};
    private static final int[] BROKEN_CHAIN={0x4E,0x11,0x05,0x00,0x50,0x44,0x39};
    private enum Frame {
        EMPTY(BLUE,"没有制作步骤时先用现货"),SAVED(GREEN,"绿框表示已保存步骤，不代表配置完整"),
        CATALYST(RED,"缺少催化剂绑定"),CIRCUIT(RED,"缺少编程电路设置"),BOTH(RED,"缺少催化剂绑定和编程电路设置");
        final int color;
        final String hint;
        Frame(int color,String hint){this.color=color;this.hint=hint;}
    }
    private static final int MAX_NODES=512;
    interface Access {
        boolean tree(Object screen);
        Object field(Object owner,String name)throws ReflectiveOperationException;
        String recipeKey(Object recipe)throws ReflectiveOperationException;
        String identity(Object bookmark,boolean fluid)throws ReflectiveOperationException;
        void viewport(Object canvas,int x,int y,int width,int height)throws ReflectiveOperationException;
        Object hit(Object canvas,Point2D pointer)throws ReflectiveOperationException;
        void draw(Object canvas,Object state,Point2D pointer,Object hovered)throws ReflectiveOperationException;
        void startDrag(Object canvas,Point2D pointer)throws ReflectiveOperationException;
        void drag(Object canvas,Point2D pointer)throws ReflectiveOperationException;
        void endDrag(Object canvas)throws ReflectiveOperationException;
        void scroll(Object canvas,int x,int y,int delta,boolean shift,boolean zoom)throws ReflectiveOperationException;
        Point2D pointer(Object tree)throws ReflectiveOperationException;
        void rectangle(int left,int top,int right,int bottom,int color)throws ReflectiveOperationException;
        boolean searchFocused(Object tree)throws ReflectiveOperationException;
        void searchFocus(Object tree,boolean focused)throws ReflectiveOperationException;
        void searchInput(Object tree,char character,int key,boolean shift)throws ReflectiveOperationException;
        void searchClick(Object tree,ConfigurationGraphLayout.Rect area,int x,int y,int button)throws ReflectiveOperationException;
        void searchDraw(Object tree,ConfigurationGraphLayout.Rect area)throws ReflectiveOperationException;
    }
    private final Access access;
    private final ExecutionPlan plan;
    private final Object tree,math,items,canvas,camera,state;
    private final List<?> captured;
    private final Map<Object,Integer> recipes=new IdentityHashMap<>();
    private final Map<Object,String> stockOnly=new IdentityHashMap<>();
    private final Map<Object,SupplyMaterial> materials=new IdentityHashMap<>();
    private RecipeSupplyLinks supply;
    private int[] originalViewport,appliedViewport;
    private ConfigurationGraphLayout.Rect viewport;
    private Object pressed,hovered;
    private SerialRoute colorRoute;
    private final Map<Integer,ExecutionPlan.Node> expected=new HashMap<>();
    private final Map<Integer,Integer> circuitDefaults;
    private final Map<Integer,Frame> frames=new HashMap<>();
    private final Map<Integer,List<RecipeCapacityIssue>> capacityIssues=new HashMap<>();
    private final Map<Integer,List<String>> missingMaterialBindings=new HashMap<>();
    private double pressX,pressY;
    private boolean down,moved,drawn,physicalReleased;
    private boolean searchVisible,originalSearchFocus;
    private int searchMouseButton=-1;

    NeiRecipeTreePicker(Object tree,ExecutionPlan plan,ConfigurationClient.NativeUi ui,Map<Integer,Integer> circuitDefaults)throws ReflectiveOperationException {
        this(tree,plan,new NativeAccess(ui),circuitDefaults);
    }
    NeiRecipeTreePicker(Object tree,ExecutionPlan plan,Access access)throws ReflectiveOperationException {
        this(tree,plan,access,Collections.emptyMap());
    }
    NeiRecipeTreePicker(Object tree,ExecutionPlan plan,Access access,Map<Integer,Integer> circuitDefaults)throws ReflectiveOperationException {
        if(access==null||plan==null||!access.tree(tree)){throw failure("缺少当前 NEI 树和冻结配方");}
        this.plan=plan;this.circuitDefaults=circuitDefaults;
        this.access=access;this.tree=tree;math=access.field(tree,"math");items=access.field(math,"items");
        if(!(items instanceof List<?>)||((List<?>)items).size()>MAX_NODES){throw failure("树节点列表缺失或超限");}
        captured=new ArrayList<>((List<?>)items);canvas=access.field(tree,"canvas");camera=access.field(canvas,"camera");state=access.field(tree,"uiState");
        for(ExecutionPlan.Step step:plan.treeSteps){expected.put(step.node.id,step.node);}
        Map<Object,Boolean> distinct=new IdentityHashMap<>();
        for(int index=0;index<captured.size();index++){
            Object node=captured.get(index);if(node==null||distinct.put(node,Boolean.TRUE)!=null){throw failure("原树含重复或空节点");}
            Object preferred=access.field(node,"prefItem");
            Object recipe=preferred==null?null:access.field(preferred,"recipeId");
            boolean fluid=Boolean.TRUE.equals(access.field(node,"isFluidDisplay"));
            Object ingredient=access.field(node,"ingrItem");
            Object stockBookmark=recipe==null?(ingredient==null?preferred:ingredient):preferred;
            String stockIdentity=plan.stockOnlyNodes.get(index);
            if(stockIdentity!=null){
                boolean matches=stockBookmark!=null&&stockIdentity.equals(access.identity(stockBookmark,fluid));
                if(!matches&&ingredient!=null&&ingredient!=stockBookmark){
                    matches=stockIdentity.equals(access.identity(ingredient,fluid));
                }
                if(!matches){throw failure("仅现货节点身份已变化");}
                stockOnly.put(node,stockIdentity);
            }
            ExecutionPlan.Node selected=expected.get(index);
            if(recipe==null||selected==null){continue;}
            boolean outputFluid=selected.outputKind==ExecutionPlan.OutputKind.FLUID_MB;
            if(!selected.recipeKey.equals(access.recipeKey(recipe))||!selected.output.equals(access.identity(preferred,outputFluid))){
                throw failure("当前配方节点与冻结 NEI 路线不一致");
            }
            recipes.put(node,index);
        }
        if(recipes.size()!=expected.size()){throw failure("当前 NEI 树的配方节点缺失");}
    }
    void bindMaterials(RecipeSupplyLinks links){
        if(supply==links){return;}
        supply=links;materials.clear();
        if(links==null){return;}
        Map<?,?> parents=Collections.emptyMap();
        try{
            Object raw=access.field(math,"parentOf");
            if(raw instanceof Map<?,?>){parents=(Map<?,?>)raw;}
        }catch(ReflectiveOperationException ignored){
            // 缺少所属配方时只允许操作已识别的生产节点。
        }
        for(Object node:captured){
            Integer id=recipes.get(node);
            SupplyMaterial row;
            if(id!=null){row=links.recipe(id);}
            else{
                try{
                    boolean fluid=Boolean.TRUE.equals(access.field(node,"isFluidDisplay"));
                    String identity=stockOnly.get(node);
                    if(identity==null){
                        Object ingredient=access.field(node,"ingrItem");
                        if(ingredient==null){continue;}
                        identity=access.identity(ingredient,fluid);
                    }
                    row=links.leaf(expected.get(recipes.get(parents.get(node))),identity,fluid);
                }catch(ReflectiveOperationException|RuntimeException unavailable){
                    // 未认证的叶子不开放快捷入口，不影响其它配方的查看和配置。
                    continue;
                }
            }
            if(row!=null){materials.put(node,row);}
        }
    }
    SupplyMaterial hoveredMaterial(){return materials.get(hovered);}
    SupplyMaterial materialAt(Point2D point)throws ReflectiveOperationException {
        requireValid();
        return drawn&&!down&&inViewport(point)?materials.get(access.hit(canvas,point)):null;
    }
    boolean valid(){
        try{
            if(!access.tree(tree)||access.field(tree,"math")!=math||access.field(math,"items")!=items
                    ||access.field(tree,"canvas")!=canvas||access.field(canvas,"camera")!=camera||access.field(tree,"uiState")!=state){return false;}
            List<?> live=(List<?>)items;if(live.size()!=captured.size()){return false;}
            for(int i=0;i<live.size();i++){if(live.get(i)!=captured.get(i)){return false;}}
            return true;
        }catch(ReflectiveOperationException|RuntimeException invalid){return false;}
    }
    Point2D pointer()throws ReflectiveOperationException {requireValid();return access.pointer(tree);}
    static Point2D coordinates(int rawX,int rawY,int guiWidth,int guiHeight,int displayWidth,int displayHeight){
        if(guiWidth<1||guiHeight<1||displayWidth<1||displayHeight<1){throw new IllegalArgumentException("鼠标坐标缺少有效屏幕尺寸");}
        return new Point2D.Double((double)rawX*guiWidth/displayWidth,guiHeight-(double)rawY*guiHeight/displayHeight);
    }
    void draw(SerialRoute saved,Point2D pointer,ConfigurationGraphLayout.Rect viewport)throws ReflectiveOperationException {
        requireValid();if(viewport==null||viewport.width<1||viewport.height<1){throw failure("选择画布尺寸无效");}
        drawn=false;
        int left=(int)Math.ceil(viewport.x),top=(int)Math.ceil(viewport.y);
        viewport=new ConfigurationGraphLayout.Rect(left,top,(int)Math.floor(viewport.x+viewport.width)-left,
                (int)Math.floor(viewport.y+viewport.height)-top);
        setViewport(viewport);this.viewport=viewport;
        if(down&&!physicalReleased){updateDrag(pointer);}
        Object candidate=inViewport(pointer)?access.hit(canvas,pointer):null;
        access.draw(canvas,state,pointer,candidate);
        // 原生 draw 会更新并约束 Camera；边框和下一次命中均使用更新后的同一变换。
        hovered=inViewport(pointer)?access.hit(canvas,pointer):null;
        Object raw=access.field(canvas,"pointByNode");
        if(!(raw instanceof Map<?,?>)||((Map<?,?>)raw).size()>MAX_NODES){throw failure("原树坐标映射缺失或超限");}
        Map<?,?> positions=(Map<?,?>)raw;float zoom=decimal("zoomLevel"),scrollX=decimal("scrollX"),scrollY=decimal("scrollY");
        if(zoom<=0){throw failure("原树缩放无效");}
        updateColors(saved);
        for(Object node:captured){
            Object value=positions.get(node);if(value==null){continue;}if(!(value instanceof Point)){throw failure("原树节点坐标类型无效");}
            Point position=(Point)value;
            double nodeLeft=viewport.x+((double)position.x-scrollX)*zoom-1d,nodeTop=viewport.y+((double)position.y-scrollY)*zoom-1d;
            double right=nodeLeft+18d*zoom+2d,bottom=nodeTop+18d*zoom+2d;
            if(right<=viewport.x||bottom<=viewport.y||nodeLeft>=(long)viewport.x+viewport.width||nodeTop>=(long)viewport.y+viewport.height){continue;}
            Integer recipe=recipes.get(node);
            int color=recipe==null?GRAY:frames.getOrDefault(recipe,Frame.EMPTY).color,x=(int)Math.floor(nodeLeft),y=(int)Math.floor(nodeTop),r=(int)Math.ceil(right),b=(int)Math.ceil(bottom);
            SupplyMaterial row=materials.get(node);
            if(capacityIssues.containsKey(recipe)||missingMaterialBindings.containsKey(recipe)){color=RED;}
            if(row!=null&&supply.linked(row)){
                boolean broken=supply.broken(row);
                int tint=broken?BROKEN:LINKED;
                if(color!=RED){color=tint;}
                linkIcon(r,y,r-x,b-y,tint,broken);
            }
            // 链接框向外加粗一像素，悬停仍在最外层，不覆盖原生物品、异常红框或链条。
            int hoverInset=color==LINKED?2:1;
            if(node==hovered&&!moved){outline(x-hoverInset,y-hoverInset,r+hoverInset,b+hoverInset,MonitorStyle.HOVER);}
            if(color==LINKED){outline(x-1,y-1,r+1,b+1,color);}
            outline(x,y,r,b,color);
        }
        drawn=true;
    }
    private void outline(int x,int y,int r,int b,int color)throws ReflectiveOperationException {
        clipped(x,y,r,y+1,color);clipped(x,b-1,r,b,color);clipped(x,y,x+1,b,color);clipped(r-1,y,r,b,color);
    }
    /** 使用原生矩形画链条，避免字体缺字。缩至不足九像素时保留状态色块。 */
    private void linkIcon(int right,int top,int width,int height,int tint,boolean broken)throws ReflectiveOperationException {
        if(Math.min(width,height)<11){clipped(right-3,top+1,right-1,top+3,tint);return;}
        int x=right-9,y=top+2;
        clipped(x-1,y-1,x+8,y+8,MonitorStyle.DARK);
        int[] glyph=broken?BROKEN_CHAIN:CHAIN;
        for(int row=0;row<glyph.length;row++){
            for(int column=0;column<7;column++){
                if((glyph[row]&(64>>column))==0){continue;}
                int start=column;
                while(column<6&&(glyph[row]&(32>>column))!=0){column++;}
                clipped(x+start,y+row,x+column+1,y+row+1,tint);
            }
        }
    }
    int hoveredRecipeNodeId(){Integer id=recipes.get(hovered);return id==null?-1:id;}
    boolean hasCapacityIssues(int recipeId){return capacityIssues.containsKey(recipeId);}
    String frameHint(int recipeId){
        Frame frame=frames.getOrDefault(recipeId,Frame.EMPTY);
        List<String> missing=missingMaterialBindings.get(recipeId);
        boolean capacity=hasCapacityIssues(recipeId);
        if(missing==null&&!capacity){return frame.hint;}
        String hint=frame.color==RED?frame.hint+" · ":"";
        if(missing!=null){
            List<String> names=new ArrayList<>();
            for(String key:missing.subList(0,Math.min(3,missing.size()))){
                names.add(key.startsWith("f:")?ConfigurationClient.fluidLabel(key.substring(2)):ConfigurationClient.itemLabel(key.substring(2)));
            }
            hint+="缺少必需材料的输入绑定（"+String.join("、",names)+(missing.size()>3?" 等 "+missing.size()+" 种":"")+"）";
        }
        if(capacity){hint+=(missing!=null?" · ":"")+"单份容量不足";}
        return hint;
    }
    void capacityHints(int recipeId,List<String> lines){
        for(RecipeCapacityIssue issue:capacityIssues.getOrDefault(recipeId,Collections.emptyList())){
            String name=issue.fluid?ConfigurationClient.fluidLabel(issue.identity):ConfigurationClient.itemLabel(issue.identity);
            String units=issue.fluid?" mB":" 件";
            lines.add((issue.input?"输入 ":"输出 ")+name+" 需 "+issue.required+" 总容量 "+issue.capacity
                    +(issue.shared?units+" · 共享位置冲突":" 差 "+(issue.required-issue.capacity)+units));
            lines.add(issue.positions.isEmpty()?"未绑定输入位置":String.join("、",issue.positions));
        }
    }
    boolean hoveredStockOnly(){return stockOnly.containsKey(hovered);}
    Object hoveredItemStack()throws ReflectiveOperationException {return hovered==null?null:access.field(hovered,"itemStack");}
    Object itemAt(Point2D pointer)throws ReflectiveOperationException {
        requireValid();
        Object node=drawn&&!down&&inViewport(pointer)?access.hit(canvas,pointer):null;
        return node==null?null:access.field(node,"itemStack");
    }
    void focusSearch()throws ReflectiveOperationException {
        requireValid();cancelDrag();
        if(!searchVisible){originalSearchFocus=access.searchFocused(tree);searchVisible=true;}
        access.searchFocus(tree,true);
    }
    boolean searchKey(char character,int key,boolean shift)throws ReflectiveOperationException {
        if(!searchVisible||!access.searchFocused(tree)){return false;}
        requireValid();
        if(key==1){access.searchFocus(tree,false);}
        else{access.searchInput(tree,character,key,shift);}
        return true;
    }
    boolean searchMouse(double x,double y,int button,boolean pressed,int wheel,ConfigurationGraphLayout.Rect area)throws ReflectiveOperationException {
        if(!searchVisible){return false;}
        if(button<0||wheel!=0){return area.contains(x,y);}
        requireValid();
        if(button==searchMouseButton&&button>=0&&!pressed){searchMouseButton=-1;return true;}
        if(area.contains(x,y)){
            if(button>=0&&pressed){
                cancelDrag();searchMouseButton=button;
                access.searchClick(tree,area,(int)x,(int)y,button);
            }else if(button==0){cancelDrag();}
            return true;
        }
        if(button>=0&&pressed){access.searchFocus(tree,false);}
        return false;
    }
    void drawSearch(ConfigurationGraphLayout.Rect area)throws ReflectiveOperationException {
        if(searchVisible&&area.width>=8){requireValid();access.searchDraw(tree,area);}
    }
    private void updateColors(SerialRoute saved){
        if(colorRoute==saved){return;}
        colorRoute=saved;frames.clear();capacityIssues.clear();missingMaterialBindings.clear();
        if(saved==null||saved.recipes==null){return;}
        Map<String,SerialRoute.Node> stored=new HashMap<>();
        for(SerialRoute.Node node:saved.nodes){stored.put(node.id,node);}
        for(SerialRecipeConfiguration.Group group:saved.recipes.groups){
            ExecutionPlan.Node recipe=expected.get(group.recipeNodeId);
            if(recipe==null||!recipe.recipeKey.equals(group.recipeKey)){continue;}
            boolean production=false,circuit=false,workbench=false,configured=false;
            Set<String> items=new HashSet<>(),fluids=new HashSet<>();
            for(String id:group.nodeIds){
                SerialRoute.Node node=stored.get(id);
                if(node==null){continue;}
                configured=true;
                if(node.kind.circuit()){circuit|=node.ready();}
                else if(!node.kind.catalyst()){production=true;}
                workbench|=node.kind.craft();
                if(node.kind.input()&&node.ready()){(node.kind.fluid()?fluids:items).add(node.identity);}
            }
            // 工作台从配方格取料，无须单独绑定机器输入。未配置的配方继续显示蓝框。
            if(configured&&!workbench&&!plan.unavailableRecipes.containsKey(recipe.id)){
                List<String> missing=new ArrayList<>();
                for(String identity:recipe.inputsPerRun.keySet()){if(!items.contains(identity)){missing.add("i:"+identity);}}
                for(String identity:recipe.fluidInputsMbPerRun.keySet()){if(!fluids.contains(identity)){missing.add("f:"+identity);}}
                if(!missing.isEmpty()){missingMaterialBindings.put(recipe.id,missing);}
            }
            if(!production){
                if(configured){frames.put(recipe.id,Frame.SAVED);}
                continue;
            }
            // NEI 给出默认编号，玩家可以自行改号。这里只提示缺项，不做启动或库存校验。
            boolean missingCircuit=circuitDefaults.containsKey(recipe.id)&&!circuit;
            boolean missingCatalyst=!recipe.catalysts.isEmpty()&&!hasCatalystBinding(saved,group,recipe,stored);
            frames.put(recipe.id,missingCatalyst?(missingCircuit?Frame.BOTH:Frame.CATALYST):(missingCircuit?Frame.CIRCUIT:Frame.SAVED));
            try{
                List<RecipeCapacityIssue> issues=new ArrayList<>();
                for(RecipeCapacityIssue issue:RecipeCapacityIssue.inspect(plan,saved,recipe.id)){
                    // 无位置是配置缺项。保留真实端点的容量问题，避免同一缺项重复报为容量不足。
                    if(!missingMaterialBindings.containsKey(recipe.id)||!issue.input||!issue.positions.isEmpty()){issues.add(issue);}
                }
                if(!issues.isEmpty()){capacityIssues.put(recipe.id,issues);}
            }catch(IllegalArgumentException|ArithmeticException incomplete){
                // 配置未完成时不推断容量，仍允许进入节点修正，运行预检另行报告。
            }
        }
    }
    private static boolean hasCatalystBinding(SerialRoute saved,SerialRecipeConfiguration.Group group,
            ExecutionPlan.Node recipe,Map<String,SerialRoute.Node> stored){
        for(CatalystRouteBindings.Binding binding:saved.catalystBindings){
            if(binding.recipeNodeId!=recipe.id||!binding.recipeKey.equals(recipe.recipeKey)
                    ||!binding.catalystSlots.keySet().equals(recipe.catalysts.keySet())){continue;}
            if(binding.setup!=null){
                SerialRoute.Node setup=stored.get(binding.setup);
                if(setup==null||!setup.kind.catalyst()||!group.nodeIds.contains(binding.setup)){continue;}
            }
            // 旧绑定直接关联投料与收货，可能没有单独的催化剂节点。
            if(binding.independent()||group.nodeIds.containsAll(binding.inputs)&&group.nodeIds.contains(binding.collection)
                    &&stored.keySet().containsAll(binding.inputs)&&stored.containsKey(binding.collection)){return true;}
        }
        return false;
    }
    int mouse(double x,double y,int button,boolean pressed,int wheel,boolean shift,boolean ctrl)throws ReflectiveOperationException {
        requireValid();Point2D point=new Point2D.Double(x,y);
        if(wheel!=0&&inViewport(point)){cancelDrag();drawn=false;access.scroll(canvas,(int)Math.floor(x),(int)Math.floor(y),Integer.signum(wheel),shift,true);return -1;}
        if(button==0&&pressed){
            cancelDrag();if(!drawn||!inViewport(point)){return -1;}
            down=true;physicalReleased=false;pressX=x;pressY=y;this.pressed=access.hit(canvas,point);return -1;
        }
        if(down&&button<0&&!physicalReleased){updateDrag(point);return -1;}
        if(button==0&&!pressed&&down){
            updateDrag(point);Object released=inViewport(point)?access.hit(canvas,point):null;
            Integer selected=!moved&&released==this.pressed?recipes.get(released):null;
            cancelDrag();return selected==null?-1:selected;
        }
        return -1;
    }
    void cancelDrag()throws ReflectiveOperationException {
        if(down){access.endDrag(canvas);}down=false;pressed=null;moved=false;physicalReleased=false;
    }
    /** 显示帧可先看到物理松手；普通点击仍须等原释放事件，不能由绘制清掉。 */
    void releaseDraggingButton()throws ReflectiveOperationException {if(moved){cancelDrag();}else if(down){physicalReleased=true;}}
    private void updateDrag(Point2D pointer)throws ReflectiveOperationException {
        if(!moved&&(Math.abs(pointer.getX()-pressX)>=4||Math.abs(pointer.getY()-pressY)>=4)){
            moved=true;access.startDrag(canvas,new Point2D.Double(pressX,pressY));
        }
        if(moved){access.drag(canvas,pointer);}
    }
    private boolean inViewport(Point2D pointer){return viewport!=null&&pointer!=null&&Double.isFinite(pointer.getX())&&Double.isFinite(pointer.getY())
            &&viewport.contains(pointer.getX(),pointer.getY());}
    private void clipped(int left,int top,int right,int bottom,int color)throws ReflectiveOperationException {
        left=Math.max(left,(int)viewport.x);top=Math.max(top,(int)viewport.y);right=Math.min(right,(int)(viewport.x+viewport.width));bottom=Math.min(bottom,(int)(viewport.y+viewport.height));
        if(left<right&&top<bottom){access.rectangle(left,top,right,bottom,color);}
    }
    private void setViewport(ConfigurationGraphLayout.Rect desired)throws ReflectiveOperationException {
        int[] current=viewport();if(originalViewport==null||!Arrays.equals(current,appliedViewport)){originalViewport=current;}
        int[] next={(int)desired.x,(int)desired.y,(int)desired.width,(int)desired.height};
        if(down&&!Arrays.equals(current,next)){cancelDrag();}
        if(!Arrays.equals(current,next)){access.viewport(canvas,next[0],next[1],next[2],next[3]);}appliedViewport=next;
    }
    @Override public void close()throws ReflectiveOperationException {
        try{
            cancelDrag();
            if(originalViewport!=null&&access.field(tree,"canvas")==canvas&&access.field(canvas,"camera")==camera&&Arrays.equals(viewport(),appliedViewport)){
                access.viewport(canvas,originalViewport[0],originalViewport[1],originalViewport[2],originalViewport[3]);
            }
        }finally{
            originalViewport=null;appliedViewport=null;viewport=null;hovered=null;drawn=false;searchMouseButton=-1;
            if(searchVisible){searchVisible=false;access.searchFocus(tree,originalSearchFocus);}
        }
    }
    private int[] viewport()throws ReflectiveOperationException {return new int[]{integer("widgetX"),integer("widgetY"),integer("widgetW"),integer("widgetH")};}
    private int integer(String name)throws ReflectiveOperationException {Object value=access.field(camera,name);if(!(value instanceof Integer)){throw failure("相机视口类型不符");}return (Integer)value;}
    private float decimal(String name)throws ReflectiveOperationException {Object value=access.field(camera,name);if(!(value instanceof Float)||!Float.isFinite((Float)value)){throw failure("相机坐标类型不符");}return (Float)value;}
    private void requireValid()throws ReflectiveOperationException {if(!valid()){throw failure("原树或冻结节点身份已经变化");}}
    private static ReflectiveOperationException failure(String detail){return new ReflectiveOperationException("NEI 配方选择："+detail);}

    private static final class NativeAccess implements Access {
        private final Method rectangle;
        private final Map<String,Field> fields=new HashMap<>();private final Map<String,Method> methods=new HashMap<>();
        private Field searchX,searchY,searchWidth,searchHeight;
        private Method searchDraw,searchMouse,searchTyping,searchFocused,searchFocus;
        NativeAccess(ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
            if(ui==null){throw failure("缺少原生绘制上下文");}
            rectangle=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),
                    new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
        }
        @Override public boolean tree(Object screen){return NeiTreeBridge.isTreeScreen(screen);}
        @Override public Object field(Object owner,String name)throws ReflectiveOperationException {
            String key=owner.getClass().getName()+":"+name;Field field=fields.get(key);
            if(field==null){field=ConfigurationClient.NativeUi.field(owner.getClass(),name);fields.put(key,field);}return field.get(owner);
        }
        private Object call(Object owner,String name,Class<?>[] types,Object...args)throws ReflectiveOperationException {
            Class<?> type=owner instanceof Class<?>?(Class<?>)owner:owner.getClass();String key=type.getName()+":"+name+Arrays.toString(types);
            Method method=methods.get(key);
            if(method==null){
                for(Class<?> current=type;current!=null;current=current.getSuperclass()){
                    try{method=current.getDeclaredMethod(name,types);method.setAccessible(true);break;}
                    catch(NoSuchMethodException absent){/* 精确原生方法可声明在包私有类或父类。 */}
                }
                if(method==null){throw new NoSuchMethodException(type.getName()+"."+name);}methods.put(key,method);
            }
            return method.invoke(owner instanceof Class<?>?null:owner,args);
        }
        @Override public String recipeKey(Object recipe)throws ReflectiveOperationException {Object key=call(recipe,"toJsonObject",new Class<?>[0]);return key==null?null:key.toString();}
        @Override public String identity(Object bookmark,boolean fluid)throws ReflectiveOperationException {
            return fluid?NeiPlanAdapter.bookmarkFluidIdentity(bookmark):NeiPlanAdapter.recipeItemIdentity(field(bookmark,"itemStack"));
        }
        @Override public void viewport(Object canvas,int x,int y,int width,int height)throws ReflectiveOperationException {call(canvas,"setViewport",new Class<?>[]{int.class,int.class,int.class,int.class},x,y,width,height);}
        @Override public Object hit(Object canvas,Point2D point)throws ReflectiveOperationException {return call(canvas,"getNodeMouseOver",new Class<?>[]{Point2D.class},point);}
        @Override public void draw(Object canvas,Object state,Point2D point,Object hovered)throws ReflectiveOperationException {
            ClassLoader loader=canvas.getClass().getClassLoader();Class<?> slot=Class.forName("codechicken.nei.bookmark.tree.ItemTreeSlot",false,loader);
            Class<?> search=Class.forName("codechicken.nei.bookmark.tree.SearchResult",false,loader);
            call(canvas,"draw",new Class<?>[]{Point2D.class,java.util.Set.class,search,boolean.class,slot,slot},point,
                    field(state,"collapsedItems"),call(state,"activeSearchResult",new Class<?>[0]),field(state,"useInventorySnapshot"),hovered,null);
        }
        @Override public void startDrag(Object canvas,Point2D point)throws ReflectiveOperationException {call(canvas,"startDrag",new Class<?>[]{Point2D.class},point);}
        @Override public void drag(Object canvas,Point2D point)throws ReflectiveOperationException {call(canvas,"drag",new Class<?>[]{Point2D.class},point);}
        @Override public void endDrag(Object canvas)throws ReflectiveOperationException {call(canvas,"endDrag",new Class<?>[0]);}
        @Override public void scroll(Object canvas,int x,int y,int delta,boolean shift,boolean zoom)throws ReflectiveOperationException {call(canvas,"scroll",new Class<?>[]{int.class,int.class,int.class,boolean.class,boolean.class},x,y,delta,shift,zoom);}
        @Override public Point2D pointer(Object tree)throws ReflectiveOperationException {
            Object point=call(tree,"getMousePosition",new Class<?>[0]);if(!(point instanceof Point2D)){throw failure("原生鼠标坐标类型不符");}return (Point2D)point;
        }
        @Override public void rectangle(int left,int top,int right,int bottom,int color)throws ReflectiveOperationException {rectangle.invoke(null,left,top,right,bottom,color);}
        @Override public boolean searchFocused(Object tree)throws ReflectiveOperationException {
            Object search=searchField(tree);return Boolean.TRUE.equals(searchFocused.invoke(search));
        }
        @Override public void searchFocus(Object tree,boolean focused)throws ReflectiveOperationException {
            Object search=searchField(tree);searchFocus.invoke(search,focused);
        }
        @Override public void searchInput(Object tree,char character,int key,boolean shift)throws ReflectiveOperationException {
            if(key==28||key==156){
                Object match=field(field(tree,"uiState"),"searchItemResult");
                if(match==null){call(tree,"onSearchTextChanged",new Class<?>[0]);}
                else{call(tree,"searchGoTo",new Class<?>[]{match.getClass(),boolean.class},match,!shift);}
                return;
            }
            Object search=searchField(tree);
            if(Boolean.TRUE.equals(searchTyping.invoke(search,character,key))){call(tree,"onSearchTextChanged",new Class<?>[0]);}
        }
        @Override public void searchClick(Object tree,ConfigurationGraphLayout.Rect area,int x,int y,int button)throws ReflectiveOperationException {
            Object search=searchField(tree);withSearchBounds(search,area,searchMouse,x,y,button);
        }
        @Override public void searchDraw(Object tree,ConfigurationGraphLayout.Rect area)throws ReflectiveOperationException {
            Object search=searchField(tree);withSearchBounds(search,area,searchDraw);
        }
        private Object searchField(Object tree)throws ReflectiveOperationException {
            Object search=field(tree,"searchField");
            if(searchDraw==null){
                // 原树右键清空由包私有匿名类覆盖。通过公开父类取得方法，调用时仍动态派发。
                Class<?> type=Class.forName("net.minecraft.client.gui.GuiTextField",false,tree.getClass().getClassLoader());
                if(!type.isInstance(search)){throw failure("原生搜索框不可用");}
                searchX=ConfigurationClient.NativeUi.field(type,"xPosition","field_146209_f");
                searchY=ConfigurationClient.NativeUi.field(type,"yPosition","field_146210_g");
                searchWidth=ConfigurationClient.NativeUi.field(type,"width","field_146218_h");
                searchHeight=ConfigurationClient.NativeUi.field(type,"height","field_146219_i");
                searchTyping=ConfigurationClient.NativeUi.method(type,new Class<?>[]{char.class,int.class},"textboxKeyTyped","func_146201_a");
                searchFocused=ConfigurationClient.NativeUi.method(type,new Class<?>[0],"isFocused","func_146206_l");
                searchFocus=ConfigurationClient.NativeUi.method(type,new Class<?>[]{boolean.class},"setFocused","func_146195_b");
                searchMouse=ConfigurationClient.NativeUi.method(type,new Class<?>[]{int.class,int.class,int.class},"mouseClicked","func_146192_a");
                searchDraw=ConfigurationClient.NativeUi.method(type,new Class<?>[0],"drawTextBox","func_146194_f");
            }
            return search;
        }
        private void withSearchBounds(Object search,ConfigurationGraphLayout.Rect area,Method action,Object... args)throws ReflectiveOperationException {
            int originalX=searchX.getInt(search),originalY=searchY.getInt(search);
            int originalWidth=searchWidth.getInt(search),originalHeight=searchHeight.getInt(search);
            try{
                searchX.setInt(search,(int)area.x);searchY.setInt(search,(int)area.y);
                searchWidth.setInt(search,(int)area.width);searchHeight.setInt(search,(int)area.height);
                action.invoke(search,args);
            }finally{
                searchX.setInt(search,originalX);searchY.setInt(search,originalY);
                searchWidth.setInt(search,originalWidth);searchHeight.setInt(search,originalHeight);
            }
        }
    }
}
