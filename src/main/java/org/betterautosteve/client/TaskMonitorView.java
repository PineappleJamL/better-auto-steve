package org.betterautosteve.client;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 只消费本轮不可变的盘点与回执数据。滚轮和按钮使用上一帧实际绘制的命中区。 */
final class TaskMonitorView {
    static final int STOP=1, REVIEW=2, CLOSE=3, SLOT=38;
    private static final int INK=MonitorStyle.INK, BLUE=MonitorStyle.BLUE, GREEN=MonitorStyle.GREEN, RED=MonitorStyle.RED, GOLD=MonitorStyle.GOLD;
    static int panelWidth(int width){return Math.min(388,Math.max(1,width-8));}

    static final class Layout {
        final int screenWidth,screenHeight,x,y,width,height,columns,rows,gridX,gridY,cell,maxScroll;
        final int details,detailY,buttonY,count,detailCount;
        final boolean failure;
        Layout(int screenWidth,int screenHeight,int count,int detailCount,boolean failure){
            this.screenWidth=screenWidth;this.screenHeight=screenHeight;
            this.count=count;this.detailCount=detailCount;this.failure=failure;
            width=panelWidth(screenWidth);x=(screenWidth-width)/2;
            int available=Math.min(344,screenHeight-6);
            int line=failure?20:14;
            int overhead=failure?89:80;
            details=Math.min(Math.min(failure?5:4,detailCount),Math.max(0,(available-overhead-SLOT)/line));
            columns=Math.max(1,(width-22)/72);
            cell=Math.max(1,(width-22)/columns);
            int lines=(count+columns-1)/columns;
            rows=Math.min(Math.max(1,lines),Math.max(0,(available-overhead-details*line)/SLOT));
            maxScroll=Math.max(0,lines-rows);
            height=Math.min(available,overhead+rows*SLOT+details*line);
            y=(screenHeight-height)/2;
            gridX=x+7;
            // 受阻先读定位和原因，材料格仍保留原滚动及图标命中。
            detailY=failure?y+32:y+42+rows*SLOT+6;
            gridY=failure?detailY+details*line+25:y+42;
            buttonY=y+height-26;
        }
        boolean inGrid(int mx,int my){
            return mx>=gridX&&mx<x+width-6&&my>=gridY&&my<gridY+rows*SLOT;
        }
        int index(int mx,int my,int scroll){
            if(!inGrid(mx,my)||mx>=gridX+columns*cell){return -1;}
            int index=(scroll+(my-gridY)/SLOT)*columns+(mx-gridX)/cell;
            return index<count?index:-1;
        }
        int action(int mx,int my,boolean terminal){
            if(my<buttonY||my>=buttonY+20||mx>=x+width-6){return 0;}
            if(!terminal){return mx>=x+width-106?STOP:0;}
            if(mx>=x+width-60){return CLOSE;}
            return mx>=x+6&&mx<x+width-64?REVIEW:0;
        }
    }

    private final ConfigurationClient.NativeUi ui;
    private final Method rect,plain;
    private final TaskSupplyDialog icons;
    private final Map<String,GameDisplayNames.Display> displays=new HashMap<>();
    private final Map<String,String> labels=new HashMap<>();
    private Object episode,runId;
    private TaskMonitor.Snapshot data;
    private Layout frame;
    private int scroll;
    private boolean ended,shortage,remote;
    private String machine="";
    private String bookmarkError;
    private final Map<Integer,Cell> visible=new HashMap<>();

    TaskMonitorView(ConfigurationClient.NativeUi ui,Method rect,TaskSupplyDialog icons)throws ReflectiveOperationException{
        this.ui=ui;this.rect=rect;this.icons=icons;
        plain=ui.plainText;
    }

    static boolean sameRun(Object episode,Object id,Object currentEpisode,Object currentId){
        return java.util.Objects.equals(episode,currentEpisode)&&java.util.Objects.equals(id,currentId);
    }
    boolean current(Map<String,Object> state){
        return sameRun(episode,runId,state.get("episode"),state.get("serialSupplyRunId"));
    }
    Layout layout(Map<String,Object> state,int width,int height,int detailCount,boolean failure,boolean terminal){
        Object id=state.get("serialSupplyRunId"),world=state.get("episode");
        // 暂停时执行权先释放。只给同一世界仍展示的终态保留最后一份只读回执。
        boolean closing=id==null&&java.util.Objects.equals(world,episode)&&state.get("serialRoute") instanceof Map<?,?>
                &&Boolean.FALSE.equals(state.get("serialRouteRunning"))&&!Boolean.TRUE.equals(state.get("configuredStartPending"));
        if(!current(state)&&!closing){
            displays.clear();labels.clear();visible.clear();scroll=0;bookmarkError=null;
        }
        runId=id;episode=world;
        remote=Boolean.TRUE.equals(state.get("remote"));
        TaskMonitor.Snapshot next=(TaskMonitor.Snapshot)state.get("taskMonitor");
        if(next==null&&closing&&!remote){next=data;}
        if(data!=next){
            if(data==null||next==null||data.rows!=next.rows){
                visible.clear();shortage=false;
                if(next!=null){for(TaskMonitor.Row row:next.rows){if(row.missing>0){shortage=true;break;}}}
            }
            if(data==null||next==null||!java.util.Objects.equals(data.machine,next.machine)){
                String key=next==null?null:next.machine;
                String name=key==null||key.isEmpty()?null:TaskFailureFeedback.translateMachine(key);
                machine=name==null||name.equals(key)?"":" · 配方 "+name;
            }
            data=next;
        }
        int count=data==null?0:data.rows.size();
        if(frame==null||frame.screenWidth!=width||frame.screenHeight!=height||frame.count!=count
                ||frame.detailCount!=detailCount||frame.failure!=failure){
            frame=new Layout(width,height,count,detailCount,failure);
            scroll=Math.min(scroll,frame.maxScroll);
            visible.clear();
        }
        ended=terminal;
        return frame;
    }
    Layout shown(int width,int height,boolean terminal){
        return frame!=null&&frame.screenWidth==width&&frame.screenHeight==height&&ended==terminal?frame:null;
    }
    boolean scrollGrid(int mx,int my,int wheel){
        if(frame==null||!frame.inGrid(mx,my)){return false;}
        scroll=Math.min(frame.maxScroll,Math.max(0,scroll+(wheel>0?-1:1)));
        visible.clear();
        return true;
    }
    String hovered(int mx,int my){
        int index=frame.index(mx,my,scroll);
        return index>=0&&visible.containsKey(index)?data.rows.get(index).identity:null;
    }
    void bookmarkFailed(String identity){bookmarkError=identity;}

    static int progress(int completed,int total,int width){
        return total<=0?0:(int)((long)Math.min(total,Math.max(0,completed))*width/total);
    }
    static String amount(long n){
        if(n<0){return "—";}
        if(n<10000){return Long.toString(n);}
        int power=0;
        while(n>=10000){n/=1000;power++;}
        return n+new String[]{"","k","M","G","T","P","E"}[power];
    }
    private static final class Cell {
        final GameDisplayNames.Display display;
        final String stock,plan,result;
        final int color;
        final List<String> tooltip=new ArrayList<>();
        Cell(TaskMonitor.Row row,GameDisplayNames.Display display){
            this.display=display;
            stock="存 "+amount(row.stock);
            plan="待制 "+amount(row.planned);
            result=row.missing>0?"缺 "+amount(row.missing):row.waiting>0?"待收 "+amount(row.waiting):"完成 "+amount(row.done);
            color=row.missing>0?RED:row.waiting>0?GOLD:row.done>0?GREEN:INK;
            String unit=row.fluid?" mB":" 件";
            tooltip.add(display.name);
            tooltip.add("§7最近盘点  §f"+(row.stock<0?"未核实":row.stock+unit));
            tooltip.add("§9尚需制作  §f"+row.planned+unit);
            tooltip.add("§6已投待收  §f"+row.waiting+unit);
            tooltip.add("§a已完成  §f"+row.done+unit);
            tooltip.add("§c缺少  §f"+row.missing+unit);
        }
    }

    static String protocolHint(boolean remote,String protocol){
        if(!remote){return "";}
        return protocol.isEmpty()?"联机 · 等待协议核验":protocol;
    }

    static String remoteProgress(Map<?,?> route){
        if(!(route.get("index") instanceof Number)||!(route.get("nodeCount") instanceof Number)){return "";}
        int index=((Number)route.get("index")).intValue(),total=((Number)route.get("nodeCount")).intValue();
        return index>=0&&index<total?"第 "+(index+1)+" / "+total+" 步":"";
    }

    static String progressLabel(boolean remote,Map<?,?> route,TaskMonitor.Snapshot data){
        if(data==null){return remote?remoteProgress(route):"";}
        return data.total>0?"合成 "+data.completed+" / "+data.total:"";
    }

    static String status(Map<?,?> route,boolean ended,boolean stopping,boolean shortage){
        if(!ended){return stopping?"正在停止…":"执行中";}
        Object phase=route.get("phase");
        if("COMPLETED".equals(phase)){return "任务已完成";}
        if("PAUSED".equals(phase)){return "本轮已停止";}
        // 材料格保留各分支的缺口，标题只说明本次实际停因。
        if("BLOCKED".equals(phase)){
            if(Boolean.TRUE.equals(route.get("unknown"))){return "结果待核实，已暂停";}
            String reason=TaskFailureFeedback.rawReason(route);
            if(TaskFailureFeedback.internalFailure(reason)){return "模组异常";}
            return TaskFailureFeedback.materialShortage(reason)?"缺少材料":"任务受阻";
        }
        return shortage?"缺少材料":"本轮已停止";
    }

    void draw(Map<?,?> route,boolean stopping,int mx,int my,Object source,Supplier<Object> root,int detailScroll)
            throws ReflectiveOperationException{
        Layout f=frame;
        int x=f.x,y=f.y,w=f.width;
        boolean done=ended&&"COMPLETED".equals(route.get("phase"));
        boolean blocked=ended&&("BLOCKED".equals(route.get("phase"))||shortage&&!"PAUSED".equals(route.get("phase")));
        int color=done?GREEN:blocked?RED:ended||stopping?GOLD:BLUE;
        String status=status(route,ended,stopping,shortage);
        icons.disableDepth.invoke(null);
        fill(0,0,f.screenWidth,f.screenHeight,MonitorStyle.SCRIM);
        fill(x+2,y+3,w,f.height,0x70000000);
        bevel(x,y,w,f.height,MonitorStyle.PANEL,false);
        fill(x+7,y+7,3,10,0xFF000000|color);
        String progress=progressLabel(remote,route,data);
        int labelWidth=Math.min(w/2-6,ui.textWidth(progress));
        label("合成监控 · "+status,x+14,y+8,w-labelWidth-25,color);
        label(progress,x+w-labelWidth-8,y+8,labelWidth,INK);
        bevel(x+7,y+20,w-14,6,MonitorStyle.DARK,true);
        int filled=data==null?0:progress(data.completed,data.total,w-16);
        if(filled>0){fill(x+8,y+21,filled,4,0xFF000000|color);}
        String target=ended||data==null||data.target.isEmpty()?"":data.target+machine+"  ·  ";
        label(remote&&data==null?protocolHint(true,RemoteProtocolClient.status()):target+"库存为上次盘点",
                x+8,f.failure?f.gridY-13:y+30,w-16,INK);
        int hovered=f.index(mx,my,scroll);
        for(int i=0;i<f.rows*f.columns;i++){
            int index=i+scroll*f.columns;
            int left=f.gridX+(i%f.columns)*f.cell,top=f.gridY+(i/f.columns)*SLOT;
            boolean active=index==hovered;
            bevel(left,top,f.cell-1,SLOT-1,active?MonitorStyle.HOVER:MonitorStyle.LIST,true);
            if(index>=f.count){continue;}
            Cell cell=visible.get(index);
            if(cell==null){
                TaskMonitor.Row row=data.rows.get(index);
                GameDisplayNames.Display display=displays.computeIfAbsent(row.identity,key->{
                    // 无标签物品、流体直接从注册表取外观。带标签或缺图标才回查书签样本。
                    if(key.endsWith(":null")){
                        GameDisplayNames.Display direct=GameDisplayNames.resource(key);
                        if(direct.stack!=null){return direct;}
                    }
                    return TaskSupplyDialog.resourceDisplay(key,source,root);
                });
                cell=new Cell(row,display);visible.put(index,cell);
            }
            fill(left+2,top+2,2,SLOT-5,0xFF000000|cell.color);
            if(cell.display.stack!=null){icons.icon(cell.display,left+6,top+10);}
            else{label("?",left+10,top+14,12,INK);}
            label(cell.stock,left+24,top+3,f.cell-27,INK);
            label(cell.plan,left+24,top+14,f.cell-27,BLUE);
            label(cell.result,left+24,top+25,f.cell-27,cell.color);
        }
        if(f.rows>0){
            int rail=f.gridY;
            int h=SLOT*f.rows-1;
            bevel(x+w-13,rail,6,h,MonitorStyle.SLOT,true);
            int knob=Math.max(8,h*f.rows/(f.rows+f.maxScroll));
            bevel(x+w-13,rail+(h-knob)*scroll/Math.max(1,f.maxScroll),6,knob,MonitorStyle.BUTTON,false);
            if(f.count==0){
                String hint=remote&&data==null?(ended?status:"助手操作原生窗口时，按 Esc 暂停并接管"):ended?"无材料记录":"等待物资核对结果…";
                label(hint,x+14,rail+12,w-28,INK);
            }
        }
        if(f.details>0){
            bevel(x+6,f.detailY-4,w-12,f.details*(f.failure?20:14)+4,MonitorStyle.DARK,true);
            if(f.details<f.detailCount){
                int h=f.details*(f.failure?20:14)-2;
                int knob=Math.max(5,h*f.details/f.detailCount);
                fill(x+w-12,f.detailY-1+(h-knob)*detailScroll/(f.detailCount-f.details),3,knob,MonitorStyle.SELECTED);
            }
        }
        int action=f.action(mx,my,ended);
        if(ended){
            button(x+6,w-70,reviewLabel(route),action==REVIEW);
            button(x+w-60,54,"关闭",action==CLOSE);
        }else{
            button(x+w-106,100,stopping?"正在停止…":"停止本轮 (Esc)",action==STOP&&!stopping);
        }
    }

    static String reviewLabel(Map<?,?> route){
        Object index=route.get("reviewIndex"),node=route.get("reviewNodeId");
        return node instanceof String&&!((String)node).isEmpty()&&index instanceof Number&&((Number)index).intValue()>=0
                ?"查看第 "+(((Number)index).longValue()+1)+" 步配置":"查看路线";
    }

    void tooltip(Object current,int mx,int my)throws ReflectiveOperationException {
        Cell cell=visible.get(frame.index(mx,my,scroll));
        if(cell==null){return;}
        List<String> lines=bookmarkError!=null&&bookmarkError.equals(hovered(mx,my))
                ?Collections.singletonList("无法收藏，请检查 NEI 书签。"):cell.tooltip;
        try{icons.hover.invoke(current,lines,mx,my);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){/* 提示失败不撤销行走。 */}
    }
    private void button(int left,int width,String name,boolean hover)throws ReflectiveOperationException {
        bevel(left,frame.buttonY,width,20,hover?MonitorStyle.HOVER:MonitorStyle.BUTTON,false);
        label(name,left+Math.max(3,(width-ui.textWidth(name))/2),frame.buttonY+6,width-6,INK);
    }
    private void bevel(int x,int y,int w,int h,int color,boolean inset)throws ReflectiveOperationException{
        MonitorStyle.bevel(rect,x,y,w,h,color,inset);
    }
    private void fill(int x,int y,int w,int h,int color)throws ReflectiveOperationException{
        if(w>0&&h>0){rect.invoke(null,x,y,x+w,y+h,color);}
    }
    private void label(String text,int x,int y,int width,int color)throws ReflectiveOperationException{
        if(text.isEmpty()||width<=0){return;}
        String key=width+" "+text;
        String value=labels.get(key);
        if(value==null){
            value=text;
            if(ui.textWidth(value)>width){
                int end=value.length();
                while(end>0&&ui.textWidth(value.substring(0,end)+"…")>width){end=value.offsetByCodePoints(end,-1);}
                value=value.substring(0,end)+"…";
            }
            if(labels.size()>=512){labels.clear();}
            labels.put(key,value);
        }
        plain.invoke(ui.font.get(ui.minecraft),value,x,y,color);
    }
}
