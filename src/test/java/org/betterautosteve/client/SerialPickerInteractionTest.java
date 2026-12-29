package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 选槽操作随当前窗口布局命中，不能在全屏切换后沿用旧坐标。 */
public final class SerialPickerInteractionTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        inputChooserLayout();
        recipeInputSlotEditing();
        NativeContainerConfigurationClient.Slot machine=new NativeContainerConfigurationClient.Slot(new Object(),new Object(),0,8,8,false);
        NativeContainerConfigurationClient.Slot player=new NativeContainerConfigurationClient.Slot(new Object(),new Object(),0,8,140,true);
        SerialNativeSlotPicker.Layout wide=SerialNativeSlotPicker.layout(640,360,232,96,Arrays.asList(machine,player));
        check(wide.available&&wide.confirm.x>wide.cancel.x,"确认在右，取消在左");
        check(wide.confirm.x+wide.confirm.width-wide.cancel.x<=400&&wide.confirm.x+wide.confirm.width+wide.cancel.x==640,
                "宽屏原生选槽操作条紧凑居中");
        check(!wide.confirm.overlaps(new ConfigurationGraphLayout.Rect(240,104,16,16))
                &&!wide.cancel.overlaps(new ConfigurationGraphLayout.Rect(240,236,16,16)),"控件不遮机器或玩家槽");
        check(wide.action(wide.confirm.x+1,wide.confirm.y+1)==SerialNativeSlotPicker.DONE,"绘制与命中同一确认矩形");
        SerialNativeSlotPicker.Layout small=SerialNativeSlotPicker.layout(320,240,72,37,Arrays.asList(machine,player));
        check(small.available&&small.action(wide.confirm.x+1,wide.confirm.y+1)==SerialNativeSlotPicker.NONE,"尺寸改变后旧确认坐标无效");
        check(small.action(small.cancel.x+1,small.cancel.y+1)==SerialNativeSlotPicker.CANCEL,"窄窗取消可达");
        SerialNativeSlotPicker.Layout tiny=SerialNativeSlotPicker.layout(120,20,0,0,Collections.emptyList());
        check(!tiny.available&&tiny.action(4,4)==SerialNativeSlotPicker.NONE,"极小窗口不产生隐藏确认命中");
        for(int[] size:new int[][]{{266,224},{320,224},{400,300},{532,448}}){
            ConfigurationGraphLayout.Rect area=new ConfigurationGraphLayout.Rect(9,5,size[0],size[1]);
            SerialItemSamples.Layout sample=new SerialItemSamples.Layout(area,2,true);
            check(sample.preview().x>sample.candidate(0).x&&!sample.preview().overlaps(sample.candidate(SerialItemSamples.CANDIDATE_COLUMNS-1)),
                    "候选和右侧预览各自独立");
            check(sample.backpack(0).y>sample.candidate(SerialItemSamples.VISIBLE_CANDIDATES-1).y,
                    "候选网格和背包取样区上下分离");
            check(!sample.search().overlaps(sample.treeTab())&&!sample.search().overlaps(sample.allTab())
                    &&!sample.search().overlaps(sample.preview()),"共用搜索、来源页签和预览无重叠");
            check(area.encloses(sample.confirm())&&area.encloses(sample.cancel()),"样本动作在区域内");
            check(sample.panel().encloses(sample.error())&&!sample.error().overlaps(sample.cancel()),"选择失败原因独占弹窗页脚左侧");
            check(sample.confirm().x>sample.cancel().x,"资源选用在右取消在左");
            ConfigurationGraphLayout.Rect first=sample.candidate(0);
            ConfigurationGraphLayout.Rect endOfRow=sample.candidate(SerialItemSamples.CANDIDATE_COLUMNS-1);
            ConfigurationGraphLayout.Rect nextRow=sample.candidate(SerialItemSamples.CANDIDATE_COLUMNS);
            check(first.y==endOfRow.y&&first.x<endOfRow.x,"候选同行从左到右");
            check(first.x==nextRow.x&&first.y<nextRow.y,"首行填满后从左侧换行");
            check(!endOfRow.overlaps(sample.candidateTrack())&&area.encloses(sample.candidateTrack()),"滑条和候选格独立命中");
            check(!sample.candidate(SerialItemSamples.VISIBLE_CANDIDATES-1).overlaps(sample.backpack(0)),"候选来源与背包不重叠");
            check(!sample.treeTab().overlaps(sample.allTab())&&!sample.treeTab().overlaps(sample.candidate(0)),"资源分类切换不与候选重叠");
            for(int cell=0;cell<8;cell++){
                ConfigurationGraphLayout.Rect tile=sample.catalog(cell),name=sample.catalogName(cell),icon=sample.catalogIcon(cell);
                check(tile.encloses(name)&&tile.encloses(icon)&&!name.overlaps(icon)&&name.width>=27*sample.unit,
                        "全部资源的名称有独立空间，窄窗也能显示至少三个常用中文字");
                check(!name.overlaps(sample.preview())&&!name.overlaps(sample.previous())&&!name.overlaps(sample.next()),
                        "目录名称不被预览区或翻页按钮遮挡");
            }
            SerialItemSamples.Layout collapsed=new SerialItemSamples.Layout(area,1);
            check(collapsed.panel().height<sample.panel().height&&collapsed.panel().y>sample.panel().y,
                    "默认背包折叠，面板等距缩小并保持居中");
        }
        SerialItemSamples.Layout unavailable=new SerialItemSamples.Layout(new ConfigurationGraphLayout.Rect(8,8,160,120),1);
        check(!unavailable.available&&!unavailable.confirm().contains(unavailable.confirm().x,unavailable.confirm().y),"不足原生字号时无隐藏确认命中");
        ConfigurationGraphLayout compact=serialFullScreenArea();
        SerialItemSamples unopened=newSamples();
        set(unopened,"pendingQuery","");set(unopened,"candidates",Collections.emptyList());unopened.focusSearch(true);
        unopened.searchKey(0,'x');unopened.scanCandidates();unopened.toggleBackpack();
        check(unopened.catalog==null&&"x".equals(unopened.query())&&unopened.backpackOpen(),"未加载NEI目录也能检索树和展开背包");
        candidateScrollingRetainsSelection();
        savedResourcesStillSelectable();
        candidateAmountRespectsDraftAndLimit();
        searchAndCatalogSelectionKeepDraftSeparate();
        catalogPagingCancelsHeldItem();
        catalogFailureRetainsSelection();
        remoteNativeGeometryKeepsPhysicalSlots();
        System.out.println("SerialPickerInteractionTest: "+checks+" checks");
    }
    private static void inputChooserLayout(){
        for(int[] size:new int[][]{{240,160},{320,240},{640,360}}){
            SerialInputPopup.Layout layout=new SerialInputPopup.Layout(size[0],size[1],20);
            check(layout.available&&layout.rows>0&&layout.rows<=20,"物品选择弹窗可在缩放后使用");
            check(layout.panel.encloses(layout.row(0))&&layout.panel.encloses(layout.row(layout.rows-1))
                    &&!layout.row(layout.rows-1).overlaps(layout.cancel),"物品行和取消按钮分开");
            check(layout.panel.encloses(layout.cancel),"取消按钮可达");
        }
        check(!new SerialInputPopup.Layout(100,80,12).available,"窗口过小时禁止不可见的物品选择");
    }
    private static void recipeInputSlotEditing(){
        String player="00000000-0000-0000-0000-000000000001";
        ConfigurationRead.Request request=ConfigurationRead.Request.serialInventoryLayout("test","world","episode",player,"tree",0,24,66,4,0,2);
        List<Endpoint> endpoints=new ArrayList<>();
        for(int i=0;i<27;i++){endpoints.add(Endpoint.inventory("world",0,24,66,4,27,i,2));}
        List<Integer> physical=Arrays.asList(0,1,2,3);
        SerialLayoutSlotPicker.Shape shape=SerialLayoutSlotPicker.Shape.CHEST;
        ConfigurationRead.Result structure=ConfigurationRead.Result.structure(request,endpoints,physical,Collections.singletonMap(2,physical),shape,false);
        SerialLayoutSlotPicker picker=new SerialLayoutSlotPicker(structure,shape,"箱子",true,null);
        SerialLayoutSlotPicker.Layout layout=new SerialLayoutSlotPicker.Layout(320,240,shape);
        SerialRoute.Node head=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,null,0,null,null);
        java.util.Map<String,Long> amounts=new java.util.LinkedHashMap<>();
        amounts.put("copper",8L);
        amounts.put("tin",1L);
        amounts.put("tooMuch",Integer.MAX_VALUE+1L);
        for(int i=0;i<14;i++){amounts.put("other"+i,1L);}
        SerialItemInputDraft original=new SerialItemInputDraft(new SerialRoute("world",player,0,Collections.singletonList(head)),0,head,amounts);
        picker.editInputs(original,(item,x,y)->{});
        for(int i=0;i<3;i++){
            ConfigurationGraphLayout.Rect slot=layout.slot(shape,i);
            check(picker.mouse(layout,slot.x+2,slot.y+2,0,true)==SerialNativeSlotPicker.NONE&&picker.popup.target.slot==i,
                    "选槽后弹出物品列表，等待点选");
            SerialInputPopup.Layout dialog=picker.popup.layout(320,240);
            check(picker.mouse(layout,dialog.row(0).x+2,dialog.row(0).y+2,0,true)==SerialNativeSlotPicker.NONE
                    &&picker.popup.target==null&&"copper".equals(picker.inputs().bound(i).identity),"点选即绑定，保留机器窗口继续选择");
            check(picker.mouse(layout,slot.x+2,slot.y+2,0,false)==SerialNativeSlotPicker.NONE
                    &&picker.popup.target==null,"松开左键不触发第二次选槽");
        }
        check(picker.inputs().bound(0).amount==3&&picker.inputs().bound(1).amount==3&&picker.inputs().bound(2).amount==2,
                "悬停数量反映实际分配");
        check(original.nodes().isEmpty(),"编辑副本与原草稿隔离");
        List<Integer> reduced=Arrays.asList(0,1);
        ConfigurationRead.Result changed=ConfigurationRead.Result.structure(request,endpoints,reduced,Collections.singletonMap(2,reduced),shape,false);
        check(picker.verifiedSelection(structure)!=null&&picker.verifiedSelection(changed)==null,"完成重读时核对全部绑定槽");
        ConfigurationGraphLayout.Rect last=layout.slot(shape,2);
        picker.mouse(layout,last.x+2,last.y+2,1,true);
        check(picker.inputs().bound(2)==null&&picker.inputs().bound(0).amount==4,"右键解除并重新分配");
        ConfigurationGraphLayout.Rect first=layout.slot(shape,0);
        picker.mouse(layout,first.x+2,first.y+2,0,true);
        SerialInputPopup.Layout dialog=picker.popup.layout(320,240);
        check("copper".equals(picker.popup.selected),"重开已绑定槽时显示当前物品");
        check(picker.mouse(layout,dialog.cancel.x+1,dialog.cancel.y+1,0,true)==SerialNativeSlotPicker.NONE&&picker.popup.target==null
                &&"copper".equals(picker.inputs().bound(0).identity),"材料列表内点击取消保留此前已选的槽位");
        picker.mouse(layout,first.x+2,first.y+2,0,true);
        picker.mouse(layout,dialog.row(1).x+2,dialog.row(1).y+2,1,true);
        check(picker.popup.target!=null&&"copper".equals(picker.inputs().bound(0).identity),"弹窗右键不解绑或改料");
        picker.mouse(layout,dialog.row(2).x+2,dialog.row(2).y+2,0,true);
        check(picker.popup.target!=null&&!picker.popup.notice.isEmpty()&&"copper".equals(picker.inputs().bound(0).identity),
                "数量越界保留原绑定，弹窗显示原因并允许改选");
        picker.mouse(layout,dialog.row(1).x+2,dialog.row(1).y+2,0,true);
        check(picker.popup.target==null&&picker.popup.notice.isEmpty()&&"tin".equals(picker.inputs().bound(0).identity)
                &&picker.inputs().bound(1).amount==8,"左键换料并重算原物品");
        picker.mouse(layout,last.x+2,last.y+2,0,true);
        for(int i=0;i<20;i++){picker.mouse(layout,160,100,-1,false,-120);}
        check(picker.popup.offset==amounts.size()-dialog.rows,"滚轮可查看最后一项");
        picker.mouse(layout,dialog.cancel.x+1,dialog.cancel.y+1,0,true);
        check(picker.inputs().bound(2)==null&&picker.popup.target==null,"弹窗取消不提交修改");
        picker.mouse(layout,last.x+2,last.y+2,0,true);
        for(int i=0;i<20;i++){picker.mouse(layout,160,100,-1,false,-120);}
        ConfigurationGraphLayout.Rect tail=dialog.row(dialog.rows-1);
        picker.mouse(layout,tail.x+2,tail.y+2,0,true);
        check(picker.popup.target==null&&"other13".equals(picker.inputs().bound(2).identity),"滚动后绑定当前可见行对应的物品");
        check(picker.mouse(layout,layout.confirm.x+2,layout.confirm.y+2,0,true)==SerialNativeSlotPicker.DONE,"完成统一提交");
    }
    private static void remoteNativeGeometryKeepsPhysicalSlots()throws Exception {
        String player="00000000-0000-0000-0000-000000000001";
        ConfigurationRead.Request request=ConfigurationRead.Request.serialInventoryLayout("test","world","episode",player,"tree",0,24,66,4,0,2);
        List<Endpoint> endpoints=Arrays.asList(Endpoint.inventory("world",0,24,66,4,2,0,2),Endpoint.inventory("world",0,24,66,4,2,1,2));
        List<Integer> physical=Arrays.asList(0,1);
        SerialLayoutSlotPicker.Shape shape=SerialLayoutSlotPicker.Shape.ULV_INPUT_BUS;
        ConfigurationRead.Result structure=ConfigurationRead.Result.structure(request,endpoints,physical,Collections.singletonMap(2,physical),shape,false);
        SerialLayoutSlotPicker picker=new SerialLayoutSlotPicker(structure,shape,"ULV 输入总线",true,null);
        SerialLayoutSlotPicker.Layout layout=new SerialLayoutSlotPicker.Layout(320,240,shape);
        ConfigurationGraphLayout.Rect slot=layout.slot(shape,0),ghost=layout.slot(shape,1);
        check(layout.available&&slot.x-layout.x==79&&slot.y-layout.y==34,"ULV采用已核实的原生物品槽坐标");
        check(!slot.overlaps(layout.cancel)&&!slot.overlaps(layout.confirm),"固定动作避开原生槽框");
        check(picker.mouse(layout,layout.confirm.x+1,layout.confirm.y+1,0,true)==SerialNativeSlotPicker.NONE,
                "未选槽无法确认");
        picker.mouse(layout,ghost.x+1,ghost.y+1,0,true);
        check(picker.selected()==null,"电路幻影槽不能成为物品槽");
        check(picker.mouse(layout,slot.x+1,slot.y+1,0,true)==SerialNativeSlotPicker.DONE
                &&picker.selected()!=null&&picker.verifiedSelection(structure).sameInventorySlot(endpoints.get(0)),
                "单选机器槽即提交核对原物理槽和访问面");
        check(picker.mouse(layout,layout.confirm.x+1,layout.confirm.y+1,0,true)==SerialNativeSlotPicker.NONE,
                "单选不残留隐藏确认热区");
        check(!org.betterautosteve.inventory.InteractionReach.canReachClient(null,null,request.x,request.y,request.z),"缺少当前原生玩家不能放行窗口");
        check(structure.slots.isEmpty()&&structure.inventorySlots.isEmpty(),"只读选槽结果不携带库存内容");
        check(picker.mouse(layout,layout.cancel.x+1,layout.cancel.y+1,0,true)==SerialNativeSlotPicker.CANCEL,"取消选槽走原草稿返回");
        ConfigurationRead.Result changed=ConfigurationRead.Result.structure(request,endpoints,Collections.singletonList(1),
                Collections.singletonMap(2,Collections.singletonList(1)),shape,false);
        check(picker.verifiedSelection(structure)!=null&&picker.verifiedSelection(changed)==null,"确认重读后拒绝已移除的访问面槽位");
        ConfigurationClient client=allocate(ConfigurationClient.class);
        set(client,"selectedSlots",new java.util.LinkedHashSet<Integer>());set(client,"remoteSlotPicker",picker);
        set(client,"remoteSlotTile",new Object());set(client,"remoteSlotRead",request);
        java.lang.reflect.Method cancel=ConfigurationClient.class.getDeclaredMethod("cancelGraphDraft");
        cancel.setAccessible(true);cancel.invoke(client);
        for(String field:Arrays.asList("remoteSlotPicker","remoteSlotTile","remoteSlotRead")){
            java.lang.reflect.Field state=ConfigurationClient.class.getDeclaredField(field);state.setAccessible(true);
            check(state.get(client)==null,"离开配置不保留远处选槽会话");
        }
    }
    private static ConfigurationGraphLayout serialFullScreenArea(){
        org.betterautosteve.plan.ExecutionPlan.Node recipe=new org.betterautosteve.plan.ExecutionPlan.Node(0,"recipe","powder",1,1,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                org.betterautosteve.plan.ExecutionPlan.OutputKind.ITEM_COUNT);
        org.betterautosteve.plan.ExecutionPlan plan=org.betterautosteve.plan.ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode","00000000-0000-0000-0000-000000000001",0));
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,320,240,1,true);
        ConfigurationGraphLayout.Rect area=SerialItemSamples.area(layout);
        SerialItemSamples.Layout samples=new SerialItemSamples.Layout(area,1,true);
        check(area.width==304&&area.height==224&&samples.available&&samples.unit==1,"串行窄窗顶部返回按钮不缩短整屏资源选择区");
        check(area.encloses(samples.backpack(35))&&area.encloses(samples.confirm()),"串行240高窗口完整背包与资源确认均可达");
        return layout;
    }
    private static SerialItemSamples newSamples()throws Exception {
        SerialItemSamples samples=allocate(SerialItemSamples.class);
        // 这里覆盖共用收货的预览、滚动和确认。普通步骤的单击选机由 SerialRecipeUiTest 覆盖。
        samples.preselect(Collections.emptyList(),new SerialRoute.CollectionOutput(Collections.emptyList(),Collections.emptyList(),Collections.emptyList()));
        samples.stopCandidateScroll();
        set(samples,"filteredQuery","");
        set(samples,"draggedCell",-1);
        set(samples,"catalogFailure","");
        set(samples,"failedQuery","");
        return samples;
    }
    private static <T> T allocate(Class<T> type)throws Exception {
        Class<?> unsafeType=Class.forName("sun.misc.Unsafe");
        java.lang.reflect.Field singleton=unsafeType.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        Object unsafe=singleton.get(null);
        return type.cast(unsafeType.getMethod("allocateInstance",Class.class).invoke(unsafe,type));
    }
    private static void savedResourcesStillSelectable()throws Exception {
        String player="00000000-0000-0000-0000-000000000001";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","powder",1,1,Collections.singletonMap("ore",3L),
                Collections.emptyMap(),Collections.singletonMap("water",80L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute route=new SerialRoute("world",player,0,Arrays.asList(
                new SerialRoute.Node("first-item",SerialRoute.Kind.ITEM_INPUT,"ore",2,null,null),
                new SerialRoute.Node("first-fluid",SerialRoute.Kind.FLUID_INPUT,"water",40,null,null)));
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode",player,0))
                .withSerialOperations(route);
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,320,240,1,true);
        SerialItemSamples.Layout sampleLayout=new SerialItemSamples.Layout(SerialItemSamples.area(layout),1);
        ConfigurationClient client=allocate(ConfigurationClient.class);
        set(client,"graphLayout",layout);set(client,"serialRoute",route);
        set(client,"serialLimitIdentity","ore");set(client,"serialLimit",64);
        java.lang.reflect.Method input=sampleInput();
        for(SerialRoute.Node previous:route.nodes){
            SerialItemSamples samples=newSamples();
            set(samples,"candidates",SerialRouteGraph.treeCandidates(plan,previous.kind,Collections.emptyMap()));
            set(client,"serialSamples",samples);
            set(client,"serialDraft",new SerialRoute.Node("later",previous.kind,null,0,null,null));
            input.invoke(client,sampleLayout.candidate(0).x+2,sampleLayout.candidate(0).y+2,0,true,0);
            check(previous.identity.equals(samples.selected()),"已用资源仍能从后续步骤的候选格选中");
            java.lang.reflect.Method choose=ConfigurationClient.class.getDeclaredMethod("chooseSerialResource",String.class,SerialRouteGraph.Candidate.class);
            choose.setAccessible(true);
            choose.invoke(client,samples.selected(),samples.selectedCandidate());
            java.lang.reflect.Field draft=ConfigurationClient.class.getDeclaredField("serialDraft");draft.setAccessible(true);
            SerialRoute.Node next=(SerialRoute.Node)draft.get(client);
            check(previous.identity.equals(next.identity)&&next.amount==(previous.kind.fluid()?80:3),"后续步骤使用自己的配方数量");
        }
    }
    private static void candidateScrollingRetainsSelection()throws Exception {
        SerialItemSamples samples=newSamples();
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","powder",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        List<SerialRouteGraph.Candidate> choices=new ArrayList<>();
        for(int i=0;i<57;i++){choices.add(new SerialRouteGraph.Candidate("ingredient"+i,recipe,i+1));}
        set(samples,"candidates",choices);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode",
                "00000000-0000-0000-0000-000000000001",0));
        ConfigurationGraphLayout graphLayout=ConfigurationGraphLayout.create(graph,616,464,2,true);
        SerialItemSamples.Layout wide=new SerialItemSamples.Layout(SerialItemSamples.area(graphLayout),graphLayout.uiScale);
        ConfigurationClient client=allocate(ConfigurationClient.class);
        set(client,"graphLayout",graphLayout);set(client,"serialSamples",samples);
        java.lang.reflect.Method input=sampleInput();
        ConfigurationGraphLayout.Rect first=wide.candidate(0);
        int lastRow=(choices.size()+SerialItemSamples.CANDIDATE_COLUMNS-1)/SerialItemSamples.CANDIDATE_COLUMNS-SerialItemSamples.CANDIDATE_ROWS;
        int lastStart=lastRow*SerialItemSamples.CANDIDATE_COLUMNS;
        int lastCell=choices.size()-1-lastStart;
        check(samples.candidateAt(0)==choices.get(0)&&samples.lastCandidateRow()==lastRow,"候选从第一行开始并计算尾行");
        input.invoke(client,first.x+2,first.y+2,0,true,0);
        input.invoke(client,wide.backpack(0).x+2,wide.backpack(0).y+2,-1,false,-120);
        check(samples.candidateAt(0)==choices.get(0),"背包区域滚轮不移动候选");
        for(int i=1;i<33;i++){samples.toggle(choices.get(i),false);}
        check(samples.count()==32&&!samples.chosen(choices.get(32))&&samples.error().contains("32"),"第 33 个资源不改动已选集合");
        for(int i=1;i<32;i++){samples.toggle(choices.get(i),true);}
        input.invoke(client,first.x+2,first.y+2,-1,false,-120);
        check(samples.candidateAt(0)==choices.get(SerialItemSamples.CANDIDATE_COLUMNS),"候选区滚轮移动一整行");
        samples.scrollCandidates(-20);
        check(samples.candidateAt(0)==choices.get(0),"向上滚动限制在首行");
        ConfigurationGraphLayout.Rect thumb=samples.candidateThumb(wide);
        input.invoke(client,thumb.x+2,thumb.y+thumb.height/2,0,true,0);
        input.invoke(client,thumb.x+2,wide.candidateTrack().y+wide.candidateTrack().height,-1,false,0);
        check(samples.draggingCandidateScroll()&&samples.candidateAt(lastCell)==choices.get(56)&&samples.candidateAt(lastCell+1)==null,
                "拖到底显示末尾不满行，空格不可选");
        samples.scrollCandidates(20);
        check(samples.candidateAt(0)==choices.get(lastStart),"向下滚动限制在尾部");
        input.invoke(client,thumb.x+2,wide.candidateTrack().y+wide.candidateTrack().height,0,false,0);
        check(!samples.draggingCandidateScroll(),"释放左键即停止拖动滑块");
        samples.showAllResources(true);
        samples.showAllResources(false);
        check(!samples.draggingCandidateScroll()&&samples.candidateAt(0)==choices.get(lastStart)
                &&samples.selectedCandidate()==choices.get(0),"切换资源页签保留行和选中样本，结束滑块拖动");
        SerialItemSamples.Layout narrow=new SerialItemSamples.Layout(new ConfigurationGraphLayout.Rect(8,8,304,224),1);
        ConfigurationGraphLayout.Rect resizedTrack=narrow.candidateTrack();
        ConfigurationGraphLayout.Rect resizedThumb=samples.candidateThumb(narrow);
        check(resizedThumb.y+resizedThumb.height==resizedTrack.y+resizedTrack.height
                &&samples.candidateAt(lastCell)==choices.get(56),"缩放后按新坐标显示尾部与原候选");
        set(samples,"candidates",Collections.singletonList(choices.get(0)));
        samples.scrollCandidates(1);
        check(samples.lastCandidateRow()==0&&samples.candidateAt(0)==choices.get(0)&&samples.candidateAt(1)==null,"单格候选无需滚动");
    }
    private static java.lang.reflect.Method sampleInput()throws Exception {
        java.lang.reflect.Method input=ConfigurationClient.class.getDeclaredMethod("serialSampleMouse",
                double.class,double.class,int.class,boolean.class,int.class);
        input.setAccessible(true);return input;
    }
    private static void candidateAmountRespectsDraftAndLimit()throws Exception {
        ConfigurationClient client=allocate(ConfigurationClient.class);
        SerialRoute.Node fluid=new SerialRoute.Node("unsaved",SerialRoute.Kind.FLUID_INPUT,"water",80,null,null);
        set(client,"serialDraft",fluid);set(client,"serialAmountText","37");
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","powder",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        java.lang.reflect.Method choose=ConfigurationClient.class.getDeclaredMethod("chooseSerialResource",String.class,SerialRouteGraph.Candidate.class);
        choose.setAccessible(true);
        java.lang.reflect.Field amount=ConfigurationClient.class.getDeclaredField("serialAmountText");amount.setAccessible(true);
        choose.invoke(client,"water",new SerialRouteGraph.Candidate("water",recipe,50));
        check("50".equals(amount.get(client)),"重选同一流体时使用配方用量，丢弃旧手改量");
        amount.set(client,"80");
        choose.invoke(client,"water",new SerialRouteGraph.Candidate("water",recipe,50));
        check("50".equals(amount.get(client)),"重选同一资源恢复配方量");
        try{
            choose.invoke(client,"steam",new SerialRouteGraph.Candidate("steam",recipe,Integer.MAX_VALUE+1L));
            throw new AssertionError("不允许截断超大配方数量");
        }catch(java.lang.reflect.InvocationTargetException failure){
            if(!(failure.getCause() instanceof IllegalArgumentException)){throw failure;}
        }
        check("50".equals(amount.get(client)),"超出路线数量范围时保留原草稿");
    }
    private static void catalogFailureRetainsSelection()throws Exception {
        SerialItemSamples samples=newSamples();
        FailingSource source=new FailingSource();samples.catalog=new NativeOutputItemPicker(source);
        set(samples,"selected","saved-resource");
        samples.catalog.query("retained query");source.failed=true;samples.scanCatalog();int attempts=source.attempts;
        check(!samples.allResources(),"资源页默认当前树候选");
        samples.showAllResources(true);samples.showAllResources(false);
        check(!samples.allResources()&&"retained query".equals(samples.catalog.query())&&"saved-resource".equals(samples.selected()),"切换目录与树候选保留搜索和预览");
        check(!samples.catalogFailure().isEmpty(),"目录错误保留为就地提示");
        samples.scanCatalog();samples.scanCatalog();samples.catalogRow(0);
        check(source.attempts==attempts,"已知目录失败不每绘制帧重复访问");
        check("retained query".equals(samples.catalog.query())&&"saved-resource".equals(samples.selected()),"失败保留搜索词与原选中资源");
        source.failed=false;samples.catalog.query("new query");samples.scanCatalog();
        check(samples.catalogFailure().isEmpty()&&source.attempts>attempts,"玩家改搜索后允许重新读取恢复");
    }
    private static void searchAndCatalogSelectionKeepDraftSeparate()throws Exception {
        SerialItemSamples samples=newSamples();
        samples.catalog=new NativeOutputItemPicker(new FailingSource());
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","powder",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        List<SerialRouteGraph.Candidate> candidates=Arrays.asList(new SerialRouteGraph.Candidate("red",recipe,1),
                new SerialRouteGraph.Candidate("blue",recipe,2));
        set(samples,"candidates",candidates);
        samples.focusSearch(true);
        samples.searchKey(0,'B');
        samples.scanCandidates();
        check(samples.candidateAt(0)==candidates.get(1)&&samples.candidateAt(1)==null,"树候选使用共用搜索并过滤名称或资源身份");
        samples.candidate(0);
        samples.showAllResources(true);
        check("B".equals(samples.catalog.query())&&"blue".equals(samples.selected()),"切换来源保留搜索与选中预览");
        samples.searchKey(211,'\0');
        samples.scanCatalog();
        samples.beginDrag(0);
        check(samples.draggedCell()==0&&"blue".equals(samples.selected()),"按下目录候选只暂存，未更改已选资源");
        samples.release(true);
        check("resource".equals(samples.selected())&&"NEI 目录".equals(samples.selectionSource()),"释放同项或拖到预览后更新资源来源");
    }
    private static void catalogPagingCancelsHeldItem()throws Exception {
        SerialItemSamples samples=newSamples();
        FailingSource source=new FailingSource();source.size=9;
        samples.catalog=new NativeOutputItemPicker(source);
        samples.showAllResources(true);samples.scanCatalog();
        samples.beginDrag(0);
        check(samples.draggedCell()==0,"按下第一页的资源");
        samples.changeCatalogPage(1);
        samples.release(false);
        check(samples.catalog.page()==1&&samples.draggedCell()==-1&&samples.selected()==null,"翻页后松开不选中上一页的资源");
    }
    private static void set(Object target,String name,Object value)throws Exception {
        java.lang.reflect.Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);
    }
    private static final class FailingSource implements NativeOutputItemPicker.Source {
        boolean failed;int attempts;int size=1;
        public int size(){attempts++;if(failed){throw new IllegalStateException("列表暂不可用");}return size;}
        public String name(int index){return "resource";}
        public Object copy(int index){return new Object();}
        public String identity(Object copy){return "resource";}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
