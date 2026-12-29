package org.betterautosteve.client;

import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import static org.betterautosteve.client.ConfigurationClient.NativeUi.field;
import static org.betterautosteve.client.ConfigurationClient.NativeUi.method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** 独立的只读屏幕提示。不打开界面，不接收输入，也不依赖任务面板的生命周期。 */
public final class ScreenNotice {
    private static final Logger LOG=LogManager.getLogger("betterautosteve");
    private static final int MAX_WAITING=2;
    private static final ArrayDeque<Message> waiting=new ArrayDeque<>();
    private static Message pending;
    private static Renderer access;
    private static WeakReference<Object> owner;

    public ScreenNotice(){
        try{access=new Renderer();}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            LOG.warn("屏幕提示将在首次绘制时重试绑定",error);
        }
    }

    static boolean available(){
        return !TaskRunInputLock.active()&&(pending==null||waiting.isEmpty()&&pending.expired(System.nanoTime()));
    }
    static boolean show(String text){return publish(text,false);}
    public static void alert(String text){publish(text,true);}
    private static boolean publish(String text,boolean urgent){
        if(text==null||text.isEmpty()){return false;}
        long now=System.nanoTime();
        if(access!=null){
            try{syncWorld(access.world.get(access.minecraft));}
            catch(IllegalAccessException unavailable){clear();}
        }
        if(pending!=null&&pending.expired(now)){pending=waiting.pollFirst();}
        if(urgent){
            Message warning=new Message(text,true);
            if(pending!=null&&pending.urgent){
                if(pending.text.equals(warning.text)){return true;}
                for(Message other:waiting){if(other.text.equals(warning.text)){return true;}}
                // 首条与下一条按发生顺序保留。短时突发只替换末尾，原文仍写日志。
                if(waiting.size()==MAX_WAITING){waiting.removeLast();}
                waiting.addLast(warning);
            }else{pending=warning;}
            LOG.warn("event=screen_alert message={}",text);
            return true;
        }
        LOG.info("event=screen_notice message={}",text);
        if(TaskRunInputLock.active()||pending!=null&&pending.urgent){return false;}
        pending=new Message(text,false);
        return true;
    }

    private static void clear(){pending=null;waiting.clear();owner=null;}
    private static void syncWorld(Object world){
        if(owner!=null&&(world==null||owner.get()!=world)){clear();}
        if(owner==null&&world!=null){owner=new WeakReference<>(world);}
    }
    static Message current(Object world,long now,boolean monitor){
        syncWorld(world);
        if(pending!=null&&pending.expired(now)){pending=waiting.pollFirst();}
        if(pending!=null&&!pending.visible(world,now,monitor)){clear();}
        return pending;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void overlay(RenderGameOverlayEvent.Post event){
        if(pending!=null&&event.type==RenderGameOverlayEvent.ElementType.ALL){paint(event);}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void window(GuiScreenEvent.DrawScreenEvent.Post event){
        if(pending!=null){paint(null);}
    }

    private void paint(RenderGameOverlayEvent.Post overlay){
        try{
            if(access==null){access=new Renderer();}
            Object screen=access.screen.get(access.minecraft);
            if((screen==null)!=(overlay!=null)){return;}
            Object world=access.world.get(access.minecraft);
            Message message=current(world,System.nanoTime(),TaskRunInputLock.owns(screen));
            if(message==null||world==null){return;}
            access.font=access.renderer.get(access.minecraft);
            if(access.font==null){return;}
            Object scale=screen==null?access.resolution.get(overlay):null;
            int sw=screen==null?((Number)access.scaledWidth.invoke(scale)).intValue():access.width.getInt(screen);
            int sh=screen==null?((Number)access.scaledHeight.invoke(scale)).intValue():access.height.getInt(screen);
            message.draw(access,sw,sh,access.fontHeight.getInt(access.font),NeiTreeBridge.isTreeScreen(screen));
        }catch(ReflectiveOperationException|RuntimeException|LinkageError error){
            clear();
            LOG.warn("独立屏幕提示不可用，请查阅日志",error);
        }
    }

    interface Canvas extends MonitorStyle.Rect {
        int width(String text)throws ReflectiveOperationException;
        void text(String text,int x,int y,int color)throws ReflectiveOperationException;
    }
    /** 只绑定原生二维文本与矩形。任务面板、输入、图标或缩放栈失效时仍能独立绘制。 */
    private static final class Renderer implements Canvas {
        final Object minecraft;
        final Field screen,world,renderer,width,height,resolution,fontHeight;
        final Method scaledWidth,scaledHeight,drawText,measure,rectangle;
        Object font;
        Renderer()throws ReflectiveOperationException{
            Class<?> game=Class.forName("net.minecraft.client.Minecraft");
            minecraft=method(game,new Class<?>[0],"getMinecraft","func_71410_x").invoke(null);
            screen=field(game,"currentScreen","field_71462_r");world=field(game,"theWorld","field_71441_e");
            renderer=field(game,"fontRenderer","fontRendererObj","field_71466_p");
            Class<?> gui=Class.forName("net.minecraft.client.gui.GuiScreen");
            width=field(gui,"width","field_146294_l");height=field(gui,"height","field_146295_m");
            resolution=RenderGameOverlayEvent.class.getField("resolution");
            Class<?> scale=Class.forName("net.minecraft.client.gui.ScaledResolution");
            scaledWidth=method(scale,new Class<?>[0],"getScaledWidth","func_78326_a");
            scaledHeight=method(scale,new Class<?>[0],"getScaledHeight","func_78328_b");
            Class<?> fonts=Class.forName("net.minecraft.client.gui.FontRenderer");
            fontHeight=field(fonts,"FONT_HEIGHT","field_78288_b");
            measure=method(fonts,new Class<?>[]{String.class},"getStringWidth","func_78256_a");
            drawText=method(fonts,new Class<?>[]{String.class,int.class,int.class,int.class},"drawString","func_78276_b");
            rectangle=method(Class.forName("net.minecraft.client.gui.Gui"),
                    new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
        }
        public int width(String text)throws ReflectiveOperationException{return ((Number)measure.invoke(font,text)).intValue();}
        public void rectangle(int x,int y,int right,int bottom,int color)throws ReflectiveOperationException{
            rectangle.invoke(null,x,y,right,bottom,color);
        }
        public void text(String text,int x,int y,int color)throws ReflectiveOperationException{drawText.invoke(font,text,x,y,color);}
    }

    static final class Message {
        final boolean urgent;
        final String text;
        private WeakReference<Object> world;
        private long started;
        private final List<String> lines=new ArrayList<>();
        private int width=-1,maxRows,contentWidth;
        Message(String value,boolean urgent){
            this.urgent=urgent;
            this.text=TaskStatusPanel.clean(value);
        }
        boolean expired(long now){return world!=null&&now-started>=(urgent?12000000000L:6500000000L);}
        boolean visible(Object current,long now,boolean monitor){
            if(monitor&&!urgent){return false;}
            if(world==null&&current!=null){world=new WeakReference<>(current);started=now;}
            return world==null||current!=null&&world.get()==current&&!expired(now);
        }
        void draw(Canvas ui,int sw,int sh,int fontHeight,boolean tree)throws ReflectiveOperationException{
            int available=Math.min(340,sw-24),lineHeight=Math.max(10,fontHeight+2);
            int rows=Math.min(5,(sh-24)/lineHeight);
            if(available<48||rows<1){return;}
            if(width!=available||maxRows!=rows){
                lines.clear();maxRows=rows;width=available;contentWidth=48;
                int start=0;
                while(start<text.length()&&lines.size()<rows){
                    int end=start;
                    while(end<text.length()){
                        int next=text.offsetByCodePoints(end,1);
                        if(ui.width(text.substring(start,next))>width){break;}
                        end=next;
                    }
                    if(end==start){break;}
                    String line=text.substring(start,end);
                    if(lines.size()+1==rows&&end<text.length()){
                        while(!line.isEmpty()&&ui.width(line+"…")>width){line=line.substring(0,line.offsetByCodePoints(line.length(),-1));}
                        line+="…";
                    }
                    contentWidth=Math.max(contentWidth,ui.width(line));
                    lines.add(line);start=end;
                }
            }
            if(lines.isEmpty()){return;}
            int left=(sw-contentWidth)/2,height=8+lineHeight*lines.size(),top=tree?sh-height-4:4;
            MonitorStyle.bevel(ui,left-6,top,contentWidth+12,height,MonitorStyle.PANEL,false);
            ui.rectangle(left-4,top+3,left-2,top+height-3,urgent?MonitorStyle.RED:MonitorStyle.BLUE);
            for(int i=0;i<lines.size();i++){ui.text(lines.get(i),left,top+4+i*lineHeight,urgent?MonitorStyle.RED:MonitorStyle.INK);}
        }
    }
}
