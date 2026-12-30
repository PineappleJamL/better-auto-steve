package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** 面板只能报告已确认事实，不能为绘制读世界或偷偷控制任务。 */
public final class TaskStatusPanelTest {
    private static int checks;
    private TaskStatusPanelTest() { }
    public static void main(String[] args) {
        check(samples(TaskStatusPanel.measurements(),"prepare")==0 && samples(TaskStatusPanel.measurements(),"render")==0,"无面板实例明确零样本");
        readableScale();
        serialNodeFeedback();
        longSerialTarget();
        Fake access = new Fake(); Map<String,Object> source = snapshot("WRITE_PENDING", "取料", "");
        AtomicInteger reads = new AtomicInteger(), pauses = new AtomicInteger();
        final Map<String,Object>[] current = mapBox(source);
        TaskStatusPanel panel = new TaskStatusPanel(() -> { reads.incrementAndGet(); return current[0]; }, access,
                () -> { pauses.incrementAndGet(); return "pause"; }, null);
        panel.tick(); panel.draw(426,240);
        check(access.faces.contains(MonitorStyle.PANEL)&&access.faces.contains(MonitorStyle.DARK)
                &&access.colors.get(0)==MonitorStyle.BLUE&&access.colors.get(1)==MonitorStyle.WHITE,"浅色标题与深色信息槽分区");
        check(join(access).contains("等待保存确认") && !join(access).contains("已取料"), "回执数提前增长不伪报取料确认");
        check(join(access).contains("0/5"),"显示同Runtime发布的批次进度");
        int initialReads=reads.get(), contexts=access.contexts;
        for(int i=0;i<20;i++){panel.draw(426,240);}
        check(reads.get()==initialReads && access.contexts==contexts, "每帧绘制不重新取运行状态或世界上下文");
        check(pauses.get()==0, "普通绘制不控制任务");
        check(((Map<?,?>)source.get("runtime")).get("receiptCount").equals(1), "显示不改快照");
        current[0]=snapshot("READY","等待下一动作","已取料8件"); panel.tick(); access.clear(); panel.draw(426,240);
        check(join(access).contains("已取料8件"), "仅消费服务端发布的最近确认结果");
        current[0]=snapshot("APPROACHING","前往工作台","已取料8件"); panel.tick(); access.clear(); panel.draw(426,240);
        check(join(access).contains("前往工作台") && join(access).contains("已取料8件"), "下个动作保留最近结果");
        current[0]=snapshot("BLOCKED","已停止","已取料8件");runtime(current[0]).put("reason","来源材料不足");
        runtime(current[0]).put("missingMaterials",Collections.singletonMap("20:minecraft:iron_ingot:0:null",3L));
        panel.tick();access.clear();panel.draw(854,480);
        check(join(access).contains("未知物品")&&join(access).contains("3"),"缺料显示具体物品与缺少数量");
        check(access.colors.get(0)==MonitorStyle.RED,"阻塞标题使用监控错误色");
        current[0].put("commandError","新轮次未开始：原记录校验失败");
        panel.tick();access.clear();panel.draw(854,480);
        check(join(access).contains("新轮次未开始"),"异步归档失败即使Runtime未变化也显示真实原因");
        access.gui=true; panel.tick(); access.clear(); panel.draw(426,240);check(access.text.isEmpty(), "GUI打开时不遮挡界面");
        access.gui=false;access.hidden=true;panel.tick();access.clear();panel.draw(426,240);check(access.text.isEmpty(), "F1隐藏面板");
        access.hidden=false;panel.tick();access.clear();panel.draw(426,240);check(join(access).contains("已取料8件"),"恢复显示不丢结果");
        access.world=null;panel.tick();access.clear();panel.draw(426,240);check(access.text.isEmpty(),"无世界不显示旧任务");
        access.world=new Object();panel.tick();access.clear();panel.draw(426,240);check(access.text.isEmpty(),"新世界不消费旧episode快照");
        current[0]=snapshot("IDLE","","");current[0].put("episode","new-episode"); panel.tick();access.clear();panel.draw(426,240);
        check(access.text.size()==1 && join(access).contains("待命"),"已有Host空闲仅一行待命");
        current[0].put("hostError","等待原容器关闭；原处修正后自动恢复入口");
        panel.tick();access.clear();panel.draw(854,480);
        check(join(access).contains("原容器关闭")&&!join(access).contains("待命"),"没有任务时也显示入口暂不可用的实际原因");
        current[0]=snapshot("COMPLETED","目标已满足","目标已满足");current[0].put("episode","new-episode");
        runtime(current[0]).put("taskId",null);
        panel.tick();access.clear();panel.draw(426,240);
        check(join(access).contains("目标已满足")&&!join(access).contains("待命"),"只读满足目标释放任务后仍显示核对结果");
        check(access.colors.get(0)==MonitorStyle.GREEN,"完成标题使用监控完成色");
        current[0]=Collections.emptyMap();panel.tick();access.clear();panel.draw(426,240);check(access.text.isEmpty(),"无Host不假装已有执行入口");
        current[0]=snapshot("BLOCKED","已停止", "已存放成品1件");current[0].put("episode","new-episode");
        Map<String,Object> runtime=runtime(current[0]);
        runtime.put("reason","运行停止：java.lang.IllegalStateException: 来源材料不足，禁止WAL重发；"+repeat("很长的中文原因😀",60)+" 12345678-1234-1234-1234-123456789012");
        panel.tick();access.clear();panel.draw(320,240);
        check(access.text.size()<=6 && join(access).contains("材料不足"),"长原因最多六行且关键缺料可见");
        check(!join(access).contains("IllegalStateException") && !join(access).contains("WAL") && !join(access).contains("12345678-"),"隐藏异常类型、WAL和UUID实现细节");
        for(String text:access.text){check(validUnicode(text),"截断不拆Unicode码点");check(access.width(text)<=access.right-access.left-12,"正文按字体像素宽度裁剪");}
        for(int[] size:new int[][]{{320,240},{426,240},{640,360},{240,180},{96,96},{32,24}}){
            access.clear();panel.draw(size[0],size[1]);
            check(access.text.isEmpty() || access.left>=0 && access.top>=0 && access.right<=size[0] && access.bottom<=size[1],"窄视口不越界");
        }
        access.clear();panel.draw(240,180);check(join(access).contains("材料不足"),"紧凑面板优先保留阻塞原因");
        check(join(access).contains("已停止") && join(access).contains("0/5"),"英文标题不能挤掉窄屏任务状态和批次进度");
        for(String prefix:new String[]{repeat("§a",2048),repeat("\u0000",2048)}){
            current[0]=snapshot("BLOCKED",prefix+"动作预算外尾字",prefix+"结果预算外尾字");current[0].put("episode","new-episode");
            runtime(current[0]).put("reason",prefix+"原因预算外尾字");
            panel.tick();access.clear();panel.draw(426,240);
            check(!join(access).contains("预算外尾字"),"满格式或控制码前缀不能令清理越过输入预算");
        }
        current[0]=snapshot("BLOCKED","已停止",repeat("\u0000",2047)+"😀代理对预算外尾字");current[0].put("episode","new-episode");
        panel.tick();access.clear();panel.draw(426,240);
        check(join(access).contains("😀")&&!join(access).contains("代理对预算外尾字")&&validUnicode(join(access)),"输入预算按码点截取并保留边界完整代理对");
        access.failText=true;access.clear();panel.draw(426,240);
        check(pauses.get()==0 && access.pushes==access.pops,"渲染异常仍恢复状态，帧中不控制任务");
        panel.tick();panel.tick();
        check(pauses.get()==1 && access.notices==1,"异常仅在客户端tick一次通知并请求受控暂停");
        Map<String,Object> metrics=TaskStatusPanel.measurements();
        check(samples(metrics,"prepare")>0 && samples(metrics,"render")>0,"记录准备与可见绘制CPU样本");
        for(int i=0;i<300;i++){panel.tick();}
        check(samples(TaskStatusPanel.measurements(),"prepare")==256,"计时样本固定有界");
        long rendered=samples(TaskStatusPanel.measurements(),"render");panel.draw(426,240);
        check(samples(TaskStatusPanel.measurements(),"render")<=rendered+1,"故障面板只作有界被动绘制复查，不循环渲染");
        recoveryWithoutReload();
        System.out.println("TaskStatusPanelTest: "+checks+" checks passed");
    }
    private static void longSerialTarget(){
        Fake access=new Fake();
        try{
            for(String amount:new String[]{"，至少 1 件","，至少 2147483647 mB"}){
                String full="目标："+repeat("很长的名称😀",20)+amount;
                for(int available:new int[]{164,220}){
                    String fitted=SerialRouteStatus.fitTarget(full,available,access::width);
                    check(fitted.startsWith("目标：")&&fitted.endsWith(amount)&&access.width(fitted)<=available
                            &&validUnicode(fitted),"长目标名称在两处面板宽度下仍保留门槛和完整Unicode");
                }
            }
        }catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }

    private static void serialNodeFeedback(){
        Map<String,Object> source=snapshot("PAUSED","","");
        Map<String,Object> route=new LinkedHashMap<String,Object>();
        route.put("phase","NODE");route.put("index",1);route.put("nodeCount",4);route.put("rounds",0);
        route.put("nodeKind","ITEM_OUTPUT");route.put("nodeIdentity","23:gregtech:gt.metaitem.01:2881:null");
        route.put("nodeAmount",1L);route.put("waiting",true);route.put("reason","等待至少 1 件目标产物");
        source.put("serialRoute",route);
        Fake access=new Fake();
        TaskStatusPanel panel=new TaskStatusPanel(()->source,access,()->"pause",null);
        panel.tick();panel.draw(854,480);
        check(join(access).contains("第 2/4 个节点 · 物品输出")&&join(access).contains("目标：未知物品，至少 1 件")
                &&join(access).contains("等待所选输出槽出料"),"输出等待显示当前节点和真实配置门槛，名称不可用时不泄露内部身份");
        Map<String,Object> next=new LinkedHashMap<String,Object>(route);
        source.put("movementWait","站位变化，等待重新靠近");
        panel.tick();access.clear();panel.draw(854,480);
        check(join(access).contains("站位变化")&&!join(access).contains("等待所选输出槽出料"),"重新靠近期间优先显示位移原因");
        source.remove("movementWait");
        next.put("index",3);next.put("nodeIdentity","23:gregtech:gt.metaitem.02:32559:null");
        source.put("serialRoute",next);panel.tick();access.clear();panel.draw(854,480);
        check(join(access).contains("第 4/4 个节点")&&!join(access).contains("第 2/4 个节点"),
                "相同等待文案也须随当前节点刷新，不保留前一输出节点");
        next=new LinkedHashMap<String,Object>(next);
        next.put("nodeKind","FLUID_OUTPUT");next.put("nodeIdentity","5:water:null");next.put("nodeAmount",750L);
        List<String> fluid=SerialRouteStatus.lines(next);
        check(fluid.get(0).contains("流体输出")&&fluid.get(1).endsWith("至少 750 mB")
                &&fluid.get(2).equals("等待所选流体接口出料"),"流体等待用mB和接口说明，不混为物品槽");
        next.put("nodeKind","FLUID_INPUT");next.put("waiting",false);next.put("reason","正在投料");
        check(SerialRouteStatus.lines(next).get(1).endsWith("，750 mB")
                &&SerialRouteStatus.lines(next).get(2).equals("正在投料"),"输入显示配置投料量，不冒称最低收取量");
        next.put("phase","PAUSED");next.put("reason","已停止本轮");
        check(SerialRouteStatus.lines(next).equals(Collections.singletonList("已停止本轮")),
                "停止后仅显示停止结果，不把旧节点伪作当前等待");
        next=new LinkedHashMap<>(next);next.put("phase","COMPLETED");next.put("reason","完成");
        source.put("serialRoute",next);panel.tick();access.clear();panel.draw(854,480);
        check(access.colors.get(0)==MonitorStyle.GREEN,"操作路线结束时也使用监控完成色");
        Map<String,Object> remote=new LinkedHashMap<>();
        remote.put("phase","BLOCKED");remote.put("reason","仓库区块未加载");remote.put("unknown",true);
        source.put("remote",true);source.put("serialRoute",remote);
        panel.tick();access.clear();panel.draw(854,480);
        check(!join(access).contains("已完成")&&!join(access).contains("null")&&join(access).contains("仓库区块未加载"),
                "联机没有批次字段，保留服务端核验失败的实际原因");
    }

    private static void recoveryWithoutReload(){
        Fake access=new Fake();AtomicInteger stopped=new AtomicInteger(),recovered=new AtomicInteger();
        TaskStatusPanel panel=new TaskStatusPanel(()->snapshot("PAUSED","已暂停","原记录保留"),access,
                ()->{stopped.incrementAndGet();return "stopped";},()->recovered.incrementAndGet(),null);
        panel.tick();access.failText=true;panel.draw(854,480);panel.tick();
        check(stopped.get()==1&&recovered.get()==0,"渲染失败先停任务，不伪报反馈恢复");
        for(int i=0;i<40;i++){panel.tick();panel.draw(854,480);}
        check(recovered.get()==0&&stopped.get()==1,"持续故障只复查被动显示，不重复停令或恢复许可");
        Object originalWorld=access.world;access.world=null;
        for(int i=0;i<21;i++){panel.tick();panel.draw(854,480);}
        check(recovered.get()==0,"世界暂时不可见不发反馈恢复确认");
        access.world=originalWorld;
        access.failText=false;access.gui=true;
        for(int i=0;i<20;i++){panel.tick();panel.draw(854,480);}
        check(recovered.get()==0,"界面遮挡时无可见成功绘制，不发送恢复证据");
        access.gui=false;
        for(int i=0;i<21;i++){panel.tick();panel.draw(854,480);}
        check(recovered.get()==1&&join(access).contains("已暂停"),"同世界首次完整成功绘制才确认反馈恢复，任务仍显示暂停");
        panel.tick();panel.draw(854,480);check(recovered.get()==1,"普通绘制不重复发送恢复证据");
    }
    private static void readableScale() {
        Fake access=new Fake();Map<String,Object> source=snapshot("BLOCKED","已停止","已存放成品1件");
        runtime(source).put("reason","来源材料不足，禁止部分取料");
        TaskStatusPanel panel=new TaskStatusPanel(()->source,access,()->"pause",null);panel.tick();
        panel.draw(1707,960,1);
        check(access.zoom==2,"Small面板整体放大两倍，中文不再缩成五六像素");
        int smallWidth=(access.right-access.left)*access.zoom;
        check(join(access).contains("材料不足"),"Small清楚保留缺料原因");
        access.clear();panel.draw(854,480,2);
        check(access.zoom==1 && (access.right-access.left)*2==smallWidth,"Normal保持原几何且Small实际宽度相同");
        access.clear();panel.draw(854,480,1);
        check(access.zoom==2 && access.right*2<=854 && access.bottom*2<=480,"相同逻辑尺寸切换缩放必须重新布局");
        for(int[] size:new int[][]{{853,479},{481,361},{193,193},{65,49}}){
            access.clear();panel.draw(size[0],size[1],1);
            check(access.text.isEmpty() || access.left*access.zoom>=0 && access.top*access.zoom>=0
                    && access.right*access.zoom<=size[0] && access.bottom*access.zoom<=size[1],"奇数及窄Small视口不越界");
        }
        access.failText=true;panel.draw(1707,960,1);
        check(access.matrixPushes==access.matrixPops && access.pushes==access.pops,"Small文字异常恢复矩阵及属性栈");
    }
    private static long samples(Map<String,Object> metrics,String kind){return ((Number)((Map<?,?>)metrics.get(kind)).get("samples")).longValue();}
    @SuppressWarnings("unchecked") private static Map<String,Object> runtime(Map<String,Object> snapshot){return (Map<String,Object>)snapshot.get("runtime");}
    @SuppressWarnings("unchecked") private static Map<String,Object>[] mapBox(Map<String,Object> value){return (Map<String,Object>[])new Map<?,?>[]{value};}
    private static Map<String,Object> snapshot(String phase,String action,String result){
        Map<String,Object> runtime=new LinkedHashMap<String,Object>();runtime.put("phase",phase);runtime.put("taskId","IDLE".equals(phase)?null:"task");
        runtime.put("currentAction",action);runtime.put("currentTarget","工作台 (35,4,433)");runtime.put("lastConfirmedResult",result);
        runtime.put("reason","");runtime.put("receiptCount",1);runtime.put("completedBatches",0);runtime.put("targetBatches",5);
        Map<String,Object> host=new LinkedHashMap<String,Object>();host.put("hostState","READY");host.put("episode","episode");
        host.put("worldKey","world");host.put("playerUuid","player");host.put("dimension",0);host.put("runtime",runtime);return host;
    }
    private static boolean validUnicode(String text){for(int i=0;i<text.length();i++){char c=text.charAt(i);if(Character.isHighSurrogate(c)){if(++i>=text.length()||!Character.isLowSurrogate(text.charAt(i)))return false;}else if(Character.isLowSurrogate(c))return false;}return true;}
    private static String repeat(String value,int count){StringBuilder b=new StringBuilder();for(int i=0;i<count;i++)b.append(value);return b.toString();}
    private static String join(Fake access){return String.join("|",access.text);}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);checks++;}
    private static final class Fake implements TaskStatusPanel.Access {
        Object world=new Object();boolean gui,hidden,failText;int contexts,notices,pushes,pops,left,top,right,bottom,zoom=1,matrixPushes,matrixPops;
        final List<String> text=new ArrayList<String>();
        final List<Integer> faces=new ArrayList<>(),colors=new ArrayList<>();
        public TaskStatusPanel.Context context(){contexts++;return new TaskStatusPanel.Context(world,"player",0,gui,hidden,9);}
        public int width(String value){int result=0;for(int i=0;i<value.length();){int point=value.codePointAt(i);i+=Character.charCount(point);result+=point<128?6:8;}return result;}
        public void begin(){pushes++;}
        public void end(){pops++;}
        public void scaled(int factor,ConfigurationMenuMatrix.Drawing drawing)throws ReflectiveOperationException {
            zoom=factor;matrixPushes++;try{drawing.draw();}finally{matrixPops++;}
        }
        public void rectangle(int x1,int y1,int x2,int y2,int color){
            if(faces.isEmpty()){left=x1;top=y1;right=x2;bottom=y2;}
            assert x1>=left&&y1>=top&&x2<=right&&y2<=bottom&&x1<x2&&y1<y2:"面板分区不越外框";
            faces.add(color);
        }
        public void text(String value,int x,int y,int color){if(failText)throw new IllegalStateException("render");text.add(value);colors.add(color);}
        public void notice(String value){notices++;}
        void clear(){text.clear();faces.clear();colors.clear();}
    }
}
