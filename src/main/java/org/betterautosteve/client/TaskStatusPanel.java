package org.betterautosteve.client;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import org.apache.logging.log4j.Logger;

/** 被动状态面板：客户端tick准备纯文字，绘制帧只消费缓存，不授予执行权限。 */
public final class TaskStatusPanel {
    private static volatile WeakReference<TaskStatusPanel> latest=new WeakReference<TaskStatusPanel>(null);
    interface Access extends MonitorStyle.Rect {
        Context context() throws ReflectiveOperationException;
        int width(String value) throws ReflectiveOperationException;
        void begin() throws ReflectiveOperationException;
        void end() throws ReflectiveOperationException;
        void scaled(int zoom,ConfigurationMenuMatrix.Drawing drawing) throws ReflectiveOperationException;
        void text(String value,int x,int y,int color) throws ReflectiveOperationException;
        void notice(String value) throws ReflectiveOperationException;
    }
    static final class Context {
        final Object world; final String player; final int dimension,fontHeight; final boolean gui,hidden;
        Context(Object world,String player,int dimension,boolean gui,boolean hidden,int fontHeight) {
            this.world=world;this.player=player;this.dimension=dimension;this.gui=gui;this.hidden=hidden;this.fontHeight=fontHeight;
        }
    }
    private final Supplier<Map<String,Object>> snapshots;
    private final Supplier<String> pause;
    private final Runnable recovered;
    private final Access access;
    private final Logger log;
    private WeakReference<Object> world=new WeakReference<Object>(null);
    private String episode,excludedEpisode,lastReason;
    private Map<?,?> lastRuntime;
    private String lastMovementWait;
    private String lastHostError;
    private String lastProtocol;
    private List<String> content=Collections.emptyList(),lines=Collections.emptyList();
    private boolean visible,disabled,reported,pauseQueued;
    private int pauseAttempts,retryTicks,fontHeight=9,titleColor=MonitorStyle.BLUE,width=-1,height=-1,left,top,panelWidth,panelHeight;
    private final long[] prepareSamples=new long[256],renderSamples=new long[256];
    private int prepareIndex,prepareCount,renderIndex,renderCount;

    public TaskStatusPanel(Supplier<Map<String,Object>> snapshots,Supplier<String> pause,Logger log) throws ReflectiveOperationException {
        this(snapshots,new ReflectiveAccess(),pause,log);
    }
    public TaskStatusPanel(Supplier<Map<String,Object>> snapshots,Supplier<String> pause,Runnable recovered,Logger log) throws ReflectiveOperationException {
        this(snapshots,new ReflectiveAccess(),pause,recovered,log);
    }
    TaskStatusPanel(Supplier<Map<String,Object>> snapshots,Access access,Supplier<String> pause,Logger log) {
        this(snapshots,access,pause,()->{},log);
    }
    TaskStatusPanel(Supplier<Map<String,Object>> snapshots,Access access,Supplier<String> pause,Runnable recovered,Logger log) {
        this.snapshots=Objects.requireNonNull(snapshots);this.access=Objects.requireNonNull(access);
        this.pause=Objects.requireNonNull(pause);this.recovered=Objects.requireNonNull(recovered);this.log=log;
        latest=new WeakReference<TaskStatusPanel>(this);
    }
    @SubscribeEvent public void clientTick(TickEvent.ClientTickEvent event) { if(event.phase==TickEvent.Phase.END){tick();} }
    @SubscribeEvent public void render(RenderGameOverlayEvent.Post event) {
        if(event.type!=RenderGameOverlayEvent.ElementType.ALL || !visible || disabled){return;}
        try {
            ReflectiveAccess nativeAccess=(ReflectiveAccess)access;
            Object resolution=nativeAccess.resolution.get(event);
            draw(((Number)nativeAccess.scaledWidth.invoke(resolution)).intValue(),((Number)nativeAccess.scaledHeight.invoke(resolution)).intValue(),
                    ((Number)nativeAccess.scaleFactor.invoke(resolution)).intValue());
        } catch(Exception | LinkageError error){disable(error);}
    }
    void tick() {
        long started=System.nanoTime();
        try{prepare();}finally{record(false,System.nanoTime()-started);}
    }
    private void prepare() {
        if(disabled){
            reportFailure();if(++retryTicks<20){return;}
            // 仅复查被动显示；未成功绘制前Host停止门仍保持，不自动恢复任务。
            retryTicks=0;disabled=false;
        }
        try {
            Context context=access.context();
            // 暂时无世界只隐藏；同一真实世界返回后允许重新绘制，不永久拉黑当前episode。
            if(context.world==null){clear();return;}
            if(world.get()!=context.world){if(episode!=null){excludedEpisode=episode;}world=new WeakReference<Object>(context.world);clear();}
            Map<String,Object> source=snapshots.get();
            String nextEpisode=text(source,"episode");
            if(source==null || source.isEmpty() || nextEpisode.isEmpty() || nextEpisode.equals(excludedEpisode)
                    || !Objects.equals(context.player,source.get("playerUuid"))
                    || !(source.get("dimension") instanceof Number) || ((Number)source.get("dimension")).intValue()!=context.dimension) { clear();return; }
            episode=nextEpisode;
            Object value=source.get("serialRoute");
            boolean serial=value instanceof Map<?,?>;
            if(!serial){value=source.get("runtime");}
            if(!(value instanceof Map<?,?>)){clear();return;}
            Map<?,?> runtime=(Map<?,?>)value;
            String reason=text(runtime,"reason");
            String hostError=text(source,"commandError");if(hostError.isEmpty()){hostError=text(source,"hostError");}
            String movement=hostError.isEmpty()?text(source,"movementWait"):"";
            String protocol=RemoteProtocolClient.status();
            if(!runtime.equals(lastRuntime)||!movement.equals(lastMovementWait)||!Objects.equals(reason,lastReason)||!Objects.equals(hostError,lastHostError)||!Objects.equals(protocol,lastProtocol)) {
                lastMovementWait=movement;
                lastRuntime=runtime;lastReason=reason;lastHostError=hostError;lastProtocol=protocol;content=serial?describeSerial(runtime,hostError):describe(runtime,hostError);width=-1;
                if(!movement.isEmpty()&&content.size()>1){
                    List<String> waiting=new ArrayList<>(content);
                    if(serial){waiting.remove(waiting.size()-1);waiting.add(1,movement);}
                    else{waiting.set(1,movement);}
                    content=waiting;
                }
            }
            int nativeHeight=Math.max(1,Math.min(32,context.fontHeight));
            if(nativeHeight!=fontHeight){fontHeight=nativeHeight;width=-1;}
            visible=!context.gui&&!context.hidden&&!content.isEmpty();
        } catch(Exception | LinkageError error){disable(error);reportFailure();}
    }
    void draw(int screenWidth,int screenHeight) {draw(screenWidth,screenHeight,2);}
    void draw(int screenWidth,int screenHeight,int scaleFactor) {
        if(!visible || disabled){return;}
        long started=System.nanoTime();boolean begun=false,attempted=false,drawn=false;
        try {
            // Small至少使用Normal的实际字号；背景、边距及裁剪一起在受管矩阵内缩放。
            int zoom=scaleFactor==1?2:1,logicalWidth=screenWidth/zoom,logicalHeight=screenHeight/zoom;
            if(width!=logicalWidth || height!=logicalHeight){layout(logicalWidth,logicalHeight);}
            if(lines.isEmpty()){return;}
            attempted=true;access.begin();begun=true;
            access.scaled(zoom,()->{
                MonitorStyle.bevel(access,left,top,panelWidth,panelHeight,MonitorStyle.PANEL,false);
                access.rectangle(left+2,top+4,left+4,top+4+fontHeight,titleColor);
                access.text(lines.get(0),left+6,top+4,titleColor);
                if(lines.size()>1){
                    int slotY=top+fontHeight+6;
                    MonitorStyle.bevel(access,left+3,slotY,panelWidth-6,top+panelHeight-slotY-3,MonitorStyle.DARK,true);
                    for(int i=1;i<lines.size();i++){access.text(lines.get(i),left+6,top+7+i*(fontHeight+1),MonitorStyle.WHITE);}
                }
            });
            drawn=true;
        } catch(Exception | LinkageError error){disable(error);}
        finally {if(begun){try{access.end();}catch(Exception | LinkageError error){disable(error);}}if(attempted){record(true,System.nanoTime()-started);}}
        if(drawn&&!disabled&&pauseQueued){
            try{recovered.run();pauseQueued=false;reported=false;pauseAttempts=0;}
            catch(RuntimeException|LinkageError error){disable(error);}
        }
    }
    private synchronized void record(boolean rendering,long elapsed) {
        if(rendering){renderSamples[renderIndex]=Math.max(0,elapsed);renderIndex=(renderIndex+1)%256;renderCount=Math.min(256,renderCount+1);}
        else{prepareSamples[prepareIndex]=Math.max(0,elapsed);prepareIndex=(prepareIndex+1)%256;prepareCount=Math.min(256,prepareCount+1);}
    }
    /** 只在显式诊断请求时复制及排序；这些是本面板CPU耗时，不是完整帧或服务端分位数。 */
    public static Map<String,Object> measurements() {
        TaskStatusPanel current=latest.get();long[] preparing=new long[0],rendering=new long[0];
        if(current!=null){synchronized(current){preparing=Arrays.copyOf(current.prepareSamples,current.prepareCount);rendering=Arrays.copyOf(current.renderSamples,current.renderCount);}}
        Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("scope","status-panel CPU only");result.put("capacity",256);
        result.put("prepare",summary(preparing));result.put("render",summary(rendering));return Collections.unmodifiableMap(result);
    }
    private static Map<String,Object> summary(long[] values) {
        Arrays.sort(values);Map<String,Object> result=new LinkedHashMap<String,Object>();result.put("samples",values.length);
        result.put("p50Micros",values.length==0?null:values[(values.length-1)/2]/1000.0);
        result.put("p95Micros",values.length==0?null:values[(int)Math.ceil(values.length*0.95)-1]/1000.0);
        result.put("maxMicros",values.length==0?null:values[values.length-1]/1000.0);return Collections.unmodifiableMap(result);
    }
    private static int statusColor(String phase,String hostError){
        if(!hostError.isEmpty()||"BLOCKED".equals(phase)){return MonitorStyle.RED;}
        if("PAUSED".equals(phase)){return MonitorStyle.GOLD;}
        if("COMPLETED".equals(phase)){return MonitorStyle.GREEN;}
        return MonitorStyle.BLUE;
    }
    private List<String> describe(Map<?,?> runtime,String hostError) {
        String phase=text(runtime,"phase"),status;
        titleColor=statusColor(phase,hostError);
        if("IDLE".equals(phase) || (runtime.get("taskId")==null && !"COMPLETED".equals(phase))){
            if(!hostError.isEmpty()){List<String> idle=new ArrayList<>();idle.add("Better Auto Steve · 入口暂不可用");addProtocol(idle);idle.add("原因："+reason(hostError));return Collections.unmodifiableList(idle);}
            titleColor=MonitorStyle.BLUE;
            List<String> idle=new ArrayList<>();idle.add("Better Auto Steve · 待命");addProtocol(idle);return Collections.unmodifiableList(idle);
        }
        if("BLOCKED".equals(phase)){status="已停止";}
        else if("PAUSED".equals(phase)){status="已暂停";}
        else if("COMPLETED".equals(phase)){status="已完成";}
        else{status="执行中";}
        String progress="";
        Object completed=runtime.get("completedBatches"),targetCount=runtime.get("targetBatches");
        if(completed instanceof Number && targetCount instanceof Number && ((Number)completed).longValue()>=0
                && ((Number)targetCount).longValue()>0 && ((Number)completed).longValue()<=((Number)targetCount).longValue()){
            progress=" 配方"+((Number)completed).longValue()+"/"+((Number)targetCount).longValue()+"份";
        }
        List<String> result=new ArrayList<String>();result.add("Better Auto Steve · "+status+progress);
        String action=text(runtime,"currentAction");
        if("WRITE_CHECKPOINT".equals(phase) || "WRITE_PENDING".equals(phase) || "WRITE_CONFIRMED".equals(phase)){action=action+"（等待保存确认）";}
        result.add("当前："+(action.isEmpty()?status:clean(action)));
        addProtocol(result);
        String target=text(runtime,"currentTarget");if(!target.isEmpty()){result.add("目标："+clean(target));}
        // 回执数与预计量不能证明确认写成功；只展示协调器明确发布的确认结果。
        String confirmed=text(runtime,"lastConfirmedResult");result.add("最近："+(confirmed.isEmpty()?"尚无已确认结果":clean(confirmed)));
        String reason=reason(text(runtime,"reason"));
        if(!hostError.isEmpty()){reason=reason(hostError);}
        else if(runtime.get("missingMaterials") instanceof Map<?,?>){
            StringBuilder missing=new StringBuilder();int count=0;
            for(Map.Entry<?,?> entry:((Map<?,?>)runtime.get("missingMaterials")).entrySet()){
                if(!(entry.getKey() instanceof String)||!(entry.getValue() instanceof Number)||((Number)entry.getValue()).longValue()<=0){continue;}
                if(count++==3){missing.append("等");break;}if(missing.length()>0){missing.append("、");}
                missing.append(ConfigurationClient.itemLabel((String)entry.getKey())).append(" × ").append(entry.getValue());
            }
            if(missing.length()>0){reason="缺少 "+missing+"；"+reason;}
        }
        if(("BLOCKED".equals(phase)||"PAUSED".equals(phase)||!hostError.isEmpty())&&!reason.isEmpty()){result.add("原因："+reason);}
        return Collections.unmodifiableList(result);
    }
    private List<String> describeSerial(Map<?,?> route,String hostError){
        String phase=text(route,"phase");
        titleColor=statusColor(phase,hostError);
        List<String> result=new ArrayList<String>();
        result.add("Better Auto Steve · 操作路线");addProtocol(result);
        if(route.get("rounds") instanceof Number){result.add("已完成 "+route.get("rounds")+" 轮");}
        if(hostError.isEmpty()){
            for(String detail:SerialRouteStatus.lines(route)){result.add(detail.startsWith("缺料 ")?clean(detail):reason(detail));}
        }else{result.add(reason(hostError));}
        return Collections.unmodifiableList(result);
    }
    private void layout(int screenWidth,int screenHeight) throws ReflectiveOperationException {
        width=screenWidth;height=screenHeight;lines=Collections.emptyList();
        panelWidth=Math.min(176,screenWidth/2-20);
        if(panelWidth<48 || screenHeight<96){return;}
        int available=panelWidth-12,maxLines=screenHeight<230?2:6;
        List<String> chosen=content;
        if(maxLines==2 && content.size()>2){
            chosen=new ArrayList<String>();chosen.add(content.get(0));
            String last=content.get(content.size()-1);
            chosen.add(content.stream().filter(line->line.startsWith("缺料 ")).findFirst()
                    .orElse(last.startsWith("原因：")?last:content.get(1)));
        }
        List<String> result=new ArrayList<String>();
        for(int i=0;i<chosen.size() && result.size()<maxLines;i++){
            String value=chosen.get(i);
            // 窄屏优先显示任务状态与批次，避免英文模组名挤掉进度。
            String prefix="Better Auto Steve · ";
            if(i==0 && value.startsWith(prefix) && access.width(value)>available){
                value=value.substring(prefix.length());
            }
            if(i==chosen.size()-1 && value.startsWith("原因：") && result.size()+1<maxLines){
                String first=fit(value,available,false);result.add(first);
                if(first.length()<value.length()){result.add(fit(value.substring(first.length()),available,true));}
            }else{result.add(fit(value,available,true));}
        }
        panelHeight=12+result.size()*(fontHeight+1);
        if(panelHeight>screenHeight-12){return;}
        left=screenWidth-panelWidth-6;
        top=Math.max(6,Math.min(Math.max(96,screenHeight/2-panelHeight/2),screenHeight-64-panelHeight));
        if(top+panelHeight>screenHeight-6){return;}
        lines=Collections.unmodifiableList(result);
    }
    private String fit(String value,int available,boolean ellipsis) throws ReflectiveOperationException {
        value=value.startsWith("缺料 ")?SerialRouteStatus.fitQuantity(value,available,access::width)
                :SerialRouteStatus.fitTarget(value,available,access::width);
        if(access.width(value)<=available){return value;}
        String ending=ellipsis?"…":"";int end=0;
        while(end<value.length()){
            int next=end+Character.charCount(value.codePointAt(end));
            if(access.width(value.substring(0,next)+ending)>available){break;}end=next;
        }
        return value.substring(0,end)+ending;
    }
    static String clean(String value) {
        value=boundedInput(value);
        StringBuilder result=new StringBuilder();
        for(int i=0;i<value.length() && result.codePointCount(0,result.length())<160;){
            int point=value.codePointAt(i);i+=Character.charCount(point);
            if(point==167){if(i<value.length()){i+=Character.charCount(value.codePointAt(i));}continue;}
            if(!Character.isISOControl(point) && !(point>=0xD800&&point<=0xDFFF)){result.appendCodePoint(point);}
        }
        return result.toString();
    }
    private static String boundedInput(String value) {
        // 先限制输入工作量；满格式码或控制码也不能让清理遍历整段外部文本。
        int end=0;
        for(int points=0;points<2048 && end<value.length();points++){end+=Character.charCount(value.codePointAt(end));}
        return end==value.length()?value:value.substring(0,end);
    }
    private static String reason(String raw) {
        raw=boundedInput(raw);
        return clean(raw.replaceAll("[A-Za-z_$][A-Za-z0-9_.$]*(?:Exception|Error):?\\s*","")
                .replaceAll("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}","")
                .replace("WAL","确认记录").replace("运行停止：", ""));
    }
    private static String text(Map<?,?> source,String key){Object value=source==null?null:source.get(key);return value instanceof String?(String)value:"";}
    private static void addProtocol(List<String> lines){if(RemoteProtocolClient.state()!=0){lines.add("协议："+clean(RemoteProtocolClient.status()));}}
    private void clear(){visible=false;content=Collections.emptyList();lines=Collections.emptyList();lastRuntime=null;lastReason=null;lastHostError=null;lastProtocol=null;width=-1;}
    private void disable(Throwable error){boolean first=!disabled&&!reported;disabled=true;retryTicks=0;clear();if(first&&log!=null){log.error("Better Auto Steve小面板已停用；将在客户端tick通知并请求暂停。",error);}}
    private void reportFailure(){
        if(!reported){reported=true;try{access.notice("Better Auto Steve小面板不可用，正在请求暂停任务；请核对任务状态。");}catch(Exception | LinkageError ignored){/* 通知失败不递归，原错误仅记录一次。 */}}
        if(!pauseQueued && pauseAttempts++<3){try{pauseQueued=pause.get()!=null;}catch(RuntimeException | LinkageError ignored){/* 专用粘性停止不依赖普通命令队列，异常时仍限制通知重试。 */}}
    }

    private static final class ReflectiveAccess implements Access {
        final Object minecraft;
        final Field player,world,screen,settings,font,hideGui,dimension,fontHeight,resolution;
        final Method uniqueId,measure,drawText,drawRect,scaledWidth,scaledHeight,scaleFactor,push,pop;
        final ConfigurationMenuMatrix matrix;
        Object renderer;
        ReflectiveAccess() throws ReflectiveOperationException {
            Class<?> game=Class.forName("net.minecraft.client.Minecraft"),fonts=Class.forName("net.minecraft.client.gui.FontRenderer");
            minecraft=method(game,new Class<?>[0],"getMinecraft","func_71410_x").invoke(null);
            player=field(game,"thePlayer","field_71439_g");world=field(game,"theWorld","field_71441_e");
            screen=field(game,"currentScreen","field_71462_r");settings=field(game,"gameSettings","field_71474_y");font=field(game,"fontRenderer","fontRendererObj","field_71466_p");
            hideGui=field(Class.forName("net.minecraft.client.settings.GameSettings"),"hideGUI","field_74319_N");
            Class<?> actor=Class.forName("net.minecraft.entity.player.EntityPlayer");
            dimension=field(actor,"dimension","field_71093_bK");uniqueId=method(actor,new Class<?>[0],"getUniqueID","func_110124_au");
            fontHeight=field(fonts,"FONT_HEIGHT","field_78288_b");measure=method(fonts,new Class<?>[]{String.class},"getStringWidth","func_78256_a");
            drawText=method(fonts,new Class<?>[]{String.class,int.class,int.class,int.class},"drawString","func_78276_b");
            drawRect=method(Class.forName("net.minecraft.client.gui.Gui"),new Class<?>[]{int.class,int.class,int.class,int.class,int.class},"drawRect","func_73734_a");
            resolution=RenderGameOverlayEvent.class.getField("resolution");Class<?> scale=Class.forName("net.minecraft.client.gui.ScaledResolution");
            scaledWidth=method(scale,new Class<?>[0],"getScaledWidth","func_78326_a");scaledHeight=method(scale,new Class<?>[0],"getScaledHeight","func_78328_b");
            scaleFactor=method(scale,new Class<?>[0],"getScaleFactor","func_78325_e");matrix=new ConfigurationMenuMatrix();
            Class<?> attributes;
            // 当前Angelica维护自己的GL缓存，不能绕过它只恢复驱动状态。
            try{attributes=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMAttribStack");}catch(ClassNotFoundException absent){attributes=Class.forName("org.lwjgl.opengl.GL11");}
            push=method(attributes,new Class<?>[]{int.class},"glPushAttrib");pop=method(attributes,new Class<?>[0],"glPopAttrib");
        }
        public Context context() throws ReflectiveOperationException {
            Object currentPlayer=player.get(minecraft),currentWorld=world.get(minecraft);renderer=font.get(minecraft);
            return new Context(currentWorld,currentPlayer==null?null:String.valueOf(uniqueId.invoke(currentPlayer)),
                    currentPlayer==null?0:((Number)dimension.get(currentPlayer)).intValue(),screen.get(minecraft)!=null,
                    Boolean.TRUE.equals(hideGui.get(settings.get(minecraft))),renderer==null?9:((Number)fontHeight.get(renderer)).intValue());
        }
        public int width(String value) throws ReflectiveOperationException{return ((Number)measure.invoke(renderer,value)).intValue();}
        public void begin() throws ReflectiveOperationException{push.invoke(null,0x46101);}
        public void end() throws ReflectiveOperationException{pop.invoke(null);}
        public void scaled(int zoom,ConfigurationMenuMatrix.Drawing drawing)throws ReflectiveOperationException {
            if(zoom==1){drawing.draw();}else{matrix.draw(zoom,drawing);}
        }
        public void rectangle(int x1,int y1,int x2,int y2,int color) throws ReflectiveOperationException{drawRect.invoke(null,x1,y1,x2,y2,color);}
        public void text(String value,int x,int y,int color) throws ReflectiveOperationException{drawText.invoke(renderer,value,x,y,color);}
        public void notice(String value){ScreenNotice.alert(value);}
    }
    private static Field field(Class<?> type,String... names) throws NoSuchFieldException {
        for(Class<?> current=type;current!=null;current=current.getSuperclass()){for(String name:names){try{Field value=current.getDeclaredField(name);value.setAccessible(true);return value;}catch(NoSuchFieldException absent){/* 本地MCP/SRG别名。 */}}}
        throw new NoSuchFieldException(names[0]);
    }
    private static Method method(Class<?> type,Class<?>[] parameters,String... names) throws NoSuchMethodException {
        for(Class<?> current=type;current!=null;current=current.getSuperclass()){for(String name:names){try{Method value=current.getDeclaredMethod(name,parameters);value.setAccessible(true);return value;}catch(NoSuchMethodException absent){/* 本地MCP/SRG别名。 */}}}
        throw new NoSuchMethodException(names[0]);
    }
}
