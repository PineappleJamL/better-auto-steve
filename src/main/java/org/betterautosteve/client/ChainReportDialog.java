package org.betterautosteve.client;

import static org.betterautosteve.client.ChainReport.key;
import static org.betterautosteve.client.MonitorStyle.*;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.task.RecipeCapacityIssue;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** 链式预检只显示已核算的数据。多棵树的草稿必须按各自的书签组提交。 */
final class ChainReportDialog {
    final String token;
    private final ChainReport report;
    private final Map<String,List<SupplyLink>> changes=new LinkedHashMap<>();
    private final List<Row> rows=new ArrayList<>();
    private final List<Row> taskDetails=new ArrayList<>();
    private final Map<String,List<MaterialUsage>> usages=new LinkedHashMap<>();
    private final Map<String,String> titles=new HashMap<>();
    private final Map<String,GameDisplayNames.Display> products=new HashMap<>();
    private final Map<String,ChainReport.Group> tasks=new LinkedHashMap<>();
    private final Map<SupplyMaterial,GameDisplayNames.Display> names=new HashMap<>();
    private Layout frame;
    private boolean expanded;
    private int first,problemIndex=-1;
    private Row details;
    private MaterialUsageEditor editor;
    private String notice="";

    ChainReportDialog(String token,ChainReport report){
        this(token,report,group->ConfigurationClient.resourceDisplay(group.output));
    }

    ChainReportDialog(String token,ChainReport report,java.util.function.Function<ChainReport.Group,GameDisplayNames.Display> display){
        this.token=token;
        this.report=report;
        for(ChainReport.Group group:report.usages){if(!group.alternative){tasks.put(group.scope,group);}}
        Map<String,List<ChainReport.Group>> sections=new LinkedHashMap<>();
        for(ChainReport.Group group:report.groups){
            if(!group.alternative){tasks.putIfAbsent(group.scope,group);}
            if(group.materials.isEmpty()&&(!group.alternative||group.problems.isEmpty())){continue;}
            sections.computeIfAbsent((group.alternative?"alt:":"task:")+group.scope,k->new ArrayList<>()).add(group);
        }
        for(ChainReport.Group group:report.groups){if(group.alternative){tasks.putIfAbsent(group.scope,group);}}
        nameTasks(display);
        for(ChainReport.Group task:tasks.values()){
            if(task.alternative){continue;}
            List<ChainReport.Group> refs=sections.getOrDefault("task:"+task.scope,Collections.emptyList());
            Map<String,List<SupplyMaterial>> needs=new LinkedHashMap<>();
            for(ChainReport.Group ref:refs){
                for(SupplyMaterial row:ref.materials){needs.computeIfAbsent(key(row),k->new ArrayList<>()).add(row);}
            }
            Map<String,SupplyMaterial> materials=new LinkedHashMap<>();
            for(SupplyMaterial row:task.materials){materials.putIfAbsent(key(row),row);}
            needs.forEach((id,rows)->materials.putIfAbsent(id,rows.get(0)));
            materials.forEach((id,row)->usages.computeIfAbsent(id,k->new ArrayList<>()).add(new MaterialUsage(
                    task,row,needs.getOrDefault(id,Collections.emptyList()),titles.get(task.scope),products.get(task.scope))));
        }
        for(List<ChainReport.Group> refs:sections.values()){addSection(refs);}
        if(report.groups.size()==1){
            ChainReport.Group only=report.groups.get(0);
            if(!only.alternative&&only.materials.equals(report.totals)){taskDetails.clear();}
        }
        rebuild();
    }

    static String bookmarkSuffix(String id,String number,boolean sameGroup){
        if(number==null||number.isEmpty()){return "";}
        String page="";
        if(sameGroup&&id!=null&&id.indexOf('/')>0){
            // NEI 的书签页下标从零开始。
            page="第 "+(Integer.parseInt(id.substring(0,id.indexOf('/')))+1)+" 页";
        }
        return " · "+page+"第 "+number+" 组";
    }

    private void nameTasks(java.util.function.Function<ChainReport.Group,GameDisplayNames.Display> display){
        Map<String,Integer> counts=new HashMap<>(),groups=new HashMap<>();
        for(ChainReport.Group task:tasks.values()){
            if(task.output==null||task.output.isEmpty()){titles.put(task.scope,task.title);continue;}
            GameDisplayNames.Display product=display.apply(task);
            products.put(task.scope,product);
            counts.merge(product.name,1,Integer::sum);
            groups.merge(product.name+"/"+task.number,1,Integer::sum);
        }
        for(ChainReport.Group task:tasks.values()){
            GameDisplayNames.Display product=products.get(task.scope);
            if(product==null){continue;}
            String title=("主任务".equals(task.title)?"主任务 · ":"")+product.name;
            if(counts.get(product.name)>1){
                title+=bookmarkSuffix(task.source==null?null:task.source.id,task.number,groups.get(product.name+"/"+task.number)>1);
            }
            titles.put(task.scope,title);
        }
    }

    private void addSection(List<ChainReport.Group> refs){
        ChainReport.Group firstGroup=refs.get(0);
        boolean alt=firstGroup.alternative;
        ChainReport.Group group=alt?firstGroup:tasks.get(firstGroup.scope);
        String title=titles.getOrDefault(group.scope,group.title);
        if(alt){title="备选 · "+title+"（不计入汇总）";}
        if(refs.size()>1){title+=" · "+refs.size()+" 处引用";}
        taskDetails.add(new Row((alt?"§7":"§b")+title,"",group,null,null,-1,0));
        Map<String,SupplyMaterial> combined=new LinkedHashMap<>();
        for(ChainReport.Group ref:refs){
            for(SupplyMaterial material:ref.materials){
                combined.merge(key(material),material,ChainReport::combine);
            }
        }
        for(SupplyMaterial material:combined.values()){
            taskDetails.add(new Row("",title,group,material,null,-1,alt?0:editableTasks(material)));
        }
        if(alt){
            for(ChainReport.Group ref:refs){
                for(ChainReport.Problem problem:ref.problems){addProblem(taskDetails,problem,-1);}
            }
        }
    }

    List<MaterialUsage> uses(SupplyMaterial row){return usages.getOrDefault(key(row),Collections.emptyList());}
    private int editableTasks(SupplyMaterial row){
        if(row.catalyst){return 0;}
        int count=0;
        for(MaterialUsage use:uses(row)){
            if(!use.material.configured&&use.group.available.keySet().stream().anyMatch(link->SupplyLinkEditor.accepts(use.material,link))){count++;}
        }
        return count;
    }

    static final class Row {
        final String text,subtitle;
        final ChainReport.Group group;
        final SupplyMaterial material;
        final RecipeCapacityIssue issue;
        final int problem,options;
        Row(String text,String subtitle,ChainReport.Group group,SupplyMaterial material,RecipeCapacityIssue issue,
                int problem,int options){
            this.text=text;this.subtitle=subtitle;this.group=group;this.material=material;
            this.issue=issue;this.problem=problem;this.options=options;
        }
        Row(String text){this(text,"",null,null,null,-1,0);}
    }

    static String materialName(SupplyMaterial material,String name){
        return material.catalyst?"催化剂 · "+name:name;
    }
    static String quantities(SupplyMaterial material){
        return "需 "+material.required+" · 可用 "+(material.required-material.amount)+" · 缺 "+material.amount
                +(material.fluid?" mB":" 件");
    }

    private void rebuild(){
        rows.clear();
        if(!report.totals.isEmpty()){rows.add(new Row("§e确定缺料（"+report.totals.size()+"）"));}
        for(SupplyMaterial total:report.totals){
            List<MaterialUsage> entries=uses(total);
            ChainReport.Group owner=entries.isEmpty()?null:entries.get(0).group;
            rows.add(new Row("",entries.isEmpty()?"":"涉及 "+entries.size()+" 个任务",
                    owner,total,null,-1,editableTasks(total)));
        }
        if(!report.totals.isEmpty()&&!report.skippedStores.isEmpty()){
            rows.add(new Row("§6已跳过失效仓储（"+report.skippedStores.size()+"）"));
            for(String reason:report.skippedStores){rows.add(new Row(reason));}
        }
        details=new Row(expanded?"[-] 收起任务明细":"[+] 展开任务明细和备选方案");
        if(!taskDetails.isEmpty()){rows.add(details);}
        if(expanded){rows.addAll(taskDetails);}
        addProblems(false);addProblems(true);
        frame=null;
    }

    private void addProblems(boolean pending){
        Map<List<?>,Integer> distinct=new LinkedHashMap<>();
        for(int index=0;index<report.problems.size();index++){
            ChainReport.Problem p=report.problems.get(index);
            if(p.pending!=pending){continue;}
            // 同一书签可能在多个分支重复报错。保留原始下标，不能合并不同位置或数量证据。
            List<Object> id=new ArrayList<>(java.util.Arrays.asList(p.scope,p.recipeId,p.recipe,p.circuit,p.nodeId,p.reason,p.dependency));
            for(RecipeCapacityIssue issue:p.issues){
                id.add(java.util.Arrays.asList(issue.identity,issue.fluid,issue.input,issue.required,issue.capacity,
                        issue.positions,issue.shared,issue.nodeId));
            }
            distinct.putIfAbsent(id,index);
        }
        if(distinct.isEmpty()){return;}
        rows.add(new Row((pending?"§6无法核实":"§c配置异常")+"（"+distinct.size()+"）"));
        for(int index:distinct.values()){addProblem(rows,report.problems.get(index),index);}
    }

    private void addProblem(List<Row> target,ChainReport.Problem problem,int index){
        String circuit=problem.circuit==null||problem.circuit.isEmpty()?"":" · 电路 "+problem.circuit;
        String recipe=problem.recipe==null?"":problem.recipe;
        if(problem.outputNode!=null){
            recipe+=" · "+ConfigurationClient.serialRecipeMachine(problem.outputNode)
                    +" · "+ConfigurationClient.resourceDisplay(problem.outputNode.output).name;
        }
        target.add(new Row(titles.getOrDefault(problem.scope,problem.title)+circuit,recipe,tasks.get(problem.scope),null,null,
                problem.scope==null?-1:index,0));
        if(problem.reason!=null&&!problem.reason.isEmpty()){
            target.add(new Row((problem.pending?"§6":"§c")+problem.reason));
        }
        if(problem.dependency!=null){
            String amounts=TaskFailureFeedback.dependencyAmounts(problem.dependency);
            if(!amounts.isEmpty()){
                // 这是推演到该步时的可用量，沿用问题明细行，不加入可选择链接的缺料列表。
                String name=ConfigurationClient.resourceDisplay((String)problem.dependency.get("identity")).name;
                target.add(new Row("输入 · "+name,amounts,null,null,null,-1,0));
            }
        }
        for(RecipeCapacityIssue issue:problem.issues){
            String name=ConfigurationClient.resourceDisplay(issue.identity).name;
            String unit=issue.fluid?" mB":" 件";
            String desc=(issue.input?"输入 · ":"输出 · ")+name+(issue.positions.isEmpty()?" · 未绑定位置":"")
                    +(issue.shared?" · 共享位置冲突":" · 差 "+(issue.required-issue.capacity)+unit);
            target.add(new Row(desc,"单份需 "+issue.required+unit+" · 总容量 "+issue.capacity+unit,null,null,issue,-1,0));
        }
    }

    List<Row> rows(){return Collections.unmodifiableList(rows);}
    int problemIndex(){return problemIndex;}
    MaterialUsageEditor editor(){return editor;}
    Layout layout(int width,int height){
        if(frame==null||frame.width!=width||frame.height!=height){
            frame=new Layout(width,height,first,rows.size());
            first=frame.first;
        }
        return frame;
    }
    boolean matches(int width,int height){return frame!=null&&frame.width==width&&frame.height==height;}

    private void edit(Row row){
        if(row.options==0){return;}
        editor=new MaterialUsageEditor(row.material,uses(row.material),new LinkedHashMap<>(changes));
        frame=null;
    }

    Map<String,List<SupplyLink>> choices(){
        return editor!=null?editor.choices():Collections.unmodifiableMap(new LinkedHashMap<>(changes));
    }
    private void back(){
        editor=null;frame=null;notice="";
    }
    void rightClick(int x,int y){
        if(frame!=null&&editor!=null){editor.mouse(x,y,1,true,0);}
    }
    boolean escape(){
        if(editor==null){return false;}
        if("cancel".equals(editor.escape())){back();}
        return true;
    }
    void feedback(String message){
        notice=message;
        if(editor!=null){editor.feedback(message);}
    }

    String mouse(int x,int y,int wheel){
        Layout v=frame;
        if(v==null){return "";}
        if(editor!=null){
            String action=editor.mouse(x,y,wheel==0?0:-1,wheel==0,wheel);
            if("cancel".equals(action)){changes.clear();changes.putAll(editor.choices());back();return "";}
            return action;
        }
        if(wheel!=0){
            if(v.panel.contains(x,y)){
                first=Math.max(0,Math.min(rows.size()-v.visible,first+(wheel>0?-1:1)));frame=null;
            }
            return "";
        }
        if(v.close.contains(x,y)){return "close";}
        if(!v.available){return "";}
        if(!changes.isEmpty()){
            if(v.save.contains(x,y)){return "save";}
            if(v.once.contains(x,y)){return "once";}
        }
        notice="";
        for(int i=0;i<v.visible;i++){
            if(!v.row(i).contains(x,y)){continue;}
            Row row=rows.get(first+i);
            if(row==details){expanded=!expanded;rebuild();}
            else if(row.problem>=0&&v.review(i).contains(x,y)){problemIndex=row.problem;return "review";}
            else if(row.material!=null){edit(row);}
            break;
        }
        return "";
    }

    private Row hovered(int x,int y){
        if(frame!=null){
            for(int i=0;i<frame.visible;i++){if(frame.row(i).contains(x,y)){return rows.get(first+i);}}
        }
        return null;
    }
    String bookmarkAt(int x,int y){
        if(editor!=null){return editor.bookmarkAt(x,y);}
        Row row=hovered(x,y);
        return row==null||row.material==null?null:row.material.identity;
    }
    Object sourceAt(int x,int y){
        if(editor!=null){return editor.sourceAt(x,y);}
        Row row=hovered(x,y);
        ChainReport.Group group=row==null?null:row.group;
        return group==null?null:group.source;
    }

    void draw(TaskSupplyDialog dialog,Object screen,int width,int height,int mx,int my,Supplier<Object> root)
            throws ReflectiveOperationException {
        Layout v=layout(width,height);
        ConfigurationClient.NativeUi ui=dialog.ui;
        if(editor!=null){editor.draw(ui,screen,width,height,mx,my);return;}
        ui.push.invoke(null,0x46101);
        try{
            dialog.disableDepth.invoke(null);
            dialog.fill(new Rect(0,0,width,height),SCRIM);
            dialog.plate(v.panel,PANEL,false);
            int x=(int)v.panel.x+7,y=(int)v.panel.y+6,w=(int)v.panel.width-14;
            dialog.button(v.close,"关闭",false,mx,my);
            if(!v.available){ui.text("请扩大窗口",x,y,w,RED);return;}
            ui.text("本轮任务受阻 · 尚未投料",x,y,w-64,RED);
            if(v.visible<rows.size()){ui.text((first+1)+"-"+(first+v.visible)+"/"+rows.size(),x+w-62,y,62,MUTED);}
            List<String> tip=null;
            for(int i=0;i<v.visible;i++){
                Row row=rows.get(first+i);
                Rect area=v.row(i);
                boolean inside=area.contains(mx,my);
                boolean link=row.options>0;
                int face=row==details?buttonColor(true,inside):link&&inside?HOVER:row.material!=null?LIST:DARK;
                dialog.plate(area,face,row!=details);
                if(link){dialog.fill(new Rect(area.x+2,area.y+2,2,area.height-4),BLUE);}
                int tx=(int)area.x+5,ty=(int)area.y+3,tw=(int)area.width-10;
                String text=row.text,sub=row.subtitle;
                if(row.material!=null){
                    SupplyMaterial material=row.material;
                    GameDisplayNames.Display display=names.computeIfAbsent(material,
                            key->TaskSupplyDialog.resourceDisplay(key.identity,row.group==null?null:row.group.source,root));
                    dialog.icon(display,tx,ty+1);tx+=20;tw-=20;
                    text=materialName(material,display.name);
                    if(first+i>0&&first+i<=report.totals.size()&&!row.subtitle.isEmpty()){text+=" · "+row.subtitle;}
                    sub=quantities(material);
                    if(link){
                        int lx=(int)(area.x+area.width)-22;
                        dialog.frame(new Rect(lx,ty+5,10,7),BLUE,face);
                        dialog.frame(new Rect(lx+6,ty+9,10,7),BLUE,face);
                        dialog.fill(new Rect(lx+5,ty+10,6,2),BLUE);
                        tw-=19;
                    }
                }else{
                    if(row.group!=null&&products.containsKey(row.group.scope)){
                        dialog.icon(products.get(row.group.scope),tx,ty+1);tx+=20;tw-=20;
                    }
                    if(row.problem>=0){
                        dialog.button(v.review(i),report.problems.get(row.problem).recipeId<0?"查看路线":"查看问题节点",true,mx,my);
                        tw-=82;
                    }
                }
                ui.text(text,tx,ty+(sub.isEmpty()?5:0),tw,face==DARK?WHITE:row==details?BLUE:INK);
                if(!sub.isEmpty()){
                    String line=sub;
                    if(row.material!=null&&ui.textWidth(line)>tw){
                        line="缺 "+row.material.amount+(row.material.fluid?" mB":" 件")+" · 悬停查看数量";
                    }
                    ui.text(line,tx,ty+11,tw,face==DARK?WHITE:link?BLUE:RED);
                }
                if(inside){
                    tip=new ArrayList<>();tip.add(text);
                    if(row.material!=null){
                        String unit=row.material.fluid?" mB":" 件";
                        tip.add("需求 "+row.material.required+unit);
                        tip.add("可用 "+(row.material.required-row.material.amount)+unit);
                        tip.add("缺少 "+row.material.amount+unit);
                    }else if(!sub.isEmpty()){tip.add(sub);}
                    if(row.issue!=null){tip.addAll(row.issue.positions);}
                    if(row.material!=null){
                        if(!row.subtitle.isEmpty()&&first+i>report.totals.size()){tip.add(row.subtitle);}
                        if(row.material.catalyst){tip.add("催化剂可复用，按最大缺口统计");}
                        else if(link){tip.add("左键查看用料任务 · "+row.options+" 个可更换链接");}
                        else if(row.group==null||!row.group.alternative){tip.add(row.material.configured?"本地生产节点不能临时切换":"没有可链接的补料任务");}
                        if(row.group!=null&&row.group.alternative){tip.add("备选方案，只读且不计入汇总");}
                    }
                }
            }
            if(!changes.isEmpty()){
                dialog.button(v.once,"仅本次使用",false,mx,my);
                dialog.button(v.save,"保存链接并继续",true,mx,my);
            }
            String hint=changes.isEmpty()?"关闭结束本轮":"已修改 "+changes.size()+" 个任务的链接 · 提交后重新核对";
            ui.text(notice.isEmpty()?hint:notice,x,(int)v.close.y-12,w,INK);
            if(tip!=null){dialog.hover.invoke(screen,tip,mx,my);}
        }finally{ui.pop.invoke(null);}
    }

    static final class Layout {
        final int width,height,visible,first;
        final Rect panel,close,once,save;
        final boolean available;
        Layout(int width,int height,int scroll,int count){
            this.width=width;this.height=height;
            int w=Math.max(0,Math.min(408,width-8));
            int h=Math.max(0,Math.min(60+25*Math.max(1,Math.min(14,count)),height-8));
            int x=(width-w)/2,y=(height-h)/2,bottom=y+h-24;
            panel=new Rect(x,y,w,h);
            available=w>=228&&h>=85;
            close=new Rect(x+5,bottom,44,18);
            once=new Rect(x+w-168,bottom,69,18);
            save=new Rect(x+w-95,bottom,90,18);
            visible=Math.min(count,Math.max(0,(h-60)/25));
            first=Math.max(0,Math.min(scroll,count-visible));
        }
        Rect row(int i){return new Rect(panel.x+5,panel.y+21+i*25,panel.width-10,24);}
        Rect review(int i){Rect r=row(i);return new Rect(r.x+r.width-81,r.y+3,78,18);}
    }
}
