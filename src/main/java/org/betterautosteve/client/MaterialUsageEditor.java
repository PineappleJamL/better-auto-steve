package org.betterautosteve.client;

import static org.betterautosteve.client.MonitorStyle.*;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.task.SupplyLink;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 缺料页只编辑当前材料。供料顺序由右栏的明确选择产生，浏览、勾选和展开不写入任务。 */
final class MaterialUsageEditor {
    private final SupplyMaterial material;
    private final List<MaterialUsage> tasks;
    private final Map<String,List<SupplyLink>> drafts;
    private final Set<MaterialUsage> editable=new LinkedHashSet<>(),checked=new LinkedHashSet<>(),expanded=new LinkedHashSet<>();
    private final List<MaterialUsage> rows=new ArrayList<>();
    private final List<List<String>> details=new ArrayList<>();
    private final Map<MaterialUsage,List<SupplyLink>> existing=new HashMap<>();
    private final Map<SupplyLink,String> supplierTitles=new HashMap<>();
    private int first;
    private SupplyLinkEditor editor;

    MaterialUsageEditor(SupplyMaterial material,List<MaterialUsage> tasks,Map<String,List<SupplyLink>> drafts){
        this.material=material;this.tasks=new ArrayList<>(tasks);this.drafts=new LinkedHashMap<>(drafts);
        for(MaterialUsage use:tasks){
            List<SupplyLink> current=new ArrayList<>();
            for(SupplyLink link:before(use)){if(same(link)){current.add(link);}}
            existing.put(use,current);
            if(!use.group.alternative&&!use.material.configured&&!use.material.catalyst
                    &&use.group.available.keySet().stream().anyMatch(link->allowed(use,link))){editable.add(use);}
        }
        if(editable.size()==1){checked.addAll(editable);}
        rebuildRows();
        rebuildEditor();
    }

    private List<SupplyLink> before(MaterialUsage use){return drafts.getOrDefault(use.group.scope,use.group.selected);}
    private boolean same(SupplyLink link){return material.fluid==link.fluid&&material.identity.equals(link.material);}
    private boolean allowed(MaterialUsage use,SupplyLink link){
        return same(link)&&!link.treeScope.equals(use.group.scope)&&SupplyLinkEditor.accepts(use.material,link)
                &&use.group.available.containsKey(link);
    }

    private void rebuildRows(){
        rows.clear();details.clear();
        for(MaterialUsage use:tasks){
            rows.add(use);details.add(null);
            if(expanded.contains(use)){
                if(use.needs.size()>1){
                    int n=0;
                    for(SupplyMaterial need:use.needs){
                        rows.add(use);details.add(java.util.Arrays.asList("本轮需求 "+(++n),ChainReportDialog.quantities(need)));
                    }
                }
                if(use.inputs.size()>1){
                    int n=0;
                    for(SupplyMaterial input:use.inputs){
                        rows.add(use);details.add(java.util.Arrays.asList("用料位置 "+(++n)+(input.configured?" · 本地生产只读":""),
                                "配方每份用 "+quantity(input.amount)));
                    }
                }
            }
        }
    }

    private void rebuildEditor(){
        // 左侧变更作用范围后，不能把上一次右侧选择自动授权给新勾选的任务。
        Map<SupplyLink,NeiSupplyCatalog.Candidate> common=new LinkedHashMap<>();
        Map<String,Long> outputs=new LinkedHashMap<>();
        if(!checked.isEmpty()){
            MaterialUsage initial=checked.iterator().next();
            for(Map.Entry<SupplyLink,NeiSupplyCatalog.Candidate> entry:initial.group.available.entrySet()){
                SupplyLink link=entry.getKey();
                if(checked.stream().allMatch(use->allowed(use,link))){
                    common.put(link,entry.getValue());outputs.put(link.output,initial.material.outputs.get(link.output));
                }
            }
        }
        SupplyMaterial target=new SupplyMaterial(material.identity,material.fluid,-1,material.amount,outputs,false);
        editor=new SupplyLinkEditor(Collections.singletonList(target),Collections.emptyList(),common,true,target,"",Collections.emptyList());
        editor.usage=this;
    }

    boolean dirty(List<SupplyLink> replacement){
        return !replacement.isEmpty()&&checked.stream().anyMatch(use->!replacement.equals(existing.get(use)));
    }
    Map<String,List<SupplyLink>> choices(){
        Map<String,List<SupplyLink>> result=new LinkedHashMap<>(drafts);
        List<SupplyLink> replacement=editor.links();
        if(!replacement.isEmpty()){
            for(MaterialUsage use:checked){
                if(replacement.equals(existing.get(use))){continue;}
                List<SupplyLink> next=new ArrayList<>();
                boolean inserted=false;
                for(SupplyLink previous:before(use)){
                    if(!same(previous)){next.add(previous);}
                    else if(!inserted){next.addAll(replacement);inserted=true;}
                }
                if(!inserted){next.addAll(replacement);}
                if(SupplyPriority.byMaterial(next).equals(SupplyPriority.byMaterial(use.group.selected))){result.remove(use.group.scope);}
                else{result.put(use.group.scope,Collections.unmodifiableList(next));}
            }
        }
        return Collections.unmodifiableMap(result);
    }

    int rowCount(){return rows.size();}
    SupplyLinkEditor.Layout layout(int width,int height){
        SupplyLinkEditor.Layout v=editor.layout(width,height);
        first=Math.min(first,Math.max(0,rows.size()-v.rows));
        return v;
    }
    String escape(){return editor.escape();}
    void feedback(String message){editor.feedback(message);}
    void draw(ConfigurationClient.NativeUi ui,Object screen,int width,int height,int mx,int my)throws ReflectiveOperationException{
        layout(width,height);editor.draw(ui,screen,width,height,mx,my);
    }
    private MaterialUsage hovered(int x,int y){
        SupplyLinkEditor.Layout v=editor.usageLayout();
        if(v!=null&&v.available){
            for(int i=0;i<v.rows&&first+i<rows.size();i++){if(v.left(i).contains(x,y)){return rows.get(first+i);}}
        }
        return null;
    }
    String bookmarkAt(int x,int y){
        MaterialUsage use=hovered(x,y);
        return use==null?null:use.group.output==null?material.identity:use.group.output;
    }
    Object sourceAt(int x,int y){
        MaterialUsage use=hovered(x,y);
        return use==null?null:use.group.source;
    }

    String mouse(int x,int y,int button,boolean down,int wheel){
        SupplyLinkEditor.Layout v=editor.usageLayout();
        if(v!=null&&v.available){
            if(wheel!=0&&v.materials.contains(x,y)){
                first=Math.max(0,Math.min(first+(wheel>0?-1:1),rows.size()-v.rows));
                editor.invalidateLayout();return "";
            }
            if(down&&button==0&&wheel==0){
                if(v.all().contains(x,y)){
                    if(checked.size()==editable.size()){checked.clear();}else{checked.addAll(editable);}
                    rebuildEditor();return "";
                }
                for(int i=0;i<v.rows&&first+i<rows.size();i++){
                    if(!v.left(i).contains(x,y)){continue;}
                    MaterialUsage use=rows.get(first+i);
                    if(details.get(first+i)!=null){return "";}
                    if(use.count()>1&&v.expand(i).contains(x,y)){
                        if(!expanded.remove(use)){expanded.add(use);}
                        rebuildRows();editor.invalidateLayout();return "";
                    }
                    if(editable.contains(use)){
                        if(!checked.remove(use)){checked.add(use);}
                        rebuildEditor();
                    }
                    return "";
                }
            }
        }
        return editor.mouse(x,y,button,down,wheel);
    }

    String emptyHint(){return checked.isEmpty()?"请先勾选左侧任务":"没有共同可用的供料任务";}
    String hint(){
        if(checked.isEmpty()){return "勾选用料任务，再选择供料任务 · Esc 放弃本页修改";}
        return "已选 "+checked.size()+" 个任务 · 分别更换请先暂存返回 · Esc 放弃本页修改";
    }
    private String quantity(long n){return n+(material.fluid?" mB":" 件");}

    private String supplier(MaterialUsage use,SupplyLink link){
        if(!allowed(use,link)){return "链接失效";}
        NeiSupplyCatalog.Candidate tree=use.group.available.get(link);
        String name=editor.display(link.output).name;
        if(tree==null||!supplierTitles.containsKey(link)){return name;}
        return supplierTitles.get(link);
    }
    String supplierTitle(SupplyLink link){return supplierTitles.getOrDefault(link,editor.display(link.output).name);}

    List<String> drawTasks(ConfigurationClient.NativeUi ui,SupplyLinkEditor.Layout v,int mx,int my)throws ReflectiveOperationException{
        if(supplierTitles.isEmpty()){
            Map<String,Set<String>> names=new HashMap<>(),groups=new HashMap<>();
            Map<SupplyLink,NeiSupplyCatalog.Candidate> sources=new LinkedHashMap<>();
            for(MaterialUsage use:tasks){
                for(Map.Entry<SupplyLink,NeiSupplyCatalog.Candidate> entry:use.group.available.entrySet()){
                    if(same(entry.getKey())){sources.putIfAbsent(entry.getKey(),entry.getValue());}
                }
            }
            for(SupplyLink link:sources.keySet()){
                String name=editor.display(link.output).name;
                names.computeIfAbsent(name,k->new LinkedHashSet<>()).add(link.treeScope);
                NeiSupplyCatalog.Candidate tree=sources.get(link);
                if(tree!=null){
                    String number=tree.id.substring(tree.id.lastIndexOf('/')+1);
                    groups.computeIfAbsent(name+"/"+number,k->new LinkedHashSet<>()).add(link.treeScope);
                }
            }
            sources.forEach((link,tree)->{
                String name=editor.display(link.output).name;
                String number=tree==null?"":tree.id.substring(tree.id.lastIndexOf('/')+1);
                String group=tree==null||names.get(name).size()<2?"":ChainReportDialog.bookmarkSuffix(
                        tree.id,number,groups.get(name+"/"+number).size()>1);
                supplierTitles.put(link,name+group);
            });
        }
        int x=(int)v.materials.x,y=(int)v.materials.y-13;
        editor.button(ui,v.all(),checked.size()==editable.size()?"全不选":"全选",!editable.isEmpty(),mx,my);
        String heading=rows.size()>v.rows?SupplyLinkEditor.page("用料",first,v.rows,rows.size()):"用料任务 "+checked.size()+"/"+editable.size();
        ui.text(heading,x,y,(int)v.materials.width-39,INK);
        List<String> tip=null;
        List<SupplyLink> next=editor.links();
        for(int i=0;i<v.rows&&first+i<rows.size();i++){
            int index=first+i;
            MaterialUsage use=rows.get(index);
            List<String> detail=details.get(index);
            Rect area=v.left(i);
            int tx=(int)area.x+5,ty=(int)area.y+4,tw=(int)area.width-10;
            boolean inside=area.contains(mx,my);
            if(detail!=null){
                editor.slot(area,LIST,EDGE);
                ui.text("  "+detail.get(0),tx,ty,tw,MUTED);
                ui.text("  "+detail.get(1),tx,ty+13,tw,BLUE);
                if(inside){tip=java.util.Arrays.asList(use.title,detail.get(0),detail.get(1));}
                continue;
            }
            boolean enabled=editable.contains(use),selected=checked.contains(use),more=use.count()>1;
            editor.slot(area,!enabled?DISABLED:inside?HOVER:selected?SELECTED:LIST,selected?BLUE:EDGE);
            GameDisplayNames.Display icon=use.product;
            if(icon!=null&&icon.stack!=null){editor.icon(ui,icon.stack,tx,ty);tx+=19;tw-=19;}
            String title=(enabled?(selected?"[x] ":"[ ] "):"")+use.title;
            String amount=use.missing>0?"缺 "+quantity(use.missing):use.needs.isEmpty()?"未报告缺口":"库存已够";
            if(more){
                editor.button(ui,v.expand(i),expanded.contains(use)?"-":"+",true,mx,my);
                amount+=" · "+use.count()+(use.needs.size()>use.inputs.size()?" 笔":" 处");tw-=18;
            }
            List<SupplyLink> links=existing.get(use);
            String status=use.material.configured?"本地生产 · 只读":!enabled?"无共同来源 · 只读":links.isEmpty()?"未链接":
                    "当前 "+supplier(use,links.get(0))+(links.size()>1?" 等 "+links.size()+" 项":"");
            if(selected&&!next.isEmpty()&&!next.equals(links)){
                status="待换为 "+supplierTitle(next.get(0))+(next.size()>1?" 等 "+next.size()+" 项":"");
            }
            ui.text(title,tx,ty,tw,enabled?INK:MUTED);
            ui.text(amount,tx,ty+10,tw,use.missing>0?RED:use.needs.isEmpty()?MUTED:GREEN);
            ui.text(status,(int)area.x+5,ty+20,(int)area.width-10,enabled?BLUE:MUTED);
            if(inside){
                tip=new ArrayList<>();tip.add(use.title);tip.add(amount);
                tip.add(status);
                if(!links.isEmpty()){tip.add("当前链接");}
                for(int n=0;n<links.size()&&n<8;n++){tip.add("["+(n+1)+"] "+supplier(use,links.get(n)));}
                if(links.size()>8){tip.add("共 "+links.size()+" 个来源");}
                if(more){tip.add("点右侧 +/- 查看各处用量");}
                if(enabled){tip.add("更改勾选范围后需重新选择供料顺序");}
            }
        }
        return tip;
    }
}
