package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.RecipeCapacityIssue;
import org.betterautosteve.task.SupplyLink;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 通过实际逻辑坐标驱动汇总、展开和跨任务选择，不依赖游戏或伪造库存。 */
public final class ChainReportDialogTest {
    private static int checks;
    private static final String MAIN="nei-group:00000000-0000-0000-0000-000000000001";
    private static final String OTHER="nei-group:00000000-0000-0000-0000-000000000002";
    private static final String METAL="16:minecraft:copper:0:null",WATER="5:water:null";
    private static final SupplyLink FIRST=new SupplyLink(false,METAL,METAL,OTHER,"metal");
    private static final SupplyLink SECOND=new SupplyLink(true,WATER,WATER,MAIN,"water");
    private static final SupplyMaterial copper=material(METAL,false,10),water=material(WATER,true,500);

    private ChainReportDialogTest(){}
    private static SupplyMaterial material(String identity,boolean fluid,long amount){
        return new SupplyMaterial(identity,fluid,-1,amount,Collections.singletonMap(identity,amount),false);
    }
    private static ChainReport.Group group(String scope,String title,boolean alternative,SupplyMaterial row,SupplyLink option){
        return new ChainReport.Group(scope,title,alternative,Collections.singletonList(row),Collections.emptyList(),
                Collections.singletonMap(option,null));
    }
    private static String click(ChainReportDialog d,Rect r){
        return d.mouse((int)r.x+1,(int)r.y+1,0);
    }
    private static ChainReportDialog.Layout layout(ChainReportDialog d){
        return d.layout(640,480);
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static void capacityOnly()throws ReflectiveOperationException{
        ChainReportDialog.Layout shortList=new ChainReportDialog.Layout(1280,720,0,3);
        ChainReportDialog.Layout longList=new ChainReportDialog.Layout(1280,720,999,90);
        check(shortList.panel.height<=160&&shortList.panel.width<=420&&shortList.visible==3,"短报告不留大片空行");
        check(longList.panel.height<=410&&longList.visible>=10&&longList.first+longList.visible==90,"长报告滚动能查看末行");
        java.lang.reflect.Constructor<RecipeCapacityIssue> constructor=RecipeCapacityIssue.class.getDeclaredConstructor(
                int.class,String.class,boolean.class,boolean.class,long.class,long.class,List.class,boolean.class,String.class);
        constructor.setAccessible(true);
        RecipeCapacityIssue oxygen=constructor.newInstance(6,"6:oxygen:null",true,true,27000L,8000L,
                Collections.singletonList("(25,66,26)"),false,"node");
        RecipeCapacityIssue waterIn=constructor.newInstance(6,WATER,true,true,9000L,8000L,
                Collections.singletonList("(25,65,26)"),false,"node");
        RecipeCapacityIssue acid=constructor.newInstance(6,"12:sulfuricacid:null",true,false,9000L,8000L,
                Collections.singletonList("(23,66,26)"),false,"node");
        RecipeCapacityIssue shared=constructor.newInstance(6,METAL,false,false,1L,64L,
                Collections.singletonList("(23,66,26) 槽 1"),true,"node");
        ChainReport.Problem problem=new ChainReport.Problem(OTHER,"补料任务","硫酸","7","node","容量不足",6,false,
                Arrays.asList(oxygen,waterIn,acid,shared));
        ChainReport report=new ChainReport(Collections.emptyList(),Collections.emptyList(),Collections.singletonList(problem));
        Map<String,Object> prompt=new java.util.LinkedHashMap<>();
        prompt.put("token","capacity");prompt.put("phase","CHOOSE");prompt.put("chainReport",report);
        check(TaskSupplyDialog.prompt(Collections.singletonMap("serialSupply",prompt))==prompt,
                "无缺料的纯配置问题不能依赖虚构材料或数量打开");
        ChainReportDialog dialog=new ChainReportDialog("capacity",report);
        List<ChainReportDialog.Row> rows=dialog.rows();
        check(rows.stream().anyMatch(r->r.problem==0&&r.text.contains("电路 7")&&r.subtitle.equals("硫酸")),
                "配置标题保留任务、配方和电路");
        check(rows.stream().anyMatch(r->r.issue==oxygen&&r.text.contains("差 19000 mB")&&r.subtitle.contains("27000 mB")
                &&r.subtitle.contains("8000 mB")),"单份氧气缺口与总容量");
        check(rows.stream().anyMatch(r->r.issue==waterIn&&r.text.startsWith("输入")&&r.text.contains("差 1000 mB"))
                &&rows.stream().anyMatch(r->r.issue==acid&&r.text.startsWith("输出")&&r.text.contains("差 1000 mB")),
                "水输入与硫酸输出分别展示");
        check(rows.stream().anyMatch(r->r.issue==shared&&r.text.contains("共享位置冲突")&&!r.text.contains("差 -")),
                "互斥位置不显示负缺口");
        ExecutionPlan.Node node=new ExecutionPlan.Node(6,"{\"handlerName\":\"化学反应器\"}",METAL,1,1,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ChainReport.Problem spareIssue=new ChainReport.Problem(OTHER,"备用任务","配方 7","2","node","备用仓容量不足",
                6,false,Collections.singletonList(oxygen),node);
        ChainReport.Group spare=new ChainReport.Group(OTHER,"备用任务",false,Collections.emptyList(),Collections.emptyList(),
                Collections.emptyMap(),null,Collections.singletonList(spareIssue)).alternative();
        ChainReportDialog alternative=new ChainReportDialog("alternatives",new ChainReport(Collections.emptyList(),
                Collections.singletonList(spare),Collections.singletonList(problem)));
        check(alternative.rows().stream().noneMatch(r->r.text.contains("备用仓容量不足")),"备用配置问题默认收起");
        check(rows.stream().noneMatch(r->r.text.contains("确定缺料")),"纯配置故障不显示空缺料区");
        click(alternative,layout(alternative).row(0));
        check(alternative.rows().stream().anyMatch(r->r.problem<0&&r.subtitle.contains("配方 7")
                &&r.subtitle.contains("化学反应器")&&r.subtitle.endsWith(ConfigurationClient.resourceDisplay(METAL).name)),
                "实际配方标题保留配方号、机器和产物，备选无定位权限");
        check(alternative.rows().stream().anyMatch(r->r.text.contains("备用仓容量不足"))
                &&alternative.rows().stream().filter(r->r.problem>=0).count()==1,"备选问题只读展示，不影响主报告下标");
        prompt.remove("chainReport");prompt.put("chainPreflight",true);
        check(TaskSupplyDialog.chainPrompt(prompt),"原生快照缺一帧时不得回退旧弹窗");
        prompt.put("phase","SAVING");
        check(TaskSupplyDialog.chainPrompt(prompt),"保存链式草稿时不得将真实目标误报成缺料");
    }
    private static void repeatedUses()throws ReflectiveOperationException{
        String extra="nei-group:00000000-0000-0000-0000-000000000003";
        SupplyMaterial a=material(WATER,true,144),b=material(WATER,true,720);
        ChainReport.Group first=group(MAIN,"主任务",false,a,SECOND);
        ChainReport.Group second=group(OTHER,"补料任务 · 第 9 组",false,b,SECOND);
        ChainReport.Group third=group(OTHER,"补料任务 · 第 9 组",false,a,SECOND);
        ChainReport.Problem broken=new ChainReport.Problem(OTHER,second.title,"配方 2","",null,"链接失效",1,true,Collections.emptyList());
        List<ChainReport.Group> tasks=new java.util.ArrayList<>();
        for(ChainReport.Group group:Arrays.asList(first,second,group(extra,"补料任务 · 第 11 组",false,a,SECOND))){
            tasks.add(new ChainReport.Group(group.scope,group.title,false,group.materials,group.selected,group.available,
                    null,Collections.emptyList(),group.scope,group==second?"9":"11"));
        }
        ChainReport report=new ChainReport(Arrays.asList(a,b,a),Arrays.asList(first,second,third),
                Arrays.asList(broken,broken)).withUsages(tasks);
        ChainReportDialog d=new ChainReportDialog("rubber",report,task->new GameDisplayNames.Display(
                task.scope.equals(MAIN)?"电动泵（HV）":"电动马达（HV）",null));
        check(ChainReportDialog.bookmarkSuffix("4/9","9",true).equals(" · 第 5 页第 9 组")
                &&ChainReportDialog.bookmarkSuffix("4/9","9",false).equals(" · 第 9 组"),
                "跨页产物和组号均相同时才补页号");
        List<MaterialUsage> uses=d.uses(a);
        check(report.totals.get(0).amount==1008&&uses.size()==3&&uses.get(0).missing==144&&uses.get(1).missing==864
                &&uses.get(1).needs.size()==2&&uses.get(2).missing==0,"汇总 1008 mB，保留两笔实际缺口和库存足够的用料任务");
        check(uses.get(0).title.equals("主任务 · 电动泵（HV）")&&uses.get(1).title.equals("电动马达（HV） · 第 9 组")
                &&uses.get(2).title.endsWith("第 11 组"),"名称只在同名任务间附加组号");
        check(d.rows().get(1).subtitle.equals("涉及 3 个任务")&&d.rows().stream().filter(row->row.problem>=0).count()==1,
                "按书签任务统计，重复异常保留一次和原始定位下标");
        click(d,layout(d).row(2));
        check(d.rows().stream().filter(r->r.text.contains("2 处引用")).count()==1
                &&d.rows().stream().anyMatch(r->r.group!=null&&OTHER.equals(r.group.scope)&&r.material!=null&&r.material.amount==864),
                "重复引用只显示一个任务标题，明细用量累加");
        click(d,layout(d).row(1));
        check(d.editor()!=null&&d.choices().isEmpty(),"点汇总只打开用料列表，未勾选任务没有隐式编辑");
        d.escape();
    }
    private static void materialCounts()throws ReflectiveOperationException{
        SupplyMaterial item=new SupplyMaterial(METAL,false,-1,3,Collections.singletonMap(METAL,3L),false,8,false);
        SupplyMaterial mold=new SupplyMaterial(METAL,false,-1,1,Collections.emptyMap(),false,3,true);
        SupplyMaterial otherMold=new SupplyMaterial(METAL,false,-1,2,Collections.emptyMap(),false,2,true);
        SupplyMaterial fluid=new SupplyMaterial(WATER,true,-1,17500,Collections.emptyMap(),false,27000,false);
        ChainReport.Group main=new ChainReport.Group(MAIN,"主任务",false,Arrays.asList(item,mold),
                Collections.emptyList(),Collections.singletonMap(FIRST,null));
        ChainReport.Group child=new ChainReport.Group(OTHER,"补料任务",false,Arrays.asList(otherMold,fluid),
                Collections.emptyList(),Collections.emptyMap());
        ChainReport report=new ChainReport(Arrays.asList(item,mold,otherMold,fluid,item),Arrays.asList(main,child),
                Collections.singletonList(new ChainReport.Problem(MAIN,"主任务","配方 4","",null,
                        "仓储无法到达",3,true,Collections.emptyList())));
        check(report.totals.size()==3,"同身份的催化剂和消耗品分开统计");
        SupplyMaterial spend=report.totals.get(0),held=report.totals.get(1);
        check(spend.amount==6&&spend.required==16&&!spend.catalyst,"物品需求相加、只计净缺量");
        check(held.amount==2&&held.required==2&&held.catalyst,"跨任务可复用的催化剂按最大实际缺口所对应的需求展示");
        check(ChainReportDialog.materialName(held,"铜").contains("催化剂")&&ChainReportDialog.materialName(spend,"铜").equals("铜"),
                "同名催化剂有独立标识");
        check(ChainReportDialog.quantities(spend).equals("需 16 · 可用 10 · 缺 6 件")
                &&ChainReportDialog.quantities(fluid).equals("需 27000 · 可用 9500 · 缺 17500 mB"),"物品和流体按正确单位显示三项数量");
        ChainReportDialog dialog=new ChainReportDialog("mixed",report);
        check(dialog.rows().get(1).options==1&&dialog.rows().get(2).options==0,"催化剂不能误用同名消耗品的补料链接");
        check(dialog.rows().stream().anyMatch(r->r.text.contains("仓储无法到达")&&r.material==null),
                "无法核实的库存只显示原因，不虚构零库存");
        click(dialog,layout(dialog).row(2));
        check(dialog.editor()==null,"催化剂汇总行不进入消耗品编辑器");
    }
    public static void main(String[] args)throws ReflectiveOperationException{
        materialCounts();
        repeatedUses();
        capacityOnly();
        ChainReport merged=new ChainReport(Arrays.asList(copper,copper,water),Collections.emptyList(),Collections.emptyList());
        check(merged.totals.size()==2&&merged.totals.get(0).amount==20&&merged.totals.get(1).amount==500,
                "同材料多处消耗相加，保留物品与流体类别");
        Map<String,Object> evidence=new java.util.LinkedHashMap<>();
        evidence.put("identity",WATER);evidence.put("fluid",true);
        evidence.put("required",1000L);evidence.put("available",250L);
        ChainReport.Problem schedule=new ChainReport.Problem(OTHER,"补料任务","配方 52","",null,
                "未能确定可执行的配方顺序",51,true,Collections.emptyList(),null,evidence);
        ChainReportDialog preflight=new ChainReportDialog("schedule",new ChainReport(Collections.emptyList(),
                Collections.emptyList(),Collections.singletonList(schedule)));
        check(preflight.rows().stream().anyMatch(row->row.subtitle.contains("需 1000 mB")
                &&row.subtitle.contains("可用 250 mB")&&!row.text.contains(WATER)&&row.material==null&&row.options==0),
                "预检问题显示该步需求和可用量，不能冒充真实缺口或开放链接");
        ChainReport.Group main=group(MAIN,"主任务",false,copper,FIRST);
        ChainReport.Group supply=group(OTHER,"补料任务",false,water,SECOND);
        ChainReport.Group spare=group(OTHER,"备用任务",true,copper,FIRST);
        List<ChainReport.Group> groups=Arrays.asList(main,supply,spare);
        ChainReport.Problem pending=new ChainReport.Problem(MAIN,"主任务","配方","",null,"待核实",0,true,Collections.emptyList());
        ChainReport.Problem blocked=new ChainReport.Problem(OTHER,"补料任务","硫酸","7","node","容量不足",6,false,Collections.emptyList());
        ChainReport report=new ChainReport(Arrays.asList(copper,water),groups,Arrays.asList(pending,blocked));
        ChainReportDialog d=new ChainReportDialog("token",report);
        check(d.rows().stream().noneMatch(row->row.group==spare),"默认汇总不计备选");
        check(d.rows().get(0).text.contains("确定缺料（2）")
                &&d.rows().stream().anyMatch(row->row.text.contains("无法核实（1）"))
                &&d.rows().stream().anyMatch(row->row.text.contains("配置异常")),"已知问题与待核实分区");
        for(int[] size:new int[][]{{240,180},{320,240},{640,480},{1280,720}}){
            ChainReportDialog.Layout v=d.layout(size[0],size[1]);
            check(v.available&&v.visible>0&&v.panel.encloses(v.close)&&v.panel.encloses(v.save)
                    &&!v.once.overlaps(v.close)&&!v.once.overlaps(v.save),"窄屏汇总按钮互不遮挡");
            for(int i=0;i<v.visible;i++){
                check(v.panel.encloses(v.row(i))&&!v.row(i).overlaps(v.save)&&v.row(i).encloses(v.review(i)),"可见行与定位入口");
            }
        }
        int problem=0;
        while(d.rows().get(problem).problem!=1){problem++;}
        check("review".equals(click(d,layout(d).review(problem)))&&d.problemIndex()==1,
                "配置异常重排在待核实前，回调仍传原始问题下标");
        check("close".equals(click(d,layout(d).close)),"关闭汇总结束本轮");
        click(d,layout(d).row(1));
        check(d.editor()!=null,"汇总缺料可直接打开本树选择");
        layout(d);
        SupplyLinkEditor.Layout edit=d.editor().layout(640,480);
        click(d,edit.toggle(0));
        click(d,d.editor().layout(640,480).cancel);
        check(d.editor()==null&&d.choices().get(MAIN).equals(Collections.singletonList(FIRST)),"返回汇总保留本树草稿");
        click(d,layout(d).row(2));
        layout(d);
        click(d,d.editor().layout(640,480).toggle(0));
        check(d.escape(),"编辑中按 Esc 返回汇总");
        check(d.choices().size()==1&&d.choices().containsKey(MAIN),"Esc 放弃当前编辑，保留上个任务已暂存的选择");
        click(d,layout(d).row(2));
        layout(d);
        click(d,d.editor().layout(640,480).toggle(0));
        click(d,d.editor().layout(640,480).cancel);
        Map<String,List<SupplyLink>> choices=d.choices();
        check(choices.size()==2&&choices.get(MAIN).equals(Collections.singletonList(FIRST))
                &&choices.get(OTHER).equals(Collections.singletonList(SECOND)),"跨树批量保留选择");
        check("once".equals(click(d,layout(d).once))&&"save".equals(click(d,layout(d).save)),"临时和永久选择分开提交");
        check(!d.escape(),"汇总按 Esc 结束本轮");
        click(d,layout(d).row(3));
        check(d.rows().stream().anyMatch(row->row.group==spare&&row.material==copper),"展开显示备选明细");
        int index=0;
        while(d.rows().get(index).group!=spare||d.rows().get(index).material==null){index++;}
        click(d,layout(d).row(index));
        check(d.editor()==null,"备选方案只读，不参与当前授权");
        ChainReportDialog.Layout v=d.layout(240,180);
        d.mouse((int)v.row(1).x+1,(int)v.row(1).y+1,-1);
        click(d,v.row(1));
        check(d.editor()==null,"滚动后拒绝旧坐标");
        check(d.layout(240,180).first>0,"问题过多可以滚动");
        Map<String,Object> state=new java.util.LinkedHashMap<>();
        state.put("hostState","READY");state.put("episode","world");state.put("chainReviewToken","token");
        state.put("problemTreeScope",OTHER);state.put("problemRecipeId",6);state.put("serialRouteRunning",true);
        check(!TaskRunInputLock.reviewReady("token","world",state),"旧轮仍在执行不能交接");
        state.put("serialRouteRunning",false);
        check(TaskRunInputLock.reviewReady("token","world",state),"匹配的已终止请求可定位");
        check(!TaskRunInputLock.reviewReady("old","world",state)&&!TaskRunInputLock.reviewReady("token","other",state),
                "旧轮或切换世界不能误跳");
        state.remove("serialRouteRunning");
        check(!TaskRunInputLock.reviewReady("token","world",state),"快照缺少明确的已停止状态时不跳转");
        state.put("serialRouteRunning",false);state.put("problemTreeScope","");
        check(!TaskRunInputLock.reviewReady("token","world",state),"无有效来源不能跳转");
        ChainReport.Group also=group(OTHER,"补料任务",false,copper,FIRST);
        ChainReportDialog shared=new ChainReportDialog("other",new ChainReport(Collections.singletonList(material(METAL,false,20)),
                Arrays.asList(main,also),Collections.emptyList()));
        click(shared,layout(shared).row(1));
        check(shared.editor()!=null,"可链接材料整行直接打开所有用料任务，不能只展开长列表");
        check(shared.choices().isEmpty(),"展开明细不隐式选择任何来源");
        ChainReport.Group unlinked=group(OTHER,"补料任务",false,copper,SECOND);
        ChainReportDialog readOnly=new ChainReportDialog("readOnly",new ChainReport(Collections.singletonList(copper),
                Collections.singletonList(unlinked),Collections.emptyList()));
        check(readOnly.rows().size()==2,"单任务不重复展开相同缺料");
        check(readOnly.rows().get(1).group==unlinked&&readOnly.rows().get(1).options==0,
                "没有可链接任务时，汇总仍保留子树材料样本来源");
        System.out.println("ChainReportDialogTest: "+checks+" checks");
    }
}
