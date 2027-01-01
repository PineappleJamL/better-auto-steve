package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** 普通非暂停界面接收玩家输入，后台任务继续使用自己的走路按键。 */
final class TaskRunInputLock implements ConfigurationGraphInputBridge.Handler {
    private static final int FAILURE_ROW_HEIGHT=20;
    private static Object ownedScreen;
    private static boolean inputRevoked;
    private static volatile boolean catalystWindowArmed;
    private final TaskRuntimeHost host;
    private final ConfigurationClient.NativeUi ui;
    private final BackgroundTaskFocus focus=new BackgroundTaskFocus();
    private Object screen;
    private Method keyCode,keyDown,repeat,rectangle,mouseX,mouseY,cursorX,cursorY,mouseButton,mouseDown,mouseWheel;
    private boolean pauseRequested;
    private String pauseCommand;
    private Object lastRoute;
    private List<String> details = Collections.emptyList();
    private List<String> fittedDetails = Collections.emptyList();
    private int detailWidth = -1;
    private int detailScroll;
    private String detailNode;
    private boolean terminalDismissed,terminal;
    private Object shownFailureEpisode;
    private String shownFailure;
    private TaskFailureFeedback failure;
    private TaskMonitorView monitor;
    private List<GameDisplayNames.Display> failureItems=Collections.emptyList();
    private Method drawItem,itemTooltip,plainTooltip;
    private int bookmarkFailedRow=-1;
    private TaskSupplyDialog supplyDialog;
    private BindingReview bindingReport;
    private String shownReport;
    private BindingReviewDialog bindingDialog;
    private String shownWarning;
    private Object lastBindingNotes;
    private String pendingReviewToken;
    private Object pendingReviewRun;
    private boolean reviewRetried;
    private java.util.function.BiConsumer<String,Map<String,Object>> routeReview;
    private Supplier<Object> supplyBookmarkSource=()->null;
    private NativeContainerConfigurationClient catalystWindow;
    private ConfigurationRead.Request catalystRequest;
    private Supplier<NativeConfigurationWindow.Ticket> catalystTicket;
    private CatalystWindowTransfer catalystTransfer;

    void setRouteReview(java.util.function.BiConsumer<String,Map<String,Object>> callback){routeReview=callback;}
    void setSupplyBookmarkSource(Supplier<Object> source){supplyBookmarkSource=source;}

    TaskRunInputLock(TaskRuntimeHost host,ConfigurationClient.NativeUi ui){
        this.host=host;
        this.ui=ui;
    }

    static boolean owns(Object screen){return screen!=null&&screen==ownedScreen;}
    static boolean active(){return ownedScreen!=null;}
    static boolean automaticInputAllowed(){return ownedScreen!=null&&!inputRevoked&&!catalystWindowArmed;}

    /** 只有任务已请求且当前窗口仍是机器窗口时拦截远程原生输入。 */
    static boolean remoteInputTarget(boolean requested,Object overlay,Object current){
        return requested&&overlay!=null&&current!=null&&current!=overlay;
    }

    static TaskFailureFeedback routeFailure(boolean remote,Map<?,?> route){
        return "BLOCKED".equals(route.get("phase"))?TaskFailureFeedback.from(route):null;
    }

    static List<String> routeDetails(boolean remote,Map<?,?> route){
        return remote?TaskFailureFeedback.remoteLines(route):SerialRouteStatus.lines(route);
    }

    void armCatalystWindow(ConfigurationRead.Request request,long generation,Endpoint endpoint,
            Supplier<NativeConfigurationWindow.Ticket> ticket)throws Exception {
        if(catalystWindow!=null||!automaticInputAllowed()||ui.screen()!=screen||!request.matches(host.supplyUiSnapshot())){
            throw new IllegalStateException("催化剂窗口需要本轮正在持有的任务遮罩");
        }
        catalystRequest=request;
        catalystTicket=Objects.requireNonNull(ticket);
        catalystWindow=new NativeContainerConfigurationClient(ui,new NativeContainerConfigurationClient.Owner(){
            public boolean current(){return catalystRequest==request&&!inputRevoked;}
            public NativeConfigurationWindow.Ticket ticket(){return ticket.get();}
            public void mouse(int x,int y,int button,boolean down,int wheel){ }
            public void keyboard(int key,char character,boolean down)throws Exception {
                if(key==1&&down){revoke();}
            }
            public void failed(String reason){TaskRunInputLock.this.failed(new IllegalStateException(reason));}
        });
        try {
            catalystWindow.armCatalyst(request,generation,endpoint,screen);
            catalystWindowArmed=true;
        }catch(Exception|LinkageError error){
            try{releaseCatalystWindow();}catch(ReflectiveOperationException|RuntimeException cleanup){error.addSuppressed(cleanup);}
            throw error;
        }
    }

    boolean catalystWindowConfirmed(String requestId)throws Exception {
        return catalystWindow!=null&&!inputRevoked&&catalystRequest.id.equals(requestId)&&catalystWindow.ready();
    }

    private void releaseCatalystWindow()throws ReflectiveOperationException {
        catalystWindow.close();
        catalystWindow=null;
        catalystRequest=null;
        catalystTicket=null;
        catalystWindowArmed=false;
    }

    void tick(Map<String,Object> state)throws ReflectiveOperationException {
        Object episode=state.get("episode");
        Object serialRunId=state.get("serialSupplyRunId");
        boolean running="READY".equals(state.get("hostState"))
                &&(TaskControlClient.runningTask(state)||Boolean.TRUE.equals(state.get("configuredStartPending"))
                ||Boolean.TRUE.equals(state.get("serialRouteRunning")));
        Object current=ui.screen();
        Map<String,Object> local=host.supplyUiSnapshot();
        Object warning=local.get("bindingWarning");
        if(warning instanceof String&&!warning.equals(shownWarning)){ScreenNotice.alert((String)warning);}
        shownWarning=(String)warning;
        CatalystWindowTransfer requested=host.catalystTransfer();
        if(catalystWindow==null&&requested!=null&&!requested.armed&&!requested.released&&running&&owns(current)){
            try{
                armCatalystWindow(requested.request,requested.generation,requested.endpoint,()->requested.ticket);
                catalystTransfer=requested;
                requested.armed=true;
            }catch(Exception|LinkageError error){
                requested.failedByClient=true;
                if(catalystWindow==null){requested.released=true;}
                revoke();
            }
        }
        if(catalystWindow!=null){
            boolean sameContext=catalystRequest.matches(state);
            NativeConfigurationWindow.Ticket ticket=catalystTicket.get();
            boolean ended=ticket!=null&&ticket.request.id.equals(catalystRequest.id)
                    &&(ticket.state==NativeConfigurationWindow.State.CLOSED||ticket.state==NativeConfigurationWindow.State.FAILED);
            if((!sameContext||ended&&Boolean.TRUE.equals(state.get("defaultContainerReady")))&&catalystWindow.clientClosed()){
                releaseCatalystWindow();
                if(sameContext&&current==null){ui.display(screen);current=ui.screen();}
                if(catalystTransfer!=null){catalystTransfer.released=true;catalystTransfer=null;}
            }else{
                boolean expected=sameContext&&(current==screen||catalystWindow.owns(current)
                        // 服务端可能先因距离关闭容器，下一刻才发布结束票据。禁止确认已关闭的窗口。
                        ||current==null&&(ended||catalystWindow.clientClosed()));
                if(!expected||!running||ended&&ticket.state==NativeConfigurationWindow.State.FAILED){revoke();}
                boolean active=running&&expected&&!inputRevoked;
                if(catalystTransfer!=null){
                    int confirmedWindow=0;
                    if(active&&current!=null&&!ended&&ticket!=null&&ticket.state==NativeConfigurationWindow.State.OPEN){
                        try{
                            if(catalystWindowConfirmed(catalystTransfer.request.id)){confirmedWindow=ticket.windowId;}
                        }catch(Exception|LinkageError error){
                            catalystTransfer.failedByClient=true;revoke();active=false;
                        }
                    }
                    catalystTransfer.clientWindowId=confirmedWindow;
                }
                if(active){focus.retain(ui.settings.get(ui.minecraft));}
                host.confirmSerialInputLock(episode,serialRunId,active);
                if(pauseRequested&&(pauseCommand==null||pauseCommand.equals(state.get("completedCommandId")))){
                    pauseCommand=host.enqueuePause((String)episode,serialRunId);
                }
                return;
            }
        }
        if(!running){
            focus.restore();
            Object report=local.get("bindingReview");
            if(report instanceof BindingReview&&((BindingReview)report).current(local)
                    &&local.get("configurationToken")==null&&(current==null||current==screen)){
                if(!((BindingReview)report).token.equals(shownReport)){
                    if(screen==null){open();}
                    bindingReport=(BindingReview)report;
                    shownReport=bindingReport.token;
                    bindingDialog=new BindingReviewDialog(bindingReport.issues,supplyBookmarkSource);
                    monitor=null;terminal=true;inputRevoked=true;
                    return;
                }
                if(bindingDialog!=null&&current==screen){return;}
            }
            if(bindingDialog!=null){closeSummary();return;}
            if(pendingReviewToken!=null){
                Map<String,Object> summary=host.supplyUiSnapshot();
                String expected=pendingReviewToken;
                // 客户端 tick 与原生窗口事件可能处在相邻刻，只容忍一帧，不沿用旧视图。
                if(!reviewRetried&&summary.get("chainReviewToken")==null&&screen!=null&&current==screen
                        &&"READY".equals(summary.get("hostState"))&&Objects.equals(episode,summary.get("episode"))
                        &&Boolean.FALSE.equals(summary.get("serialRouteRunning"))){
                    reviewRetried=true;return;
                }
                pendingReviewToken=null;pendingReviewRun=null;
                // 只在服务端已撤销本轮执行权、仍是本人的弹窗且对应同一请求时进入配置。
                if(screen!=null&&current==screen&&routeReview!=null&&reviewReady(expected,episode,summary)){
                    String node=(String)summary.get("problemNodeId");
                    closeSummary();
                    routeReview.accept(node,summary);
                    return;
                }
            }
            String result=terminalFailure(state,local,current,screen,
                    Objects.equals(episode,shownFailureEpisode)?shownFailure:null);
            if(result!=null){
                if(screen==null){open();current=screen;}
                shownFailureEpisode=episode;shownFailure=result;
            }
            if(screen!=null&&current==screen&&(state.get("serialRoute") instanceof Map<?,?>||TaskSupplyDialog.prompt(state)!=null)
                    &&!terminalDismissed){
                // 运行权已撤销，停止摘要仍可只读查看；关闭摘要才交还普通世界输入。
                terminal=true;inputRevoked=true;return;
            }
            if(screen!=null){
                ConfigurationGraphInputBridge.detach(screen);
                ownedScreen=null;
                if(current==screen){ui.display(null);}
                screen=null;monitor=null;
            }
            if(supplyDialog!=null){supplyDialog.clear();}
            pauseRequested=false;
            pauseCommand=null;
            return;
        }
        bindingDialog=null;bindingReport=null;shownReport=null;
        if(!Objects.equals(pendingReviewRun,serialRunId)){pendingReviewToken=null;pendingReviewRun=null;}
        terminal=false;
        if(!inputRevoked){terminalDismissed=false;}
        if(screen==null&&current==null){
            open();
            current=ui.screen();
        }else if(current!=screen&&!host.remoteWindowActive()){
            // 第三方窗口出现时请求暂停，保留原容器和光标的所有权。
            pauseRequested=true;
            inputRevoked=true;
        }
        boolean remoteWindow=host.remoteWindowActive()&&current!=null&&current!=screen;
        boolean authorized=screen!=null&&(current==screen||remoteWindow)&&!pauseRequested&&!inputRevoked;
        if(authorized){
            focus.retain(ui.settings.get(ui.minecraft));
        }else{focus.restore();}
        host.confirmSerialInputLock(episode,serialRunId,authorized);
        if(pauseRequested&&(pauseCommand==null||pauseCommand.equals(state.get("completedCommandId")))){
            pauseCommand=host.enqueuePause((String)episode,serialRunId);
        }
    }

    static String terminalFailure(Map<String,Object> state,Map<String,Object> summary,Object current,Object screen,String shown){
        Object episode=state.get("episode"),route=summary.get("serialRoute");
        if(current!=screen||!"READY".equals(summary.get("hostState"))||!(episode instanceof String)
                ||!episode.equals(summary.get("episode"))||!Boolean.FALSE.equals(summary.get("serialRouteRunning"))
                ||Boolean.TRUE.equals(summary.get("configuredStartPending"))||TaskControlClient.runningTask(summary)
                ||summary.get("configurationToken")!=null||!(summary.get("taskMonitor") instanceof TaskMonitor.Snapshot)
                ||!(route instanceof Map<?,?>)||!"BLOCKED".equals(((Map<?,?>)route).get("phase"))
                ||!Objects.equals(route,state.get("serialRoute"))){return null;}
        Object token=((Map<?,?>)route).get("failureReviewToken");
        if(token==null){token=summary.get("serialSupplyRunId");}
        return token instanceof String&&!((String)token).isEmpty()&&!token.equals(shown)?(String)token:null;
    }

    static boolean reviewReady(String expected,Object episode,Map<String,Object> summary){
        return expected!=null&&!expected.isEmpty()&&expected.equals(summary.get("chainReviewToken"))
                &&episode!=null&&episode.equals(summary.get("episode"))
                &&"READY".equals(summary.get("hostState"))&&Boolean.FALSE.equals(summary.get("serialRouteRunning"))
                &&!Boolean.TRUE.equals(summary.get("configuredStartPending"))&&!TaskControlClient.runningTask(summary)
                &&summary.containsKey("problemRecipeId")&&(summary.get("problemRecipeId")==null
                        ||summary.get("problemRecipeId") instanceof Integer&&(Integer)summary.get("problemRecipeId")>=0)
                &&summary.get("problemTreeScope") instanceof String&&!"".equals(summary.get("problemTreeScope"));
    }

    private void open()throws ReflectiveOperationException {
        if(rectangle==null){
            Class<?> keyboard=Class.forName("org.lwjglx.input.Keyboard");
            keyCode=keyboard.getMethod("getEventKey");
            keyDown=keyboard.getMethod("getEventKeyState");
            repeat=keyboard.getMethod("isRepeatEvent");
            rectangle=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),
                    new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
            Class<?> mouse=Class.forName("org.lwjglx.input.Mouse");
            mouseX=mouse.getMethod("getEventX");mouseY=mouse.getMethod("getEventY");
            cursorX=mouse.getMethod("getX");cursorY=mouse.getMethod("getY");
            mouseButton=mouse.getMethod("getEventButton");mouseDown=mouse.getMethod("getEventButtonState");
            mouseWheel=mouse.getMethod("getEventDWheel");
        }
        screen=ConfigurationGraphScreenClass.constructor(ui.screenType,ConfigurationGraphInputBridge.class).newInstance();
        ConfigurationGraphInputBridge.attach(screen,this);
        ownedScreen=screen;
        inputRevoked=false;pauseRequested=false;terminal=false;terminalDismissed=false;detailScroll=0;detailNode=null;lastRoute=null;monitor=null;
        ui.display(screen);
    }

    static Map<?,?> activePrompt(Map<String,Object> state){
        Map<?,?> prompt=TaskSupplyDialog.prompt(state);
        // 可选补料任务仍由原界面处理。无可选项的终态并回监控，保留查看路线和缺料明细。
        if(prompt!=null&&"UNAVAILABLE".equals(prompt.get("phase"))&&Boolean.FALSE.equals(state.get("serialRouteRunning"))
                &&state.get("taskMonitor") instanceof TaskMonitor.Snapshot&&state.get("serialRoute") instanceof Map<?,?>){return null;}
        return prompt;
    }

    boolean draw(Object current)throws ReflectiveOperationException {
        if(!owns(current)){return false;}
        int width=ui.width(current),height=ui.height(current);
        if(bindingDialog!=null){
            int[] mouse=pointer(width,height,cursorX,cursorY);
            bindingDialog.draw(ui,current,width,height,mouse[0],mouse[1]);
            return true;
        }
        Map<String,Object> state=host.supplyUiSnapshot();
        Map<?,?> supply=activePrompt(state);
        if(supply!=null){
            monitor=null;
            if(supplyDialog==null){supplyDialog=new TaskSupplyDialog(ui,rectangle);}
            int[] mouse=pointer(width,height,cursorX,cursorY);
            supplyDialog.draw(current,supply,width,height,mouse[0],mouse[1],
                    state.get("supplyBookmarkSource"),supplyBookmarkSource);
            return true;
        }
        if(supplyDialog==null){supplyDialog=new TaskSupplyDialog(ui,rectangle);}
        else{supplyDialog.clear();}
        int panelWidth=TaskMonitorView.panelWidth(width);
        Object route=state.get("serialRoute");
        boolean remote=Boolean.TRUE.equals(state.get("remote"));
        if(monitor==null||!monitor.current(state)||!Objects.equals(route,lastRoute)||lastBindingNotes!=state.get("bindingNotes")){
            lastBindingNotes=state.get("bindingNotes");
            lastRoute=route;
            String currentNode=route instanceof Map<?,?>?String.valueOf(((Map<?,?>)route).get("reviewNodeId")):null;
            if(!Objects.equals(currentNode,detailNode)){detailScroll=0;detailNode=currentNode;}
            // 名称解析随节点快照更新，不在每一绘制帧重复查询注册表。
            Map<?,?> summary=route instanceof Map<?,?>?(Map<?,?>)route:Collections.emptyMap();
            failure=routeFailure(remote,summary);
            failureItems=new ArrayList<>();
            bookmarkFailedRow=-1;
            if(failure!=null){
                detailScroll=0;
                for(TaskFailureFeedback.Item item:failure.items){
                    failureItems.add(TaskSupplyDialog.resourceDisplay(item.identity,state.get("supplyBookmarkSource"),supplyBookmarkSource));
                }
            }
            details=failure==null?routeDetails(remote,summary):Collections.emptyList();
            detailWidth=-1;
        }
        int available=Math.max(1,panelWidth-24);
        if(detailWidth!=available){
            if(failure!=null){
                // 错误步骤、原因、处理建议与物品共用滚动区和命中坐标。
                fittedDetails=failure.wrap(available,ui::textWidth);
            }else if(remote){
                fittedDetails=TaskFailureFeedback.wrapLines(details,available,ui::textWidth);
            }else{
                fittedDetails=new ArrayList<>();
                for(String detail:details){fittedDetails.add(detail.startsWith("缺料 ")
                        ?SerialRouteStatus.fitQuantity(detail,available,ui::textWidth)
                        :SerialRouteStatus.fitTarget(detail,available,ui::textWidth));}
            }
            if(lastBindingNotes instanceof List<?>){
                fittedDetails=new ArrayList<>(fittedDetails);
                for(Object note:(List<?>)lastBindingNotes){
                    fittedDetails.add(SerialRouteStatus.fitTarget(String.valueOf(note),available,ui::textWidth));
                }
            }
            detailWidth=available;
        }
        if(monitor==null){monitor=new TaskMonitorView(ui,rectangle,supplyDialog);}
        TaskMonitorView.Layout frame=monitor.layout(state,width,height,detailCount(),failure!=null,terminal);
        detailScroll=Math.min(detailScroll,Math.max(0,detailCount()-frame.details));
        int[] mouse=pointer(width,height,cursorX,cursorY);
        ui.push.invoke(null,0x46101);
        try{
            monitor.draw(route instanceof Map<?,?>?(Map<?,?>)route:Collections.emptyMap(),pauseRequested,
                    mouse[0],mouse[1],state.get("supplyBookmarkSource"),supplyBookmarkSource,detailScroll);
            for(int row=0;row<frame.details;row++){
                int index=detailScroll+row,top=frame.detailY+rowHeight()*row;
                if(index<fittedDetails.size()){ui.text(fittedDetails.get(index),frame.x+10,top,available);}
                else{drawFailureItem(index-fittedDetails.size(),frame.x+10,top,available);}
            }
            int hovered=hoveredFailureRow(frame.x,frame.detailY-36,frame.details,mouse[0],mouse[1]);
            if(hovered>=0){drawFailureTooltip(current,hovered,mouse[0],mouse[1]);}
            else{monitor.tooltip(current,mouse[0],mouse[1]);}
        }finally{ui.pop.invoke(null);}
        return true;
    }

    @Override public boolean valid(Object current)throws ReflectiveOperationException {
        return owns(current)&&ui.screen()==current;
    }
    private int detailCount(){return fittedDetails.size()+failureItems.size();}
    private int rowHeight(){return failure==null?14:FAILURE_ROW_HEIGHT;}

    private void drawFailureItem(int index,int x,int y,int available)throws ReflectiveOperationException {
        TaskFailureFeedback.Item item=failure.items.get(index);
        GameDisplayNames.Display display=failureItems.get(index);
        String amount=item.fluid?item.amount+" mB":"×"+item.amount;
        int amountWidth=ui.textWidth(amount);
        if(display.stack!=null){
            try{
                if(drawItem==null){
                    drawItem=Class.forName("codechicken.nei.guihook.GuiContainerManager").getMethod("drawItem",
                            int.class,int.class,Class.forName("net.minecraft.item.ItemStack"),boolean.class,String.class);
                }
                drawItem.invoke(null,x,y+1,display.stack,false,"");
            }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){ui.text("?",x+3,y+5,12);}
        }
        ui.text(display.name,x+20,y+5,Math.max(0,available-24-amountWidth));
        ui.text(amount,x+Math.max(20,available-amountWidth),y+5,amountWidth);
    }

    private void drawFailureTooltip(Object current,int row,int mx,int my){
        try{
            GameDisplayNames.Display display=failureItems.get(row);
            if(display.stack!=null){
                if(itemTooltip==null){
                    itemTooltip=TaskSupplyDialog.nativeTooltip(ui.screenType);
                }
                if(bookmarkFailedRow!=row){itemTooltip.invoke(current,display.stack,mx,my);}
            }
            if(bookmarkFailedRow==row){
                if(plainTooltip==null){plainTooltip=TaskSupplyDialog.screenMethod(ui.screenType,
                        new Class<?>[]{List.class,int.class,int.class},"drawHoveringText","func_146283_a");}
                plainTooltip.invoke(current,Collections.singletonList("无法收藏，请检查 NEI 书签。"),mx,my);
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
            // 物品的第三方提示异常时，任务停止摘要仍可关闭或检查配置。
        }
    }

    private int hoveredFailureRow(int x,int y,int rows,int mx,int my){
        int index=failureIconRow(x,y,rows,mx,my);
        return failure==null?-1:failureItemIndex(index,detailScroll,fittedDetails.size(),failureItems.size());
    }

    static int failureItemIndex(int row,int scroll,int textRows,int items){
        int index=scroll+row-textRows;
        return row<0||index<0||index>=items?-1:index;
    }

    static int failureIconRow(int x,int y,int rows,int mx,int my){
        int relativeY=my-(y+36);
        int inRow=relativeY%FAILURE_ROW_HEIGHT;
        if(mx<x+10||mx>=x+26||relativeY<1||relativeY>=rows*FAILURE_ROW_HEIGHT||inRow==0||inRow>16){return -1;}
        return relativeY/FAILURE_ROW_HEIGHT;
    }
    @Override public void mouse()throws ReflectiveOperationException {
        int height=ui.height(screen),wheel=((Number)mouseWheel.invoke(null)).intValue();
        if(bindingDialog!=null){
            if(wheel!=0){bindingDialog.scroll(wheel);return;}
            if(!Boolean.TRUE.equals(mouseDown.invoke(null))||!Integer.valueOf(0).equals(mouseButton.invoke(null))){return;}
            int[] mouse=pointer(ui.width(screen),height,mouseX,mouseY);
            int index=bindingDialog.click(mouse[0],mouse[1],ui.width(screen),height);
            if(index==-2){closeSummary();return;}
            if(index<0||routeReview==null){return;}
            Map<String,Object> summary=bindingReport.selection(index,host.supplyUiSnapshot());
            if(summary==null){ui.chat("失效列表已过期，请重新开始任务核对");return;}
            bindingReport=null;
            closeSummary();
            routeReview.accept((String)summary.get("problemNodeId"),summary);
            return;
        }
        Map<String,Object> state=host.supplyUiSnapshot();
        Map<?,?> supply=activePrompt(state);
        if(supply!=null){
            if(supplyDialog==null){return;}
            int width=ui.width(screen);
            if(wheel!=0){
                int[] mouse=pointer(width,height,mouseX,mouseY);
                supplyDialog.scroll(supply,width,height,mouse[0],mouse[1],wheel);
                return;
            }
            int button=((Number)mouseButton.invoke(null)).intValue();
            if(button<0||!Boolean.TRUE.equals(mouseDown.invoke(null))){return;}
            int[] mouse=pointer(width,height,mouseX,mouseY);
            if(supplyDialog.bookmark(supply,width,height,mouse[0],mouse[1],button-100,
                    state.get("supplyBookmarkSource"),supplyBookmarkSource)){return;}
            if(button==1){supplyDialog.rightClick(supply,width,height,mouse[0],mouse[1]);return;}
            if(button!=0){return;}
            if(supplyDialog.click(supply,width,height,mouse[0],mouse[1],host)){
                inputRevoked=true;
                focus.restore();
                if(terminal){closeSummary();}
            }else{
                String token=supplyDialog.takeReviewToken();
                if(token!=null){pendingReviewToken=token;pendingReviewRun=state.get("serialSupplyRunId");reviewRetried=false;}
            }
            return;
        }
        int width=ui.width(screen);
        TaskMonitorView.Layout frame=monitor==null||!monitor.current(state)?null:monitor.shown(width,height,terminal);
        if(frame==null){return;}
        int[] mouse=pointer(width,height,mouseX,mouseY);
        int mx=mouse[0],my=mouse[1];
        if(wheel!=0){
            if(!monitor.scrollGrid(mx,my,wheel)){
                detailScroll=Math.max(0,Math.min(detailCount()-frame.details,detailScroll+(wheel>0?-1:1)));
            }
            return;
        }
        if(!Boolean.TRUE.equals(mouseDown.invoke(null))||!Integer.valueOf(0).equals(mouseButton.invoke(null))){return;}
        int action=frame.action(mx,my,terminal);
        if(action==TaskMonitorView.REVIEW&&routeReview!=null){
            if(!Objects.equals(lastRoute,state.get("serialRoute"))){return;}
            Object node=lastRoute instanceof Map<?,?>?((Map<?,?>)lastRoute).get("reviewNodeId"):null;
            closeSummary();routeReview.accept(node instanceof String?(String)node:null,state);
        }else if(action==TaskMonitorView.CLOSE){closeSummary();}
        else if(action==TaskMonitorView.STOP){revoke();}
    }
    @Override public void keyboard()throws ReflectiveOperationException {
        boolean down=Boolean.TRUE.equals(keyDown.invoke(null)),repeating=Boolean.TRUE.equals(repeat.invoke(null));
        int code=((Number)keyCode.invoke(null)).intValue();
        if(bindingDialog!=null){
            if(down&&!repeating&&code==1){closeSummary();}
            return;
        }
        Map<String,Object> state=host.supplyUiSnapshot();
        Map<?,?> supply=activePrompt(state);
        if(supply!=null&&down&&!repeating){
            if(code==1){
                if(supplyDialog!=null&&supplyDialog.dismissPreview(supply)){return;}
                if(TaskSupplyDialog.chainPrompt(supply)){
                    pendingReviewToken=null;pendingReviewRun=null;
                }
                inputRevoked=true;
                focus.restore();
                if(supplyDialog!=null){supplyDialog.cancel(supply,host);}
                else{host.respondToSerialSupply((String)supply.get("token"),"cancel",-1);}
                if(terminal){closeSummary();}
                return;
            }
            if(supplyDialog!=null){
                int width=ui.width(screen),height=ui.height(screen);
                int[] mouse=pointer(width,height,cursorX,cursorY);
                if(supplyDialog.bookmark(supply,width,height,mouse[0],mouse[1],code,
                        state.get("supplyBookmarkSource"),supplyBookmarkSource)){return;}
            }
        }
        if(down&&!repeating&&code==1){if(terminal){closeSummary();}else{revoke();}return;}
        if(down&&!repeating&&terminal&&monitor!=null&&monitor.current(state)&&Objects.equals(lastRoute,state.get("serialRoute"))){
            int width=ui.width(screen),height=ui.height(screen);
            TaskMonitorView.Layout frame=monitor.shown(width,height,terminal);
            if(frame==null){return;}
            int[] mouse=pointer(width,height,cursorX,cursorY);
            int hovered=hoveredFailureRow(frame.x,frame.detailY-36,frame.details,mouse[0],mouse[1]);
            String identity=hovered>=0?failure.items.get(hovered).identity:monitor.hovered(mouse[0],mouse[1]);
            if(identity!=null){
                try{
                    Object source=state.get("supplyBookmarkSource"),root=supplyBookmarkSource.get();
                    boolean bookmarked=source instanceof NeiSupplyCatalog.Candidate
                            ?((NeiSupplyCatalog.Candidate)source).bookmark(identity,code,root)
                            :NeiSupplyCatalog.bookmark(identity,code,root);
                    if(bookmarked){
                        bookmarkFailedRow=-1;monitor.bookmarkFailed(null);return;
                    }
                }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                    bookmarkFailedRow=hovered;monitor.bookmarkFailed(identity);return;
                }
            }
        }
        if(!repeating){
            Object settings=ui.settings.get(ui.minecraft);
            if(down&&code>0&&code==ui.code(ui.fullscreenBinding.get(settings))){
                // 原生全屏切换可能保存选项，保存时使用玩家原值。
                focus.restore();
                ui.fullscreenKey(code,true);
            }
        }
    }
    private int[] pointer(int width,int height,Method x,Method y)throws ReflectiveOperationException {
        int displayWidth=ui.displayWidth.getInt(ui.minecraft),displayHeight=ui.displayHeight.getInt(ui.minecraft);
        if(displayWidth<=0||displayHeight<=0){return new int[]{-1,-1};}
        int mx=(int)(((Number)x.invoke(null)).longValue()*width/displayWidth);
        int my=height-1-(int)(((Number)y.invoke(null)).longValue()*height/displayHeight);
        return new int[]{mx,my};
    }
    private void closeSummary()throws ReflectiveOperationException {
        if(bindingReport!=null){host.dismissBindings(bindingReport);}
        bindingReport=null;bindingDialog=null;
        focus.restore();
        pendingReviewToken=null;pendingReviewRun=null;
        pauseRequested=false;pauseCommand=null;
        terminalDismissed=true;inputRevoked=true;ConfigurationGraphInputBridge.detach(screen);
        ownedScreen=null;if(ui.screen()==screen){ui.display(null);}screen=null;monitor=null;
        if(supplyDialog!=null){supplyDialog.clear();}
    }
    void revoke()throws IllegalAccessException {
        pendingReviewToken=null;pendingReviewRun=null;
        pauseRequested=true;inputRevoked=true;
        if(catalystTransfer!=null){catalystTransfer.clientWindowId=0;catalystTransfer.failedByClient=true;}
        focus.restore();
    }
    void restoreFocusSetting()throws IllegalAccessException {focus.restore();}
    @Override public void failed(Throwable error){
        try{revoke();}catch(IllegalAccessException cleanup){error.addSuppressed(cleanup);}
        ScreenNotice.alert("任务输入异常，已请求停止，请核对任务状态。");
    }
}
