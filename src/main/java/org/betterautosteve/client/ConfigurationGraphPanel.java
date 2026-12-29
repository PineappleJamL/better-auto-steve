package org.betterautosteve.client;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 关系图只消费冻结展示数据；不持有session、文件Future或游戏库存。 */
final class ConfigurationGraphPanel {
    static final int MAX_DETAIL_LINES=1040;
    // 资源与位置各有移除控件，再留出固定操作位。
    private static final int MAX_DETAIL_CONTROLS=144;
    private static final int RECOVERY_WIDTH=96;
    private static final List<LogisticsConfigurationGraph.Kind> ADD_KINDS=Collections.unmodifiableList(Arrays.asList(
            LogisticsConfigurationGraph.Kind.STORAGE,LogisticsConfigurationGraph.Kind.CRAFTING,
            LogisticsConfigurationGraph.Kind.ITEM_INPUT,LogisticsConfigurationGraph.Kind.ITEM_OUTPUT,
            LogisticsConfigurationGraph.Kind.FLUID_INPUT,LogisticsConfigurationGraph.Kind.FLUID_OUTPUT,
            LogisticsConfigurationGraph.Kind.SET_CIRCUIT,LogisticsConfigurationGraph.Kind.COLLECT_OUTPUT));
    private static final List<LogisticsConfigurationGraph.Kind> SERIAL_ADD_KINDS=Collections.unmodifiableList(Arrays.asList(
            LogisticsConfigurationGraph.Kind.ITEM_INPUT,LogisticsConfigurationGraph.Kind.ITEM_OUTPUT,
            LogisticsConfigurationGraph.Kind.FLUID_INPUT,LogisticsConfigurationGraph.Kind.FLUID_OUTPUT,
            LogisticsConfigurationGraph.Kind.SET_CIRCUIT,LogisticsConfigurationGraph.Kind.COLLECT_OUTPUT,
            LogisticsConfigurationGraph.Kind.CRAFT,LogisticsConfigurationGraph.Kind.BIND_CATALYST));
    private static List<LogisticsConfigurationGraph.Kind> addKinds(ConfigurationGraphLayout layout){return layout.serial?SERIAL_ADD_KINDS:ADD_KINDS;}
    static final class Control {
        final int id;final String label,resourceIdentity;final boolean enabled;
        final Object stack;
        final boolean field,footer,route;
        private final String reason;
        final int lineAnchor;
        Control(int id,String value,boolean enabled,boolean field){
            this(id,value,enabled,null,null,field,false,false,-1);
        }
        static Control footer(int id,String label,boolean enabled){return new Control(id,label,enabled,null,null,false,true,false,-1);}
        static Control route(int id,String label,boolean enabled){return new Control(id,label,enabled,null,null,false,false,true,-1);}
        /** 行内控件和说明行共用滚动位置。 */
        Control onLine(int index){
            if(index<0||index>=MAX_DETAIL_LINES){throw new IllegalArgumentException("详情字段锚点越界");}
            return new Control(id,label,enabled,resourceIdentity,stack,field,footer,route,index,reason);
        }
        Control disabledReason(String value){
            return enabled?this:new Control(id,label,false,resourceIdentity,stack,field,footer,route,lineAnchor,value);
        }
        String disabledReason(View view){
            if(enabled){return "";}
            if(reason!=null&&!reason.isEmpty()){return reason;}
            if(footer&&primaryFooter(this)&&!view.footerStatus.isEmpty()){return view.footerStatus;}
            return "正在读取或保存配置，请稍候";
        }
        Control(int id,String label,boolean enabled){this(id,label,enabled,null);}
        Control(int id,String label,boolean enabled,String resourceIdentity){
            this(id,label,enabled,resourceIdentity,null);
        }
        Control(int id,String label,boolean enabled,String resourceIdentity,Object stack){
            this(id,label,enabled,resourceIdentity,stack,false,false,false,-1);
        }
        private Control(int id,String label,boolean enabled,String resourceIdentity,Object stack,boolean field,boolean footer,boolean route,int lineAnchor){
            this(id,label,enabled,resourceIdentity,stack,field,footer,route,lineAnchor,"");
        }
        private Control(int id,String label,boolean enabled,String resourceIdentity,Object stack,boolean field,boolean footer,boolean route,int lineAnchor,String reason){
            this.reason=reason;
            this.id=id;this.label=label;this.enabled=enabled;this.resourceIdentity=resourceIdentity;this.stack=stack;
            this.field=field;this.footer=footer;this.route=route;this.lineAnchor=lineAnchor;
        }
    }
    static final class NodeVisual {
        final String displayName,summary;
        final Object blockStack;
        NodeVisual(String displayName,Object blockStack){
            this(displayName,blockStack,"");
        }
        NodeVisual(String displayName,Object blockStack,String summary){
            this.displayName=displayName;this.summary=summary;
            this.blockStack=blockStack;
        }
    }
    interface Icon {void draw(String identity,int x,int y)throws ReflectiveOperationException;}
    interface NativeIcon {void draw(Object stack,int x,int y)throws ReflectiveOperationException;}
    static final class View {
        final List<String> lines;final List<Control> controls;
        final List<String> grid;
        final int scroll,linesHeight;
        final boolean detail;
        final Map<String,NodeVisual> nodes;
        final Map<Integer,String> lineIcons;
        final String context,footerStatus;
        private final Map<Integer,List<Control>> inlineControls=new LinkedHashMap<>();
        private final int[] lineOffsets;
        View(List<String> lines,List<Control> controls,List<String> grid){
            this(lines,controls,grid,0);
        }
        View(List<String> lines,List<Control> controls,List<String> grid,int scroll){
            this(lines,controls,grid,scroll,false);
        }
        View(List<String> lines,List<Control> controls,List<String> grid,int scroll,boolean detail){
            this(lines,controls,grid,scroll,detail,Collections.emptyMap(),Collections.emptyMap());
        }
        View(List<String> lines,List<Control> controls,List<String> grid,int scroll,boolean detail,
                Map<String,NodeVisual> nodes,Map<Integer,String> lineIcons){
            this(lines,controls,grid,scroll,detail,nodes,lineIcons,"");
        }
        View(List<String> lines,List<Control> controls,List<String> grid,int scroll,boolean detail,
                Map<String,NodeVisual> nodes,Map<Integer,String> lineIcons,String context){
            this(lines,controls,grid,scroll,detail,nodes,lineIcons,context,"");
        }
        View(List<String> lines,List<Control> controls,List<String> grid,int scroll,boolean detail,
                Map<String,NodeVisual> nodes,Map<Integer,String> lineIcons,String context,String footerStatus){
            if(lines==null||controls==null||lines.size()>MAX_DETAIL_LINES||controls.size()>MAX_DETAIL_CONTROLS||grid!=null&&grid.size()!=9||scroll<0){throw new IllegalArgumentException("关系图详情超出有界展示范围");}
            this.lines=Collections.unmodifiableList(new ArrayList<String>(lines));
            this.controls=Collections.unmodifiableList(new ArrayList<Control>(controls));
            this.grid=grid==null?null:Collections.unmodifiableList(new ArrayList<String>(grid));
            this.scroll=scroll;
            this.detail=detail;
            this.nodes=Collections.unmodifiableMap(new LinkedHashMap<String,NodeVisual>(nodes));
            this.lineIcons=Collections.unmodifiableMap(new LinkedHashMap<Integer,String>(lineIcons));
            this.context=context;this.footerStatus=footerStatus;
            for(Control control:this.controls){
                if(control.lineAnchor>=this.lines.size()){throw new IllegalArgumentException("控件缺少对应的详情行");}
                if(control.lineAnchor>=0){inlineControls.computeIfAbsent(control.lineAnchor,key->new ArrayList<>()).add(control);}
            }
            lineOffsets=new int[this.lines.size()];
            int height=0;
            for(int index=0;index<this.lines.size();index++){
                lineOffsets[index]=height;
                height+=lineHeight(this,index);
            }
            this.linesHeight=height;
        }
    }
    private final ConfigurationClient.NativeUi ui;
    private List<String> recipeTooltipSource,recipeTooltipWrapped=Collections.emptyList();
    private int recipeTooltipWidth,recipeTooltipLimit;
    private final Method rectangle,translate,hover,itemTooltip,scissor,enableScissor,disableDepth;
    private SerialLayoutSlotPicker.Textures slotTextures;
    ConfigurationGraphPanel(ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
        this.ui=ui;
        Class<?> rasterizer=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMRasterizer");
        scissor=rasterizer.getMethod("glScissor",int.class,int.class,int.class,int.class);
        enableScissor=rasterizer.getMethod("enableScissorTest");
        disableDepth=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMDepthStencilAlpha").getMethod("disableDepthTest");
        rectangle=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),
                new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
        translate=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMMatrices").getMethod("glTranslated",double.class,double.class,double.class);
        Method found=null;for(String name:new String[]{"drawHoveringText","func_146283_a"}){
            try{found=ui.screenType.getDeclaredMethod(name,List.class,int.class,int.class);found.setAccessible(true);break;}
            catch(NoSuchMethodException absent){/* 匹配本地发行映射。 */}
        }
        if(found==null){throw new NoSuchMethodException("GuiScreen.drawHoveringText");}hover=found;
        Class<?> stack=Class.forName("net.minecraft.item.ItemStack");
        Method tooltip=null;
        for(String name:new String[]{"renderToolTip","func_146285_a"}){
            try{tooltip=ui.screenType.getDeclaredMethod(name,stack,int.class,int.class);tooltip.setAccessible(true);break;}
            catch(NoSuchMethodException absent){/* 匹配本地发行映射。 */}
        }
        if(tooltip==null){throw new NoSuchMethodException("GuiScreen.renderToolTip");}itemTooltip=tooltip;
    }
    static boolean showsGraph(ConfigurationGraphLayout layout,View view){return !layout.compact||!view.detail;}
    static boolean showsDetail(ConfigurationGraphLayout layout,View view){return !layout.compact||view.detail;}
    private static int lineHeight(View view,int index){
        return view.inlineControls.containsKey(index)?24:view.lineIcons.containsKey(index)?20:12;
    }
    private static int inlineWidth(Control control){
        return control.field?84:Math.min(84,Math.max(40,control.label.length()*9+14));
    }
    private static int inlineRegion(List<Control> controls){
        if(controls==null){return 0;}
        int width=0;for(Control control:controls){width+=inlineWidth(control)+4;}
        return width;
    }
    private static int recoverySpace(View view,int start){
        int width=0;
        for(int i=start;i<view.controls.size();i++){if(view.controls.get(i).route){width+=RECOVERY_WIDTH+4;}}
        return width;
    }
    static ConfigurationGraphLayout.Rect controlRect(ConfigurationGraphLayout layout,View view,int index){
        Control control=view.controls.get(index);
        if(control.route){
            ConfigurationGraphLayout.Rect footer=layout.routeFooterRect;
            return new ConfigurationGraphLayout.Rect(footer.x+footer.width-4-recoverySpace(view,index),
                    footer.y,RECOVERY_WIDTH,footer.height);
        }
        if(control.footer){
            int position=0;for(int i=0;i<index;i++){if(view.controls.get(i).footer){position++;}}
            int count=0;for(Control item:view.controls){if(item.footer){count++;}}
            int columns=layout.detailRect.width>=224?Math.min(2,count):1;
            double[] widths=footerWidths(view,columns,layout.detailRect.width-16);
            double total=0;for(double item:widths){total+=item;}total+=Math.max(0,widths.length-1)*4;
            double width=widths[position%columns];
            double top=layout.detailRect.y+layout.detailRect.height-footerHeight(layout,view)+4;
            double left=layout.detailRect.x+layout.detailRect.width-8-total;
            for(int item=0;item<position%columns;item++){left+=widths[item]+4;}
            return new ConfigurationGraphLayout.Rect(left,top+(position/columns)*22,width,20);
        }
        int scale=layout.uiScale;
        if(control.lineAnchor>=0){
            int anchor=control.lineAnchor;
            List<Control> group=view.inlineControls.get(anchor);
            double x=layout.detailRect.x+layout.detailRect.width-(4+inlineRegion(group))*scale;
            for(Control member:group){
                if(member==control){break;}
                x+=(inlineWidth(member)+4)*scale;
            }
            return new ConfigurationGraphLayout.Rect(x,layout.detailRect.y+(12+view.lineOffsets[anchor]-view.scroll)*scale,
                    inlineWidth(control)*scale,20*scale);
        }
        int normalIndex=0;for(int i=0;i<index;i++){
            Control other=view.controls.get(i);if(!other.footer&&!other.route&&other.lineAnchor<0){normalIndex++;}
        }
        double top=layout.detailRect.y+(12+view.linesHeight+(view.grid==null?0:60)-view.scroll)*scale;
        return new ConfigurationGraphLayout.Rect(layout.detailRect.x+8*scale,top+normalIndex*22*scale,layout.detailRect.width-16*scale,20*scale);
    }
    static ConfigurationGraphLayout.Rect routeNoticeRect(ConfigurationGraphLayout layout,View view){
        ConfigurationGraphLayout.Rect footer=layout.routeFooterRect;
        int recovery=showsGraph(layout,view)?recoverySpace(view,0):0;
        return new ConfigurationGraphLayout.Rect(footer.x+8,footer.y,Math.max(0,footer.width-16-recovery),footer.height);
    }
    private static double[] footerWidths(View view,int columns,double available){
        double[] widths=new double[columns];
        if(columns==1){widths[0]=Math.min(148,Math.max(0,available));return widths;}
        for(Control control:view.controls){if(!control.footer){continue;}
            if(primaryFooter(control)){widths[1]=Math.max(widths[1],84);}
            else{widths[0]=Math.max(widths[0],64);}
        }
        return widths;
    }
    private static boolean primaryFooter(Control control){
        return control.label.contains("保存")||control.label.contains("确认");
    }
    private static int footerHeight(ConfigurationGraphLayout layout,View view){
        int count=0;for(Control control:view.controls){if(control.footer){count++;}}
        int columns=layout.detailRect.width>=224?2:1;
        return count==0?0:8+((count+columns-1)/columns)*22;
    }
    private static ConfigurationGraphLayout.Rect detailContent(ConfigurationGraphLayout layout,View view){
        return new ConfigurationGraphLayout.Rect(layout.detailRect.x,layout.detailRect.y,layout.detailRect.width,
                Math.max(0,layout.detailRect.height-footerHeight(layout,view)));
    }
    static int scrollMax(ConfigurationGraphLayout layout,View view){
        int count=0;
        for(Control control:view.controls){
            if(!control.footer&&!control.route&&control.lineAnchor<0){count++;}
        }
        return Math.max(0,16+view.linesHeight+(view.grid==null?0:60)+count*22-(int)(detailContent(layout,view).height/layout.uiScale));
    }
    static ConfigurationGraphLayout.Rect detailScrollTrack(ConfigurationGraphLayout layout,View view){
        if(scrollMax(layout,view)==0){return new ConfigurationGraphLayout.Rect(0,0,0,0);}
        ConfigurationGraphLayout.Rect content=detailContent(layout,view);
        return new ConfigurationGraphLayout.Rect(layout.detailRect.x+layout.detailRect.width-7*layout.uiScale,
                content.y+3*layout.uiScale,5*layout.uiScale,Math.max(0,content.height-6*layout.uiScale));
    }
    static ConfigurationGraphLayout.Rect detailScrollThumb(ConfigurationGraphLayout layout,View view){
        ConfigurationGraphLayout.Rect track=detailScrollTrack(layout,view);
        if(track.height<=0){return track;}
        double contentHeight=detailContent(layout,view).height,maximum=scrollMax(layout,view)*layout.uiScale;
        double height=Math.max(10*layout.uiScale,track.height*contentHeight/(contentHeight+maximum));
        double travel=Math.max(0,track.height-height),ratio=maximum<=0?0:Math.min(1,(view.scroll*layout.uiScale)/maximum);
        return new ConfigurationGraphLayout.Rect(track.x,track.y+travel*ratio,track.width,height);
    }
    static int detailScrollAt(ConfigurationGraphLayout layout,View view,double mouseY,double grabOffset){
        int maximum=scrollMax(layout,view);if(maximum==0){return 0;}
        ConfigurationGraphLayout.Rect track=detailScrollTrack(layout,view),thumb=detailScrollThumb(layout,view);
        double travel=track.height-thumb.height;if(travel<=0){return 0;}
        double top=Math.max(track.y,Math.min(track.y+travel,mouseY-grabOffset));
        return (int)Math.round(maximum*(top-track.y)/travel);
    }
    static int inlineActionAt(ConfigurationGraphLayout layout,View view,double x,double y){
        if(!layout.available||!showsDetail(layout,view)){return -1;}
        ConfigurationGraphLayout.Rect content=detailContent(layout,view);
        int scale=layout.uiScale;
        for(int i=0;i<view.controls.size();i++){
            Control control=view.controls.get(i);
            if(!control.enabled||control.lineAnchor<0||view.inlineControls.get(control.lineAnchor).size()!=1){continue;}
            ConfigurationGraphLayout.Rect button=controlRect(layout,view,i);
            if(!detailControlVisible(layout,content,control,button)){continue;}
            if(new ConfigurationGraphLayout.Rect(layout.detailRect.x+8*scale,button.y-2*scale,
                    layout.detailRect.width-16*scale,24*scale).contains(x,y)){return control.id;}
        }
        return -1;
    }
    static int controlAt(ConfigurationGraphLayout layout,View view,double x,double y){
        if(!layout.available){return -1;}
        if(showsGraph(layout,view)&&layout.routeFooterRect.contains(x,y)){
            for(int i=0;i<view.controls.size();i++){
                Control control=view.controls.get(i);if(!control.route){continue;}
                if(controlRect(layout,view,i).contains(x,y)){return control.enabled?control.id:-1;}
            }
            return -1;
        }
        if(!showsDetail(layout,view)||!layout.detailRect.contains(x,y)){return -1;}
        ConfigurationGraphLayout.Rect content=detailContent(layout,view);
        for(int i=0;i<view.controls.size();i++){
            ConfigurationGraphLayout.Rect rect=controlRect(layout,view,i);
            Control control=view.controls.get(i);
            if(control.route){continue;}
            if(rect.contains(x,y)&&detailControlVisible(layout,content,control,rect)){return control.enabled?control.id:-1;}
        }
        return -1;
    }
    private static boolean detailControlVisible(ConfigurationGraphLayout layout,ConfigurationGraphLayout.Rect content,
            Control control,ConfigurationGraphLayout.Rect rect){
        if(control.footer){return layout.detailRect.encloses(rect);}
        if(!content.encloses(rect)){return false;}
        if(control.lineAnchor<0){return true;}
        // 滚动裁边时整行一起出现，避免只露出无法辨认目标的移除按钮。
        int inset=2*layout.uiScale;
        return rect.y>=content.y+inset&&rect.y+rect.height+inset<=content.y+content.height;
    }
    void draw(Object screen,LogisticsConfigurationGraph graph,ConfigurationGraphLayout layout,String selected,View view,
            String notice,boolean adding,String moving,int mouseX,int mouseY,Icon icon,NativeIcon nativeIcon)throws ReflectiveOperationException {
        ui.background.invoke(screen);ui.push.invoke(null,0x46101);
        try{
            int scale=layout.uiScale;
            boolean graphShown=showsGraph(layout,view);
            boolean detailShown=showsDetail(layout,view);
            container(layout.panelRect);
            String hoveredLine=null;
            double titleX=layout.serial?layout.returnRect.x+layout.returnRect.width+14:layout.addRect.x+(graphShown?74*scale:0);
            double titleY=layout.serial?layout.returnRect.y+5:layout.addRect.y+5*scale;
            if(layout.serial){fill(new ConfigurationGraphLayout.Rect(titleX-7,titleY,3,10),MonitorStyle.BLUE);}
            text("史蒂夫手动合成配置",titleX,titleY,(layout.detailRect.x+layout.detailRect.width)-titleX,scale,MonitorStyle.BLUE);
            if(layout.serial){
                button(layout.returnRect,view.detail?"返回路线":"返回配方列表",true,mouseX,mouseY,scale);
                bevel(layout.routeTargetRect,MonitorStyle.BUTTON,true);
                text(view.detail?"路线配置 · 当前步骤":"路线配置",layout.routeTargetRect.x+8,layout.routeTargetRect.y+5,
                        layout.routeTargetRect.width-16,scale,MonitorStyle.BLUE);
                if(!view.context.isEmpty()){
                    double contextX=layout.routeTargetRect.x+100;
                    double contextWidth=Math.max(0,layout.routeTargetRect.x+layout.routeTargetRect.width-contextX-8);
                    text(SerialRouteStatus.fitTarget(view.context,(int)contextWidth,ui::textWidth),
                            contextX,layout.routeTargetRect.y+5,contextWidth,scale);
                }
                if(layout.routeFooterRect.height>0){bevel(layout.routeFooterRect,MonitorStyle.BUTTON,true);}
            }
            if(!layout.available){
                if(!layout.serial){button(layout.returnRect,"返回合成树",true,mouseX,mouseY,scale);}
                text("窗口过小，请调整界面尺寸；未保存编辑保留",layout.graphRect.x,layout.panelRect.y+(layout.serial?61:47),
                        Math.max(0,layout.panelRect.width-10),scale);return;
            }
            if(graphShown){
                hoveredLine=drawGraph(graph,layout,moving==null?selected:moving,view,mouseX,mouseY,icon,nativeIcon);
                int drop=moving==null?-1:layout.dropColumn(moving,mouseX,mouseY);
                if(drop>=0){
                    ConfigurationGraphLayout.Rect target=layout.nodeRect(graph.nodes.get(drop));
                    double left=Math.max(target.x,layout.graphRect.x);
                    double right=Math.min(target.x+target.width,layout.graphRect.x+layout.graphRect.width);
                    double bottom=Math.min(target.y+target.height+4,layout.graphRect.y+layout.graphRect.height);
                    if(layout.visible(graph.nodes.get(drop))&&left<right&&bottom-2>=layout.graphRect.y){
                        fill(new ConfigurationGraphLayout.Rect(left,bottom-2,right-left,2),0xFFA8B5EA);
                    }
                }
                dropdown(layout.addRect,layout.serial?"新增步骤":"新增",mouseX,mouseY);
                if(layout.serial){
                    dropdown(layout.receiverRect,"添加仓储",mouseX,mouseY);
                    text(layout.routeOverflows()?"步骤 · 滚轮浏览":"步骤",layout.graphRect.x+4,layout.addRect.y+6,
                            layout.addRect.x-layout.graphRect.x-8,1,MonitorStyle.MUTED);
                    for(int i=0;layout.routeFooterRect.height>0&&i<view.controls.size();i++){
                        Control control=view.controls.get(i);if(!control.route){continue;}
                        ConfigurationGraphLayout.Rect rect=controlRect(layout,view,i);
                        button(rect,control.label,control.enabled,mouseX,mouseY,scale);
                        if(!control.enabled&&rect.contains(mouseX,mouseY)){hoveredLine=control.disabledReason(view);}
                    }
                }
            }
            if(detailShown){
                String detailHint=drawDetail(layout,view,mouseX,mouseY,icon,nativeIcon);
                if(detailHint!=null){hoveredLine=detailHint;}
            }
            if(!layout.serial){button(layout.returnRect,graphShown?"返回合成树":"返回配置图",true,mouseX,mouseY,scale);}
            double noticeX=layout.returnRect.x+layout.returnRect.width+8*scale;
            ConfigurationGraphLayout.Rect message=layout.serial?routeNoticeRect(layout,view):
                    new ConfigurationGraphLayout.Rect(noticeX,layout.returnRect.y,
                            layout.detailRect.x+layout.detailRect.width-noticeX,layout.returnRect.height);
            if(message.height>0&&!notice.isEmpty()){
                String label=layout.serial?SerialRouteStatus.fitTarget(notice,(int)message.width,ui::textWidth):notice;
                text(label,message.x,message.y+5*scale,message.width,scale);
            }
            if(adding&&graphShown){
                // NEI 的物品图标写入深度缓冲，弹出菜单按绘制顺序盖在图标上。
                disableDepth.invoke(null);
                container(popup(layout));
                List<LogisticsConfigurationGraph.Kind> kinds=addKinds(layout);
                for(int i=0;i<kinds.size();i++){
                    ConfigurationGraphLayout.Rect choice=addChoice(layout,i);
                    drawAddChoice(choice,kinds.get(i),mouseX,mouseY,scale);
                }
            }else if(hoveredLine!=null){
                // 悬停只展开当前行，避免材料列表盖住整个小窗口。
                drawRecipeTreeTooltip(screen,Collections.singletonList(hoveredLine),mouseX,mouseY);
            }else if(!notice.isEmpty()&&message.contains(mouseX,mouseY)){
                drawRecipeTreeTooltip(screen,Collections.singletonList(notice),mouseX,mouseY);
            }
        }finally{ui.pop.invoke(null);}
    }
    private String drawGraph(LogisticsConfigurationGraph graph,ConfigurationGraphLayout layout,String selected,View view,
            int mouseX,int mouseY,Icon resourceIcon,NativeIcon nativeIcon)throws ReflectiveOperationException {
        bevel(layout.graphRect,layout.serial?MonitorStyle.SLOT:MonitorStyle.DARK,true);
        int[] clip=ConfigurationGraphLayout.scissorBox(layout.graphRect,ui.scaleFactor(),
                ui.displayWidth.getInt(ui.minecraft),ui.displayHeight.getInt(ui.minecraft));
        // 同时裁剪卡片、字体和原生物品图标，退出画布后恢复原渲染状态。
        ui.push.invoke(null,0x80000);
        try{
            scissor.invoke(null,clip[0],clip[1],clip[2],clip[3]);
            enableScissor.invoke(null);
            if(layout.serial){return drawRouteContents(graph,layout,selected,view,mouseX,mouseY,resourceIcon,nativeIcon);}
            drawGraphContents(graph,layout,selected,view,mouseX,mouseY,resourceIcon,nativeIcon);
            return null;
        }finally{ui.pop.invoke(null);}
    }
    private void drawGraphContents(LogisticsConfigurationGraph graph,ConfigurationGraphLayout layout,String selected,View view,
            int mouseX,int mouseY,Icon resourceIcon,NativeIcon nativeIcon)throws ReflectiveOperationException {
        boolean serial=!graph.nodes.isEmpty()&&graph.nodes.get(graph.nodes.size()-1).kind.operation();
        double zoom=layout.uiScale*layout.zoom();
        disableDepth.invoke(null);
        for(ConfigurationGraphLayout.Segment segment:layout.visibleEdgeSegments()){
            double x=Math.min(segment.x1,segment.x2),y=Math.min(segment.y1,segment.y2);
            fill(new ConfigurationGraphLayout.Rect(x,y,Math.max(1,Math.abs(segment.x2-segment.x1)),Math.max(1,Math.abs(segment.y2-segment.y1))),0xFF51993C);
        }
        for(ConfigurationGraphLayout.Arrow tip:layout.visibleEdgeArrows()){arrow(tip,zoom,false);}
        for(LogisticsConfigurationGraph.Node node:graph.nodes){
            if(!layout.visible(node)){continue;}
            ConfigurationGraphLayout.Rect rect=layout.nodeRect(node);
            disableDepth.invoke(null);
            card(rect,node.id.equals(selected),layout.graphRect.contains(mouseX,mouseY)&&rect.contains(mouseX,mouseY));
            NodeVisual visual=view.nodes.get(node.id);
            ConfigurationGraphLayout.Rect icon=layout.iconRect(node);
            achievementSlot(icon,zoom);
            if(node.kind.operation()){
                ConfigurationGraphLayout.Rect resource=layout.resourceRect(node);
                achievementSlot(resource,zoom);
                arrow(layout.operationArrow(node),zoom,true);
                if(node.kind==LogisticsConfigurationGraph.Kind.SET_CIRCUIT){
                    text(node.output,resource.x+2*zoom,resource.y+5*zoom,resource.width-4*zoom,zoom);
                }else if(!node.output.isEmpty()){local(resource.x,resource.y,zoom,()->resourceIcon.draw(node.output,0,0));}
            }
            if(visual!=null&&visual.blockStack!=null){local(icon.x,icon.y,zoom,()->nativeIcon.draw(visual.blockStack,0,0));}
            disableDepth.invoke(null);
            String title=visual==null||visual.displayName==null||visual.displayName.isEmpty()?kind(node.kind):visual.displayName;
            boolean orderWarning=!node.orderWarning.isEmpty();
            text(title,rect.x+8*zoom,rect.y+7*zoom,rect.width-29*zoom,zoom,orderWarning?MonitorStyle.RED:MonitorStyle.INK);
            String type=kind(node.kind);
            if(node.kind.operation()){type="串行 · "+type;}
            else if(serial&&node.kind!=LogisticsConfigurationGraph.Kind.STORAGE){type="旧路线 · "+type;}
            String caption=orderWarning?node.orderWarning:node.missing?(node.kind==LogisticsConfigurationGraph.Kind.SET_CIRCUIT?"待选择功能方块":
                    node.kind==LogisticsConfigurationGraph.Kind.CRAFT?"待配置合成":"待选择容器"):type+(graph.shared(node)?" · 共用":"");
            text(caption,rect.x+8*zoom,rect.y+44*zoom,rect.width-16*zoom,zoom,node.missing||orderWarning?MonitorStyle.RED:MonitorStyle.MUTED);
            drawRemove(layout.deleteRect(node),zoom,mouseX,mouseY);
        }
    }
    /** 串行列表用编号表达执行次序，仓储来源另列且不参与编号。 */
    private String drawRouteContents(LogisticsConfigurationGraph graph,ConfigurationGraphLayout layout,String selected,View view,
            int mouseX,int mouseY,Icon resourceIcon,NativeIcon nativeIcon)throws ReflectiveOperationException {
        if(graph.nodes.isEmpty()){text("暂无步骤；点击「新增步骤」开始配置",layout.graphRect.x+8,layout.graphRect.y+10,layout.graphRect.width-16,1);}
        int count=layout.operationCount;
        String hint=null;
        boolean storageHeading=false;
        for(LogisticsConfigurationGraph.Node node:graph.nodes){
            ConfigurationGraphLayout.Rect rect=layout.nodeRect(node);
            if(!node.kind.operation()&&!storageHeading){
                text("仓储来源／旧配置（不编号）",rect.x,rect.y-14,rect.width,1);storageHeading=true;
            }
            if(!layout.visible(node)){continue;}
            disableDepth.invoke(null);
            boolean hovered=layout.graphRect.contains(mouseX,mouseY)&&rect.contains(mouseX,mouseY);
            card(rect,node.id.equals(selected),hovered);
            int number=layout.operationNumber(node);
            String title=(number>0?number+"  ":"")+kind(node.kind);
            boolean orderWarning=!node.orderWarning.isEmpty();
            text(title,rect.x+8,rect.y+6,rect.width-184,1,orderWarning?MonitorStyle.RED:MonitorStyle.INK);
            NodeVisual visual=view.nodes.get(node.id);
            ConfigurationGraphLayout.Rect resource=layout.resourceRect(node),block=layout.iconRect(node);
            sampleSlot(new ConfigurationGraphLayout.Rect(block.x-1,block.y-1,18,18));
            if(node.kind.operation()&&!node.output.isEmpty()&&node.kind!=LogisticsConfigurationGraph.Kind.SET_CIRCUIT){
                sampleSlot(new ConfigurationGraphLayout.Rect(resource.x-1,resource.y-1,18,18));
                local(resource.x,resource.y,1,()->resourceIcon.draw(node.output,0,0));
            }
            String summary=visual!=null&&!visual.summary.isEmpty()?visual.summary:
                    node.kind==LogisticsConfigurationGraph.Kind.COLLECT_OUTPUT?"按配置资源精确收齐":
                    node.kind==LogisticsConfigurationGraph.Kind.SET_CIRCUIT?"电路编号 "+(node.output.isEmpty()?"未填写":node.output):
                    node.output.isEmpty()?"未选择资源":ConfigurationClient.resourceDisplay(node.output).name;
            double summaryWidth=Math.max(0,rect.width-242);
            text(SerialRouteStatus.fitQuantity(summary,(int)summaryWidth,ui::textWidth),rect.x+54,rect.y+25,summaryWidth,1);
            if(hovered){hint=orderWarning?node.orderWarning:summary;}
            if(visual!=null&&visual.blockStack!=null){local(block.x,block.y,1,()->nativeIcon.draw(visual.blockStack,0,0));}
            text(orderWarning?"顺序异常":node.missing?"待处理":"已配置",rect.x+rect.width-178,rect.y+20,48,1,
                    orderWarning||node.missing?MonitorStyle.RED:MonitorStyle.GREEN);
            disableDepth.invoke(null);
            if(node.kind.operation()){
                int position=number-1;
                ConfigurationGraphLayout.Rect up=layout.moveUpRect(node),down=layout.moveDownRect(node);
                button(up,"↑",position>0,mouseX,mouseY,1);
                button(down,"↓",position>=0&&position+1<count,mouseX,mouseY,1);
                if(hovered&&up.contains(mouseX,mouseY)){hint=position>0?"上移一步":"已是第一步，无法上移";}
                if(hovered&&down.contains(mouseX,mouseY)){hint=position+1<count?"下移一步":"已是最后一步，无法下移";}
            }
            if(hovered&&layout.deleteRect(node).contains(mouseX,mouseY)){hint="删除节点";}
            drawRemove(layout.deleteRect(node),1,mouseX,mouseY);
        }
        return hint;
    }
    private void drawRemove(ConfigurationGraphLayout.Rect remove,double scale,int mx,int my)throws ReflectiveOperationException {
        local(remove.x,remove.y,scale,()->{
            double width=remove.width/scale,height=remove.height/scale;
            bevel(new ConfigurationGraphLayout.Rect(0,0,width,height),remove.contains(mx,my)?MonitorStyle.RED:MonitorStyle.BUTTON,false);
            ui.text("×",Math.max(2,(int)(width/2)-4),Math.max(1,(int)(height/2)-5),10,
                    remove.contains(mx,my)?MonitorStyle.WHITE:MonitorStyle.RED);
        });
    }
    private void card(ConfigurationGraphLayout.Rect rect,boolean selected,boolean hovered)throws ReflectiveOperationException {
        bevel(rect,selected?MonitorStyle.SELECTED:MonitorStyle.buttonColor(true,hovered),false);
        if(selected){fill(new ConfigurationGraphLayout.Rect(rect.x+1,rect.y+1,2,rect.height-2),MonitorStyle.BLUE);}
    }
    private void achievementSlot(ConfigurationGraphLayout.Rect icon,double zoom)throws ReflectiveOperationException {
        local(icon.x,icon.y,zoom,()->sampleSlot(new ConfigurationGraphLayout.Rect(-2,-2,20,20)));
    }
    private void arrow(ConfigurationGraphLayout.Arrow tip,double zoom,boolean shaft)throws ReflectiveOperationException {
        local(tip.x,tip.y,zoom,()->{
            int green=0xFF8DD54C;
            if(shaft){fill(new ConfigurationGraphLayout.Rect(-12,-1,17,3),0xFF51993C);}
            for(int step=0;step<5;step++){
                int x=tip.right?step-1:-step,y=step-4;
                fill(new ConfigurationGraphLayout.Rect(x,y,1,1-2*y),green);
            }
        });
    }
    private String drawDetail(ConfigurationGraphLayout layout,View view,int mouseX,int mouseY,Icon icon,NativeIcon nativeIcon)throws ReflectiveOperationException {
        container(layout.detailRect);
        ConfigurationGraphLayout.Rect track=detailScrollTrack(layout,view);
        if(track.height>0){sampleSlot(track);bevel(detailScrollThumb(layout,view),MonitorStyle.BLUE,false);}
        ConfigurationGraphLayout.Rect content=detailContent(layout,view);
        int scale=layout.uiScale;
        double left=layout.detailRect.x+8*scale,width=layout.detailRect.width-16*scale;
        double y=layout.detailRect.y+(10-view.scroll)*scale;
        String hoveredLine=null;
        for(int i=0;i<view.lines.size();i++){
            if(y>=content.y+content.height){break;}
            String identity=view.lineIcons.get(i);
            int height=lineHeight(view,i);
            double lineWidth=width-inlineRegion(view.inlineControls.get(i))*scale;
            ConfigurationGraphLayout.Rect row=new ConfigurationGraphLayout.Rect(left,y,lineWidth,height*scale);
            if(content.encloses(row)){
                NodeVisual machine=identity==null?null:view.nodes.get(identity);
                if(identity!=null){sampleSlot(new ConfigurationGraphLayout.Rect(left-scale,y,18*scale,18*scale));}
                if(machine!=null&&machine.blockStack!=null){
                    local(left,y+scale,scale,()->nativeIcon.draw(machine.blockStack,0,0));
                }else if(identity!=null&&machine==null){local(left,y+scale,scale,()->icon.draw(identity,0,0));}
                double indent=identity==null?0:20*scale;
                String line=view.lines.get(i);
                text(line,left+indent,y+(height-10)*scale/2.0,lineWidth-indent,scale);
                if(!line.isEmpty()&&row.contains(mouseX,mouseY)){hoveredLine=line;}
            }
            y+=height*scale;
        }
        if(view.grid!=null){
            y=layout.detailRect.y+(10+view.linesHeight-view.scroll)*scale;
            for(int cell=0;cell<9;cell++){
                String identity=view.grid.get(cell);
                double x=left+(cell%3)*18*scale,gy=y+(cell/3)*18*scale;
                ConfigurationGraphLayout.Rect rect=new ConfigurationGraphLayout.Rect(x,gy,18*scale,18*scale);
                if(content.encloses(rect)){
                    sampleSlot(rect);
                    if(identity!=null){local(x+scale,gy+scale,scale,()->icon.draw(identity,0,0));}
                }
            }
        }
        double footerRight=layout.detailRect.x+layout.detailRect.width-8;
        for(int i=0;i<view.controls.size();i++){
            ConfigurationGraphLayout.Rect rect=controlRect(layout,view,i);
            Control control=view.controls.get(i);
            if(control.route){continue;}
            if(detailControlVisible(layout,content,control,rect)){
                int indent=control.resourceIdentity==null&&control.stack==null?0:18*scale;
                if(control.field){
                    bevel(rect,MonitorStyle.DARK,true);
                    text(control.label,rect.x+5*scale,rect.y+6*scale,rect.width-10*scale,scale,MonitorStyle.WHITE);
                }else if(layout.serial&&control.footer&&control.enabled&&primaryFooter(control)){
                    button(rect,control.label,true,mouseX,mouseY,scale,indent,MonitorStyle.BLUE);
                }else{button(rect,control.label,control.enabled,mouseX,mouseY,scale,indent);}
                if(rect.contains(mouseX,mouseY)){
                    if(!control.enabled){hoveredLine=control.disabledReason(view);}
                    else if(ui.textWidth(control.label)*scale>rect.width-8*scale-indent){hoveredLine=control.label;}
                }
                if(control.footer){footerRight=Math.min(footerRight,rect.x-8);}
                if(control.stack!=null){local(rect.x+3*scale,rect.y+2*scale,scale,()->nativeIcon.draw(control.stack,0,0));}
                else if(control.resourceIdentity!=null){local(rect.x+3*scale,rect.y+2*scale,scale,()->icon.draw(control.resourceIdentity,0,0));}
            }
        }
        if(!view.footerStatus.isEmpty()){
            ConfigurationGraphLayout.Rect status=new ConfigurationGraphLayout.Rect(left,content.y+content.height+8,
                    Math.max(0,footerRight-left),16);
            text(view.footerStatus,status.x,status.y+2,status.width,scale);
            if(status.contains(mouseX,mouseY)){hoveredLine=view.footerStatus;}
        }
        return hoveredLine;
    }

    void drawRemoteSlots(ConfigurationGraphLayout graph,SerialLayoutSlotPicker picker,boolean checking,int mx,int my)throws ReflectiveOperationException {
        SerialLayoutSlotPicker.Layout layout=new SerialLayoutSlotPicker.Layout(graph.screenWidth,graph.screenHeight,picker.shape);
        ui.push.invoke(null,0x46101);
        try{
            disableDepth.invoke(null);
            fill(new ConfigurationGraphLayout.Rect(0,0,graph.screenWidth,graph.screenHeight),MonitorStyle.SCRIM);
            if(!layout.available){text("请调小界面尺寸，Esc 返回",8,10,graph.screenWidth-16,1,MonitorStyle.WHITE);return;}
            if(slotTextures==null){slotTextures=new SerialLayoutSlotPicker.Textures(ui);}
            slotTextures.begin();
            int x=layout.x,y=layout.y;
            switch(picker.shape){
                case CHEST:
                    slotTextures.draw("textures/gui/container/generic_54.png",x,y,0,0,176,71,256,256);
                    slotTextures.draw("textures/gui/container/generic_54.png",x,y+71,0,126,176,97,256,256);
                    break;
                case FURNACE:
                    slotTextures.draw("textures/gui/container/furnace.png",x,y,0,0,176,166,256,256);
                    break;
                case ULV_INPUT_BUS:
                    drawInputBus(layout);
                    break;
                default:throw new IllegalStateException("缺少对应纹理");
            }
            drawSlotSelection(picker,layout,mx,my);
            button(layout.cancel,picker.popup==null?"取消选槽":"取消",true,mx,my,1);
            bevel(new ConfigurationGraphLayout.Rect(x,y-19,176,18),MonitorStyle.DARK,true);
            text(checking?"正在核对槽位…":picker.title,x+4,y-14,168,1,MonitorStyle.WHITE);
            text(picker.popup==null?"点选即确认 · 库存未读取":"左键选物品 · 右键解绑",x+7,y+5,162,1);
            if(picker.popup!=null){
                button(layout.confirm,"完成",picker.selected()!=null&&!checking,mx,my,1);
                int hovered=-1;
                for(int i=0;i<picker.shape.count;i++){
                    ConfigurationGraphLayout.Rect rect=layout.slot(picker.shape,i);
                    if(picker.inputs().bound(i)!=null){fill(rect,0x994BBF67);}
                    if(rect.contains(mx,my)){hovered=i;}
                }
                drawInputOverlay(picker.popup,layout.width,layout.height,mx,my,hovered);
                if(picker.popup.target==null&&layout.confirm.contains(mx,my)&&(checking||picker.selected()==null)){
                    hint(checking?"正在核对槽位，请稍候":"请先为至少一个槽位绑定输入物品",mx,my);
                }
            }
            if(picker.popup==null||picker.popup.target==null){
                for(int i=0;i<picker.shape.count;i++){
                    if(picker.endpoint(i)==null&&layout.slot(picker.shape,i).contains(mx,my)){
                        hint("此槽不支持当前方向的绑定，请选择亮起的槽位",mx,my);break;
                    }
                }
            }
        }finally{ui.pop.invoke(null);}
    }
    void drawNativeInputs(NativeContainerConfigurationClient window,SerialInputPopup popup,String notice,int mx,int my)throws ReflectiveOperationException {
        int width=ui.width(window.screen()),height=ui.height(window.screen());
        SerialNativeSlotPicker.Layout bar=SerialNativeSlotPicker.layout(width,height,window.left(),window.top(),window.slots());
        ui.push.invoke(null,0x46101);
        try{
            disableDepth.invoke(null);
            if(!bar.available){text("请调小界面尺寸，Esc 返回",8,10,width-16,1,MonitorStyle.WHITE);return;}
            int hovered=-1;
            for(NativeContainerConfigurationClient.Slot slot:window.slots()){
                if(slot.player||slot.physical<0){continue;}
                ConfigurationGraphLayout.Rect rect=new ConfigurationGraphLayout.Rect(window.left()+slot.x,window.top()+slot.y,16,16);
                if(popup.draft.bound(slot.physical)!=null){fill(rect,0x994BBF67);}
                if(rect.contains(mx,my)){hovered=slot.physical;}
            }
            container(new ConfigurationGraphLayout.Rect(bar.cancel.x,bar.cancel.y,bar.confirm.x+bar.confirm.width-bar.cancel.x,20));
            button(bar.cancel,"取消",true,mx,my,1);
            button(bar.confirm,"完成",popup.first()!=null,mx,my,1);
            text(notice.isEmpty()?"左键选物品 · 右键解绑":notice,bar.title.x,bar.title.y,bar.title.width,1);
            drawInputOverlay(popup,width,height,mx,my,hovered);
            if(popup.target==null&&popup.first()==null&&bar.confirm.contains(mx,my)){
                hint("请先为至少一个槽位绑定输入物品",mx,my);
            }
        }finally{ui.pop.invoke(null);}
    }
    private void drawInputOverlay(SerialInputPopup popup,int width,int height,int mx,int my,int hovered)throws ReflectiveOperationException {
        if(popup.target==null){
            org.betterautosteve.task.SerialRoute.Node binding=popup.draft.bound(hovered);
            if(binding==null){return;}
            String name=ConfigurationClient.itemLabel(binding.identity);
            String count=binding.amount==0?"自动分配":"预览 ×"+binding.amount;
            int labelWidth=Math.min(width-8,ui.textWidth(name)+ui.textWidth(count)+40);
            int x=Math.max(4,Math.min(mx+10,width-labelWidth-4)),y=my>=34?my-30:my+12;
            container(new ConfigurationGraphLayout.Rect(x,y,labelWidth,24));
            popup.icon.draw(binding.identity,x+4,y+4);
            disableDepth.invoke(null);
            text(name,x+24,y+8,labelWidth-ui.textWidth(count)-34,1);
            text(count,x+labelWidth-ui.textWidth(count)-5,y+8,ui.textWidth(count)+1,1);
            return;
        }
        SerialInputPopup.Layout layout=popup.layout(width,height);
        fill(new ConfigurationGraphLayout.Rect(0,0,width,height),MonitorStyle.SCRIM);
        if(!layout.available){text("请调小界面尺寸，Esc 返回",8,10,width-16,1,MonitorStyle.WHITE);return;}
        ConfigurationGraphLayout.Rect panel=layout.panel;
        container(panel);
        String scroll=layout.rows<popup.items.size()?"  滚轮 "+(popup.offset+1)+"–"+(popup.offset+layout.rows)+"/"+popup.items.size():"";
        text("槽 "+popup.target.slot+" · 选择输入物品"+scroll,panel.x+8,panel.y+6,panel.width-16,1);
        for(int i=0;i<layout.rows;i++){
            String item=popup.items.get(popup.offset+i);
            ConfigurationGraphLayout.Rect row=layout.row(i);
            card(row,item.equals(popup.selected),row.contains(mx,my));
            popup.icon.draw(item,(int)row.x+3,(int)row.y+2);
            disableDepth.invoke(null);
            String amount="×"+popup.draft.requirements.get(item);
            int amountWidth=ui.textWidth(amount);
            text(ConfigurationClient.itemLabel(item),row.x+23,row.y+6,row.width-amountWidth-32,1);
            text(amount,row.x+row.width-amountWidth-4,row.y+6,amountWidth+1,1);
        }
        String detail=popup.selected==null?"请选择物品":"配方需求 "+popup.draft.requirements.get(popup.selected)+" 件";
        text(popup.notice.isEmpty()?detail:popup.notice,panel.x+8,panel.y+panel.height-38,panel.width-16,1,
                popup.notice.isEmpty()?MonitorStyle.INK:MonitorStyle.RED);
        button(layout.cancel,"取消",true,mx,my,1);
    }
    private void drawInputBus(SerialLayoutSlotPicker.Layout layout)throws ReflectiveOperationException {
        String base="gregtech:textures/gui/";
        int x=layout.x,y=layout.y;
        slotTextures.draw(base+"background/singleblock_default.png",x,y,0,0,176,166,176,166);
        String slot=base+"slot/item_standard.png";
        slotTextures.draw(slot,x+79,y+34,0,0,18,18,18,18);
        slotTextures.draw(slot,x+133,y+62,0,0,18,18,18,18);
        slotTextures.draw(base+"overlay_slot/int_circuit.png",x+133,y+62,0,0,18,18,18,18);
        slotTextures.draw(base+"picture/gt_logo_standard.png",x+151,y+62,0,0,17,17,17,17);
        for(int index=0;index<36;index++){
            int row=index/9;
            slotTextures.draw(slot,x+7+18*(index%9),y+82+(row==3?58:row*18),0,0,18,18,18,18);
        }
    }
    private void drawSlotSelection(SerialLayoutSlotPicker picker,SerialLayoutSlotPicker.Layout layout,int mx,int my)throws ReflectiveOperationException {
        for(int index=0;index<picker.shape.count;index++){
            ConfigurationGraphLayout.Rect slot=layout.slot(picker.shape,index);
            if(picker.endpoint(index)==null){fill(slot,0x66000000);continue;}
            boolean chosen=picker.popup==null&&picker.selected()!=null&&picker.selected().slot==index;
            if(!chosen&&!slot.contains(mx,my)){continue;}
            int color=chosen?MonitorStyle.BLUE:MonitorStyle.WHITE;
            fill(new ConfigurationGraphLayout.Rect(slot.x,slot.y,slot.width,1),color);
            fill(new ConfigurationGraphLayout.Rect(slot.x,slot.y+slot.height-1,slot.width,1),color);
            fill(new ConfigurationGraphLayout.Rect(slot.x,slot.y,1,slot.height),color);
            fill(new ConfigurationGraphLayout.Rect(slot.x+slot.width-1,slot.y,1,slot.height),color);
        }
    }

    void drawSamples(Object screen,Object tree,ConfigurationGraphLayout graph,SerialItemSamples samples,int mx,int my,
            Icon icon)throws ReflectiveOperationException {
        ConfigurationGraphLayout.Rect area=SerialItemSamples.area(graph);
        SerialItemSamples.Layout layout=new SerialItemSamples.Layout(area,graph.uiScale,samples.backpackOpen());
        double z=layout.unit;
        ui.push.invoke(null,0x46101);
        try{
            disableDepth.invoke(null);
            fill(new ConfigurationGraphLayout.Rect(0,0,graph.screenWidth,graph.screenHeight),MonitorStyle.SCRIM);
            if(!layout.available){
                text("请调小界面尺寸以选择资源，Esc 返回",area.x+8,area.y+12,area.width-16,1,MonitorStyle.WHITE);return;
            }
            fill(layout.rect(-1,-1,layout.width+2,layout.height+2),MonitorStyle.EDGE);
            container(layout.panel());
            fill(layout.rect(8,6,3,10),MonitorStyle.BLUE);
            text(samples.contextTitle(),layout.x+15*z,layout.y+6*z,(layout.width-23)*z,z,MonitorStyle.BLUE);
            boolean selected=samples.selected()!=null;
            button(layout.cancel(),"返回",true,mx,my,(int)z);
            if(samples.multi()){button(layout.confirm(),"完成",samples.count()>0,mx,my,(int)z);}
            ConfigurationGraphLayout.Rect error=layout.error();
            if(!samples.error().isEmpty()){text(samples.error(),error.x,error.y+4*z,error.width,z,MonitorStyle.RED);}
            String help=samples.multi()?"左键多选，再点取消，选好点「完成」":"左键选择后直接进入下一步";
            text(help,layout.x+8*z,layout.y+22*z,(layout.width-16)*z,z,MonitorStyle.MUTED);
            text("搜索",layout.x+8*z,layout.y+41*z,27*z,z);
            ConfigurationGraphLayout.Rect search=layout.search();
            bevel(search,MonitorStyle.DARK,true);
            String query=samples.query();
            text(query.isEmpty()&&!samples.searchFocused()?"名称或配方来源":query+(samples.searchFocused()?"▏":""),
                    search.x+4*z,search.y+4*z,search.width-8*z,z,MonitorStyle.WHITE);
            bevel(layout.preview(),MonitorStyle.BUTTON,true);
            sampleSlot(layout.sample());
            if(selected){local(layout.sample().x+z,layout.sample().y+z,z,()->icon.draw(samples.selected(),0,0));}
            ConfigurationGraphLayout.Rect selectedName=layout.selectedName(),selectedDetail=layout.selectedDetail();
            String selectedLabel=selected?ConfigurationClient.resourceDisplay(samples.selected()).name:"未选资源";
            text(selectedLabel,selectedName.x,selectedName.y,selectedName.width,z);
            text(samples.selectionSource(),selectedDetail.x,selectedDetail.y-13*z,selectedDetail.width,z,MonitorStyle.MUTED);
            text(samples.selectionDescription(),selectedDetail.x,selectedDetail.y,selectedDetail.width,z,MonitorStyle.BLUE);
            if(samples.multi()){text("已选 "+samples.count()+" / 32 种",layout.x+8*z,layout.y+115*z,135*z,z,MonitorStyle.BLUE);}
            String hoveredIdentity=selected&&layout.preview().contains(mx,my)?samples.selected():null;
            String hoveredText=hoveredIdentity==null?null:selectedLabel+" · "+samples.selectionSource()+" · "+samples.selectionDescription();
            boolean fluid=samples.isFluid(samples.selectedCandidate());
            samples.scanCandidates();
            for(int cell=0;cell<SerialItemSamples.VISIBLE_CANDIDATES;cell++){
                SerialRouteGraph.Candidate candidate=samples.candidateAt(cell);
                if(candidate==null){break;}
                ConfigurationGraphLayout.Rect slot=layout.candidate(cell);
                boolean chosen=samples.chosen(candidate),over=slot.contains(mx,my);
                bevel(slot,chosen?MonitorStyle.SELECTED:MonitorStyle.buttonColor(true,over),chosen);
                local(slot.x+3*z,slot.y+4*z,z,()->icon.draw(candidate.identity,0,0));
                text(ConfigurationClient.resourceDisplay(candidate.identity).name,slot.x+22*z,slot.y+3*z,slot.width-25*z,z);
                int available=(int)(slot.width/z)-24;
                String amount=candidate.amount+(samples.isFluid(candidate)?" mB":" 件");
                if(ui.textWidth("×"+amount)<=available){amount="×"+amount;}
                else if(ui.textWidth(amount)>available){amount=amount.replace(" ","");}
                if(ui.textWidth(amount)>available){amount="详情…";}
                text(amount,slot.x+21*z,slot.y+13*z,available*z,z,chosen?MonitorStyle.BLUE:MonitorStyle.MUTED);
                if(over){
                    hoveredIdentity="详情…".equals(amount)?null:candidate.identity;fluid=samples.isFluid(candidate);
                    hoveredText=ConfigurationClient.resourceDisplay(candidate.identity).name+" · "+candidate.description(fluid);
                }
            }
            if(samples.candidateAt(0)==null){
                text(samples.candidateSearchPending()?"正在搜索…":"没有匹配资源",layout.x+8*z,layout.y+60*z,126*z,z);
            }
            if(samples.lastCandidateRow()>0){
                fill(layout.candidateTrack(),MonitorStyle.DARK);
                sampleSlot(samples.candidateThumb(layout));
            }
            if(!samples.draggingCandidateScroll()){
                Object hoveredStack=hoveredIdentity==null?null:samples.tooltipSample(tree,hoveredIdentity,fluid);
                if(samples.multi()&&samples.count()==0&&layout.confirm().contains(mx,my)){hoveredText="请至少选择一种收货资源";}
                // NEI 物品图标会改深度状态，悬停提示作为最后一层只绘制一次。
                disableDepth.invoke(null);
                if(!samples.error().isEmpty()&&error.contains(mx,my)){hover.invoke(screen,Collections.singletonList(samples.error()),mx,my);}
                else if(hoveredStack!=null){itemTooltip.invoke(screen,hoveredStack,mx,my);}
                else if(hoveredText!=null){hover.invoke(screen,Collections.singletonList(hoveredText),mx,my);}
            }
        }finally{ui.pop.invoke(null);}
    }

    static ConfigurationGraphLayout.Rect recipeTreeCanvasRect(ConfigurationGraphLayout layout){
        ConfigurationGraphLayout.Rect frame=layout.panelRect;
        return new ConfigurationGraphLayout.Rect(frame.x+10,frame.y+51,Math.max(0,frame.width-20),Math.max(0,frame.height-72));
    }
    static ConfigurationGraphLayout.Rect recipeTreeSearchRect(ConfigurationGraphLayout layout){
        ConfigurationGraphLayout.Rect frame=layout.panelRect;
        int width=Math.min(140,Math.max(0,((int)frame.width-20)/3));
        return new ConfigurationGraphLayout.Rect(frame.x+frame.width-10-width,frame.y+29,width,14);
    }
    static ConfigurationGraphLayout.Rect recipeTreeReturnRect(ConfigurationGraphLayout layout){return layout.returnRect;}
    static ConfigurationGraphLayout.Rect recipeLinksRect(ConfigurationGraphLayout layout){
        ConfigurationGraphLayout.Rect frame=layout.panelRect;
        return new ConfigurationGraphLayout.Rect(frame.x+Math.max(133,frame.width-101),frame.y+5,96,20);
    }
    /** 原树负责图标、连线和数量，这里只画选择页的固定外框与返回。 */
    void drawRecipeTreeFrame(Object screen,ConfigurationGraphLayout layout,int mx,int my)throws ReflectiveOperationException {
        ui.background.invoke(screen);
        ConfigurationGraphLayout.Rect frame=layout.panelRect;
        container(frame);
        ConfigurationGraphLayout.Rect canvas=recipeTreeCanvasRect(layout);
        bevel(new ConfigurationGraphLayout.Rect(canvas.x-1,canvas.y-1,canvas.width+2,canvas.height+2),MonitorStyle.DARK,true);
        button(recipeTreeReturnRect(layout),"返回合成树",true,mx,my,1);
        ConfigurationGraphLayout.Rect links=recipeLinksRect(layout);
        button(links,"管理任务链接",true,mx,my,1);
        text("选择要配置的配方",frame.x+135,frame.y+10,Math.max(0,links.x-frame.x-138),1,MonitorStyle.BLUE);
        double legendWidth=recipeTreeSearchRect(layout).x-canvas.x-5;
        bevel(new ConfigurationGraphLayout.Rect(frame.x+5,frame.y+27,frame.width-10,18),MonitorStyle.DARK,true);
        text(legendWidth>=220?"\u00a7a绿 已配置  \u00a7c红 缺项或容量不足  \u00a7d紫链 已链接  \u00a76橙 断链":
                "\u00a7a已配  \u00a7c异常  \u00a7d链接  \u00a76断链",canvas.x,frame.y+32,legendWidth,1,MonitorStyle.WHITE);
        text("左键配置 · 右键选择解绑 · 拖动平移 · 滚轮缩放",canvas.x,frame.y+frame.height-12,canvas.width,1);
    }
    void drawRecipeLinksStatus(ConfigurationGraphLayout layout,String message)throws ReflectiveOperationException {
        if(message.isEmpty()){return;}
        ConfigurationGraphLayout.Rect frame=layout.panelRect;
        bevel(new ConfigurationGraphLayout.Rect(frame.x+5,frame.y+frame.height-18,frame.width-10,17),MonitorStyle.DARK,true);
        text(message,frame.x+10,frame.y+frame.height-13,frame.width-20,1,MonitorStyle.WHITE);
    }
    private void hint(String message,int mx,int my)throws ReflectiveOperationException {
        Object screen=ui.screen();
        if(screen!=null){drawRecipeTreeTooltip(screen,Collections.singletonList(message),mx,my);}
    }
    void drawRecipeTreeTooltip(Object screen,List<String> lines,int mx,int my)throws ReflectiveOperationException {
        if(lines.isEmpty()){return;}
        int width=Math.max(1,ui.width(screen)-32),limit=Math.max(1,(ui.height(screen)-32)/10);
        if(!lines.equals(recipeTooltipSource)||recipeTooltipWidth!=width||recipeTooltipLimit!=limit){
            List<String> wrapped=new ArrayList<>();Object font=ui.font.get(ui.minecraft);
            outer:for(String line:lines){
                int offset=0;
                while(offset<line.length()){
                    if(wrapped.size()==limit){wrapped.set(limit-1,"…");break outer;}
                    int end=offset;
                    while(end<line.length()){
                        int next=line.offsetByCodePoints(end,1);
                        if(end>offset&&((Number)ui.widthText.invoke(font,line.substring(offset,next))).intValue()>width){break;}
                        end=next;
                    }
                    wrapped.add(line.substring(offset,end));offset=end;
                }
            }
            recipeTooltipSource=lines;recipeTooltipWidth=width;recipeTooltipLimit=limit;recipeTooltipWrapped=wrapped;
        }
        hover.invoke(screen,recipeTooltipWrapped,mx,my);
    }

    private void sampleSlot(ConfigurationGraphLayout.Rect slot)throws ReflectiveOperationException {
        bevel(slot,MonitorStyle.SLOT,true);
    }
    static ConfigurationGraphLayout.Rect popup(ConfigurationGraphLayout layout){
        int scale=layout.uiScale;
        int rows=(addKinds(layout).size()+1)/2;
        int desired=(12+rows*40)*scale;
        int height=Math.min(desired,(int)layout.graphRect.height);
        double top=layout.graphRect.y+Math.max(0,Math.min(8*scale,layout.graphRect.height-height));
        return new ConfigurationGraphLayout.Rect(layout.graphRect.x+8*scale,top,
                Math.min((layout.serial?460:420)*scale,layout.graphRect.width-16*scale),height);
    }
    static ConfigurationGraphLayout.Rect failureRect(ConfigurationGraphLayout layout){
        int scale=layout.uiScale;
        double left=layout.serial?layout.detailRect.x:layout.graphRect.x;
        double bodyWidth=layout.detailRect.x+layout.detailRect.width-left;
        double width=Math.min(420*scale,bodyWidth-24*scale);
        double height=Math.min(240*scale,layout.detailRect.height-16*scale);
        return new ConfigurationGraphLayout.Rect(left+(bodyWidth-width)/2,
                layout.detailRect.y+(layout.detailRect.height-height)/2,width,height);
    }
    static ConfigurationGraphLayout.Rect failureCloseRect(ConfigurationGraphLayout layout){
        ConfigurationGraphLayout.Rect box=failureRect(layout);int scale=layout.uiScale;
        return new ConfigurationGraphLayout.Rect(box.x+box.width/2-60*scale,box.y+box.height-30*scale,120*scale,20*scale);
    }
    int drawFailure(ConfigurationGraphLayout layout,String title,String reason,int scroll,int mouseX,int mouseY)throws ReflectiveOperationException {
        int scale=layout.uiScale;ConfigurationGraphLayout.Rect box=failureRect(layout);
        fill(new ConfigurationGraphLayout.Rect(0,0,layout.screenWidth,layout.screenHeight),MonitorStyle.SCRIM);
        container(box);text(title,box.x+12*scale,box.y+7*scale,box.width-24*scale,scale,MonitorStyle.RED);
        Object font=ui.font.get(ui.minecraft);String rest=reason;List<String> lines=new ArrayList<String>();
        while(!rest.isEmpty()){
            int end=0;
            while(end<rest.length()){
                int next=rest.offsetByCodePoints(end,1);
                if(end>0&&((Number)ui.widthText.invoke(font,rest.substring(0,next))).intValue()>(box.width/scale)-24){break;}
                end=next;
            }
            lines.add(rest.substring(0,end));rest=rest.substring(end);
        }
        int rows=Math.max(1,(int)((failureCloseRect(layout).y-box.y-21*scale)/(12*scale)));
        int start=failureScroll(lines.size(),rows,scroll);double y=box.y+21*scale;
        for(int i=start;i<Math.min(lines.size(),start+rows);i++){text(lines.get(i),box.x+12*scale,y,box.width-24*scale,scale);y+=12*scale;}
        button(failureCloseRect(layout),"关闭提示",true,mouseX,mouseY,scale);
        return start;
    }
    static int failureScroll(int lines,int rows,int requested){return Math.min(Math.max(0,requested),Math.max(0,lines-rows));}
    static ConfigurationGraphLayout.Rect addChoice(ConfigurationGraphLayout layout,int index){
        ConfigurationGraphLayout.Rect rect=popup(layout);int scale=layout.uiScale;
        double width=(rect.width-24*scale)/2;
        int rows=(addKinds(layout).size()+1)/2;
        double rowHeight=rows==0?0:(rect.height-8*scale)/rows;
        return new ConfigurationGraphLayout.Rect(rect.x+8*scale+(index%2)*(width+8*scale),
                rect.y+4*scale+(index/2)*rowHeight,width,Math.max(0,rowHeight-2*scale));
    }
    static LogisticsConfigurationGraph.Kind addKindAt(ConfigurationGraphLayout layout,double x,double y){
        if(!layout.available||!popup(layout).contains(x,y)){return null;}
        List<LogisticsConfigurationGraph.Kind> kinds=addKinds(layout);
        for(int i=0;i<kinds.size();i++){if(addChoice(layout,i).contains(x,y)){return kinds.get(i);}}
        return null;
    }
    private void drawAddChoice(ConfigurationGraphLayout.Rect rect,LogisticsConfigurationGraph.Kind kind,int mouseX,int mouseY,int scale)
            throws ReflectiveOperationException {
        boolean hovered=rect.contains(mouseX,mouseY);
        bevel(rect,MonitorStyle.buttonColor(true,hovered),false);
        int lineHeight=rect.height/scale>=32?14:12;
        text(kind(kind),rect.x+8*scale,rect.y+(rect.height/scale>=32?4:2)*scale,rect.width-16*scale,scale);
        if(rect.height/scale>=28){text(addKindHint(kind),rect.x+8*scale,rect.y+lineHeight*scale,rect.width-16*scale,scale,MonitorStyle.MUTED);}
    }
    private static String addKindHint(LogisticsConfigurationGraph.Kind kind){
        switch(kind){
            case ITEM_INPUT:return "向已选槽位投入物品";
            case ITEM_OUTPUT:return "达到门槛后收取所选产物";
            case FLUID_INPUT:return "核验正规流体接口";
            case FLUID_OUTPUT:return "观察所选流体接口";
            case SET_CIRCUIT:return "执行到此步才设置编号";
            case COLLECT_OUTPUT:return "收齐多种物品／流体";
            case CRAFT:return "绑定工作台和 NEI 配方";
            case BIND_CATALYST:return "选择 NEI 配方、机器和催化剂槽";
            default:return "";
        }
    }
    static String kind(LogisticsConfigurationGraph.Kind kind){
        switch(kind){
            case STORAGE:return "存储容器";
            case MACHINE:return "加工机器";
            case CRAFTING:return "合成容器";
            case ITEM_INPUT:return "物品输入";
            case ITEM_OUTPUT:return "物品输出";
            case FLUID_INPUT:return "流体输入";
            case FLUID_OUTPUT:return "流体输出";
            case SET_CIRCUIT:return "设置编程电路";
            case COLLECT_OUTPUT:return "共用收货";
            case CRAFT:return "合成";
            case BIND_CATALYST:return "绑定催化剂";
            default:return "配方步骤";
        }
    }
    private void dropdown(ConfigurationGraphLayout.Rect rect,String label,int x,int y)throws ReflectiveOperationException {
        button(rect,label,true,x,y,1);
        for(int row=0;row<4;row++){
            fill(new ConfigurationGraphLayout.Rect(rect.x+rect.width-13+row,rect.y+8+row,7-2*row,1),MonitorStyle.BLUE);
        }
    }
    private void button(ConfigurationGraphLayout.Rect rect,String label,boolean enabled,int x,int y,int scale)throws ReflectiveOperationException {
        button(rect,label,enabled,x,y,scale,0);
    }
    private void button(ConfigurationGraphLayout.Rect rect,String label,boolean enabled,int x,int y,int scale,int indent)throws ReflectiveOperationException {
        button(rect,label,enabled,x,y,scale,indent,MonitorStyle.INK);
    }
    private void button(ConfigurationGraphLayout.Rect rect,String label,boolean enabled,int x,int y,int scale,int indent,int color)throws ReflectiveOperationException {
        bevel(rect,MonitorStyle.buttonColor(enabled,rect.contains(x,y)),false);
        double offset=indent>0?4*scale+indent:Math.max(3*scale,Math.floor((rect.width-ui.textWidth(label)*scale)/2));
        text(label,rect.x+offset,rect.y+Math.floor((rect.height-8*scale)/2),rect.width-offset-3*scale,
                scale,enabled?color:MonitorStyle.MUTED);
    }
    private void container(ConfigurationGraphLayout.Rect rect)throws ReflectiveOperationException {
        bevel(rect,MonitorStyle.PANEL,false);
    }
    /** 容器凸边与槽位凹边共用像素边框，交换亮边和暗边便可区分。 */
    private void bevel(ConfigurationGraphLayout.Rect rect,int face,boolean inset)throws ReflectiveOperationException {
        int x=(int)Math.floor(rect.x),y=(int)Math.floor(rect.y);
        MonitorStyle.bevel(rectangle,x,y,(int)Math.ceil(rect.x+rect.width)-x,(int)Math.ceil(rect.y+rect.height)-y,face,inset);
    }
    private void local(double x,double y,double zoom,ConfigurationMenuMatrix.Drawing drawing)throws ReflectiveOperationException {
        ui.matrices.draw(zoom,()->{translate.invoke(null,x/zoom,y/zoom,0.0);drawing.draw();});
    }
    private void text(String value,double x,double y,double width,double zoom)throws ReflectiveOperationException {
        text(value,x,y,width,zoom,MonitorStyle.INK);
    }
    private void text(String value,double x,double y,double width,double zoom,int color)throws ReflectiveOperationException {
        if(value==null||value.isEmpty()||width<zoom){return;}
        local(x,y,zoom,()->ui.text(value,0,0,(int)(width/zoom),color));
    }
    private void fill(ConfigurationGraphLayout.Rect rect,int color)throws ReflectiveOperationException {
        rectangle.invoke(null,(int)Math.floor(rect.x),(int)Math.floor(rect.y),(int)Math.ceil(rect.x+rect.width),(int)Math.ceil(rect.y+rect.height),color);
    }
}
