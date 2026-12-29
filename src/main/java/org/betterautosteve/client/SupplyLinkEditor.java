package org.betterautosteve.client;

import static org.betterautosteve.client.MonitorStyle.*;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.task.SupplyLink;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 树配置和运行时共用同一份选择草稿。画布、保存动作和本轮调度均由调用方持有。 */
final class SupplyLinkEditor {
    private static final String[] FILTERS={"全部材料","可链接","已链接","链接失效"};
    private final List<SupplyMaterial> materials;
    private final Map<SupplyLink,NeiSupplyCatalog.Candidate> options;
    private final List<SupplyLink> selected;
    private final boolean runtime;
    private final String chainTitle;
    private final List<SupplyLink> original;
    private final Set<Integer> replaceIds=new LinkedHashSet<>();
    private final List<SupplyMaterial> rows=new ArrayList<>();
    private final List<SupplyLink> choices=new ArrayList<>();
    private final Map<SupplyMaterial,List<SupplyLink>> available=new HashMap<>();
    private final Map<SupplyMaterial,Integer> status=new HashMap<>();
    private final Map<String,GameDisplayNames.Display> displays=new HashMap<>();
    private SupplyMaterial current;
    MaterialUsageEditor usage;
    Layout usageLayout(){return preview==null?frame:null;}
    void invalidateLayout(){frame=null;}
    private int filter,first,offset,selectedCount;
    private Layout frame;
    private boolean confirming;
    private boolean saveEnabled,onceEnabled;
    private NeiSupplyCatalog.Candidate preview;
    private String feedback="";
    private Method rectangle,disableDepth,hover,drawItem;

    SupplyLinkEditor(List<SupplyMaterial> materials,List<SupplyLink> links,
            Map<SupplyLink,NeiSupplyCatalog.Candidate> options,boolean runtime,SupplyMaterial focus){
        this(materials,links,options,runtime,focus,null,links);
    }

    SupplyLinkEditor(List<SupplyMaterial> materials,List<SupplyLink> links,
            Map<SupplyLink,NeiSupplyCatalog.Candidate> options,boolean runtime,SupplyMaterial focus,
            String chainTitle,List<SupplyLink> original){
        this.chainTitle=chainTitle;this.original=original;
        this.materials=new ArrayList<>(materials);
        this.options=new java.util.LinkedHashMap<>(options);
        this.selected=new ArrayList<>(links);
        this.runtime=runtime;
        Map<String,List<SupplyLink>> byMaterial=index(options.keySet());
        for(SupplyMaterial row:materials){
            List<SupplyLink> valid=new ArrayList<>();
            for(SupplyLink link:byMaterial.getOrDefault(row.identity,Collections.emptyList())){
                if(accepts(row,link)){valid.add(link);}
            }
            available.put(row,valid);
            if(focus==row||current!=focus&&focus!=null&&focus.recipeId==row.recipeId&&focus.fluid==row.fluid&&row.identity.equals(focus.identity)){
                current=row;
            }
        }
        refresh();
        first=Math.max(0,rows.indexOf(current));
    }

    static Map<String,List<SupplyLink>> index(Iterable<SupplyLink> links){
        Map<String,List<SupplyLink>> result=new HashMap<>();
        for(SupplyLink link:links){result.computeIfAbsent(link.material,key->new ArrayList<>()).add(link);}
        return result;
    }

    List<SupplyLink> links(){return Collections.unmodifiableList(new ArrayList<>(selected));}

    Set<Integer> cleared(){
        Set<Integer> result=new LinkedHashSet<>();
        for(SupplyMaterial row:materials){
            if(replaceIds.contains(row.recipeId)&&hasValidSelection(row)){result.add(row.recipeId);}
        }
        return Collections.unmodifiableSet(result);
    }

    private boolean canReplace(){return !runtime&&current!=null&&current.configured&&!available.get(current).isEmpty();}
    private boolean locked(SupplyMaterial row){return row.configured&&!replaceIds.contains(row.recipeId);}
    private static boolean same(SupplyMaterial row,SupplyLink link){
        return row.fluid==link.fluid&&row.identity.equals(link.material);
    }
    static boolean accepts(SupplyMaterial row,SupplyLink link){
        return same(row,link)&&row.outputs.containsKey(link.output);
    }
    private boolean valid(SupplyMaterial row,SupplyLink link){
        return accepts(row,link)&&options.containsKey(link);
    }
    private boolean visible(SupplyMaterial row,SupplyLink link){
        // 管理页保留已失效的旧授权。其它槽独有的候选不能在当前槽被误删。
        return accepts(row,link)||!runtime&&same(row,link)&&!options.containsKey(link);
    }
    private boolean hasValidSelection(SupplyMaterial row){
        for(SupplyLink link:selected){if(valid(row,link)){return true;}}
        return false;
    }
    private void refresh(){
        rows.clear();
        Map<String,List<SupplyLink>> saved=index(selected);
        onceEnabled=saveEnabled=false;
        for(SupplyMaterial row:materials){
            // 每次编辑重建，绘制时不再逐帧遍历全树和全部链接。
            int edge=EDGE;
            if(!locked(row)){
                for(SupplyLink link:saved.getOrDefault(row.identity,Collections.emptyList())){
                    if(!visible(row,link)){continue;}
                    if(valid(row,link)){
                        saveEnabled=true;
                        if(row==materials.get(0)){onceEnabled=true;}
                        if(edge==EDGE){edge=BLUE;}
                    }else{edge=GOLD;}
                }
            }
            status.put(row,edge);
            if(filter==0||filter==1&&!available.get(row).isEmpty()||filter==2&&edge!=EDGE||filter==3&&edge==GOLD){rows.add(row);}
        }
        if(!runtime){saveEnabled=(!selected.equals(original)||!replaceIds.isEmpty())&&cleared().containsAll(replaceIds);}
        if(chainTitle!=null){saveEnabled=onceEnabled=!selected.equals(original);}
        if(usage!=null){saveEnabled=onceEnabled=usage.dirty(selected);}
        if(!rows.contains(current)){current=rows.isEmpty()?null:rows.get(0);offset=0;}
        choices.clear();
        if(current!=null){
            for(SupplyLink link:saved.getOrDefault(current.identity,Collections.emptyList())){if(visible(current,link)){choices.add(link);}}
            selectedCount=choices.size();
            Set<SupplyLink> existing=new LinkedHashSet<>(choices);
            for(SupplyLink link:available.get(current)){if(!existing.contains(link)){choices.add(link);}}
        }
        frame=null;
    }

    Layout layout(int width,int height){
        if(frame==null||frame.width!=width||frame.height!=height){
            int count=preview!=null?10:confirming?0:Math.max(rows.size(),choices.size());
            if(usage!=null&&preview==null){count=Math.max(count,usage.rowCount());}
            frame=new Layout(width,height,runtime,count,usage!=null);
        }
        first=Math.min(first,Math.max(0,rows.size()-frame.rows));
        offset=Math.min(offset,Math.max(0,choices.size()-frame.rows));
        return frame;
    }

    String escape(){
        if(preview==null&&!confirming){return "cancel";}
        preview=null;confirming=false;frame=null;return "";
    }

    String bookmarkAt(int x,int y){
        if(frame==null||!frame.available||preview!=null||confirming){return null;}
        for(int i=0;i<frame.rows&&i+first<rows.size();i++){
            if(frame.left(i).contains(x,y)){return rows.get(i+first).identity;}
        }
        return null;
    }

    void feedback(String text){feedback=text;}

    String mouse(int x,int y,int button,boolean down,int wheel){
        Layout v=frame;
        if(v==null){return "";}
        boolean click=down&&button==0&&wheel==0;
        if(click&&v.cancel.contains(x,y)){return escape();}
        if(!v.available){return "";}
        if(preview!=null){
            if(wheel!=0&&v.body.contains(x,y)){
                try{preview.scrollStats(x,y,wheel);}
                catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){feedback="预览暂时无法滚动";}
            }
            return "";
        }
        if(confirming){
            if(click&&v.confirm.contains(x,y)){
                replaceIds.add(current.recipeId);
                confirming=false;
                refresh();
            }
            return "";
        }
        if(wheel!=0){
            int delta=wheel>0?-1:1;
            if(v.materials.contains(x,y)){first=Math.max(0,first+delta);}
            if(v.tasks.contains(x,y)){offset=Math.max(0,offset+delta);}
            frame=null;
            return "";
        }
        if(down&&button==1&&current!=null&&!locked(current)){
            for(int i=0;i<v.rows&&offset+i<selectedCount;i++){
                if(v.toggle(i).contains(x,y)){
                    deselect(choices.get(offset+i));
                    feedback="";
                    refresh();
                    break;
                }
            }
            return "";
        }
        if(!click){return "";}
        feedback="";
        if(v.save.contains(x,y)&&saveEnabled){return "save";}
        if(runtime&&v.once.contains(x,y)&&onceEnabled){return "once";}
        if(!runtime){
            for(int i=0;i<FILTERS.length;i++){
                if(v.filter(i).contains(x,y)){filter=i;first=offset=0;refresh();return "";}
            }
        }
        for(int i=0;i<v.rows&&first+i<rows.size();i++){
            if(v.left(i).contains(x,y)){current=rows.get(first+i);offset=0;refresh();return "";}
        }
        if(current==null){return "";}
        if(canReplace()&&v.replace.contains(x,y)){
            if(!replaceIds.remove(current.recipeId)){confirming=true;}
            refresh();
            return "";
        }
        for(int i=0;i<v.rows&&offset+i<choices.size();i++){
            if(!v.right(i).contains(x,y)){continue;}
            int index=offset+i;
            SupplyLink link=choices.get(index);
            if(v.preview(i).contains(x,y)){
                if(valid(current,link)){preview=options.get(link);frame=null;}
                return "";
            }
            if(locked(current)){return "";}
            if(v.toggle(i).contains(x,y)){
                if(index<selectedCount){
                    deselect(link);
                }else if(valid(current,link)){selected.add(link);}
            }else if(index<selectedCount){
                int next=index;
                if(v.up(i).contains(x,y)&&index>0){next--;}
                if(v.down(i).contains(x,y)&&index+1<selectedCount){next++;}
                if(next!=index){
                    Collections.swap(selected,selected.indexOf(link),selected.indexOf(choices.get(next)));
                    offset=Math.max(0,Math.max(next-v.rows+1,Math.min(next,offset)));
                }
            }
            refresh();
            return "";
        }
        return "";
    }

    private void deselect(SupplyLink link){
        selected.remove(link);
        // 取消最后一个适用来源后，不再保留先前的清空授权。
        for(SupplyMaterial row:materials){
            if(same(row,link)&&!hasValidSelection(row)){replaceIds.remove(row.recipeId);}
        }
    }

    void draw(ConfigurationClient.NativeUi ui,Object screen,int width,int height,int mx,int my)
            throws ReflectiveOperationException {
        if(rectangle==null){
            disableDepth=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMDepthStencilAlpha").getMethod("disableDepthTest");
            hover=TaskSupplyDialog.screenMethod(ui.screenType,new Class<?>[]{List.class,int.class,int.class},
                    "drawHoveringText","func_146283_a");
            rectangle=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),
                    new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
        }
        Layout v=layout(width,height);
        ui.push.invoke(null,0x46101);
        try{
            disableDepth.invoke(null);
            fill(new Rect(0,0,width,height),SCRIM);
            plate(v.panel,PANEL,false);
            int x=(int)v.panel.x+6,y=(int)v.panel.y+5,w=(int)v.panel.width-12;
            button(ui,v.cancel,confirming||preview!=null?"返回":chainTitle!=null?"暂存返回":"取消",true,mx,my);
            if(!v.available){ui.text("请扩大窗口",x,y,w,RED);return;}
            if(preview!=null){
                ui.text("合成树预览 · "+preview.id,x,y,w,INK);
                plate(v.body,DARK,true);
                try{
                    preview.draw((int)v.body.x,(int)v.body.y,(int)v.body.width,(int)v.body.height,mx,my);
                    disableDepth.invoke(null);
                    if(v.body.contains(mx,my)){preview.drawTooltip(mx,my);}
                }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                    disableDepth.invoke(null);
                    ui.text("合成树预览暂不可用",x,y+24,w);
                }
                return;
            }
            if(confirming){
                ui.text("切换为任务链接",x,y,w,BLUE);
                ui.text("配方 #"+current.recipeId+" · "+display(current.identity).name,x,y+26,w,INK);
                ui.text("保存链接时将清空该节点已有的生产配置。",x,y+47,w,RED);
                ui.text("保留其他节点、上下游和共享仓储。",x,y+62,w,INK);
                ui.text("解除链接后不会恢复原生产步骤。",x,y+77,w,RED);
                button(ui,v.confirm,"确认切换",true,mx,my);
                return;
            }
            ui.text(usage!=null?"使用"+display(current.identity).name+"的任务":chainTitle!=null?"选择补料任务 · "+chainTitle:runtime?"缺少材料 · 选择补料任务":"管理任务链接",x,y,w,INK);
            if(!runtime){
                for(int i=0;i<FILTERS.length;i++){
                    Rect area=v.filter(i);
                    plate(area,filter==i?SELECTED:buttonColor(true,area.contains(mx,my)),filter==i);
                    label(ui,area,FILTERS[i],filter==i?BLUE:INK);
                }
            }
            int top=(int)v.tasks.y-13;
            if(usage==null){ui.text(page("材料",first,v.rows,rows.size()),x,top,(int)v.materials.width,INK);}
            boolean local=canReplace();
            ui.text(page(usage==null?"任务":choices.size()>v.rows?"供料任务":"供料任务 · 按选择顺序",offset,v.rows,choices.size()),(int)v.tasks.x,top,(int)v.tasks.width-(local?88:0),INK);
            if(local){button(ui,v.replace,locked(current)?"切换为链接":"保留原配置",true,mx,my);}
            List<String> tip=usage==null?null:usage.drawTasks(ui,v,mx,my);
            for(int i=0;usage==null&&i<v.rows&&first+i<rows.size();i++){
                SupplyMaterial row=rows.get(first+i);
                Rect area=v.left(i);
                GameDisplayNames.Display resource=display(row.identity);
                boolean inside=area.contains(mx,my);
                int edge=status.get(row);
                slot(area,inside?HOVER:row==current?SELECTED:LIST,edge);
                int tx=(int)area.x+6,ty=(int)area.y+3,tw=(int)area.width-9;
                if(resource.stack!=null){
                    MonitorStyle.bevel(rectangle,tx-1,ty+1,18,18,SLOT,true);
                    icon(ui,resource.stack,tx,ty+2);tx+=19;tw-=19;
                }
                String title=resource.name+(row.recipeId<0?"":" #"+row.recipeId);
                int n=available.get(row).size();
                String count=(runtime?"缺 "+row.amount+(row.fluid?" mB":" 件")+" · ":"");
                String status=locked(row)?"本地生产":n==0?"无可用任务":n+" 个任务";
                ui.text(title,tx,ty,tw,INK);
                ui.text(count+status,tx,ty+11,tw,n==0?MUTED:BLUE);
                if(inside){tip=Arrays.asList(title,count+status,locked(row)?"已配置节点不使用共享链接":"同一材料在本树未配置节点间共享");}
            }
            if(rows.isEmpty()){ui.text("没有匹配的材料",x,top+20,(int)v.materials.width,MUTED);}
            for(int i=0;i<v.rows&&offset+i<choices.size();i++){
                int index=offset+i;
                SupplyLink link=choices.get(index);
                boolean chosen=index<selectedCount,usable=valid(current,link),editable=!locked(current);
                Rect area=v.toggle(i);
                NeiSupplyCatalog.Candidate tree=options.get(link);
                String name=usage==null?display(link.output).name:usage.supplierTitle(link);
                String source=tree==null?"来源 "+link.treeScope.substring(Math.max(0,link.treeScope.length()-8)):"树 "+tree.id;
                String title=(chosen?"["+ (index+1)+"] ":"[ ] ")+name;
                String state=usage!=null?(chosen?"优先级 "+(index+1):"点击选择"):usable?source:current.outputs.containsKey(link.output)?"链接失效":"当前槽不适用";
                slot(area,!editable?DISABLED:area.contains(mx,my)?HOVER:chosen?SELECTED:LIST,!usable?GOLD:chosen?BLUE:EDGE);
                ui.text(title,(int)area.x+6,(int)area.y+3,(int)area.width-9,editable?INK:MUTED);
                if(!v.stacked){ui.text(state,(int)area.x+6,(int)area.y+14,(int)area.width-9,usable?BLUE:RED);}
                if(editable&&chosen&&selectedCount>1){
                    if(index>0){button(ui,v.up(i),"↑",true,mx,my);}
                    if(index+1<selectedCount){button(ui,v.down(i),"↓",true,mx,my);}
                }
                if(usable&&tree!=null){button(ui,v.preview(i),"预览",true,mx,my);}
                if(area.contains(mx,my)){
                    String amount=usage==null&&runtime&&usable?" · 补 "+current.outputs.get(link.output)+(link.fluid?" mB":" 件"):"";
                    tip=Arrays.asList(title+amount,state+(usable?"":" · "+source),
                            !editable?"该节点已有生产配置":chosen?(selectedCount>1?"右键取消链接，箭头调整优先级":"右键取消链接"):"左键加入补料优先级");
                }
            }
            if(current!=null&&choices.isEmpty()){
                ui.text(usage==null?"未找到已配置的匹配任务":usage.emptyHint(),(int)v.tasks.x,top+21,(int)v.tasks.width,MUTED);
            }
            String hint=rows.size()>v.rows||choices.size()>v.rows?"滚轮浏览两栏":"";
            if(current!=null&&locked(current)){hint=runtime?"本地生产节点无法临时切换":local?"切换前不能使用共享链接":"";}
            else if(!runtime&&!saveEnabled&&!replaceIds.isEmpty()){hint="请为待切换的节点选择有效任务";}
            else if(usage!=null){hint=usage.hint();}
            else if(chainTitle!=null){hint="暂存返回汇总 · Esc 放弃本页修改";}
            else if(runtime&&!onceEnabled){hint="当前缺口未选择任务，保存后仍会提示缺料";}
            if(!feedback.isEmpty()){hint=feedback;}
            ui.text(hint,x,(int)v.cancel.y-13,w,feedback.isEmpty()?INK:RED);
            if(runtime){button(ui,v.once,"仅本次使用",onceEnabled,mx,my);}
            button(ui,v.save,runtime?"保存链接并继续":"保存链接",saveEnabled,mx,my);
            if(!saveEnabled&&v.save.contains(mx,my)){
                tip=Collections.singletonList(!runtime&&!replaceIds.isEmpty()?"请为待切换的节点选择有效任务":!runtime||chainTitle!=null?"尚未修改链接":"请选择有效任务");
            }else if(runtime&&!onceEnabled&&v.once.contains(mx,my)){
                tip=Collections.singletonList(chainTitle!=null?"尚未修改链接":"请先为当前缺口选择有效任务");
            }else if(local&&v.replace.contains(mx,my)){
                tip=Collections.singletonList(locked(current)?"切换并保存链接后清空该节点的生产配置":"撤销本节点的切换，保留原配置");
            }else if(chainTitle!=null&&v.cancel.contains(mx,my)){
                tip=Collections.singletonList("暂存到本轮汇总，尚未提交 · Esc 放弃本页修改");
            }
            if(tip!=null){hover.invoke(screen,tip,mx,my);}
        }finally{ui.pop.invoke(null);}
    }

    GameDisplayNames.Display display(String identity){
        return displays.computeIfAbsent(identity,ConfigurationClient::resourceDisplay);
    }
    static String page(String label,int index,int count,int total){
        return total<=count?label:label+" "+(index+1)+"-"+Math.min(index+count,total)+"/"+total;
    }
    void icon(ConfigurationClient.NativeUi ui,Object stack,int x,int y)throws ReflectiveOperationException {
        try{
            if(drawItem==null){
                drawItem=Class.forName("codechicken.nei.guihook.GuiContainerManager").getMethod("drawItem",
                        int.class,int.class,Class.forName("net.minecraft.item.ItemStack"),boolean.class,String.class);
            }
            drawItem.invoke(null,x,y,stack,false,"");
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            ui.text("?",x+4,y+4,10,INK);
        }finally{disableDepth.invoke(null);}
    }
    void button(ConfigurationClient.NativeUi ui,Rect rect,String text,boolean enabled,int mx,int my)
            throws ReflectiveOperationException {
        plate(rect,buttonColor(enabled,rect.contains(mx,my)),false);
        label(ui,rect,text,enabled?INK:MUTED);
    }
    private static void label(ConfigurationClient.NativeUi ui,Rect rect,String text,int color)throws ReflectiveOperationException {
        int margin=Math.max(2,((int)rect.width-ui.textWidth(text))/2);
        ui.text(text,(int)rect.x+margin,(int)(rect.y+(rect.height-8)/2),(int)rect.width-2*margin,color);
    }
    private void plate(Rect area,int face,boolean inset)throws ReflectiveOperationException {
        MonitorStyle.bevel(rectangle,(int)area.x,(int)area.y,(int)area.width,(int)area.height,face,inset);
    }
    void slot(Rect area,int face,int statusColor)throws ReflectiveOperationException {
        plate(area,face,true);
        if(statusColor!=EDGE){fill(new Rect(area.x+2,area.y+2,2,area.height-4),statusColor);}
    }
    private void fill(Rect area,int color)throws ReflectiveOperationException {
        rectangle.invoke(null,(int)area.x,(int)area.y,(int)(area.x+area.width),(int)(area.y+area.height),color);
    }

    static final class Layout {
        final int width,height,rows;
        final boolean available;
        final Rect panel,body,materials,tasks,cancel,save,once,replace,confirm;
        private final int pitch;
        final boolean stacked;
        Layout(int width,int height,boolean runtime,int count){this(width,height,runtime,count,false);}
        Layout(int width,int height,boolean runtime,int count,boolean usage){
            pitch=usage?36:28;
            this.width=width;this.height=height;
            int w=Math.max(0,Math.min(usage?524:456,width-8));
            int h=Math.max(0,Math.min((runtime?80:99)+pitch*Math.max(3,Math.min(10,count)),height-8));
            int x=(width-w)/2,y=(height-h)/2;
            available=w>=228&&h>=164;
            panel=new Rect(x,y,w,h);
            int footer=y+h-24;
            cancel=new Rect(x+5,footer,44,18);
            save=new Rect(x+w-95,footer,90,18);
            once=new Rect(x+w-168,footer,69,18);
            confirm=new Rect(x+w-103,footer,98,18);
            body=new Rect(x+5,y+23,w-10,h-53);
            int column=usage?(w-10)/2:Math.min(258,Math.max(82,(w-10)*2/5));
            int start=y+(runtime?38:57);
            rows=Math.max(1,(footer-18-start)/pitch);
            materials=new Rect(x+5,start,column-2,rows*pitch);
            tasks=new Rect(x+5+column+2,start,w-12-column,rows*pitch);
            stacked=usage&&tasks.width<174;
            replace=new Rect(x+w-91,start-18,86,16);
        }
        Rect filter(int index){
            int width=((int)panel.width-10)/4;
            return new Rect(panel.x+5+index*width,panel.y+19,width-2,16);
        }
        Rect all(){return new Rect(materials.x+materials.width-36,materials.y-17,36,16);}
        Rect expand(int i){return new Rect(materials.x+materials.width-19,materials.y+i*pitch+3,16,15);}
        Rect left(int i){return new Rect(materials.x,materials.y+i*pitch,materials.width,pitch-2);}
        Rect right(int i){return new Rect(tasks.x,tasks.y+i*pitch,tasks.width,pitch-2);}
        Rect toggle(int i){return new Rect(tasks.x,tasks.y+i*pitch,stacked?tasks.width:tasks.width-65,stacked?17:pitch-2);}
        private Rect control(int i,int shift,int width){
            return new Rect(tasks.x+tasks.width-shift,tasks.y+i*pitch+(stacked?18:0),width,stacked?16:pitch-2);
        }
        Rect up(int i){return control(i,64,16);}
        Rect down(int i){return control(i,47,16);}
        Rect preview(int i){return control(i,30,30);}
    }
}
