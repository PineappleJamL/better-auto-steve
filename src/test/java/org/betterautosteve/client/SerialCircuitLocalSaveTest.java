package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GtVirtualCircuit;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.CatalystLedger;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipeConfiguration.Capacity;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 第 27 组的装配机电路独立保存。镜片 24515 是测试注入的候选，原书签没有记录完整 NEI 候选列表。 */
public final class SerialCircuitLocalSaveTest {
    private static final String SCOPE="nei-group:00000000-0000-0000-0000-000000000027";
    private static final String LENS="23:gregtech:gt.metaitem.01:24500:null";
    private static final String OTHER="23:gregtech:gt.metaitem.01:24515:null";
    private static final String CIRCUIT="00000000-0000-0000-0000-000000000303";
    private static final SerialRecipeCapacity.Access NO_READS=new SerialRecipeCapacity.Access(){
        @Override public Capacity item(Endpoint slot,String identity){
            throw new AssertionError("仅保存电路不能重验物品 "+identity+" "+slot.toData());
        }
        @Override public Capacity fluid(Address port,String identity,boolean input){
            throw new AssertionError("仅保存电路不能重验流体 "+identity+" "+port.toData());
        }
        @Override public boolean hasItemSample(String identity){
            throw new AssertionError("仅保存电路不能要求物品样本 "+identity);
        }
    };

    private SerialCircuitLocalSaveTest() { }

    @SuppressWarnings("unchecked")
    private static ExecutionPlan injectLens(ExecutionPlan captured){
        Map<String,Object> data=new LinkedHashMap<>(captured.toData());
        List<Map<String,Object>> nodes=new ArrayList<>();
        for(Map<String,Object> node:(List<Map<String,Object>>)data.get("nodes")){
            if(Long.valueOf(19).equals(node.get("id"))){
                node=new LinkedHashMap<>(node);
                node.put("verifiedCatalystAlternatives",Collections.singletonMap(LENS,Arrays.asList(LENS,OTHER)));
            }
            nodes.add(node);
        }
        data.put("nodes",nodes);
        ExecutionPlan plan=ExecutionPlan.fromData(data);
        if(!Arrays.asList(LENS,OTHER).equals(SerialRecipeConfiguration.recipe(plan,19).verifiedCatalystAlternatives.get(LENS))){
            throw new AssertionError("第 19 配方的镜片候选未注入");
        }
        return plan;
    }

    private static SerialRoute addCircuit(ExecutionPlan plan,SerialRoute route){
        List<Node> nodes=new ArrayList<>(route.nodes);
        Endpoint block=Endpoint.block(route.worldKey,route.dimension,13,64,20,GtVirtualCircuit.ADAPTER,1,0,-1);
        nodes.add(new Node(CIRCUIT,SerialRoute.Kind.SET_CIRCUIT,null,3,block,null));
        return SerialRecipeEditor.associate(plan,route.withNodes(nodes),29,Collections.singletonList(CIRCUIT));
    }

    private static SerialRoute certify(ExecutionPlan plan,SerialRoute prior,SerialRoute route)throws Exception {
        SerialRecipeCapacity cursor=SerialRecipeCapacity.forEdit(plan,prior,route,29);
        if(!cursor.sampleRequirements().isEmpty()){
            throw new AssertionError("电路编辑不应索取物品样本 "+cursor.sampleRequirements());
        }
        for(int i=0;i<16;i++){
            SerialRoute saved=cursor.poll(NO_READS);
            if(saved!=null){return saved;}
        }
        throw new AssertionError("电路保存认证未结束");
    }

    private static void checkStart(ExecutionPlan plan,SerialRoute read)throws Exception {
        read.recipes.verify(plan,read);
        plan.requireSerialOutputCompatibility(null,read);
        Map<String,Object> state=new LinkedHashMap<>();
        state.put("hostState","READY");state.put("worldKey",read.worldKey);state.put("episode","test");
        state.put("playerUuid",read.playerUuid);state.put("dimension",read.dimension);
        String reason=TaskControlClient.serialStartReason(read,state,null,plan);
        if(!reason.isEmpty()){throw new AssertionError("保存电路后未通过启动检查 "+reason);}
        Method noMoves=FormalGroup27Test.class.getDeclaredMethod("noMoves");
        noMoves.setAccessible(true);
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        FormalGroup27Test.setTankCapacities(access,read);
        access.fluidTotals=Collections.emptyMap();access.realFluid=true;
        try{
            CatalystLedger ledger=new CatalystLedger(access.file.getParent(),read,plan);
            SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->1L,read,plan,"test",null,
                    Collections.emptyList(),new CatalystRunFile(ledger,Runnable::run),
                    (SerialRouteWorldPort.CatalystOperations)noMoves.invoke(null));
            SerialRouteRun run=SerialRouteRun.withCatalysts(read,port);
            for(int tick=0;tick<256&&run.running()&&run.missing()==null;tick++){run.tick();}
            if(run.missing()==null||access.goalPolls==0||access.transferAttempts!=0||access.fluidWrites!=0){
                throw new AssertionError("空背包只能进入缺料提示，不能搬运 "+run.status());
            }
        }finally{Files.deleteIfExists(access.file.getParent());}
    }

    private static void sameRoute(SerialRoute expected,SerialRoute actual)throws Exception {
        Method encode=SerialRouteStore.class.getDeclaredMethod("encode",SerialRoute.class,String.class);
        encode.setAccessible(true);
        if(actual==null||!encode.invoke(null,expected,"test").equals(encode.invoke(null,actual,"test"))){
            throw new AssertionError("除新增电路外，所有节点、槽位、容量、候选及催化剂绑定都应保持原样");
        }
    }

    private static void onlyCircuitChanged(SerialRoute base,SerialRoute read)throws Exception {
        List<Node> prior=new ArrayList<>(read.nodes);
        Node circuit=prior.stream().filter(node->CIRCUIT.equals(node.id)).findFirst()
                .orElseThrow(()->new AssertionError("新增电路缺失"));
        if(circuit.kind!=SerialRoute.Kind.SET_CIRCUIT||circuit.amount!=3
                ||circuit.item.x!=13||circuit.item.y!=64||circuit.item.z!=20
                ||SerialRecipeEditor.visible(read,29,null).nodes.size()!=4
                ||!CIRCUIT.equals(SerialRecipeEditor.visible(read,29,null).nodes.get(0).id)){
            throw new AssertionError("配方 30 新增电路 3 后，读回应当仍为第 1/4 步");
        }
        prior.remove(circuit);
        sameRoute(base,read.withNodes(prior).withRecipes(read.recipes.withoutNode(CIRCUIT)));
    }

    public static void main(String[] args)throws Exception {
        Constructor<FormalGroup27Test> constructor=FormalGroup27Test.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        FormalGroup27Test fixture=constructor.newInstance();
        Method capture=FormalGroup27Test.class.getDeclaredMethod("capture",ExecutionPlan.Node.class);
        Method bind=FormalGroup27Test.class.getDeclaredMethod("bind",ExecutionPlan.class);
        capture.setAccessible(true);bind.setAccessible(true);
        ExecutionPlan plan=injectLens((ExecutionPlan)capture.invoke(fixture,(Object)null));
        SerialRoute base=(SerialRoute)bind.invoke(fixture,plan);
        if(base==null||base.nodes.size()!=115||base.recipes.groups.size()!=35
                ||base.catalystBindings.stream().noneMatch(b->b.recipeNodeId==19&&b.catalystSlots.containsKey(LENS))){
            throw new AssertionError("第 27 组脱敏绑定缺失");
        }
        SerialRoute edited=addCircuit(plan,base);
        SerialRoute saved=certify(plan,base,edited);
        sameRoute(edited,saved);
        if(!CIRCUIT.equals(saved.recipes.group(29).nodeIds.get(0))){
            throw new AssertionError("新电路必须排在当前配方首位");
        }
        SerialRoute moved=SerialRecipeEditor.move(saved,CIRCUIT,1);
        if(!CIRCUIT.equals(SerialRecipeEditor.visible(moved,29,null).nodes.get(1).id)){
            throw new AssertionError("新增默认顺序不能阻止手动调序");
        }
        SerialRecipeCapacity reorder=SerialRecipeCapacity.forEdit(plan,saved,moved,-1);
        if(!reorder.sampleRequirements().isEmpty()){throw new AssertionError("调序不能触发容量认证");}
        sameRoute(moved,reorder.poll(NO_READS));
        sameRoute(base,SerialRecipeCapacity.forEdit(plan,saved,base,-1).poll(NO_READS));
        Path directory=Files.createTempDirectory(Paths.get("build"),"local-circuit-");
        Path file=SerialRouteStore.write(directory,plan,saved,SCOPE);
        try{
            SerialRoute read=SerialRouteStore.readForSupply(directory,plan,base.worldKey,base.playerUuid,base.dimension,SCOPE);
            sameRoute(edited,read);
            onlyCircuitChanged(base,read);
            checkStart(plan,read);
            SerialRouteStore.write(directory,plan,moved,SCOPE);
            sameRoute(moved,SerialRouteStore.readForSupply(directory,plan,base.worldKey,base.playerUuid,base.dimension,SCOPE));
        }finally{Files.deleteIfExists(file);Files.delete(directory);}
        System.out.println("SerialCircuitLocalSaveTest passed: group 27 / 35 recipes / 116 steps / 0 capacity reads");
    }
}
