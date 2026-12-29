package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationClient.NativeUi;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.apache.logging.log4j.LogManager;

/** 只读 NEI 本帧已排版的书签栏，角标没有点击区域，不参加任务授权。 */
final class BookmarkBadgeRenderer {
    private Access access;
    private Batch batch;
    private Method unicode;
    private List<?> handlers;
    private Object handler;
    private boolean attempted,reported;

    void install(NativeUi ui,Predicate<Object> configured,Predicate<Object> active){
        if(attempted){return;}
        attempted=true;
        try{
            register(Class.forName("codechicken.nei.guihook.GuiContainerManager"),
                    Class.forName("codechicken.nei.guihook.IContainerDrawHandler"),screen->{
                        try{if(active.test(screen)){draw(ui,screen,configured);}}
                        catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){report(unsupported);}
                    });
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unsupported){report(unsupported);}
    }

    private void report(Throwable problem){
        if(reported){return;}
        reported=true;
        LogManager.getLogger(BookmarkBadgeRenderer.class).warn("NEI 书签角标暂不可用",problem);
    }

    // 在 NEI 已完成布局后追加一次绘制。随后才会绘制拖动物品和悬浮提示，不在 Forge 的整屏末尾覆盖它们。
    void register(Class<?> manager,Class<?> contract,Consumer<Object> draw)throws ReflectiveOperationException {
        handlers=(List<?>)manager.getField("drawHandlers").get(null);
        handler=Proxy.newProxyInstance(contract.getClassLoader(),new Class<?>[]{contract},(proxy,method,args)->{
            if(method.getDeclaringClass()==Object.class){
                if("equals".equals(method.getName())){return proxy==args[0];}
                if("hashCode".equals(method.getName())){return System.identityHashCode(proxy);}
                return "WalkingBookmarkBadge";
            }
            if(proxy==handler&&"renderObjects".equals(method.getName())){draw.accept(args[0]);}
            return null;
        });
        manager.getMethod("addDrawHandler",contract).invoke(null,handler);
    }

    void close(){
        Object prior=handler;handler=null;
        if(prior!=null&&handlers!=null){
            try{handlers.remove(prior);}
            catch(RuntimeException|LinkageError unsupported){report(unsupported);}
        }
    }

    private void draw(NativeUi ui,Object screen,Predicate<Object> configured)throws ReflectiveOperationException {
        if(screen==null||NeiTreeBridge.isTreeScreen(screen)){return;}
        if(access==null){
            String nei="codechicken.nei.";
            access=new Access(Class.forName(nei+"LayoutManager"),Class.forName(nei+"NEIClientConfig"),
                    Class.forName(nei+"NEIClientUtils"),Class.forName(nei+"bookmark.BookmarkGrid"),
                    Class.forName(nei+"bookmark.BookmarksGridSlot"));
        }
        access.collect(screen,configured);
        if(access.count==0){return;}
        if(batch==null){
            unicode=NativeUi.method(ui.font.getType(),new Class<?>[0],"getUnicodeFlag","func_82883_a");
            batch=new Batch(Class.forName("com.gtnewhorizons.angelica.glsm.GLSMEnable"),
                    Class.forName("net.minecraft.client.renderer.Tessellator"),ui.push,ui.pop);
        }
        Object font=ui.font.get(ui.minecraft);
        batch.draw(access,ui.fontHeight.getInt(font),(boolean)unicode.invoke(font),
                (double)ui.width(screen)/ui.displayWidth.getInt(ui.minecraft));
    }

    static final class Access {
        private final Method container,loaded,enabled,hidden,editing,getGrid,rows,columns,getRow,rect,shift,ctrl;
        private final Field panel,widgets,dirty,generator,mask,slotIndex,itemIndex,shown,type,group,recipe,stack;
        private final Field first,output,multiplier,left,top,width,height;
        private int[] x=new int[0],y=new int[0];
        private int cellWidth,cellHeight;
        boolean[] compact=new boolean[0];
        int count;

        Access(Class<?> layout,Class<?> config,Class<?> utils,Class<?> grid,Class<?> slot)throws ReflectiveOperationException {
            container=utils.getMethod("getGuiContainer");shift=utils.getMethod("shiftKey");ctrl=utils.getMethod("controlKey");
            loaded=config.getMethod("isLoaded");enabled=config.getMethod("isEnabled");hidden=config.getMethod("isHidden");
            panel=NativeUi.field(layout,"bookmarkPanel");widgets=NativeUi.field(layout,"drawWidgets");
            editing=panel.getType().getMethod("inEditingState");getGrid=panel.getType().getMethod("getGrid");
            dirty=NativeUi.field(grid,"isDirty");generator=NativeUi.field(grid,"gridGenerator");
            mask=NativeUi.field(generator.getType(),"gridMask");
            rows=grid.getMethod("getRows");columns=grid.getMethod("getColumns");
            getRow=grid.getMethod("getBookmarkItem",int.class);rect=grid.getMethod("getSlotRect",int.class);
            left=NativeUi.field(rect.getReturnType(),"x");top=NativeUi.field(rect.getReturnType(),"y");
            width=NativeUi.field(rect.getReturnType(),"w");height=NativeUi.field(rect.getReturnType(),"h");
            slotIndex=NativeUi.field(slot,"slotIndex");itemIndex=NativeUi.field(slot,"itemIndex");
            shown=NativeUi.field(slot,"bookmarkItem");first=NativeUi.field(slot,"isFirstOutput");
            output=NativeUi.field(slot,"isOutputRecipe");multiplier=NativeUi.field(slot,"realMultiplier");
            Class<?> row=getRow.getReturnType();
            type=NativeUi.field(row,"type");group=NativeUi.field(row,"groupId");
            recipe=NativeUi.field(row,"recipeId");stack=NativeUi.field(row,"itemStack");
        }

        void collect(Object screen,Predicate<Object> configured)throws ReflectiveOperationException {
            count=0;
            if(container.invoke(null)!=screen||!(boolean)loaded.invoke(null)||(boolean)hidden.invoke(null)
                    ||!(boolean)enabled.invoke(null)){return;}
            Object bookmarks=panel.get(null);
            Set<?> visible=(Set<?>)widgets.get(null);
            if(bookmarks==null||visible==null||(boolean)editing.invoke(bookmarks)){return;}
            // NEI 的 WidgetZOrder 同层比较恒为 1，TreeSet.contains 连原对象也找不到。
            boolean displayed=false;
            for(Object widget:visible){if(widget==bookmarks){displayed=true;break;}}
            if(!displayed){return;}
            Object grid=getGrid.invoke(bookmarks);
            if(grid==null||dirty.getBoolean(grid)){return;}
            // getMask() 会触发 NEI 全量去重和重排。没有现成可见页时宁可等下一帧。
            List<?> slots=(List<?>)mask.get(generator.get(grid));
            if(slots==null||slots.isEmpty()){return;}
            int capacity=(int)rows.invoke(grid)*(int)columns.invoke(grid);
            if(slots.size()>capacity){return;}
            if(x.length<slots.size()){x=new int[slots.size()];y=new int[x.length];compact=new boolean[x.length];}
            boolean preview=(boolean)shift.invoke(null)||(boolean)ctrl.invoke(null);
            for(Object slot:slots){
                if(slot==null){continue;}
                int index=slotIndex.getInt(slot);
                Object copy=shown.get(slot);
                if(index<0||index>=capacity||copy==null||recipe.get(copy)==null
                        ||!"RESULT".equals(((Enum<?>)type.get(copy)).name())){continue;}
                // 可见槽使用计算副本。用绝对条目下标取回原对象，拒绝失效的槽位映射。
                Object row=getRow.invoke(grid,itemIndex.getInt(slot));
                if(row==null||type.get(row)!=type.get(copy)||group.getInt(row)!=group.getInt(copy)
                        ||recipe.get(row)!=recipe.get(copy)||stack.get(row)!=stack.get(copy)||!configured.test(row)){continue;}
                Object area=rect.invoke(grid,index);
                if(count==0){cellWidth=width.getInt(area);cellHeight=height.getInt(area);}
                x[count]=left.getInt(area);y[count]=top.getInt(area);
                compact[count]=first.getBoolean(slot)&&(preview||output.getBoolean(slot)||multiplier.getLong(slot)>1);
                count++;
            }
        }
    }

    /** 共用一次原生四边形批次，首个产物的倍率文字占用左上角时在其下方画小号齿轮。 */
    static final class Batch {
        private final Method push,pop,disable,start,vertex,color,finish;
        private final Object tess;
        Batch(Class<?> gl,Class<?> type,Method push,Method pop)throws ReflectiveOperationException {
            this.push=push;this.pop=pop;disable=gl.getMethod("glDisable",int.class);
            tess=NativeUi.field(type,"instance","field_78398_a").get(null);
            start=NativeUi.method(type,new Class<?>[]{int.class},"startDrawing","func_78371_b");
            vertex=NativeUi.method(type,new Class<?>[]{double.class,double.class,double.class},"addVertex","func_78377_a");
            color=NativeUi.method(type,new Class<?>[]{float.class,float.class,float.class,float.class},"setColorRGBA_F","func_78369_a");
            finish=NativeUi.method(type,new Class<?>[0],"draw","func_78381_a");
        }
        void draw(Access points,int fontHeight,boolean unicode,double pixel)throws ReflectiveOperationException {
            // 与 NEI 2.8.175 的 drawNEIOverlayText 同步。流体数量在左下角，也需避开底行。
            double scale=Math.max(pixel,Math.max(1d,(points.cellWidth-2)/16d)*(unicode?0.75:0.5));
            int belowMultiplier=1+(int)Math.ceil(fontHeight*scale);
            int aboveCount=points.cellHeight-1-(int)Math.floor(fontHeight*scale);
            push.invoke(null,0x46101);
            try{
                disable.invoke(null,3553);disable.invoke(null,2896);disable.invoke(null,2929);disable.invoke(null,3042);
                start.invoke(tess,7);
                try{
                    for(int i=0;i<points.count;i++){
                        int offset=points.compact[i]?belowMultiplier:0;
                        int size=Math.min(10,Math.min(points.cellWidth-1,aboveCount-offset));
                        int x=points.x[i],y=points.y[i];
                        color.invoke(tess,1f,0.86f,0.12f,1f);
                        box(x,y,1,points.cellHeight);
                        // 极小界面下若两行文字已占满格子，只保留左边线。
                        if(size>=pixel*5){gear(x+1,y+offset,size/10d);}
                    }
                }finally{finish.invoke(tess);}
            }finally{pop.invoke(null);}
        }
        private void gear(int x,int y,double unit)throws ReflectiveOperationException {
            color.invoke(tess,0.08f,0.09f,0.12f,1f);
            box(x,y,10*unit,10*unit);
            color.invoke(tess,1f,0.86f,0.12f,1f);
            box(x+2*unit,y+2*unit,6*unit,6*unit);
            box(x+4*unit,y+unit,2*unit,8*unit);
            box(x+unit,y+4*unit,8*unit,2*unit);
            box(x+unit,y+unit,2*unit,2*unit);
            box(x+7*unit,y+unit,2*unit,2*unit);
            box(x+unit,y+7*unit,2*unit,2*unit);
            box(x+7*unit,y+7*unit,2*unit,2*unit);
            color.invoke(tess,0.08f,0.09f,0.12f,1f);
            box(x+3.5*unit,y+3.5*unit,3*unit,3*unit);
        }
        private void box(double x,double y,double w,double h)throws ReflectiveOperationException {
            vertex.invoke(tess,x,y+h,0d);
            vertex.invoke(tess,x+w,y+h,0d);
            vertex.invoke(tess,x+w,y,0d);
            vertex.invoke(tess,x,y,0d);
        }
    }
}
