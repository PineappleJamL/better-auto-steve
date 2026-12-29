package org.betterautosteve.client;

import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** 按 GTNH 2.9.1 的 NEI 可见页结构验证。读取任何隐藏行或触发重新排版均失败。 */
public final class BookmarkBadgeRendererTest {
    private BookmarkBadgeRendererTest() { }
    enum Type { RESULT, INGREDIENT, ITEM }
    static final class Row {
        Type type=Type.RESULT;
        int groupId=8;
        Object recipeId=new Object(),itemStack=new Object();
    }
    static final class Slot {
        final int slotIndex,itemIndex;
        final Row bookmarkItem=new Row();
        boolean isFirstOutput=true,isOutputRecipe;
        long realMultiplier=1;
        Slot(int slot,int item,Row row){
            slotIndex=slot;itemIndex=item;bookmarkItem.recipeId=row.recipeId;
            bookmarkItem.type=row.type;bookmarkItem.itemStack=row.itemStack;
        }
    }
    static final class Rect {
        public int x,y,w=18,h=18;
        Rect(int index){x=4+index%4*18;y=20+index/4*18;}
    }
    static final class Grid {
        private final Grid gridGenerator=this;
        private boolean isDirty;
        List<Slot> gridMask;
        final Row[] rows=new Row[100000];
        int reads,rects;
        public int getRows(){return 3;}
        public int getColumns(){return 4;}
        public Row getBookmarkItem(int index){
            reads++;if(rows[index]==null){throw new AssertionError("读取不可见行");}return rows[index];
        }
        public Rect getSlotRect(int index){rects++;return new Rect(index);}
        public List<Slot> getMask(){throw new AssertionError("主动重算整页");}
    }
    static final class Panel {
        boolean editing;
        final Grid grid=new Grid();
        public Grid getGrid(){return grid;}
        public boolean inEditingState(){return editing;}
    }
    static final class Nei {
        static final Object screen=new Object();
        static final Panel bookmarkPanel=new Panel();
        private static Set<Panel> drawWidgets=Collections.singleton(bookmarkPanel);
        static boolean hidden,shift;
        public static Object getGuiContainer(){return screen;}
        public static boolean isLoaded(){return true;}
        public static boolean isEnabled(){return true;}
        public static boolean isHidden(){return hidden;}
        public static boolean shiftKey(){return shift;}
        public static boolean controlKey(){return false;}
    }
    static final class Graphics {
        public static final Graphics instance=new Graphics();
        static int pushes,pops,starts,ends,vertices;
        static int dark,bright,rails;
        static double left,bottom;
        static boolean yellow;
        static boolean fail;
        public static void push(int mask){pushes++;}
        public static void pop(){pops++;}
        public static void glDisable(int flag){ }
        public void startDrawing(int mode){check(mode==7);starts++;}
        public void setColorRGBA_F(float r,float g,float b,float a){
            check(a==1);
            yellow=r>0.95f&&g>0.8f&&b<0.35f;
            check(yellow||r<0.2f&&g<0.2f&&b<0.2f);
        }
        public void addVertex(double x,double y,double z){
            if(fail){throw new IllegalStateException("模拟绘制失败");}
            if(vertices%4==0){left=x;bottom=y;}
            if(vertices%4==2){
                double start=left<58?40:58;
                if(left==start&&x==start+1&&y==38&&bottom==56){
                    check(yellow);rails++;
                }else{
                    check(left>=start+1&&x<=start+11&&y>=(start==40?38:44)&&bottom<=51);
                    if(yellow){bright++;}else{dark++;}
                }
            }
            vertices++;
        }
        public int draw(){ends++;return 0;}
    }
    private static void check(boolean value){if(!value){throw new AssertionError();}}
    public interface Draw {
        void renderObjects(Object gui,int x,int y);
        void postRenderObjects(Object gui,int x,int y);
        void renderSlotOverlay(Object gui,Object slot);
    }
    public static final class Manager {
        public static final List<Draw> drawHandlers=new java.util.concurrent.CopyOnWriteArrayList<>();
        public static void addDrawHandler(Draw handler){drawHandlers.add(handler);}
    }
    private static void beforeTooltip()throws Exception {
        BookmarkBadgeRenderer renderer=new BookmarkBadgeRenderer();
        StringBuilder order=new StringBuilder();
        renderer.register(Manager.class,Draw.class,gui->{check(gui==Nei.screen);order.append("gear ");});
        check(Manager.drawHandlers.size()==1);
        Draw hook=Manager.drawHandlers.get(0);
        order.append("widgets ");
        hook.renderSlotOverlay(Nei.screen,null);
        hook.renderObjects(Nei.screen,0,0);
        order.append("drag ");
        hook.postRenderObjects(Nei.screen,0,0);
        order.append("tooltip");
        check("widgets gear drag tooltip".equals(order.toString()));
        renderer.close();renderer.close();
        check(Manager.drawHandlers.isEmpty());
        hook.renderObjects(Nei.screen,0,0);
        check("widgets gear drag tooltip".equals(order.toString()));
    }
    public static void main(String[] args)throws Exception {
        beforeTooltip();
        BookmarkBadgeRenderer.Access access=new BookmarkBadgeRenderer.Access(Nei.class,Nei.class,Nei.class,Grid.class,Slot.class);
        Grid grid=Nei.bookmarkPanel.grid;
        Row target=grid.rows[99999]=new Row(),other=grid.rows[80000]=new Row(),ingredient=grid.rows[1]=new Row();
        ingredient.type=Type.INGREDIENT;
        Slot one=new Slot(6,99999,target),two=new Slot(7,80000,other);
        two.realMultiplier=2;
        grid.gridMask=Arrays.asList(one,two,new Slot(1,1,ingredient));
        // NEI 2.8.175 的 WidgetZOrder 在 z 相等时始终返回 1，连同一对象也无法通过 contains 命中。
        Nei.drawWidgets=new java.util.TreeSet<>((a,b)->1);
        Nei.drawWidgets.add(Nei.bookmarkPanel);
        check(!Nei.drawWidgets.contains(Nei.bookmarkPanel));
        int[] hits={0};
        Predicate<Object> configured=row->{check(row==target||row==other);hits[0]++;return true;};
        access.collect(Nei.screen,configured);
        check(hits[0]==2&&grid.reads==2&&grid.rects==2&&access.count==2);
        BookmarkBadgeRenderer.Batch batch=new BookmarkBadgeRenderer.Batch(Graphics.class,Graphics.class,
                Graphics.class.getMethod("push",int.class),Graphics.class.getMethod("pop"));
        batch.draw(access,9,false,0.25);
        check(Graphics.rails==2&&Graphics.dark==4&&Graphics.bright==14);
        check(Graphics.vertices>0&&Graphics.starts==1&&Graphics.ends==1&&Graphics.pushes==1&&Graphics.pops==1);
        Graphics.fail=true;
        try{batch.draw(access,9,false,0.25);throw new AssertionError();}catch(InvocationTargetException ex){check(ex.getCause() instanceof IllegalStateException);}
        check(Graphics.ends==2&&Graphics.pops==2);
        Graphics.fail=false;
        batch.draw(access,9,true,0.25);
        check(Graphics.rails==4&&Graphics.dark==8&&Graphics.bright==28);
        batch.draw(access,9,true,1);
        check(Graphics.rails==6&&Graphics.dark==10&&Graphics.bright==35);
        Nei.shift=true;access.collect(Nei.screen,configured);check(access.compact[0]);Nei.shift=false;
        grid.gridMask=Collections.singletonList(two);
        access.collect(Nei.screen,row->row==target);check(access.count==0);
        two.bookmarkItem.groupId++;access.collect(Nei.screen,configured);check(access.count==0);
        two.bookmarkItem.groupId--;other.recipeId=new Object();access.collect(Nei.screen,configured);check(access.count==0);
        int before=grid.reads;
        Nei.hidden=true;access.collect(Nei.screen,configured);Nei.hidden=false;
        access.collect(new Object(),configured);
        Nei.bookmarkPanel.editing=true;access.collect(Nei.screen,configured);Nei.bookmarkPanel.editing=false;
        grid.isDirty=true;access.collect(Nei.screen,configured);grid.isDirty=false;
        Nei.drawWidgets=Collections.emptySet();access.collect(Nei.screen,configured);Nei.drawWidgets=Collections.singleton(Nei.bookmarkPanel);
        grid.gridMask=null;access.collect(Nei.screen,configured);
        check(access.count==0&&grid.reads==before);
        grid.gridMask=Collections.singletonList(one);
        for(int i=0;i<10000;i++){access.collect(Nei.screen,configured);}
        check(grid.reads-before==10000&&access.count==1);
        System.out.println("BookmarkBadgeRendererTest OK rows=100000 frames=10000 reads="+(grid.reads-before));
    }
}
