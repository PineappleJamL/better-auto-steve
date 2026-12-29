package org.betterautosteve.client;

import static org.betterautosteve.client.MonitorStyle.*;

import org.betterautosteve.client.BindingScan.Issue;
import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 仅显示本轮绑定检查结果。点击返回原列表索引，实际编辑仍走已有的节点配置流程。 */
final class BindingReviewDialog {
    private final List<Issue> issues;
    private final List<Integer> order=new ArrayList<>();
    private final Map<Issue,GameDisplayNames.Display> products=new HashMap<>();
    private final Map<Issue,List<String>> locations=new HashMap<>();
    private final Supplier<Object> rootTree;
    private Map<String,String> titles;
    private final int invalid;
    private TaskSupplyDialog painter;
    private Layout frame;
    private int first;

    BindingReviewDialog(List<Issue> issues){this(issues,()->null);}

    BindingReviewDialog(List<Issue> issues,Supplier<Object> rootTree){
        this.issues=new ArrayList<>(issues);
        this.rootTree=rootTree;
        for(int i=0;i<issues.size();i++){if(!issues.get(i).unknown){order.add(i);}}
        invalid=order.size();
        for(int i=0;i<issues.size();i++){if(issues.get(i).unknown){order.add(i);}}
    }

    int click(int x,int y,int width,int height){
        if(frame==null||frame.width!=width||frame.height!=height){frame=null;return -1;}
        return click(x,y);
    }

    int click(int x,int y){
        if(frame==null){return -1;}
        if(frame.close.contains(x,y)){return -2;}
        if(!frame.available){return -1;}
        for(int i=0;i<frame.visible;i++){
            if(frame.row(i).contains(x,y)){
                int index=order.get(frame.first+i);
                return issues.get(index).unknown?-1:index;
            }
        }
        return -1;
    }

    void scroll(int wheel){
        if(wheel==0){return;}
        first=Math.max(0,Math.min(issues.size(),first-Integer.signum(wheel)));
        frame=null;
    }

    Layout layout(int width,int height){
        frame=new Layout(width,height,first,issues.size());
        first=frame.first;
        return frame;
    }

    static List<String> details(Issue issue){
        String[] positions=issue.position.split("\n"),reasons=issue.reason.split("\n");
        List<String> lines=new ArrayList<>();
        for(int i=0;i<positions.length;i++){
            lines.add(positions[i]+" · "+reasons[reasons.length==positions.length?i:0]);
        }
        return lines;
    }

    GameDisplayNames.Display product(Issue issue){
        return products.computeIfAbsent(issue,key->TaskSupplyDialog.resourceDisplay(key.output,key.job.source,rootTree));
    }

    String recipe(Issue issue){
        return "配方 "+(issue.recipeId+1)+" · "+product(issue).name+" · "+issue.kind;
    }

    private String title(ChainPreflight.Job job){
        if(job.target==null){return "主任务";}
        if(titles==null){
            // 按书签去重，避免同一任务中多个失效节点被算作多个同名任务。
            Map<String,String> names=new HashMap<>(),bookmarks=new HashMap<>();
            for(Issue issue:issues){
                ChainPreflight.Job task=issue.job;
                if(task.target==null||names.containsKey(task.scope)){continue;}
                names.put(task.scope,TaskSupplyDialog.resourceDisplay(task.target.output,task.source,rootTree).name);
                if(task.source!=null){bookmarks.put(task.scope,task.source.id);}
            }
            titles=taskTitles(names,bookmarks);
        }
        return titles.get(job.scope);
    }

    static Map<String,String> taskTitles(Map<String,String> names,Map<String,String> bookmarks){
        Map<String,Integer> counts=new HashMap<>(),groups=new HashMap<>();
        Map<String,String> numbers=new HashMap<>(),result=new HashMap<>();
        names.forEach((scope,name)->{
            String id=bookmarks.getOrDefault(scope,"");
            String number=id.substring(id.lastIndexOf('/')+1);
            numbers.put(scope,number);
            counts.merge(name,1,Integer::sum);
            groups.merge(name+"/"+number,1,Integer::sum);
        });
        names.forEach((scope,name)->{
            String number=numbers.get(scope);
            String suffix=counts.get(name)>1?ChainReportDialog.bookmarkSuffix(
                    bookmarks.get(scope),number,groups.get(name+"/"+number)>1):"";
            result.put(scope,"补料任务 · "+name+suffix);
        });
        return result;
    }

    void draw(ConfigurationClient.NativeUi ui,Object screen,int width,int height,int mx,int my)
            throws ReflectiveOperationException {
        if(painter==null||painter.ui!=ui){painter=new TaskSupplyDialog(ui,ui.rectangle);}
        Layout view=layout(width,height);
        ui.push.invoke(null,0x46101);
        try{
            painter.disableDepth.invoke(null);
            painter.fill(new Rect(0,0,width,height),SCRIM);
            painter.plate(view.panel,PANEL,false);
            painter.button(view.close,"关闭",false,mx,my);
            int x=(int)view.panel.x+7,y=(int)view.panel.y+7,w=(int)view.panel.width-14;
            if(!view.available){ui.text("请扩大窗口",x,y,w,RED);return;}
            if(issues.isEmpty()){
                ui.text("已完成重配",x,y,w,GREEN);
                ui.text("请手动重新开始任务，重新核对配置和库存。",x,y+21,w,INK);
                return;
            }
            String heading="失效节点 "+invalid+" · 暂无法核实 "+(issues.size()-invalid);
            ui.text(heading,x,y,w-68,invalid>0?RED:GOLD);
            if(view.visible<issues.size()){
                ui.text((first+1)+"-"+(first+view.visible)+"/"+issues.size(),x+w-66,y,66,MUTED);
            }
            List<String> tip=null;
            for(int i=0;i<view.visible;i++){
                Issue issue=issues.get(order.get(first+i));
                Rect row=view.row(i);
                boolean inside=row.contains(mx,my);
                int color=issue.unknown?GOLD:RED;
                painter.plate(row,inside&&!issue.unknown?HOVER:LIST,true);
                painter.fill(new Rect(row.x+2,row.y+2,2,row.height-4),color);
                int tx=(int)row.x+28,ty=(int)row.y+4,tw=(int)row.width-34;
                painter.icon(product(issue),tx-21,ty+6);
                String task=title(issue.job);
                String recipe=recipe(issue);
                List<String> lines=locations.computeIfAbsent(issue,BindingReviewDialog::details);
                ui.text(recipe,tx,ty,tw-64,INK);
                ui.text(task,tx,ty+11,tw-64,MUTED);
                ui.text((lines.size()>1?lines.size()+" 处 · ":"")+lines.get(0),tx,ty+22,tw,color);
                if(issue.unknown){ui.text("待核实",tx+tw-44,ty+6,44,GOLD);}
                else{painter.button(new Rect(tx+tw-60,ty+1,60,18),"重新配置",true,mx,my);}
                if(inside){
                    tip=new ArrayList<>();
                    tip.add(recipe);
                    tip.add(task);
                    tip.addAll(lines);
                    tip.add(issue.unknown?"暂无法核实，请稍后重新检查":"左键重新配置此节点");
                }
            }
            ui.text(invalid>0?"左键重配失效节点 · 完成后手动重新开始任务":"暂无法核实的节点只读，请稍后重试",
                    x,(int)view.close.y-12,w,INK);
            if(tip!=null){painter.hover.invoke(screen,tip,mx,my);}
        }finally{ui.pop.invoke(null);}
    }

    static final class Layout {
        final Rect panel,close;
        final int width,height,visible,first;
        final boolean available;
        Layout(int width,int height,int scroll,int count){
            this.width=width;this.height=height;
            int w=Math.max(0,Math.min(440,width-8));
            int h=Math.max(0,Math.min(60+38*Math.max(1,Math.min(10,count)),height-8));
            int x=(width-w)/2,y=(height-h)/2;
            panel=new Rect(x,y,w,h);
            close=new Rect(x+5,y+h-24,44,18);
            available=w>=240&&h>=98;
            visible=Math.min(count,Math.max(0,(h-60)/38));
            first=Math.max(0,Math.min(scroll,count-visible));
        }
        Rect row(int i){return new Rect(panel.x+5,panel.y+20+i*38,panel.width-10,37);}
    }
}
