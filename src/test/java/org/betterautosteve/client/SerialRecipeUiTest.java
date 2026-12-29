package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 调用真实配置控件和输入分发，保证已移除入口没有残留命中区。 */
public final class SerialRecipeUiTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        String player="00000000-0000-0000-0000-000000000001";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"{\"handlerName\":\"压模机\"}","product",33,4,
                Collections.singletonMap("iron",2L),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint slot=Endpoint.inventory("world",0,1,64,2,4,1,2);
        SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",2,slot,null);
        SerialRoute route=new SerialRoute("world",player,0,Collections.singletonList(input))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,recipe.recipeKey,Collections.singletonList("input"),Collections.emptyMap()))));
        ConfigurationClient client=allocate(ConfigurationClient.class);
        set(client,"bindings",StationBindings.empty(plan,"world","episode",player,0));
        set(client,"serialRoute",route);set(client,"serialDraft",input);set(client,"serialRecipeId",0);
        set(client,"serialAmountText","2");set(client,"serialSaveError","");set(client,"treeMachineOutputs",Collections.emptyMap());
        set(client,"serialPreviewRecipe",-1);set(client,"graphSelected","operation:input");
        List<String> lines=new ArrayList<>();List<ConfigurationGraphPanel.Control> controls=new ArrayList<>();
        call(client,"serialControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},
                lines,new LinkedHashMap<Integer,String>(),controls,true,"");
        check(controls.size()==1&&"绑定输入端".equals(controls.get(0).label),"物品输入只保留绑定入口");
        check(controls.stream().noneMatch(control->control.id==41||control.id==49||control.field),"物品投收页无手填数量或全目录入口");
        check(lines.stream().anyMatch(line->line.contains("本树需求 18 件")&&line.contains("每配方 2 件")),"全树只读数量使用33目标和4产率计算九次完整配方");
        SerialRoute.Node split=new SerialRoute.Node("input~slot1",SerialRoute.Kind.ITEM_INPUT,"gold",1,slot.inventorySlot(4,2,2),null);
        SerialRoute.Node third=new SerialRoute.Node("input~slot2",SerialRoute.Kind.ITEM_INPUT,"iron",1,slot.inventorySlot(4,3,2),null);
        SerialRoute.Node first=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",1,slot,null);
        set(client,"serialRoute",route.withNodes(java.util.Arrays.asList(first,split,third)).withRecipes(
                route.recipes.withGroup(route.recipes.group(0).withNodes(java.util.Arrays.asList(first.id,split.id,third.id)))));
        set(client,"serialDraft",first);
        set(client,"graphNodeVisuals",Collections.singletonMap("operation:input",new ConfigurationGraphPanel.NodeVisual("压模机",new Object())));
        Map<Integer,String> icons=new LinkedHashMap<>();lines.clear();controls.clear();
        call(client,"serialControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},lines,icons,controls,true,"");
        check(icons.values().containsAll(java.util.Arrays.asList("operation:input","iron","gold"))&&icons.size()==3
                &&lines.contains("压模机")&&lines.stream().anyMatch(line->line.contains("×2 件"))&&lines.stream().anyMatch(line->line.contains("×1 件")),
                "机器和两种物品均有图标，同料只显示合计");
        set(client,"serialRoute",route);set(client,"serialDraft",input);
        call(client,"serialAction",new Class<?>[]{int.class},41);
        check(!Boolean.TRUE.equals(get(client,"serialAmountFocused"))&&"2".equals(get(client,"serialAmountText")),"旧数量控件编号不能重新激活输入");
        SerialRoute.Node craft=SerialRoute.Node.craft("craft",0,1,null);
        set(client,"serialDraft",craft);controls.clear();lines.clear();
        call(client,"craftControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,boolean.class},
                lines,new LinkedHashMap<Integer,String>(),controls,true,false);
        check(controls.stream().noneMatch(control->control.id==41||control.id==44||control.field)
                &&lines.stream().anyMatch(line->line.contains("本树合成 9 次")),"工作台沿用已选配方且次数只读");

        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from(StationBindings.empty(plan,"world","episode",player,0));
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(graph,540,300,1,true);
        set(client,"graphLayout",layout);set(client,"serialDraft",input);
        SerialItemSamples samples=allocate(SerialItemSamples.class);
        set(samples,"candidates",Collections.emptyList());set(samples,"candidateThumbOffset",-1.0);
        set(client,"serialSamples",samples);
        SerialItemSamples.Layout sampleLayout=new SerialItemSamples.Layout(SerialItemSamples.area(layout),1,false);
        clickSample(client,sampleLayout.allTab());clickSample(client,sampleLayout.backpackToggle());
        check(!samples.allResources()&&!samples.backpackOpen(),"已删除的目录及背包按钮旧坐标不能触发隐藏页面");

        ConfigurationGraphLayout.Rect canvas=ConfigurationGraphPanel.recipeTreeCanvasRect(layout);
        check(canvas.width>0&&canvas.height>0&&!canvas.overlaps(ConfigurationGraphPanel.recipeTreeReturnRect(layout)),
                "配方选择使用原NEI画布，返回按钮不覆盖树节点");
        Map<String,Object> state=new LinkedHashMap<>();state.put("worldKey","world");state.put("playerUuid",player);state.put("dimension",0);
        SerialRoute old=new SerialRoute("world",player,0,Arrays.asList(input,craft));
        SerialRoute empty=TaskControlClient.recipeEntryRoute(old,state);
        check(empty.recipes!=null&&empty.nodes.isEmpty()&&old.nodes.size()==2&&old.recipes==null,"正式开始把无新配置视为空组且不修改旧路线");
        check(TaskControlClient.recipeEntryRoute(route,state)==route,"正式开始沿用已保存新配方组");
        batchPreview(client,player);
        directSelection(player);
        deleteStaysInGroup(client,player);
        certifiedSaveRecovery(player);
        newNodeOnlyClaimsDraft(plan,route);
        System.out.println("SerialRecipeUiTest: "+checks+" checks");
    }
    private static void newNodeOnlyClaimsDraft(ExecutionPlan plan,SerialRoute route)throws Exception {
        SerialRoute.Node orphan=new SerialRoute.Node("orphan",SerialRoute.Kind.ITEM_INPUT,"iron",2,route.nodes.get(0).item,null);
        SerialRoute base=route.withNodes(java.util.Arrays.asList(orphan,route.nodes.get(0)));
        SerialRoute.Node circuit=new SerialRoute.Node("circuit",SerialRoute.Kind.SET_CIRCUIT,null,10,null,null);
        ConfigurationClient client=allocate(ConfigurationClient.class);
        TaskRuntimeHost host=allocate(TaskRuntimeHost.class);
        Map<String,Object> identity=new LinkedHashMap<>();
        identity.put("worldKey","world");identity.put("episode","episode");identity.put("playerUuid",base.playerUuid);identity.put("dimension",0);
        set(host,"published",identity);set(client,"host",host);
        set(client,"bindings",StationBindings.empty(plan,"world","episode",base.playerUuid,0));
        set(client,"serialRoute",base);set(client,"serialDraft",circuit);set(client,"serialRecipeId",0);set(client,"serialAfterSave","");
        // 不提供书签上下文，在写盘前截取实际提交的路线。
        call(client,"saveSerialNode",new Class<?>[]{SerialRoute.class},SerialRouteGraph.replace(base,null,circuit));
        SerialRoute submission=(SerialRoute)get(client,"serialFailedSubmission");
        check(submission.recipes.groupFor(orphan.id)==null&&submission.nodes.get(0)==orphan
                &&submission.recipes.group(0).nodeIds.equals(java.util.Arrays.asList(circuit.id,"input")),
                "新增电路仅登记当前草稿，不能吸收未分组旧节点");
        set(client,"treeMachineOutputs",Collections.emptyMap());
        SerialRoute.Node output=new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",4,null,null);
        set(client,"serialDraft",output);set(client,"graphSelected","operation:out");set(client,"serialAmountText","4");
        call(client,"completeSerialPosition",new Class<?>[]{Endpoint.class,org.betterautosteve.inventory.GenericFluidPort.Address.class},
                orphan.item.inventorySlot(4,2,2),null);
        submission=(SerialRoute)get(client,"serialFailedSubmission");
        check(submission.recipes.groupFor(orphan.id)==null&&submission.nodes.get(0)==orphan
                &&submission.recipes.group(0).nodeIds.equals(Arrays.asList("input","out")),"输出选槽即存时不认领未分组旧节点");
        SerialRoute.Node head=route.nodes.get(0);
        SerialItemInputDraft inputs=new SerialItemInputDraft(base,0,head,Collections.singletonMap("iron",2L));
        inputs.bind(head.item.inventorySlot(4,3,2),"iron");
        set(client,"graphSelected","operation:input");
        call(client,"completeItemInputs",new Class<?>[]{SerialItemInputDraft.class},inputs);
        submission=(SerialRoute)get(client,"serialFailedSubmission");
        check(submission.recipes.groupFor(orphan.id)==null&&submission.nodes.get(0)==orphan
                &&submission.recipes.group(0).nodeIds.equals(Arrays.asList("input","input~slot1")),
                "物品输入完成时只登记本次选择的多个槽，旧未分组输入不计入分配");
    }
    private static void certifiedSaveRecovery(String player)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.singletonMap("iron",1L),
                Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("certified-recovery",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint input=Endpoint.inventory("world",0,1,4,0,2,0,1);
        SerialRoute.Node node=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",1,input,null);
        String capacityKey=SerialRecipeConfiguration.itemKey(input,"iron");
        SerialRoute raw=new SerialRoute("world",player,0,Collections.singletonList(node)).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,"recipe",Collections.singletonList("input"),Collections.emptyMap()))));
        SerialRoute previous=raw.withRecipes(raw.recipes.withGroup(raw.recipes.group(0).withCapacities(
                Collections.singletonMap(capacityKey,SerialRecipeConfiguration.Capacity.item(64,8)))));
        SerialRoute certified=raw.withRecipes(raw.recipes.withGroup(raw.recipes.group(0).withCapacities(
                Collections.singletonMap(capacityKey,SerialRecipeConfiguration.Capacity.item(64,16)))));
        for(boolean written:new boolean[]{false,true}){
            java.nio.file.Path directory=java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("build"),"recipe-save-recovery-");
            java.util.concurrent.ThreadPoolExecutor files=new java.util.concurrent.ThreadPoolExecutor(1,1,1,java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.ArrayBlockingQueue<Runnable>(4));
            try{
                String scope="nei-group:00000000-0000-0000-0000-000000000001";
                TaskRuntimeHost host=allocate(TaskRuntimeHost.class);set(host,"files",files);
                java.nio.file.Path stations=ConfigurationGraphEditingTest.attachSave(host,directory);
                org.betterautosteve.task.SerialRouteStore.write(stations,plan,written?certified:previous,scope);
                Map<String,Object> identity=new LinkedHashMap<>();identity.put("worldKey","world");identity.put("episode","episode");identity.put("playerUuid",player);identity.put("dimension",0);
                set(host,"published",identity);
                ConfigurationClient client=allocate(ConfigurationClient.class);set(client,"host",host);
                set(client,"serialTreeScope",scope);
                set(client,"bindings",StationBindings.empty(plan,"world","episode",player,0));set(client,"graphScreen",new Object());
                set(client,"serialRoute",previous);set(client,"serialDraft",node);set(client,"graphSelected","operation:input");
                set(client,"serialAmountText","1");set(client,"serialSaveError","");set(client,"serialAfterSave","");set(client,"serialLoadAttempted",true);
                java.util.concurrent.CompletableFuture<SerialRoute> failed=new java.util.concurrent.CompletableFuture<>();
                failed.completeExceptionally(new TaskRuntimeHost.SerialRecipeSaveException(certified,new java.io.IOException("write confirmation failed")));
                set(client,"serialSaving",failed);set(client,"serialSavingRoute",raw);
                call(client,"tickSerialRoute",new Class<?>[0]);
                check(SerialEditorDraft.sameRoute((SerialRoute)get(client,"serialRecoveryExpected"),certified),"写确认异常使用本次完整认证容量作读回目标");
                check(SerialEditorDraft.sameRoute((SerialRoute)get(client,"serialFailedRoute"),certified)
                        &&get(client,"serialFailedSubmission")==raw,"手动核对目标保留认证容量，重试提交仍保留原始待认证草稿");
                if(written){
                    java.util.concurrent.CompletableFuture<SerialRoute> failedRead=new java.util.concurrent.CompletableFuture<>();
                    failedRead.completeExceptionally(new java.io.IOException("temporary read failure"));
                    set(client,"serialRecovery",failedRead);call(client,"tickSerialRoute",new Class<?>[0]);
                    check(Boolean.TRUE.equals(get(client,"serialConflict")),"自动读回失败时保留待核对状态");
                    call(client,"editorAction",new Class<?>[]{int.class},7013);
                    check(SerialEditorDraft.sameRoute((SerialRoute)get(client,"serialRecoveryExpected"),certified),
                            "7013手动核对不能把完整认证目标降回原始空容量草稿");
                }
                ((java.util.concurrent.Future<?>)get(client,"serialRecovery")).get(10,java.util.concurrent.TimeUnit.SECONDS);
                call(client,"tickSerialRoute",new Class<?>[0]);
                check(SerialEditorDraft.sameRoute((SerialRoute)get(client,"serialRoute"),written?certified:previous),
                        written?"完整容量16读回后才确认本次保存":"旧容量8不能冒认同结构重绑的新容量16已保存");
                check(written?"".equals(get(client,"serialSaveError")):
                        ((String)get(client,"serialSaveError")).contains("write confirmation failed"),
                        "读回旧配置后仍显示原失败原因，读回成功时清除失败");
                if(!written){
                    String rejection="流体输出端口未通过方向核验 · (19, 64, 15) 面 0";
                    java.util.concurrent.CompletableFuture<SerialRoute> rejected=new java.util.concurrent.CompletableFuture<>();
                    rejected.completeExceptionally(new IllegalStateException(rejection));
                    set(client,"serialSaving",rejected);set(client,"serialSavingRoute",raw);
                    call(client,"tickSerialRoute",new Class<?>[0]);
                    ((java.util.concurrent.Future<?>)get(client,"serialRecovery")).get(10,java.util.concurrent.TimeUnit.SECONDS);
                    call(client,"tickSerialRoute",new Class<?>[0]);
                    String visible=(String)get(client,"serialSaveError");
                    check(visible.contains(rejection)&&visible.contains("可重试保存")&&get(client,"serialDraft")==node,
                            "容量认证失败后，保留具体端口原因和待保存草稿");
                }
            }finally{files.shutdownNow();}
        }
    }
    private static void deleteStaysInGroup(ConfigurationClient client,String player)throws Exception {
        SerialRoute.Node a=new SerialRoute.Node("a",SerialRoute.Kind.SET_CIRCUIT,null,0,null,null);
        SerialRoute.Node b=new SerialRoute.Node("b",SerialRoute.Kind.SET_CIRCUIT,null,0,null,null);
        SerialRoute before=new SerialRoute("world",player,0,Arrays.asList(a,b)).withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                new SerialRecipeConfiguration.Group(0,"a",Collections.singletonList("a"),Collections.emptyMap()),
                new SerialRecipeConfiguration.Group(1,"b",Collections.singletonList("b"),Collections.emptyMap()))));
        set(client,"serialRecipeId",0);set(client,"serialDeleteBaseRoute",before);set(client,"serialPendingDeleteId","operation:a");
        set(client,"graphSelected","operation:a");
        SerialRoute after=before.withNodes(Collections.singletonList(b)).withRecipes(before.recipes.withoutNode("a"));
        call(client,"completeSerialDeleteSelection",new Class<?>[]{SerialRoute.class},after);
        check("".equals(get(client,"graphSelected")),"删除本配方最后一步后不选中另一配方的相邻全局步骤");
    }
    private static void batchPreview(ConfigurationClient client,String player)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"machine","product",33,1,Collections.singletonMap("iron",2L),
                Collections.emptyMap(),Collections.singletonMap("water",1000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("capacity",Collections.singletonList(recipe),Collections.singletonList(0));
        Endpoint input=Endpoint.inventory("world",0,1,64,2,4,0,2),output=input.inventorySlot(4,1,2);
        org.betterautosteve.inventory.GenericFluidPort.Address fluid=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,64,2,2);
        SerialRoute.Node iron=new SerialRoute.Node("iron",SerialRoute.Kind.ITEM_INPUT,"iron",2,input,null);
        SerialRoute.Node water=new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,"water",1000,null,fluid);
        SerialRoute.Node collect=SerialRoute.Node.collection("collect",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"product",1)),Collections.singletonList(output),Collections.emptyList()));
        Map<String,SerialRecipeConfiguration.Capacity> capacities=new LinkedHashMap<>();
        capacities.put(SerialRecipeConfiguration.itemKey(input,"iron"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.itemKey(output,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        capacities.put(SerialRecipeConfiguration.fluidKey(fluid,"water"),SerialRecipeConfiguration.Capacity.fluid(16000));
        SerialRoute route=new SerialRoute("world",player,0,Arrays.asList(iron,water,collect)).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,"machine",Arrays.asList("iron","water","collect"),capacities))));
        set(client,"bindings",StationBindings.empty(plan,"world","episode",player,0));set(client,"serialRoute",route);
        Object runs=call(client,"serialPreviewRuns",new Class<?>[0]);
        @SuppressWarnings("unchecked") Map<Integer,String> previews=(Map<Integer,String>)get(client,"serialBatchPreviews");
        check(previews.get(0).contains("最多 16 次")&&previews.get(0).contains("共 3 轮")&&previews.get(0).contains("末轮 1 次"),
                "16000mB容量下33目标显示16、16、1的只读批次");
        check(call(client,"serialPreviewRuns",new Class<?>[0])==runs,"重复绘制复用同plan和route的全树数量缓存");
        set(client,"serialDraft",water);set(client,"serialRecipeId",0);set(client,"serialCandidateRecipeId",0);
        set(client,"serialAmountText","37");set(client,"serialAmountFocused",false);
        call(client,"serialAction",new Class<?>[]{int.class},41);
        check(!Boolean.TRUE.equals(get(client,"serialAmountFocused")),"流体输入旧数量控件不再接收焦点");
        call(client,"chooseSerialResource",new Class<?>[]{String.class,SerialRouteGraph.Candidate.class},"water",
                new SerialRouteGraph.Candidate("water",recipe,1000));
        SerialRoute.Node refreshed=(SerialRoute.Node)get(client,"serialDraft");
        check(refreshed.fluid==fluid&&refreshed.amount==1000&&"1000".equals(get(client,"serialAmountText")),
                "重选流体只读数量来自配方，原有端口保留");
        SerialRoute.Node spare=new SerialRoute.Node("spare",SerialRoute.Kind.FLUID_INPUT,"water",0,null,
                new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,64,3,2));
        set(client,"serialDraft",spare);
        check("".equals(call(client,"serialNodeSaveProblem",new Class<?>[0])),"额外已授权的流体位置允许零预览量");
        set(client,"serialDraft",collect);
        List<String> lines=new ArrayList<>();List<ConfigurationGraphPanel.Control> controls=new ArrayList<>();
        call(client,"collectionControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},
                lines,new LinkedHashMap<Integer,String>(),controls,true,"");
        check(lines.stream().anyMatch(line->line.contains("本树需求 33 件")&&line.contains("每配方 1 件")),
                "共用收货按全树需求显示33而不是固定单份1");
    }
    public static final class PickerScreen {
        public final PickerScreen thePlayer=this;
        int closed;
        public java.util.UUID getUniqueID(){return new java.util.UUID(0,1);}
        public void display(Object screen){if(screen==null){closed++;}}
    }
    static TreeConfigurationFlow pickerSession(ConfigurationClient client,PickerScreen screen,String player)throws Exception {
        ConfigurationClient.NativeUi ui=allocate(ConfigurationClient.NativeUi.class);
        set(ui,"minecraft",screen);set(ui,"display",PickerScreen.class.getMethod("display",Object.class));
        set(client,"ui",ui);
        TreeConfigurationFlow flow=new TreeConfigurationFlow();
        flow.open(new Object());flow.ready();flow.graph(screen);set(client,"treeFlow",flow);
        ConfigurationSession session=new ConfigurationSession(new ConfigurationSession.Ports(){
            public String begin(){return "picker";}
            public boolean ready(String token){return true;}
            public Object openCamera(){throw new AssertionError();}
            public boolean validCamera(Object camera){return false;}
            public void closeCamera(Object camera){throw new AssertionError();}
            public void end(String token){}
        });
        session.open("world","episode",player,0,false);session.tick("world","episode",player,0);set(client,"session",session);
        return flow;
    }
    private static void directSelection(String player)throws Exception {
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"machine","product",8,2,Collections.singletonMap("iron",2L),
                Collections.emptyMap(),Collections.singletonMap("water",1000L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("picker",Collections.singletonList(recipe),Collections.singletonList(0));
        StationBindings bindings=StationBindings.empty(plan,"world","episode",player,0);
        SerialRoute route=new SerialRoute("world",player,0,Collections.emptyList())
                .withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        ConfigurationClient client=allocate(ConfigurationClient.class);
        set(client,"bindings",bindings);set(client,"serialRoute",route);set(client,"serialRecipeId",0);
        set(client,"treeMachineOutputs",Collections.singletonMap(0,new NeiPlanAdapter.MachineOutputs(
                Collections.singletonMap("product",2L),Collections.singletonMap("5:steam:null",500L))));
        set(client,"selectedSlots",new java.util.LinkedHashSet<Integer>());
        ConfigurationGraphLayout layout=ConfigurationGraphLayout.create(LogisticsConfigurationGraph.from(bindings),540,300,1,true);
        set(client,"graphLayout",layout);
        SerialItemSamples.Layout popup=new SerialItemSamples.Layout(SerialItemSamples.area(layout),1);
        PickerScreen screen=new PickerScreen();
        TaskRuntimeHost host=allocate(TaskRuntimeHost.class);
        Map<String,Object> identity=new LinkedHashMap<>();
        identity.put("worldKey","world");identity.put("episode","episode");identity.put("playerUuid",player);identity.put("dimension",0);
        set(host,"published",identity);set(host,"walkLock",new java.util.concurrent.locks.ReentrantLock());
        set(client,"host",host);set(client,"graphScreen",screen);set(client,"serialLoadAttempted",true);
        set(client,"tree",allocate(NeiTreeBridge.class));
        TreeConfigurationFlow flow=pickerSession(client,screen,player);
        ConfigurationSession session=(ConfigurationSession)get(client,"session");
        set(client,"graph",LogisticsConfigurationGraph.from(bindings));set(client,"graphSelected","");
        set(client,"serialSaveError","");
        ConfigurationGraphPanel.View view=(ConfigurationGraphPanel.View)call(client,"graphView",new Class<?>[0]);
        check(view.controls.stream().noneMatch(control->control.id==13000||"选择其他配方".equals(control.label)),
                "步骤页只保留顶部返回配方列表");
        check(view.lines.stream().noneMatch(line->line.contains("拖动空白")||line.contains("每轮投入和收取")),
                "串行步骤不重复显示图操作或数量说明");
        for(int number:new int[]{-1,0,24}){
            set(client,"treeCircuitDefaults",number<0?Collections.emptyMap():Collections.singletonMap(0,number));
            call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.SET_CIRCUIT);
            SerialRoute.Node circuit=(SerialRoute.Node)get(client,"serialDraft");
            check(circuit.amount==number&&(number<0?"":Integer.toString(number)).equals(get(client,"serialAmountText"))
                    &&(flow.phase()==TreeConfigurationFlow.Phase.WORLD)==(number>=0)&&get(client,"serialSaving")==null,
                    "仅有默认值时新增电路直接选机，包含编号零 "+number);
            if(number>=0){
                flow.close();call(client,"cancelSerialPick",new Class<?>[0]);
                check(get(client,"serialDraft")==circuit&&Integer.toString(number).equals(get(client,"serialAmountText")),
                        "退出选机保留可修改的电路编号");
                flow.open(new Object());flow.ready();flow.graph(screen);
            }
        }
        set(client,"workbenchChoices",Collections.emptyList());
        call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.CRAFT);
        check(flow.phase()!=TreeConfigurationFlow.Phase.WORLD&&get(client,"serialSaving")==null,
                "普通机器配方不能进入工作台自动绑定");
        catalystSelection(client,host,session,flow,route);
        screen.closed=0;
        set(client,"bindings",bindings);set(client,"serialRoute",route);set(client,"serialFailedSubmission",null);
        for(SerialRoute.Kind kind:Arrays.asList(SerialRoute.Kind.FLUID_INPUT,SerialRoute.Kind.ITEM_OUTPUT,SerialRoute.Kind.FLUID_OUTPUT)){
            int before=screen.closed;
            call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},kind);
            SerialItemSamples samples=(SerialItemSamples)get(client,"serialSamples");
            check(samples!=null&&samples.candidates.size()==1,kind+" 新增后直接显示本配方候选");
            clickSample(client,popup.candidate(3));clickSample(client,popup.confirm());
            check(get(client,"serialSamples")==samples&&screen.closed==before,"空格与旧确认区域不触发选机");
            clickSample(client,popup.cancel());
            check(get(client,"serialSamples")==null&&get(client,"serialDraft")==null&&get(client,"serialRoute")==route
                    &&Boolean.FALSE.equals(get(client,"graphDetail")),"返回放弃未选完的节点，留在当前配方列表");
            call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},kind);
            clickSample(client,popup.candidate(0));
            SerialRoute.Node node=(SerialRoute.Node)get(client,"serialDraft");
            check(node.kind==kind&&node.identity.equals(samples.candidateAt(0).identity)&&node.amount==samples.candidateAt(0).amount
                    &&get(client,"serialSamples")==null&&get(client,"serialPickBaseline")==node&&screen.closed==before+1
                    &&flow.phase()==TreeConfigurationFlow.Phase.WORLD&&get(client,"serialRoute")==route,"单击按配方数量进入选机，不保存");
            flow.returned();
            closeSelectedSlot(client,host,session,flow,node);
            SerialRoute submitted=(SerialRoute)get(client,"serialFailedSubmission");
            check(submitted!=null&&submitted.nodes.size()==1&&submitted.nodes.get(0).kind==kind&&submitted.nodes.get(0).ready()
                    &&submitted.nodes.get(0).amount==node.amount&&"route".equals(get(client,"serialAfterSave")),kind+" 原生槽核验后直接送审");
            check(get(client,"serialRoute")==route&&Boolean.TRUE.equals(get(client,"graphDetail"))
                    &&((String)get(client,"serialSaveError")).contains("书签页组"),"保存前上下文校验失败保留草稿并提示");
            List<ConfigurationGraphPanel.Control> controls=new ArrayList<>();
            call(client,"serialControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},
                    new ArrayList<String>(),new LinkedHashMap<Integer,String>(),controls,true,"");
            check(controls.stream().anyMatch(control->control.enabled&&"重试保存".equals(control.label)),"保存失败提供重试入口");
            set(client,"serialConflict",true);controls.clear();
            call(client,"serialControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},
                    new ArrayList<String>(),new LinkedHashMap<Integer,String>(),controls,true,"");
            check(controls.stream().noneMatch(control->control.enabled&&control.id!=43),"结果未知时不能再换资源或重选位置");
            set(client,"serialConflict",false);
            set(client,"serialSaving",java.util.concurrent.CompletableFuture.completedFuture(submitted));
            call(client,"tickSerialRoute",new Class<?>[0]);
            check(get(client,"serialRoute")==submitted&&get(client,"serialDraft")==null&&Boolean.FALSE.equals(get(client,"graphDetail"))
                    &&Integer.valueOf(0).equals(get(client,"serialRecipeId")),"写入确认后返回当前配方节点列表");
            set(client,"serialRoute",route);set(client,"serialFailedSubmission",null);
        }
        call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.ITEM_INPUT);
        check(get(client,"serialSamples")==null&&flow.phase()==TreeConfigurationFlow.Phase.WORLD
                &&get(client,"serialSaving")==null,"配方有物品投入时，新增物品输入直接进世界选机");
        flow.returned();screen.closed--;
        Endpoint boundInput=Endpoint.inventory("world",0,1,64,2,4,0,2);
        SerialRoute.Node existingInput=new SerialRoute.Node("saved-input",SerialRoute.Kind.ITEM_INPUT,"iron",2,boundInput,null);
        SerialRoute inputRoute=route.withNodes(Collections.singletonList(existingInput));
        LogisticsConfigurationGraph inputGraph=LogisticsConfigurationGraph.from(bindings).withSerialOperations(inputRoute);
        set(client,"serialRoute",inputRoute);set(client,"graph",inputGraph);
        call(client,"selectGraphNode",new Class<?>[]{LogisticsConfigurationGraph.Node.class},inputGraph.node("operation:saved-input"));
        check(flow.phase()==TreeConfigurationFlow.Phase.WORLD&&get(client,"serialDraft")==existingInput
                &&get(client,"serialSaving")==null,"点击既有物品输入直接重选方块，暂不写原绑定");
        flow.returned();screen.closed--;
        ExecutionPlan.Node fluidOnly=new ExecutionPlan.Node(0,"machine","product",8,2,Collections.emptyMap(),
                Collections.emptyMap(),Collections.singletonMap("water",1000L),Collections.emptyList(),true);
        ExecutionPlan fluidPlan=ExecutionPlan.compile("fluid-only",Collections.singletonList(fluidOnly),Collections.singletonList(0));
        set(client,"bindings",StationBindings.empty(fluidPlan,"world","episode",player,0));
        call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.ITEM_INPUT);
        check(flow.phase()==TreeConfigurationFlow.Phase.GRAPH&&get(client,"serialSamples")==null,
                "配方没有物品投入时保留原编辑页");
        set(client,"bindings",bindings);set(client,"serialRoute",route);set(client,"graph",LogisticsConfigurationGraph.from(bindings));
        call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.COLLECT_OUTPUT);
        SerialItemSamples multi=(SerialItemSamples)get(client,"serialSamples");
        check(multi!=null&&multi.candidates.size()==2,"共用收货直接显示物品和流体");
        for(int cell=0;cell<2;cell++){
            clickSample(client,popup.candidate(cell));
            check(get(client,"serialSamples")==multi&&multi.count()==1&&get(client,"serialCollectionRoot")==null,
                    "普通左键选择后仍停在弹窗，不提前选机");
            clickSample(client,popup.confirm());
            SerialRoute.Node root=(SerialRoute.Node)get(client,"serialCollectionRoot");
            check(root!=null&&root.collection.resources.size()==1&&root.collection.resources.get(0).fluid==(cell==1)
                    &&root.collection.resources.get(0).amount==(cell==1?500:2)&&flow.phase()==TreeConfigurationFlow.Phase.WORLD
                    &&get(client,"serialSamples")==null&&get(client,"serialSaving")==null,"单项也须点完成后才选机");
            flow.close();call(client,"cancelSerialPick",new Class<?>[0]);
            check(get(client,"serialDraft")==root&&get(client,"serialCollectionRoot")==null&&get(client,"serialRoute")==route,
                    "退出共用选机回编辑，保留所选资源");
            flow.open(new Object());flow.ready();flow.graph(screen);
            call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.COLLECT_OUTPUT);
            multi=(SerialItemSamples)get(client,"serialSamples");
        }
        screen.closed-=2;
        SerialRoute.Node original=(SerialRoute.Node)get(client,"serialDraft");
        set(client,"graphFailure","失败提示");set(client,"graphFailureScroll",2);
        check(Boolean.TRUE.equals(call(client,"consumeGraphFailureKey",new Class<?>[]{int.class},30))
                &&"失败提示".equals(get(client,"graphFailure")),"故障遮罩吞掉普通键，底层不接收搜索输入");
        check(Boolean.TRUE.equals(call(client,"consumeGraphFailureKey",new Class<?>[]{int.class},1))
                &&"".equals(get(client,"graphFailure"))&&get(client,"serialSamples")==multi,"Esc 仅关闭最上层故障提示");
        clickSample(client,popup.confirm());
        check(get(client,"serialSamples")==multi,"空选不可确认");
        clickSample(client,popup.candidate(0));clickSample(client,popup.candidate(0));
        clickSample(client,popup.confirm());
        check(get(client,"serialSamples")==multi,"再次普通左键取消");
        clickSample(client,popup.candidate(1));
        call(client,"serialSampleMouse",new Class<?>[]{double.class,double.class,int.class,boolean.class,int.class},
                popup.candidate(1).x+1,popup.candidate(1).y+1,1,true,0);
        clickSample(client,popup.confirm());
        check(get(client,"serialSamples")==multi,"右键取消已选资源");
        clickSample(client,popup.candidate(1));clickSample(client,popup.cancel());
        check(get(client,"serialDraft")==original&&original.collection.resources.isEmpty()&&get(client,"serialRoute")==route,"退出弹窗回原编辑，不应用勾选");
        call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.COLLECT_OUTPUT);
        clickSample(client,popup.candidate(1));clickSample(client,popup.candidate(0));
        clickSample(client,popup.confirm());
        SerialRoute.Node selected=(SerialRoute.Node)get(client,"serialCollectionRoot");
        check(get(client,"serialSamples")==null&&selected.collection.resources.size()==2
                &&selected.collection.resources.get(0).fluid&&selected.collection.resources.get(0).amount==500
                &&selected.collection.resources.get(1).amount==2&&get(client,"serialRoute")==route
                &&((SerialRoute.Node)get(client,"serialDraft")).kind==SerialRoute.Kind.ITEM_OUTPUT
                &&flow.phase()==TreeConfigurationFlow.Phase.WORLD&&screen.closed==4,"一次确认混选，按原生用量先选物品槽，不保存");
        flow.returned();
        Endpoint output=Endpoint.inventory("world",0,1,64,2,4,1,2);
        call(client,"completeCollectionPosition",new Class<?>[]{Endpoint.class,org.betterautosteve.inventory.GenericFluidPort.Address.class},output,null);
        check(flow.phase()==TreeConfigurationFlow.Phase.WORLD&&((SerialRoute.Node)get(client,"serialDraft")).kind==SerialRoute.Kind.ITEM_OUTPUT
                &&((SerialRoute.Node)get(client,"serialCollectionRoot")).collection.itemSlots.size()==1,
                "物品选槽完成回到世界继续选择物品机器，不自动切换到流体");
        flow.close();call(client,"returnFromSerialPick",new Class<?>[]{boolean.class},true);
        check(((SerialRoute.Node)get(client,"serialDraft")).collection.itemSlots.get(0)==output&&get(client,"serialCollectionRoot")==null,
                "世界 Esc 保留物品位置，混合收货缺流体端口时返回节点编辑");
        flow.open(new Object());flow.ready();flow.graph(screen);
        call(client,"collectionAction",new Class<?>[]{int.class},8103);
        check(((SerialRoute.Node)get(client,"serialDraft")).kind==SerialRoute.Kind.FLUID_OUTPUT,"从编辑页继续添加流体端口");
        flow.returned();
        check(get(client,"serialFailedSubmission")==null,"混合收货位置未齐不能提交");
        org.betterautosteve.inventory.GenericFluidPort.Address port=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,64,2,2);
        SerialRoute.Node fluidPick=(SerialRoute.Node)get(client,"serialDraft");
        check("5:steam:null".equals(fluidPick.identity),"共用收货选液格保留目标流体身份，按原生输出格核验");
        closeSelectedSlot(client,host,session,flow,fluidPick);
        check(flow.phase()==TreeConfigurationFlow.Phase.WORLD&&((SerialRoute.Node)get(client,"serialCollectionRoot")).ready()
                &&get(client,"serialSaving")==null,"流体确认后继续选择下一台，未自动提交");
        flow.returned();
        org.betterautosteve.inventory.GenericFluidPort.Address other=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,9,64,2,2);
        call(client,"completeCollectionPosition",new Class<?>[]{Endpoint.class,other.getClass()},null,other);
        check(((SerialRoute.Node)get(client,"serialCollectionRoot")).collection.fluidPorts.size()==2,"跨方块连续选择流体端口");
        flow.returned();
        call(client,"completeCollectionPosition",new Class<?>[]{Endpoint.class,other.getClass()},null,other);
        check(((SerialRoute.Node)get(client,"serialCollectionRoot")).collection.fluidPorts.size()==1,"再点同端口取消，保留第一台");
        flow.returned();
        org.betterautosteve.inventory.GenericFluidPort.Address switched=new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,64,2,4);
        call(client,"completeCollectionPosition",new Class<?>[]{Endpoint.class,switched.getClass()},null,switched);
        check(((SerialRoute.Node)get(client,"serialCollectionRoot")).collection.fluidPorts.size()==1,
                "同一方块面发生变化不能自动追加未确认的第二个端口");
        flow.close();call(client,"cancelSerialPick",new Class<?>[0]);
        check(get(client,"serialFailedSubmission")==null&&get(client,"serialSaving")==null
                &&((SerialRoute.Node)get(client,"serialDraft")).ready(),"非玩家结束多选的取消路径保留草稿但不保存");
        flow.open(new Object());flow.ready();flow.graph(screen);
        call(client,"collectionAction",new Class<?>[]{int.class},8103);
        flow.close();call(client,"returnFromSerialPick",new Class<?>[]{boolean.class},true);
        flow.open(new Object());flow.ready();flow.graph(screen);
        int afterPorts=screen.closed;
        SerialRoute submitted=(SerialRoute)get(client,"serialFailedSubmission");
        check(submitted!=null&&submitted.nodes.get(0).ready()&&submitted.nodes.get(0).collection.resources.size()==2
                &&submitted.nodes.get(0).collection.fluidPorts.get(0).toData().equals(port.toData())
                &&get(client,"serialRoute")==route,"多选结束自动提交完整节点，失败不覆盖旧路线");
        set(client,"serialConflict",true);
        call(client,"collectionAction",new Class<?>[]{int.class},8300);
        check(((SerialRoute.Node)get(client,"serialDraft")).collection.resources.size()==2,"结果未知时不能右键移除共用收货资源");
        set(client,"serialConflict",false);
        set(client,"serialSaving",java.util.concurrent.CompletableFuture.completedFuture(submitted));
        call(client,"tickSerialRoute",new Class<?>[0]);
        check(get(client,"serialRoute")==submitted&&get(client,"serialDraft")==submitted.nodes.get(0)
                &&Boolean.TRUE.equals(get(client,"graphDetail")),"确认保存后仍打开同一共用收货节点");
        List<ConfigurationGraphPanel.Control> savedControls=new ArrayList<>();
        call(client,"collectionControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},
                new ArrayList<String>(),new LinkedHashMap<Integer,String>(),savedControls,true,"");
        check(savedControls.stream().noneMatch(control->"保存节点".equals(control.label)),"多选完成后无需再点击保存节点");
        call(client,"collectionAction",new Class<?>[]{int.class},8103);
        flow.close();call(client,"returnFromSerialPick",new Class<?>[]{boolean.class},true);
        flow.open(new Object());flow.ready();flow.graph(screen);
        afterPorts=screen.closed;
        check(get(client,"serialFailedSubmission")==submitted&&get(client,"serialSaving")==null,
                "已保存收货配置没改动时结束多选，不重复提交");
        set(client,"serialFailedSubmission",null);
        call(client,"serialAction",new Class<?>[]{int.class},8100);
        clickSample(client,popup.candidate(1));clickSample(client,popup.confirm());
        SerialRoute.Node draft=(SerialRoute.Node)get(client,"serialDraft");
        check(draft.ready()&&draft.collection.resources.size()==1&&draft.collection.itemSlots.get(0)==output
                &&get(client,"serialFailedSubmission")!=null&&get(client,"serialRoute")==submitted&&screen.closed==afterPorts,
                "已绑定所需位置时，确认资源多选直接送审并保留合法位置");
        set(client,"serialFailedSubmission",null);
        List<ConfigurationGraphPanel.Control> controls=new ArrayList<>();
        call(client,"collectionControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},
                new ArrayList<String>(),new LinkedHashMap<Integer,String>(),controls,true,"");
        ConfigurationGraphPanel.Control addPort=controls.stream().filter(control->control.id==8103).findFirst().get();
        check(!addPort.enabled&&addPort.disabledReason((ConfigurationGraphPanel.View)null).contains("流体资源"),"只选物品时禁止无身份流体端口，说明先选流体");
        try{SerialCollectionEditor.position(draft,null,new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,2,64,2,2));
            throw new AssertionError("无身份端口不能经迟到回调加入草稿");}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains("流体资源"),"迟到回调仍核对共用流体资源");}
        call(client,"collectionAction",new Class<?>[]{int.class},8103);
        check(get(client,"serialDraft")==draft&&get(client,"serialCollectionRoot")==null&&screen.closed==afterPorts
                &&get(client,"serialFailedSubmission")==null,"旧点击回调也不能绕过流体身份进入世界选面");
        call(client,"serialAction",new Class<?>[]{int.class},8100);
        clickSample(client,popup.candidate(1));clickSample(client,popup.confirm());
        SerialRoute.Node reselected=(SerialRoute.Node)get(client,"serialCollectionRoot");
        check(reselected!=null&&reselected.collection.fluidPorts.isEmpty()&&draft.collection.fluidPorts.size()==1
                &&reselected.collection.itemSlots.get(0)==output&&"5:steam:null".equals(((SerialRoute.Node)get(client,"serialDraft")).identity)
                &&get(client,"serialFailedSubmission")==null&&screen.closed==afterPorts+1,"旧无身份端口不能跳过原生选格，重选仅影响草稿");
        flow.returned();set(client,"serialPicking",false);
        call(client,"returnCollectionEditor",new Class<?>[0]);
        set(client,"serialDraft",draft);
        call(client,"collectionAction",new Class<?>[]{int.class},8500);
        check(get(client,"serialFailedSubmission")==null&&((SerialRoute.Node)get(client,"serialDraft")).ready(),"移除非必需端口只改草稿");
        set(client,"serialFailedSubmission",null);
        call(client,"collectionAction",new Class<?>[]{int.class},8400);
        check(get(client,"serialFailedSubmission")==null&&get(client,"serialRoute")==submitted
                &&!((SerialRoute.Node)get(client,"serialDraft")).ready(),"移除唯一必需槽保留未完成草稿，不覆盖旧路线");
        flow.close();
        SerialRoute.Node water=new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,"water",1000,null,port);
        set(client,"serialDraft",water);set(client,"graphSelected","operation:water");set(client,"serialAmountText","1000");
        call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"核验失败");
        check(get(client,"serialFailedSubmission")==null&&get(client,"serialDraft")==water,"世界核验失败保留现场，不提交已有绑定");
        call(client,"finishSerialEndpoint",new Class<?>[]{String.class},"");
        check(get(client,"serialFailedSubmission")!=null,"世界流体接口核验后立即送审");
        call(client,"cancelSerialPick",new Class<?>[0]);
        check(get(client,"serialDraft")==null&&get(client,"serialRoute")==submitted,"世界点选取消放弃草稿，保留已保存路线");
    }
    private static void catalystSelection(ConfigurationClient client,TaskRuntimeHost host,ConfigurationSession session,
            TreeConfigurationFlow flow,SerialRoute empty)throws Exception {
        Map<String,Long> catalysts=new LinkedHashMap<>();
        for(String identity:Arrays.asList("mold","lens")){
            catalysts.put(identity,1L);
            ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"press","plate",2,1,Collections.singletonMap("ore",1L),
                    Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,false,catalysts);
            ExecutionPlan plan=ExecutionPlan.compile("picker",Collections.singletonList(recipe),Collections.singletonList(0));
            set(client,"bindings",StationBindings.empty(plan,"world","episode",empty.playerUuid,0));
            set(client,"serialRoute",empty);set(client,"serialFailedSubmission",null);set(client,"graphFailure","");
            call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.BIND_CATALYST);
            check(flow.phase()==TreeConfigurationFlow.Phase.WORLD&&Boolean.TRUE.equals(get(client,"serialPicking"))
                    &&get(client,"serialSaving")==null,"实体催化剂默认值直接进入选机");
            flow.returned();
            CatalystEditorDraft draft=(CatalystEditorDraft)get(client,"catalystDraft");
            set(client,"catalystSlotIdentity",draft.beginSlotSelection(new int[]{0,1,64,2,2}));
            closeCatalyst(client,host,session,flow,0,true,"");
            if(catalysts.size()==2){
                check(get(client,"serialFailedSubmission")==null&&"lens".equals(get(client,"catalystSlotIdentity"))
                        &&draft.slots.isEmpty()&&get(client,"serialRoute")==empty,"第一种催化剂确认后只接续下一种，不提交部分绑定");
                closeCatalyst(client,host,session,flow,1,true,"");
            }
            SerialRoute submitted=(SerialRoute)get(client,"serialFailedSubmission");
            check(submitted!=null&&submitted.catalystBindings.size()==1&&submitted.catalystBindings.get(0).catalystSlots.size()==catalysts.size()
                    &&"route".equals(get(client,"serialAfterSave")),"最后一槽核验后自动提交整组催化剂："+catalysts.size());
            check(get(client,"serialRoute")==empty&&get(client,"catalystDraft")==draft&&draft.problem().isEmpty()
                    &&((String)get(client,"serialSaveError")).contains("书签页组"),"提交校验失败保留完整催化剂草稿和旧路线");
            if(catalysts.size()==2){catalystWriteFailure(client,empty,draft,submitted);}
            set(client,"serialSaving",java.util.concurrent.CompletableFuture.completedFuture(submitted));
            call(client,"tickSerialRoute",new Class<?>[0]);
            check(get(client,"serialRoute")==submitted&&get(client,"catalystDraft")==null&&get(client,"serialDraft")==null
                    &&Boolean.FALSE.equals(get(client,"graphDetail"))&&Integer.valueOf(0).equals(get(client,"serialRecipeId")),
                    "催化剂保存确认成功后返回当前配方节点列表");
        }
        SerialRoute saved=(SerialRoute)get(client,"serialRoute");
        set(client,"serialFailedSubmission",null);
        call(client,"addSerialOperation",new Class<?>[]{SerialRoute.Kind.class},SerialRoute.Kind.BIND_CATALYST);
        flow.returned();
        CatalystEditorDraft cancelled=(CatalystEditorDraft)get(client,"catalystDraft");
        set(client,"catalystSlotIdentity",cancelled.beginSlotSelection(new int[]{0,1,64,2,2}));
        closeCatalyst(client,host,session,flow,0,true,"");
        closeCatalyst(client,host,session,flow,-1,false,"");
        check(cancelled.slots.isEmpty()&&get(client,"serialFailedSubmission")==null&&get(client,"catalystDraft")==cancelled,
                "新增催化剂中途取消不写入半组，退回编辑");
        call(client,"serialAction",new Class<?>[]{int.class},40);
        flow.returned();
        set(client,"catalystSlotIdentity",cancelled.beginSlotSelection(new int[]{0,1,64,2,2}));
        closeCatalyst(client,host,session,flow,0,true,"");
        closeCatalyst(client,host,session,flow,1,true,"");
        check(cancelled.problem().isEmpty()&&get(client,"serialFailedSubmission")==null&&get(client,"serialRoute")==saved,
                "取消后从编辑页重选需手动保存");
        Map<String,Endpoint> original=saved.catalystBindings.get(0).catalystSlots;
        LogisticsConfigurationGraph graph=LogisticsConfigurationGraph.from((StationBindings)get(client,"bindings")).withSerialOperations(saved);
        LogisticsConfigurationGraph.Node node=graph.node(SerialRouteGraph.PREFIX+saved.nodes.get(0).id);
        set(client,"graph",graph);
        for(String outcome:Arrays.asList("取消","回执失败","缺少回执","重复槽","原槽")){
            set(client,"serialFailedSubmission",null);set(client,"graphFailure","");
            call(client,"selectGraphNodeNow",new Class<?>[]{LogisticsConfigurationGraph.Node.class},node);
            check(flow.phase()!=TreeConfigurationFlow.Phase.WORLD,"既有催化剂节点只进编辑");
            CatalystEditorDraft draft=(CatalystEditorDraft)get(client,"catalystDraft");
            set(client,"catalystSlotIdentity",draft.beginSlotSelection(new int[]{0,1,64,2,2}));
            closeCatalyst(client,host,session,flow,"原槽".equals(outcome)?0:2,true,"");
            check(get(client,"serialFailedSubmission")==null&&draft.slots.equals(original)
                    &&"lens".equals(get(client,"catalystSlotIdentity")),"重选首槽不覆盖已保存整组："+outcome);
            boolean cancel="取消".equals(outcome),failed="回执失败".equals(outcome),unchanged="原槽".equals(outcome);
            closeCatalyst(client,host,session,flow,unchanged?1:"重复槽".equals(outcome)?2:-1,
                    !cancel&&!failed,failed?"服务端拒绝槽位":"");
            check(get(client,"serialFailedSubmission")==null&&get(client,"serialSaving")==null&&get(client,"serialRoute")==saved
                    &&original.get("mold").slot==0&&original.get("lens").slot==1&&get(client,"catalystSlotIdentity")==null,
                    "重选取消、无效回执或原绑定不重写，不替换原槽："+outcome);
            if(cancel||unchanged){
                check(get(client,"catalystDraft")==draft&&!draft.differsFrom(saved)&&Boolean.TRUE.equals(get(client,"graphDetail"))
                        &&draft.slotSelectionPosition()==null,"Esc 或原槽确认回编辑，保留原槽："+outcome);
            }else{
                check(!((String)get(client,"graphFailure")).isEmpty()&&get(client,"catalystDraft")==draft
                        &&draft.slots.equals(original)&&draft.slotSelectionPosition()==null,"无效回执显示原因，留在编辑现场，不混入部分槽："+outcome);
            }
        }
    }
    private static void catalystWriteFailure(ConfigurationClient client,SerialRoute previous,CatalystEditorDraft draft,
            SerialRoute submitted)throws Exception {
        java.util.concurrent.CompletableFuture<SerialRoute> failed=new java.util.concurrent.CompletableFuture<>();
        failed.completeExceptionally(new TaskRuntimeHost.SerialRecipeSaveException(submitted,new java.io.IOException("catalyst write failed")));
        set(client,"graphDetail",false);
        set(client,"serialSaving",failed);set(client,"serialSavingRoute",submitted);
        call(client,"tickSerialRoute",new Class<?>[0]);
        set(client,"serialRecovery",java.util.concurrent.CompletableFuture.completedFuture(previous));
        call(client,"tickSerialRoute",new Class<?>[0]);
        List<ConfigurationGraphPanel.Control> controls=new ArrayList<>();
        call(client,"serialControls",new Class<?>[]{List.class,Map.class,List.class,boolean.class,String.class},
                new ArrayList<String>(),new LinkedHashMap<Integer,String>(),controls,true,"");
        check(Boolean.TRUE.equals(get(client,"graphDetail"))&&get(client,"serialRoute")==previous
                &&get(client,"catalystDraft")==draft&&draft.slots.size()==2
                &&((String)get(client,"serialSaveError")).contains("catalyst write failed")
                &&controls.stream().anyMatch(control->control.enabled&&"重试保存".equals(control.label)),
                "催化剂写失败读回原配置，完整草稿和重试入口保留");
        set(client,"serialFailedSubmission",null);
        call(client,"serialAction",new Class<?>[]{int.class},42);
        check(SerialEditorDraft.sameRoute(submitted,(SerialRoute)get(client,"serialFailedSubmission")),
                "重试提交相同的催化剂槽位，未要求重复选机");
    }
    private static void closeCatalyst(ConfigurationClient client,TaskRuntimeHost host,ConfigurationSession session,
            TreeConfigurationFlow flow,int slot,boolean save,String error)throws Exception {
        NativeContainerConfigurationClient window=closedWindow();
        ConfigurationRead.Request request=ConfigurationRead.Request.nativeCatalystConfiguration("picker","world","episode",
                "00000000-0000-0000-0000-000000000001","picker",0,1,64,2,0,2);
        NativeConfigurationWindow.Ticket ticket=new NativeConfigurationWindow.Ticket(request,1,1,4,NativeConfigurationWindow.State.CLOSED,error,
                Collections.emptyList(),Collections.emptyMap(),null,-1,Arrays.asList(0,1,2,3),
                slot<0?null:Endpoint.inventory("world",0,1,64,2,4,slot,2));
        set(host,"nativeWindowTicket",ticket);set(client,"nativeRequest",request);set(client,"nativeWindow",window);
        set(client,"nativeSerialPicker",new SerialNativeSlotPicker(null,window,"绑定催化剂"));
        set(client,"nativeFailure",error);set(client,"serialPicking",false);
        session.suspendCamera();flow.container();
        call(client,"finishNativeSerialSlot",new Class<?>[]{boolean.class,boolean.class},save,false);
    }
    private static NativeContainerConfigurationClient closedWindow()throws Exception {
        NativeContainerConfigurationClient window=allocate(NativeContainerConfigurationClient.class);
        NativeConfigurationHandlerList registry=allocate(NativeConfigurationHandlerList.class);
        set(registry,"backing",new java.util.concurrent.CopyOnWriteArrayList<Object>());
        set(window,"thread",Thread.currentThread());set(window,"registry",registry);set(window,"slotClick",new NativeContainerConfigurationClient.SlotClick());
        return window;
    }
    private static void closeSelectedSlot(ConfigurationClient client,TaskRuntimeHost host,ConfigurationSession session,
            TreeConfigurationFlow flow,SerialRoute.Node node)throws Exception {
        NativeContainerConfigurationClient window=closedWindow();
        String player="00000000-0000-0000-0000-000000000001";
        ConfigurationRead.Request request=node.kind.fluid()&&get(client,"serialCollectionRoot")!=null
                ?(ConfigurationRead.Request)call(client,"collectionFluidRequest",
                        new Class<?>[]{StationBindings.class,int.class,int.class,int.class,int.class,boolean.class},
                        get(client,"bindings"),1,64,2,2,true)
                :node.kind.fluid()?ConfigurationRead.Request.nativeFluidWindow("picker","world","episode",player,"picker",0,1,64,2,0,2,node.identity,node.kind.input())
                :ConfigurationRead.Request.nativeSlotWindow("picker","world","episode",player,"picker",0,1,64,2,0,ConfigurationRead.Kind.INVENTORY,2,true);
        NativeConfigurationWindow.Ticket ticket=new NativeConfigurationWindow.Ticket(request,1,1,4,NativeConfigurationWindow.State.CLOSED,"",
                Collections.emptyList(),Collections.emptyMap(),node.kind.fluid()?new org.betterautosteve.inventory.GenericFluidPort.Address("world",0,1,64,2,2):null);
        set(host,"nativeWindowTicket",ticket);set(client,"nativeRequest",request);set(client,"nativeWindow",window);
        SerialNativeSlotPicker picker=new SerialNativeSlotPicker(null,window,null,null,node.kind.input());
        if(get(client,"serialCollectionRoot")!=null){
            picker.editCollection((SerialRoute.Node)get(client,"serialCollectionRoot"));
            Object tank=new Object();set(window,"physicalTank",tank);
            check(picker.bindTank(tank)==SerialNativeSlotPicker.NONE,"左键勾选液格不立即关闭");
        }
        set(client,"nativeSerialPicker",picker);
        set(client,"nativeSerialSelection",node.kind.fluid()?null:Endpoint.inventory("world",0,1,64,2,4,1,2));
        set(client,"nativeFailure","");set(client,"serialPicking",false);
        session.suspendCamera();flow.container();
        call(client,"finishNativeSerialSlot",new Class<?>[]{boolean.class,boolean.class},true,false);
    }
    private static void clickSample(ConfigurationClient client,ConfigurationGraphLayout.Rect rect)throws Exception {
        call(client,"serialSampleMouse",new Class<?>[]{double.class,double.class,int.class,boolean.class,int.class},
                rect.x+1,rect.y+1,0,true,0);
    }
    private static Object call(Object value,String name,Class<?>[] types,Object...args)throws Exception {
        Method method=value.getClass().getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(value,args);
    }
    private static Object get(Object value,String name)throws Exception {Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(value);}
    private static void set(Object value,String name,Object replacement)throws Exception {Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);field.set(value,replacement);}
    private static <T> T allocate(Class<T> type)throws Exception {
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        return type.cast(unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type));
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
}
