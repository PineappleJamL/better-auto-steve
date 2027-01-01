package org.betterautosteve.client;

import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.ToolProvider;

/** 按发行包的两套同步协议创建独立类加载器，核对真实罐、假液格和另一格。 */
public final class NativeFluidSlotTest {
    private static final String OLD="com.gtnewhorizons.modularui.",MODERN="com.cleanroommc.modularui.";
    private static int checks;
    public static void main(String[] args)throws Exception {
        check(!SerialNativeSlotPicker.fluidSelected(-1,false)&&SerialNativeSlotPicker.fluidSelected(-1,true),
                "新端口点击即选中，取消后恢复");
        check(SerialNativeSlotPicker.fluidSelected(0,false)&&!SerialNativeSlotPicker.fluidSelected(0,true),
                "已配置端口初始选中，点击即取消");
        check(!SerialNativeSlotPicker.fluidSelected(-2,true),"不能给存在歧义的旧绑定标绿");
        Path root=Files.createTempDirectory(Paths.get("build"),"native-fluid-slot-");
        try(URLClassLoader loader=fixture(root)){
            Object tile=instance(loader,"gregtech.api.metatileentity.BaseMetaTileEntity");
            Object meta=instance(loader,"gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe");
            Object tank=new Object(),output=new Object();
            put(tile,"meta",meta);put(meta,"base",tile);put(meta,"real",tank);put(meta,"out",output);
            check(NativeFluidSlot.target(tile,true)==tank&&NativeFluidSlot.target(tile,false)==output,"机器实际输入输出是不同实体罐");
            for(boolean modern:new boolean[]{false,true}){
                Object gui=instance(loader,modern?MODERN+"screen.GuiContainerWrapper":OLD+"common.internal.wrapper.ModularGui");
                Object container=instance(loader,modern?MODERN+"screen.ModularContainer":OLD+"common.internal.wrapper.ModularUIContainer");
                Object widget=instance(loader,modern?MODERN+"widgets.slot.FluidSlot":OLD+"common.widget.FluidSlotWidget");
                Object handler=instance(loader,modern?MODERN+"value.sync.FluidSlotSyncHandler":OLD+"api.fluids.FluidTanksHandler");
                Object delegate=modern?handler:instance(loader,OLD+"api.fluids.FluidTankLongDelegate");
                Map<Integer,Object> sync=new HashMap<Integer,Object>();sync.put(1,modern?handler:widget);
                put(container,modern?"syncHandlers":"syncedWidgets",sync);
                put(gui,"hovered",widget);put(widget,"handler",handler);
                if(!modern){put(handler,"delegate",delegate);}
                String field=modern?"real":"tank";
                put(delegate,field,tank);
                check(NativeFluidSlot.owner(container,tile,true)==tank&&NativeFluidSlot.hovered(gui)==tank,"双端原生同步和悬停身份一致");
                put(gui,"pointed",widget);put(gui,"hovered",null);
                check(NativeFluidSlot.at(gui,14,25)==tank&&NativeFluidSlot.at(gui,30,25)==null,"本次事件坐标决定命中，不跟随上一帧悬停");
                Object cover=instance(loader,modern?"fixture.Box":OLD+"api.widget.Widget");
                check(new java.awt.Rectangle(12,22,16,16).equals(NativeFluidSlot.selectionBounds(gui,null,tank)),
                        "已选液格使用按真实控件定位的矩形，无需悬停");
                check(NativeFluidSlot.selectionBounds(gui,null,output)==null,"另一个罐不变绿");
                put(widget,"offset",8);
                check(new java.awt.Rectangle(20,22,16,16).equals(NativeFluidSlot.selectionBounds(gui,null,tank)),
                        "界面重排后按新位置绘制");
                put(widget,"offset",0);
                put(gui,"cover",cover);
                check(NativeFluidSlot.at(gui,14,25)==NativeFluidSlot.UNBINDABLE,"同窗覆盖层下液格只吞手势，不能向下穿透");
                Object lower=gui.getClass().getConstructor().newInstance();
                put(gui,"pointed",null);put(gui,"lower",lower);put(lower,"pointed",widget);
                check(NativeFluidSlot.at(gui,14,25)==NativeFluidSlot.UNBINDABLE,"顶窗覆盖、下窗液格也消费左键");
                check(NativeFluidSlot.selectionBounds(gui,null,tank)==null,"下层液格不应绘制到顶层");
                put(gui,"cover",null);put(gui,"lower",null);put(gui,"pointed",widget);
                put(gui,"hovered",widget);
                check(NativeFluidSlot.at(gui,30,25)==NativeFluidSlot.UNBINDABLE,"快速移出液格后上帧点击目标不能放行或绑定");
                check(NativeFluidSlot.owner(container,tile,false)==null,"另一个方向的罐不得借用该液格");
                put(modern?handler:widget,"phantom",true);
                check(NativeFluidSlot.at(gui,14,25)==NativeFluidSlot.UNBINDABLE,"假液格消费左键，不成为实体罐");
                check(NativeFluidSlot.owner(container,tile,true)==null&&NativeFluidSlot.hovered(gui)==null,"假液格不签发凭据");
                check(NativeFluidSlot.selectionBounds(gui,null,tank)==null,"同罐的假液格也不变绿");
                Object other=new Object();put(modern?handler:widget,"phantom",false);put(delegate,field,other);
                check(NativeFluidSlot.at(gui,14,25)==other,"其它实体液格也有独立点击身份");
                check(NativeFluidSlot.owner(container,tile,true)==null&&NativeFluidSlot.hovered(gui)!=tank,"替换后的其它液格不能保存为原罐");
                put(meta,"hasOutputFluidSlot",false);
                Object unrelated=instance(loader,"fixture.Box");
                put(delegate,field,unrelated);put(gui,"pointed",widget);
                RemoteWindow window=new RemoteWindow(null);
                for(String key:new String[]{"tile","screen","container"}){
                    java.lang.reflect.Field member=RemoteWindow.class.getDeclaredField(key);member.setAccessible(true);
                    member.set(window,key.equals("tile")?tile:key.equals("screen")?gui:container);
                }
                RemoteWindow.Frame frame=new RemoteWindow.Frame(window,Collections.emptyList(),0,Collections.emptyList(),null);
                check(RemoteGt.liquid(frame,true)==null,"联机已知单向目标罐不能回退到其它唯一液格");
                put(meta,"real",unrelated);
                check(RemoteGt.tank(frame,tile,true)==unrelated,"联机目标罐与唯一控件一致可绑定");
                if(modern){
                    Object hatch=instance(loader,"gregtech.api.metatileentity.implementations.MTEHatchOutput");
                    put(tile,"meta",hatch);put(hatch,"base",tile);put(hatch,"real",unrelated);
                    Object lock=instance(loader,MODERN+"value.sync.FluidSlotSyncHandler");
                    put(lock,"phantom",true);put(lock,"real",unrelated);sync.put(2,lock);put(gui,"overlay",lower);
                    check(RemoteGt.tank(frame,tile,false)==null,"执行仍拒绝被覆盖的机器面板");
                    check(RemoteConfiguration.configurationTank(frame,false)==unrelated,"配置隔离层不改变输出仓真实液格");
                    check(RemoteConfiguration.configurationTank(frame,true)==null,"输出仓不签发输入凭据");
                    sync.remove(1);
                    check(RemoteConfiguration.configurationTank(frame,false)==null,"锁液虚槽不能独立签发凭据");
                    put(tile,"meta",meta);put(gui,"overlay",null);
                }
                put(meta,"real",tank);put(meta,"hasOutputFluidSlot",true);
                put(gui,"hovered",null);check(NativeFluidSlot.hovered(gui)==null,"没有指向液格");
            }
        }
        System.out.println("NativeFluidSlotTest: "+checks+" checks");
    }
    private static void check(boolean ok,String message){checks++;if(!ok){throw new AssertionError(message);}}
    private static Object instance(ClassLoader loader,String name)throws Exception{return Class.forName(name,true,loader).getConstructor().newInstance();}
    private static void put(Object target,String field,Object value)throws Exception{target.getClass().getField(field).set(target,value);}
    private static URLClassLoader fixture(Path root)throws Exception{
        Map<String,String> sources=new HashMap<String,String>();
        sources.put("fixture.Box","public class Box { public Object meta,base,real,out,handler,delegate,hovered,pointed,lower,cover,overlay; "
                +"public int offset; public boolean hasInputFluidSlot=true,hasOutputFluidSlot=true,phantom; public java.util.Map syncHandlers,syncedWidgets;"
                +"public Object getMetaTileEntity(){return meta;} public Object getBaseMetaTileEntity(){return base;}"
                +"public Object getFluidTank(){return real;} public Object getFluidOutputTank(){return out;}"
                +"public Object getFluidTank(int i){return delegate;} public int getTanks(){return 1;}"
                +"public Object getSyncHandler(){return handler;} public boolean isPhantom(){return phantom;}"
                +"public Object getScreen(){return this;} public Object getContext(){return this;} public Object getMainWindow(){return this;}"
                +"public Object getPanelManager(){return this;} public Object getMainPSM(){return this;} public Object getSyncManager(){return this;}"
                +"public Object getMainPanel(){return this;} public Iterable getChildren(){return pointed==null?java.util.Collections.emptyList():java.util.Collections.singletonList(pointed);}"
                +"public boolean canFillSlot(){return true;} public Object getFluid(){return null;} public int getCapacity(){return 1000;}"
                +"public Object getTopMostPanel(){return overlay==null?this:overlay;} public Object getTopHovering(){return hovered;} "
                +"public Object getCursor(){return this;} public Object getHovered(){return hovered;}"
                +"public boolean isEnabled(){return true;} public boolean canHover(){return true;} public boolean isValid(){return true;} public float getScale(){return 1;}"
                +"public int getLayer(){return 0;} public Object getElement(){return this;}"
                +"public Iterable getOpenPanels(){return getOpenWindows();} public boolean disablePanelsBelow(){return false;}"
                +"public Iterable getHovering(){return getAllHovered();} public Iterable getAllHovered(){return java.util.Collections.singletonList(hovered==null?this:hovered);}"
                +"public Iterable getOpenWindows(){return lower==null?java.util.Collections.singletonList(this):java.util.Arrays.asList(this,lower);}}");
        String pos=OLD+"api.math.Pos2d",parent=OLD+"api.widget.IWidgetParent",stack=MODERN+"api.layout.IViewportStack",
                viewport=MODERN+"api.layout.IViewport",area=MODERN+"widget.sizer.Area",list=MODERN+"utils.ObjectList",hits=MODERN+"utils.HoveredWidgetList";
        sources.put(pos,"public class Pos2d {public final int x,y; public Pos2d(int x,int y){this.x=x;this.y=y;}}");
        sources.put(parent,"public interface IWidgetParent {static boolean forEachByLayer(IWidgetParent window,java.util.function.Function visit){"
                +"fixture.Box b=(fixture.Box)window;if(b.cover!=null)visit.apply(b.cover);if(b.pointed!=null)visit.apply(b.pointed);return false;}}");
        sources.put(OLD+"api.widget.Widget","public class Widget extends fixture.Box {public java.awt.Rectangle getRenderAbsoluteRectangle(){return new java.awt.Rectangle(12+offset,22,16,16);} public boolean isUnderMouse("+pos+" p){return p.x==14&&p.y==25;}}");
        sources.put(stack,"public interface IViewportStack {}");sources.put(viewport,"public interface IViewport {}");
        sources.put(area,"public class Area extends java.awt.Rectangle {public Area(int offset){super(12+offset,22,16,16);}}");
        sources.put(list,"public class ObjectList extends java.util.ArrayList {public static ObjectList create(){return new ObjectList();}}");
        sources.put(hits,"public class HoveredWidgetList {public ObjectList list; public HoveredWidgetList(ObjectList list){this.list=list;}}");
        sources.put(MODERN+"screen.viewport.GuiViewportStack","public class GuiViewportStack implements "+stack+" {public void pushViewport("
                +viewport+" v,"+area+" a){} public void popViewport("+viewport+" v){}}");
        for(String name:new String[]{"gregtech.api.metatileentity.implementations.MTEHatchOutput","gregtech.api.metatileentity.BaseMetaTileEntity","gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe",
                OLD+"common.internal.wrapper.ModularGui",OLD+"common.internal.wrapper.ModularUIContainer",OLD+"common.widget.FluidSlotWidget",
                OLD+"api.fluids.FluidTanksHandler",OLD+"api.fluids.FluidTankLongDelegate",MODERN+"screen.GuiContainerWrapper",
                MODERN+"screen.ModularContainer",MODERN+"value.sync.FluidSlotSyncHandler",MODERN+"widgets.slot.FluidSlot"}){
            String simple=name.substring(name.lastIndexOf('.')+1);
            String tank=simple.equals("FluidSlotWidget")?"public int tank;":simple.equals("FluidTankLongDelegate")?"public Object tank;":"";
            String base="fixture.Box";
            if(simple.equals("FluidSlotWidget")){base=OLD+"api.widget.Widget";}
            if(simple.equals("ModularGui")){base+=" implements "+parent;}
            if(simple.equals("FluidSlot")){tank+="public "+area+" getArea(){return new "+area+"(offset);}";}
            if(simple.equals("GuiContainerWrapper")){
                base+=" implements "+viewport;
                tank+="public "+area+" getScreenArea(){return null;} public "+area+" getArea(){return null;}"
                        +"public void transform("+stack+" s){} public void transformChildren("+stack+" s){}"
                        +"public void getSelfAt("+stack+" s,"+hits+" h,int x,int y){}"
                        +"public void getWidgetsAt("+stack+" s,"+hits+" h,int x,int y){if(x==14&&y==25){if(cover!=null)h.list.add(cover);if(pointed!=null)h.list.add(pointed);}}";
            }
            sources.put(name,"public class "+simple+" extends "+base+" {"+tank+"}");
        }
        List<String> options=new ArrayList<String>();Collections.addAll(options,"--release","8","-proc:none","-d",root.toString());
        for(Map.Entry<String,String> entry:sources.entrySet()){
            String name=entry.getKey();Path file=root.resolve(name.replace('.','/')+".java");Files.createDirectories(file.getParent());
            Files.write(file,("package "+name.substring(0,name.lastIndexOf('.'))+"; "+entry.getValue()).getBytes(StandardCharsets.UTF_8));options.add(file.toString());
        }
        ByteArrayOutputStream errors=new ByteArrayOutputStream();
        if(ToolProvider.getSystemJavaCompiler().run(null,errors,errors,options.toArray(new String[options.size()]))!=0){
            throw new AssertionError(new String(errors.toByteArray(),StandardCharsets.UTF_8));
        }
        return new URLClassLoader(new URL[]{root.toUri().toURL()},null);
    }
}
