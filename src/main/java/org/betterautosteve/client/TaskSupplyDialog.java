package org.betterautosteve.client;

import static org.betterautosteve.client.MonitorStyle.*;

import org.betterautosteve.task.SupplyLink;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 运行时只向同轮、同令牌的缺料请求交还选择，预览和草稿不直接调用生产任务。 */
final class TaskSupplyDialog {
    private static final int GAP = 6, MISSING_HEIGHT = 18;
    final ConfigurationClient.NativeUi ui;
    private final Method rectangle;
    final Method disableDepth,hover;
    private Method drawItem;
    private Method itemTooltip;
    private String resourceIdentity, resourceToken;
    private Object resourceSource;
    private GameDisplayNames.Display resource;
    private Frame frame;
    private String answeredToken, answeredPhase;
    private SupplyLinkEditor linkEditor;
    private ChainReportDialog report;
    private String reviewToken;
    private String linkToken;
    private int linkWidth,linkHeight;
    private int page;
    private String bookmarkError = "";
    private String missingToken;
    private List<GameDisplayNames.Display> missingDisplays=Collections.emptyList();

    TaskSupplyDialog(ConfigurationClient.NativeUi ui, Method rectangle) throws ReflectiveOperationException {
        this.ui = ui;
        this.rectangle = rectangle;
        disableDepth = Class.forName("com.gtnewhorizons.angelica.glsm.GLSMDepthStencilAlpha").getMethod("disableDepthTest");
        Method found = null;
        for (String name : new String[]{"drawHoveringText", "func_146283_a"}) {
            try {
                found = ui.screenType.getDeclaredMethod(name, List.class, int.class, int.class);
                found.setAccessible(true);
                break;
            } catch (NoSuchMethodException missing) { /* 精确发行版的映射别名。 */ }
        }
        if (found == null) { throw new NoSuchMethodException("GuiScreen.drawHoveringText"); }
        hover = found;
    }

    static Map<?,?> prompt(Map<String,Object> state) {
        Object raw = state.get("serialSupply");
        if (!(raw instanceof Map<?,?>)) { return null; }
        Map<?,?> prompt = (Map<?,?>) raw;
        if(chainPrompt(prompt)&&prompt.get("token") instanceof String){return prompt;}
        Object phase = prompt.get("phase");
        Object amount = prompt.get("amount");
        return ("CONFIRM".equals(phase) || "SEARCH".equals(phase) || "CHOOSE".equals(phase)
                || "SAVING".equals(phase) || "UNAVAILABLE".equals(phase))
                && prompt.get("token") instanceof String && prompt.get("identity") instanceof String
                && amount instanceof Number && ((Number) amount).longValue() > 0 ? prompt : null;
    }

    void clear() {
        report=null;reviewToken=null;
        linkEditor=null;
        linkToken=null;
        frame = null;
        resource = null;
        resourceIdentity = null;
        resourceToken = null;
        resourceSource = null;
        answeredToken = null;
        answeredPhase = null;
        bookmarkError = "";
        missingToken=null;
        missingDisplays=Collections.emptyList();
        page = 0;
    }

    void draw(Object screen, Map<?,?> prompt, int width, int height, int mx, int my,
            Object source, Supplier<Object> rootTree) throws ReflectiveOperationException {
        String phase = (String) prompt.get("phase"), token = (String) prompt.get("token");
        if(chainPrompt(prompt)){
            if("SAVING".equals(phase)||!(prompt.get("chainReport") instanceof ChainReport)
                    &&(report==null||!report.token.equals(token))){
                // 纯数据摘要可能先于本地预览到达。保留草稿，不把真实目标当作缺料。
                String message="SAVING".equals(phase)?"正在保存任务链接…":"正在核对任务报告…";
                ui.paint(Collections.singletonList(message),Math.max(5,(width-ui.textWidth(message))/2),
                        height/2,Math.max(0,width-10));
                return;
            }
            if(report==null||!report.token.equals(token)){
                report=new ChainReportDialog(token,(ChainReport)prompt.get("chainReport"),
                        group->resourceDisplay(group.output,group.source,rootTree));
                frame=null;linkEditor=null;linkToken=null;
            }
            report.draw(this,screen,width,height,mx,my,rootTree);
            return;
        }
        report=null;
        if(linkPrompt(prompt)){
            if(!token.equals(linkToken)){
                linkEditor=editor(prompt);
                linkToken=token;
                frame=null;
            }
            linkWidth=width;linkHeight=height;
            linkEditor.draw(ui,screen,width,height,mx,my);
            return;
        }
        linkEditor=null;linkToken=null;
        List<?> options = choices(prompt);
        if (frame == null || !frame.token.equals(token) || !frame.phase.equals(phase)) {
            page = 0;
            bookmarkError = "";
        }
        String identity = (String) prompt.get("identity");
        Object rawMissing=prompt.get("allMissing");int missingCount=rawMissing instanceof List<?>?((List<?>)rawMissing).size():0;
        Layout layout = new Layout(width, height, "CHOOSE".equals(phase) ? options.size() : 0, page,missingCount);
        boolean multiple=layout.count==0&&missingCount>1;
        if(multiple){cacheMissing(prompt,source,rootTree);}
        else if (!identity.equals(resourceIdentity) || !token.equals(resourceToken) || source != resourceSource) {
            resource = resourceDisplay(identity, source, rootTree);
            resourceIdentity = identity;
            resourceToken = token;
            resourceSource = source;
        }
        page = layout.page;
        frame = new Frame(token, phase, width, height, options, layout);
        boolean busy = answered(prompt);
        boolean choosing = layout.count > 0;
        ui.push.invoke(null, 0x46101);
        try {
            disableDepth.invoke(null);
            fill(new ConfigurationGraphLayout.Rect(0, 0, width, height), SCRIM);
            plate(layout.panel, PANEL, false);
            if (!layout.available) {
                ui.text("请扩大窗口或调小界面尺寸", (int) layout.panel.x + GAP, (int) layout.header.y + 5,
                        (int) layout.panel.width - GAP * 2, RED);
                button(layout.cancel, "取消", false, mx, my);
                return;
            }
            Object nodeIndex = prompt.get("nodeIndex");
            String title = choosing ? "选择补料合成树" : "缺少材料";
            if (nodeIndex instanceof Number && ((Number) nodeIndex).intValue() >= 0) {
                title += " · 第 " + (((Number) nodeIndex).intValue() + 1) + " 步";
            }
            if(multiple){title=missingReason(prompt,busy);}
            ui.text(title, (int) layout.header.x + 6, (int) layout.header.y + 5, (int) layout.header.width - 12, choosing ? BLUE : RED);
            if(multiple){drawMissingList((List<?>)rawMissing,layout);}
            else{drawResource(layout.material, identity, ((Number) prompt.get("amount")).longValue());}
            button(layout.cancel, "UNAVAILABLE".equals(phase) ? "关闭" : "取消", false, mx, my);
            if ("CONFIRM".equals(phase) && !busy) { button(layout.confirm, "查找任务", true, mx, my); }
            NeiSupplyCatalog.Candidate hovered = null;
            if (choosing) {
                for (int column = 0; column < layout.visible; column++) {
                    int index = layout.first + column;
                    if (index >= options.size()) { break; }
                    Object raw = options.get(index);
                    if (!(raw instanceof NeiSupplyCatalog.Candidate)) { continue; }
                    ConfigurationGraphLayout.Rect card = layout.card(column);
                    boolean inside = card.contains(mx, my);
                    frame(card, inside ? BLUE : EDGE, DARK);
                    NeiSupplyCatalog.Candidate candidate = (NeiSupplyCatalog.Candidate) raw;
                    int contentX = (int) card.x + 2, contentY = (int) card.y + 2;
                    try {
                        candidate.draw(contentX, contentY, (int) card.width - 4, (int) card.height - 4,
                                inside ? mx : -1, inside ? my : -1);
                        frame.drawn[column] = true;
                        if (inside) { hovered = candidate; }
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                        disableDepth.invoke(null);
                        ui.text("合成树预览不可用", contentX + 5, contentY + 10, (int) card.width - 14);
                    }
                }
                disableDepth.invoke(null);
            }
            if(layout.pages>1){
                if(layout.page>0){button(layout.previous,"‹",false,mx,my);}
                if(layout.page+1<layout.pages){button(layout.next,"›",false,mx,my);}
                ui.text((layout.page+1)+" / "+layout.pages,(int)layout.previous.x+25,(int)layout.previous.y+5,48,INK);
            } else if(!choosing&&!multiple) {
                String reason = missingReason(prompt,busy);
                int textWidth = (int) layout.material.width;
                ui.text(reason, (int) layout.material.x, (int) layout.material.y + 36, textWidth, INK);
                if (ui.textWidth(reason) > textWidth && layout.message.contains(mx, my)) {
                    hover.invoke(screen, Collections.singletonList(reason), mx, my);
                }
            }
            // 原生树和资源图标可改变深度状态，悬停只在所有卡片之后绘制一次。
            disableDepth.invoke(null);
            if(multiple&&layout.header.contains(mx,my)&&ui.textWidth(title)>layout.header.width-12){
                hover.invoke(screen,Collections.singletonList(title),mx,my);
            }else if (hovered != null) { hovered.drawTooltip(mx, my); }
            else {
                GameDisplayNames.Display pointed=resource;
                if(multiple){
                    int row=layout.missingAt(mx,my);
                    if(row<0||row>=missingDisplays.size()){return;}
                    pointed=missingDisplays.get(row);
                }else if(!layout.material.contains(mx,my)){return;}
                if(pointed==null){return;}
                if(bookmarkError.isEmpty()&&pointed.stack!=null){
                    try{
                        if(itemTooltip==null){itemTooltip=nativeTooltip(ui.screenType);}
                        itemTooltip.invoke(screen,pointed.stack,mx,my);
                        return;
                    }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){
                        // 单个物品的提示失败不影响补料对话框。
                    }
                }
                hover.invoke(screen, Collections.singletonList(bookmarkError.isEmpty() ? pointed.name : bookmarkError), mx, my);
            }
        } finally {
            ui.pop.invoke(null);
        }
    }

    static String missingReason(Map<?,?> prompt,boolean busy){
        Object phase=prompt.get("phase");
        if("SAVING".equals(phase)){return "正在保存任务链接…";}
        if("SEARCH".equals(phase)||"CONFIRM".equals(phase)&&busy){return "正在检索可用的自动任务…";}
        if("UNAVAILABLE".equals(phase)){
            Object detail=prompt.get("reason");
            return detail instanceof String&&!((String)detail).isEmpty()?(String)detail:"未找到可用的自动任务";
        }
        Object rows=prompt.get("allMissing");
        return rows instanceof List<?>&&((List<?>)rows).size()>1?"缺料清单 · 查找已配置的补料任务？":"搜索已配置的补料任务？";
    }

    static boolean linkPrompt(Map<?,?> prompt){
        return "CHOOSE".equals(prompt.get("phase"))&&prompt.get("linkMaterials") instanceof List<?>
                &&prompt.get("savedLinks") instanceof List<?>&&prompt.get("linkOptions") instanceof Map<?,?>;
    }

    static boolean chainPrompt(Map<?,?> prompt){
        boolean chain=Boolean.TRUE.equals(prompt.get("chainPreflight"));
        return "CHOOSE".equals(prompt.get("phase"))&&(chain||prompt.get("chainReport") instanceof ChainReport)
                ||chain&&"SAVING".equals(prompt.get("phase"));
    }
    private boolean chainFrame(Map<?,?> prompt,int width,int height){
        return prompt.get("chainReport") instanceof ChainReport&&report!=null&&report.token.equals(prompt.get("token"))
                &&report.matches(width,height)&&!answered(prompt);
    }
    String takeReviewToken(){
        String value=reviewToken;reviewToken=null;return value;
    }

    @SuppressWarnings("unchecked")
    private static SupplyLinkEditor editor(Map<?,?> prompt){
        // 这些对象仅来自本地补料视图，不接受存档或网络输入。
        return new SupplyLinkEditor((List<SupplyMaterial>)prompt.get("linkMaterials"),
                (List<SupplyLink>)prompt.get("savedLinks"),
                (Map<SupplyLink,NeiSupplyCatalog.Candidate>)prompt.get("linkOptions"),true,null);
    }

    private boolean linkFrame(Map<?,?> prompt,int width,int height){
        return linkEditor!=null&&linkToken.equals(prompt.get("token"))&&linkPrompt(prompt)
                &&linkWidth==width&&linkHeight==height;
    }

    boolean dismissPreview(Map<?,?> prompt){
        if(chainPrompt(prompt)){return "CHOOSE".equals(prompt.get("phase"))&&report!=null
                &&report.token.equals(prompt.get("token"))&&!answered(prompt)&&report.escape();}
        return linkEditor!=null&&linkToken.equals(prompt.get("token"))&&linkPrompt(prompt)
                &&linkEditor.escape().isEmpty();
    }

    private void cacheMissing(Map<?,?> prompt,Object source,Supplier<Object> rootTree){
        String token=String.valueOf(prompt.get("token"));
        if(token.equals(missingToken)){return;}
        List<GameDisplayNames.Display> displays=new java.util.ArrayList<>();Object raw=prompt.get("allMissing");
        if(raw instanceof List<?>){
            for(Object entry:(List<?>)raw){
                Object identity=entry instanceof Map<?,?>?((Map<?,?>)entry).get("identity"):null;
                displays.add(identity instanceof String?resourceDisplay((String)identity,source,rootTree):null);
            }
        }
        missingToken=token;missingDisplays=Collections.unmodifiableList(displays);
    }

    static int missingRowY(Layout layout,int pageOffset){return (int)layout.material.y+pageOffset*MISSING_HEIGHT;}

    private void drawMissingList(List<?> rows,Layout layout)throws ReflectiveOperationException{
        int visible=Math.min(rows.size(),layout.missingRows);
        int first=layout.page*layout.missingRows;
        for(int offset=0;offset<Math.min(rows.size()-first,visible);offset++){
            int i=first+offset;
            if(!(rows.get(i) instanceof Map<?,?>)){continue;}Map<?,?> row=(Map<?,?>)rows.get(i);
            Object identity=row.get("identity"),amount=row.get("amount");if(!(identity instanceof String)||!(amount instanceof Number)){continue;}
            GameDisplayNames.Display display=i<missingDisplays.size()?missingDisplays.get(i):null;
            if(display==null){continue;}
            int x=(int)layout.material.x,y=missingRowY(layout,offset);
            plate(new ConfigurationGraphLayout.Rect(x,y,layout.material.width,MISSING_HEIGHT),LIST,true);
            icon(display,x+2,y+1);
            boolean fluid=Boolean.TRUE.equals(row.get("fluid"));String count=amount+ (fluid?" mB":" 件");
            int countWidth=ui.textWidth(count);
            Object step=row.get("nodeIndex");
            String label=step instanceof Number&&((Number)step).intValue()>=0
                    ?"第 "+(((Number)step).intValue()+1)+" 步 · "+display.name:display.name;
            ui.text(label,x+20,y+5,Math.max(0,(int)layout.material.width-26-countWidth),INK);
            ui.text(count,x+(int)layout.material.width-countWidth-3,y+5,countWidth,RED);
        }
    }

    static Method nativeTooltip(Class<?> screenType)throws ReflectiveOperationException {
        return screenMethod(screenType,new Class<?>[]{Class.forName("net.minecraft.item.ItemStack"),int.class,int.class},
                "renderToolTip","func_146285_a");
    }

    static Method screenMethod(Class<?> screenType,Class<?>[] arguments,String... names)throws NoSuchMethodException {
        for(String name:names){
            try{
                Method method=screenType.getDeclaredMethod(name,arguments);
                method.setAccessible(true);
                return method;
            }catch(NoSuchMethodException missing){/* 正式版本原生映射别名。 */}
        }
        throw new NoSuchMethodException(names[0]);
    }

    static GameDisplayNames.Display resourceDisplay(String identity, Object source, Supplier<Object> rootTree) {
        Object exact = null;
        if (source instanceof NeiSupplyCatalog.Candidate) {
            try {
                exact = ((NeiSupplyCatalog.Candidate) source).sample(identity);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // 子树样本读不到时仍可尝试读取主任务保存的原生样本。
            }
        }
        if (exact == null) {
            try {
                exact = NeiSupplyCatalog.sample(rootTree.get(), identity);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // 仅影响显示，缺口与收藏继续使用原始完整身份。
            }
        }
        if (exact != null) {
            GameDisplayNames.Display named = GameDisplayNames.stack(exact);
            if (named.stack != null && !"未知物品".equals(named.name)) { return named; }
            return new GameDisplayNames.Display(ConfigurationClient.resourceDisplay(identity).name, exact);
        }
        return ConfigurationClient.resourceDisplay(identity);
    }

    private void drawResource(ConfigurationGraphLayout.Rect bounds, String identity, long amount) throws ReflectiveOperationException {
        plate(bounds, LIST, true);
        int x = (int) bounds.x, y = (int) bounds.y;
        icon(resource,x+6,y+8);
        ui.text(resource.name, x + 28, y + 5, (int) bounds.width - 34, INK);
        ui.text("缺少 " + amount + (GameDisplayNames.fluidRegistryName(identity) == null ? " 件" : " mB"),
                x + 28, y + 18, (int) bounds.width - 34, RED);
    }

    void icon(GameDisplayNames.Display resource,int x,int y)throws ReflectiveOperationException {
        MonitorStyle.bevel(rectangle,x-1,y-1,18,18,SLOT,true);
        if (resource.stack != null) {
            try {
                if (drawItem == null) {
                    drawItem = Class.forName("codechicken.nei.guihook.GuiContainerManager").getMethod("drawItem",
                            int.class, int.class, Class.forName("net.minecraft.item.ItemStack"), boolean.class, String.class);
                }
                drawItem.invoke(null, x, y, resource.stack, false, "");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                ui.text("?", x + 4, y + 4, 12, INK);
            }
        }
        disableDepth.invoke(null);
    }

    void rightClick(Map<?,?> prompt,int width,int height,int x,int y){
        if(chainPrompt(prompt)){
            if(chainFrame(prompt,width,height)){report.rightClick(x,y);}
        }else if(linkFrame(prompt,width,height)&&!answered(prompt)){
            linkEditor.mouse(x,y,1,true,0);
        }
    }

    boolean click(Map<?,?> prompt, int width, int height, int x, int y, TaskRuntimeHost host) {
        if(chainPrompt(prompt)){
            if(!chainFrame(prompt,width,height)){return false;}
            String action=report.mouse(x,y,0);
            if("close".equals(action)){cancel(prompt,host);return true;}
            boolean review="review".equals(action);
            if(!review&&!"once".equals(action)&&!"save".equals(action)){return false;}
            boolean accepted=review?host.requestChainReview(report.token,report.problemIndex()):
                    host.respondToChainLinks(report.token,"save".equals(action),report.choices());
            if(accepted){
                answeredToken=report.token;answeredPhase="CHOOSE";
                if(review){reviewToken=report.token;}
                report.feedback(review?"正在结束本轮并定位问题节点…":"已提交，正在重新核对全部任务…");
            }else{report.feedback("请求未提交，请重新核对缺料状态");}
            return false;
        }
        if(linkFrame(prompt,width,height)){
            if(answered(prompt)){return false;}
            String action=linkEditor.mouse(x,y,0,true,0);
            if("cancel".equals(action)){cancel(prompt,host);return true;}
            if("save".equals(action)||"once".equals(action)){
                if(host.respondToSupplyLinks(linkToken,"save".equals(action),linkEditor.links())){
                    answeredToken=linkToken;answeredPhase="CHOOSE";
                    linkEditor.feedback("已提交，正在核对补料任务…");
                }else{linkEditor.feedback("选择未提交，请重新核对缺料状态");}
            }
            return false;
        }
        if (!matches(prompt, width, height)) { return false; }
        Layout layout = frame.layout;
        if (layout.cancel.contains(x, y)) {
            send(prompt, "cancel", -1, host);
            return true;
        }
        if (!layout.available || answered(prompt)) { return false; }
        if(statusPages(frame)){
            if(layout.previous.contains(x,y)){movePage(-1);}
            else if(layout.next.contains(x,y)){movePage(1);}
            return false;
        }
        if ("CONFIRM".equals(frame.phase) && layout.confirm.contains(x, y)) {
            send(prompt, "search", -1, host);
        } else if("CONFIRM".equals(frame.phase)&&layout.pages>1&&layout.previous.contains(x,y)&&layout.page>0){
            movePage(-1);
        } else if("CONFIRM".equals(frame.phase)&&layout.pages>1&&layout.next.contains(x,y)&&layout.page+1<layout.pages){
            movePage(1);
        } else if ("CHOOSE".equals(frame.phase)) {
            if (layout.pages > 1 && layout.previous.contains(x, y)) { movePage(-1); }
            else if (layout.pages > 1 && layout.next.contains(x, y)) { movePage(1); }
            else {
                for (int column = 0; column < layout.visible; column++) {
                    if (frame.drawn[column] && layout.card(column).contains(x, y)) {
                        send(prompt, "choose", layout.first + column, host);
                        return false;
                    }
                }
            }
        }
        return false;
    }

    private static boolean statusPages(Frame frame){
        return frame.layout.pages>1&&("SEARCH".equals(frame.phase)||"SAVING".equals(frame.phase)||"UNAVAILABLE".equals(frame.phase));
    }

    void scroll(Map<?,?> prompt, int width, int height, int x, int y, int wheel) {
        if(chainPrompt(prompt)){
            if(wheel!=0&&chainFrame(prompt,width,height)){report.mouse(x,y,wheel);}
            return;
        }
        if(linkFrame(prompt,width,height)){
            if(!answered(prompt)){linkEditor.mouse(x,y,-1,false,wheel);}
            return;
        }
        if(wheel!=0&&matches(prompt,width,height)&&statusPages(frame)&&frame.layout.panel.contains(x,y)){
            movePage(wheel>0?-1:1);return;
        }
        if (!matches(prompt, width, height) || answered(prompt) || wheel == 0) {
            return;
        }
        Layout layout = frame.layout;
        if("CONFIRM".equals(frame.phase)&&layout.pages>1&&layout.panel.contains(x,y)
                &&y>=layout.material.y&&y<layout.cancel.y){
            movePage(wheel>0?-1:1);return;
        }
        if(!"CHOOSE".equals(frame.phase)){return;}
        for (int column = 0; column < layout.visible; column++) {
            if (frame.drawn[column] && layout.card(column).contains(x, y)) {
                NeiSupplyCatalog.Candidate candidate = (NeiSupplyCatalog.Candidate) frame.options.get(layout.first + column);
                try {
                    if (candidate.scrollStats(x, y, wheel)) { return; }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    // 原生统计栏不可滚动时，卡片分页仍可用。
                }
                break;
            }
        }
        movePage(wheel > 0 ? -1 : 1);
    }

    void cancel(Map<?,?> prompt, TaskRuntimeHost host) {
        send(prompt, "cancel", -1, host);
    }

    boolean bookmark(Map<?,?> prompt, int width, int height, int x, int y, int eventKey,
            Object source, Supplier<Object> rootTree) {
        String identity;
        if(chainPrompt(prompt)){
            if(!chainFrame(prompt,width,height)){return false;}
            identity=report.bookmarkAt(x,y);
            if(identity==null){return false;}
            source=report.sourceAt(x,y);
        }else if(linkFrame(prompt,width,height)){
            identity=linkEditor.bookmarkAt(x,y);
            if(identity==null||answered(prompt)){return false;}
        }else{
            if(!matches(prompt,width,height)||!frame.layout.available||page!=frame.layout.page){return false;}
            identity=frame.layout.bookmarkAt(prompt,x,y);
            if(identity==null){return false;}
        }
        try {
            Object fallback = rootTree.get();
            boolean used = source instanceof NeiSupplyCatalog.Candidate
                    ? ((NeiSupplyCatalog.Candidate) source).bookmark(identity, eventKey, fallback)
                    : NeiSupplyCatalog.bookmark(identity, eventKey, fallback);
            if (used) { bookmarkError = ""; }
            return used;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            bookmarkError = "无法收藏此材料";
            if(linkEditor!=null){linkEditor.feedback(bookmarkError);}
            if(report!=null){report.feedback(bookmarkError);}
            return true;
        }
    }

    private boolean matches(Map<?,?> prompt, int width, int height) {
        return frame != null && frame.width == width && frame.height == height && frame.token.equals(prompt.get("token"))
                && frame.phase.equals(prompt.get("phase")) && frame.options.equals(choices(prompt));
    }

    private static List<?> choices(Map<?,?> prompt) {
        Object raw = prompt.get("choices");
        return raw instanceof List<?> ? (List<?>) raw : Collections.emptyList();
    }

    private boolean answered(Map<?,?> prompt) {
        return prompt.get("token").equals(answeredToken) && prompt.get("phase").equals(answeredPhase);
    }

    private void send(Map<?,?> prompt, String action, int choice, TaskRuntimeHost host) {
        String token = (String) prompt.get("token");
        if (host.respondToSerialSupply(token, action, choice)) {
            answeredToken = token;
            answeredPhase = (String) prompt.get("phase");
        }
    }

    private void movePage(int delta) {
        Frame old = frame;
        page = Math.max(0, Math.min(old.layout.pages - 1, page + delta));
        // 翻页后需先绘制新卡片，旧卡片的坐标不能选到下一页的任务。
        if (page != old.layout.page) { old.invalidate(); }
    }

    void button(ConfigurationGraphLayout.Rect bounds, String label, boolean primary, int mx, int my)
            throws ReflectiveOperationException {
        plate(bounds, buttonColor(true,bounds.contains(mx,my)), false);
        int margin=Math.max(2,((int)bounds.width-ui.textWidth(label))/2);
        ui.text(label,(int)bounds.x+margin,(int)(bounds.y+(bounds.height-8)/2),(int)bounds.width-2*margin,primary?BLUE:INK);
    }

    void plate(ConfigurationGraphLayout.Rect bounds,int face,boolean inset)throws ReflectiveOperationException {
        MonitorStyle.bevel(rectangle,(int)bounds.x,(int)bounds.y,(int)bounds.width,(int)bounds.height,face,inset);
    }

    void frame(ConfigurationGraphLayout.Rect bounds, int edge, int body) throws ReflectiveOperationException {
        fill(bounds, edge);
        if (bounds.width > 2 && bounds.height > 2) {
            fill(new ConfigurationGraphLayout.Rect(bounds.x + 1, bounds.y + 1, bounds.width - 2, bounds.height - 2), body);
        }
    }

    void fill(ConfigurationGraphLayout.Rect bounds, int color) throws ReflectiveOperationException {
        if (bounds.width <= 0 || bounds.height <= 0) { return; }
        rectangle.invoke(null, (int) bounds.x, (int) bounds.y,
                (int) (bounds.x + bounds.width), (int) (bounds.y + bounds.height), color);
    }

    private static final class Frame {
        final String token, phase;
        final int width, height;
        final List<?> options;
        final Layout layout;
        final boolean[] drawn;

        Frame(String token, String phase, int width, int height, List<?> options, Layout layout) {
            this.token = token;
            this.phase = phase;
            this.width = width;
            this.height = height;
            this.options = options;
            this.layout = layout;
            drawn = new boolean[layout.visible];
        }

        void invalidate() { java.util.Arrays.fill(drawn, false); }
    }

    static final class Layout {
        final boolean available;
        final int count, visible, first, page, pages, missingRows;
        final ConfigurationGraphLayout.Rect panel, header, material, message, cancel, confirm, previous, next;
        private final int cardY, cardWidths, cardHeight;

        Layout(int width, int height, int count, int requestedPage) {
            this(width,height,count,requestedPage,0);
        }

        Layout(int width, int height, int count, int requestedPage,int missingCount) {
            this.count = count;
            int desiredWidth = count <= 1 ? 328 : count == 2 ? 384 : count == 3 ? 474 : 548;
            int panelWidth = Math.max(0, Math.min(desiredWidth, width - GAP * 2));
            int desiredHeight=count>0?286:missingCount>1?46+Math.min(missingCount,24)*MISSING_HEIGHT:103;
            int panelHeight = Math.max(0, Math.min(desiredHeight, height - GAP * 2));
            int left = (width - panelWidth) / 2, top = (height - panelHeight) / 2;
            panel = new ConfigurationGraphLayout.Rect(left, top, panelWidth, panelHeight);
            header = new ConfigurationGraphLayout.Rect(left + 1, top + 1, panelWidth - 2, 17);
            material = new ConfigurationGraphLayout.Rect(left + GAP, top + 21, Math.min(316, panelWidth - GAP * 2), 32);
            message = new ConfigurationGraphLayout.Rect(material.x, material.y + 35, material.width, 13);
            visible = count == 0 ? 0 : Math.min(count, Math.max(1, (panelWidth - GAP) / (124 + GAP)));
            missingRows=count>0||missingCount<2?0:Math.max(0,(panelHeight-46)/MISSING_HEIGHT);
            int missingPages=missingRows==0?1:(missingCount-1)/missingRows+1;
            pages = visible == 0 ? missingPages : (count - 1) / visible + 1;
            available = panelWidth >= (count>0||pages>1?212:120)
                    && panelHeight >= (count>0?164:missingCount>1?46+MISSING_HEIGHT:103);
            page = Math.max(0, Math.min(pages - 1, requestedPage));
            first = page * visible;
            cardY = top + 58;
            cardWidths = visible == 0 ? 0 : (panelWidth - GAP * (visible + 1)) / visible;
            cardHeight = Math.max(0, panelHeight - 86);
            int footer = top + panelHeight - 22;
            previous = new ConfigurationGraphLayout.Rect(left + GAP, footer, 20, 16);
            next = new ConfigurationGraphLayout.Rect(left + 76, footer, 20, 16);
            cancel = new ConfigurationGraphLayout.Rect(left + Math.max(GAP, panelWidth - 106), footer, 45, 16);
            confirm = new ConfigurationGraphLayout.Rect(left + panelWidth - 56, footer, 50, 16);
        }

        int missingAt(int x,int y){
            if(!available||x<material.x||x>=material.x+material.width||y<material.y){return -1;}
            int offset=(y-(int)material.y)/MISSING_HEIGHT;
            return offset<missingRows?page*missingRows+offset:-1;
        }

        String bookmarkAt(Map<?,?> prompt,int x,int y){
            if(missingRows==0){return material.contains(x,y)?(String)prompt.get("identity"):null;}
            int index=missingAt(x,y);
            Object raw=prompt.get("allMissing");
            if(index<0||!(raw instanceof List<?>)||index>=((List<?>)raw).size()){return null;}
            Object row=((List<?>)raw).get(index);
            Object id=row instanceof Map<?,?>?((Map<?,?>)row).get("identity"):null;
            return id instanceof String?(String)id:null;
        }

        ConfigurationGraphLayout.Rect card(int column) {
            return new ConfigurationGraphLayout.Rect(panel.x + GAP + column * (cardWidths + GAP),
                    cardY, cardWidths, cardHeight);
        }
    }
}
