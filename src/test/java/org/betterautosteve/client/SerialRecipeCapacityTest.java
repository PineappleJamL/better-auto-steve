package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SerialRecipeCapacityTest {
    private static void collectionCapacity()throws Exception {
        String identity="5:water:null",player="00000000-0000-0000-0000-000000000001";
        SerialRecipeCapacity.CollectionReceipts receipts=new SerialRecipeCapacity.CollectionReceipts();
        java.util.List<GenericFluidPort.Address> ports=new java.util.ArrayList<>();
        for(int x:new int[]{1,85}){
            GenericFluidPort.Address at=new GenericFluidPort.Address("world",0,x,64,2,3);
            ConfigurationRead.Request request=ConfigurationRead.Request.collectionFluid("token","world","episode",player,"plan",
                    0,x,64,2,0,2,Collections.singleton(identity),x==1);
            receipts.remember(request,FluidConfigurationReadTest.directional(at,identity,false,true));
            ports.add(at);
        }
        SerialRoute.Node node=SerialRoute.Node.collection("group",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(true,identity,1)),Collections.emptyList(),ports));
        SerialRoute draft=new SerialRoute("world",player,0,Collections.singletonList(node)).withRecipes(new SerialRecipeConfiguration(
                Collections.singletonList(new SerialRecipeConfiguration.Group(0,"recipe",Collections.singletonList(node.id),Collections.emptyMap()))));
        SerialRecipeCapacity.Access access=new SerialRecipeCapacity.Access(){
            public SerialRecipeConfiguration.Capacity item(Endpoint point,String id){throw new AssertionError();}
            public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address at,String id,boolean input){
                throw new AssertionError("共用收货不应在第二台机器前远读第一台");
            }
            public SerialRecipeConfiguration.Capacity collectionFluid(GenericFluidPort.Address at,String id){
                return receipts.find("plan",at,id);
            }
        };
        SerialRoute verified=certify(new SerialRecipeCapacity(draft,access));
        Map<String,SerialRecipeConfiguration.Capacity> caps=verified.recipes.group(0).capacities;
        for(GenericFluidPort.Address at:ports){
            if(caps.get(SerialRecipeConfiguration.fluidKey(at,identity)).tankCapacity!=2000
                    ||receipts.find("other",at,identity)!=null||receipts.find("plan",at,"5:steam:null")!=null
                    ||receipts.find("plan",new GenericFluidPort.Address("world",0,at.x,64,2,3),identity)!=null
                    ||new SerialRecipeCapacity.CollectionReceipts().find("plan",at,identity)!=null){
                throw new AssertionError("容量只属于本租约、树、方向和本次确认的端口与流体");
            }
        }
        SerialRoute.Node exchanged=SerialCollectionEditor.removePosition(node,true,1);
        exchanged=SerialCollectionEditor.position(exchanged,null,new GenericFluidPort.Address("world",0,85,64,2,3));
        Map<String,SerialRecipeConfiguration.Capacity> retained=SerialRecipeEditor.rebind(verified,0,exchanged,node).recipes.group(0).capacities;
        if(retained.size()!=1||!retained.containsKey(SerialRecipeConfiguration.fluidKey(ports.get(0),identity))){
            throw new AssertionError("只撤销重新绑定位置的容量证明");
        }
        if(SerialRecipeEditor.rebind(verified,0,node,node).recipes.group(0).capacities.size()!=2){
            throw new AssertionError("空选返回不撤销既有端口容量");
        }
    }
    public static void main(String[] args)throws Exception {
        collectionCapacity();
        Endpoint slot=Endpoint.inventory("world",0,1,4,0,3,0,1);
        SerialRoute.Node input=new SerialRoute.Node("input",SerialRoute.Kind.ITEM_INPUT,"iron",2,slot,null);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(input))
                .withRecipes(new SerialRecipeConfiguration(Arrays.asList(new SerialRecipeConfiguration.Group(0,"recipe",Arrays.asList("input"),Collections.emptyMap()))));
        final int[] reads={0};
        SerialRecipeCapacity.Access access=new SerialRecipeCapacity.Access(){
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){
                reads[0]++;return SerialRecipeConfiguration.Capacity.item(16,8);
            }
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address address,String identity,boolean inputDirection){throw new AssertionError();}
        };
        SerialRecipeCapacity cursor=new SerialRecipeCapacity(route,access);
        if(cursor.poll()!=null){throw new AssertionError("每tick只认证一个绑定");}
        SerialRoute verified=cursor.poll();String key=SerialRecipeConfiguration.itemKey(slot,"iron");
        if(verified.recipes.group(0).capacities.get(key).maximum()!=8||reads[0]!=1){throw new AssertionError("保留真实物品和槽限");}
        SerialRecipeCapacity reuse=new SerialRecipeCapacity(verified,access);
        for(int i=0;i<4&&reuse.poll()==null;i++){ }
        if(reads[0]!=1){throw new AssertionError("保存其它配置不能重复核旧位置");}
        Map<String,SerialRecipeConfiguration.Capacity> saved=new LinkedHashMap<>();saved.put(key,SerialRecipeConfiguration.Capacity.item(16,8));
        SerialRecipeCapacity.requireItem(saved.get(key),slot,"iron",8,16);
        try{SerialRecipeCapacity.requireItem(saved.get(key),slot,"iron",4,16);throw new AssertionError("容量改变须停止");}
        catch(IllegalStateException expected){if(!expected.getMessage().contains("槽 0")){throw new AssertionError("应指出具体绑定");}}
        try{SerialRecipeCapacity.requireItem(saved.get(key),slot,"iron",8,64);throw new AssertionError("堆叠规则改变须停止");}
        catch(IllegalStateException expected){ }
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","output",1,1,Collections.singletonMap("iron",2L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.singletonMap("iron",Arrays.asList("iron","charcoal","missing")));
        ExecutionPlan plan=ExecutionPlan.compile("capacity-alt",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRecipeCapacity.Access alternatives=new SerialRecipeCapacity.Access(){
            @Override public boolean hasItemSample(String identity){return "charcoal".equals(identity);}
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){return SerialRecipeConfiguration.Capacity.item(16,8);}
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address address,String identity,boolean inputDirection){throw new AssertionError();}
        };
        SerialRoute kept=certify(new SerialRecipeCapacity(plan,verified,alternatives,-1));
        if(kept.recipes.group(0).capacities.size()!=1){throw new AssertionError("保存其他配置不能扩大旧机器授权");}
        SerialRoute expanded=certify(new SerialRecipeCapacity(plan,verified,alternatives,0));
        ExecutionPlan.Node copy=new ExecutionPlan.Node(1,"recipe","output",1,1,recipe.inputsPerRun,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,recipe.verifiedItemAlternatives);
        ExecutionPlan duplicates=ExecutionPlan.compile("duplicate",Arrays.asList(recipe,copy),Arrays.asList(0,1));
        SerialRecipeConfiguration.SlotCandidates table=new SerialRecipeConfiguration.SlotCandidates(0,"input",true,false,slot,null,
                Collections.singletonList(new SerialRecipeConfiguration.Candidate(false,"iron",2L,"NEI",true)));
        SerialRoute mirrored=SerialRecipeEditor.synchronizeIdenticalRecipes(duplicates,
                route.withRecipes(route.recipes.withSlotCandidates(Collections.singletonList(table))),0);
        if(mirrored.recipes.slotCandidates.size()!=2){throw new AssertionError("新副本缺少独立的逐槽候选映射");}
        SerialRoute.Node circuit=new SerialRoute.Node("mode",SerialRoute.Kind.SET_CIRCUIT,null,3,
                Endpoint.block("world",0,1,4,0,org.betterautosteve.inventory.GtVirtualCircuit.ADAPTER,1,0,-1),null);
        List<SerialRoute.Node> edited=new java.util.ArrayList<>(mirrored.nodes);
        edited.add(circuit);
        SerialRoute withCircuit=SerialRecipeEditor.associate(duplicates,mirrored.withNodes(edited),0,Collections.singletonList("mode"));
        SerialRecipeCapacity circuitSave=SerialRecipeCapacity.forEdit(duplicates,mirrored,withCircuit,0);
        SerialRoute result=circuitSave.poll(access);
        if(!circuitSave.sampleRequirements().isEmpty()||result==null){
            throw new AssertionError("同步新增电路重建副本 ID 不能重验旧输入 "+circuitSave.sampleRequirements());
        }
        result.recipes.verify(duplicates,result);
        if(result.recipes.group(1).nodeIds.size()!=2||result.recipes.slotCandidates.size()!=2){
            throw new AssertionError("新增电路后应保留两个组的槽位候选");
        }
        SerialRecipeCapacity repair=SerialRecipeCapacity.forEdit(duplicates,mirrored,SerialRecipeEditor.rebind(mirrored,0,input),0,input);
        if(!Boolean.TRUE.equals(repair.sampleRequirements().get("iron"))){throw new AssertionError("原位重选应补核原本缺失的容量");}
        SerialRoute repaired=null;
        for(int i=0;i<4&&repaired==null;i++){repaired=repair.poll(alternatives);}
        if(repaired==null||!repaired.recipes.group(0).capacities.containsKey(SerialRecipeConfiguration.alternativeItemKey(slot,"iron","charcoal"))
                ||!repaired.recipes.group(0).capacities.equals(repaired.recipes.group(1).capacities)){
            throw new AssertionError("同步副本应复用源组本次取得的主选与候选凭据，不能重复读取");
        }
        SerialRecipeCapacity unchanged=SerialRecipeCapacity.forEdit(plan,verified,verified,0);
        if(!unchanged.sampleRequirements().isEmpty()||unchanged.poll(access)!=verified){
            throw new AssertionError("未修改绑定时不得补采候选，原配置直接保留");
        }
        SerialRecipeCapacity rebound=SerialRecipeCapacity.forEdit(plan,verified,SerialRecipeEditor.rebind(verified,0,input),0);
        if(!Boolean.TRUE.equals(rebound.sampleRequirements().get("iron"))
                ||!Boolean.FALSE.equals(rebound.sampleRequirements().get("charcoal"))){
            throw new AssertionError("主动重绑同槽仍须核实主选，替代样本可选 "+rebound.sampleRequirements());
        }
        if(rebound.poll(access)!=null||reads[0]!=2){throw new AssertionError("不应跳过明确重绑的槽位容量");}
        if(!expanded.recipes.group(0).capacities.containsKey(SerialRecipeConfiguration.alternativeItemKey(slot,"iron","charcoal"))
                ||expanded.recipes.group(0).capacities.containsKey(SerialRecipeConfiguration.itemKey(slot,"charcoal"))){
            throw new AssertionError("替代认证须记录实际材料及原绑定槽，只在本配方显式保存后启用");
        }
        String warning=SerialRecipeCapacity.unverifiedAlternative(plan,expanded,0);
        if(!warning.contains("#0")||!warning.contains("槽 0")){throw new AssertionError("缺实际样本时指出配方和槽");}
        for(String identity:Arrays.asList("minecraft:diamond","17:minecraft:diamond:32767:null","17:minecraft:diamond:0:compound{}")){
            if(SerialRecipeCapacity.alternativeSample(identity)!=null){
                throw new AssertionError("没有完整原生标签样本时，禁止按通配或省略标签的身份查容量");
            }
        }
        candidateOutputCapacities();
        candidateFluidCapacities();
        recheckSwitchedFluidCapacities();
        splitFluidPortsKeepVerifiedSulfur();
        ExecutionPlan.Node dual=new ExecutionPlan.Node(0,"recipe","output",1,1,recipe.inputsPerRun,
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.singletonMap("mold",1L),1,false,recipe.verifiedItemAlternatives,Collections.emptyMap(),
                Arrays.asList("output","alternate-output"),Collections.singletonMap("mold",Arrays.asList("mold","other-mold")));
        ExecutionPlan combined=ExecutionPlan.compile("combined",Collections.singletonList(dual),Collections.singletonList(0));
        Endpoint mold=slot.inventorySlot(3,1,1),out=slot.inventorySlot(3,2,1);
        SerialRoute withSetup=route.withNodes(Arrays.asList(new SerialRoute.Node("setup",SerialRoute.Kind.BIND_CATALYST,null,0,null,null),
                input,new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"output",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(new SerialRecipeConfiguration.Group(
                        0,"recipe",Arrays.asList("setup","input","out"),Collections.emptyMap(),vector("output",1,"alternate-output",1),Collections.emptyMap()))))
                .withCatalystBindings(Collections.singletonList(org.betterautosteve.task.CatalystRouteBindings.Binding.forSlots(
                        0,"recipe",Collections.singletonMap("mold",mold),"setup")));
        Map<String,SerialRecipeConfiguration.Capacity> measured=certify(new SerialRecipeCapacity(combined,withSetup,alternatives,0)).recipes.group(0).capacities;
        if(!measured.containsKey(SerialRecipeConfiguration.alternativeItemKey(slot,"iron","charcoal"))
                ||!measured.containsKey(SerialRecipeConfiguration.itemKey(out,"alternate-output"))
                ||!measured.containsKey(SerialRecipeConfiguration.itemKey(mold,"other-mold"))){
            throw new AssertionError("同一配方的输入、产物和催化剂须各自认证候选槽位");
        }
        System.out.println("SerialRecipeCapacityTest passed");
    }

    /** 第 27 组第 18 步。电路和物品同端点，氧、水、硫酸各用不同的已配置流体仓。 */
    private static void splitFluidPortsKeepVerifiedSulfur()throws Exception {
        String selected="17:Natura:barleyFood:4:null",sulfur="23:gregtech:gt.metaitem.01:2022:null";
        String oxygen="6:oxygen:null",water="5:water:null",acid="12:sulfuricacid:null";
        Endpoint input=Endpoint.inventory("world",180,24,66,26,5,0,2);
        Endpoint circuit=Endpoint.block("world",180,24,66,26,"gt-virtual-circuit",1,0,-1);
        GenericFluidPort.Address gas=new GenericFluidPort.Address("world",180,25,66,26,0);
        GenericFluidPort.Address liquid=new GenericFluidPort.Address("world",180,25,65,26,0);
        GenericFluidPort.Address output=new GenericFluidPort.Address("world",180,23,66,26,0);
        String key="gt.recipe.largechemicalreactor";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(7,key,acid,8000,1000,Collections.singletonMap(selected,1L),
                Collections.emptyMap(),vector(oxygen,3000,water,1000),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB,
                false,Collections.emptyMap(),1000,false,Collections.singletonMap(selected,Arrays.asList(selected,sulfur)));
        ExecutionPlan plan=ExecutionPlan.compile("sulfur",Collections.singletonList(recipe),Collections.singletonList(7));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(7,key,
                Arrays.asList("circuit","sulfur","oxygen","water","acid"),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",180,Arrays.asList(
                new SerialRoute.Node("circuit",SerialRoute.Kind.SET_CIRCUIT,null,24,circuit,null),
                new SerialRoute.Node("sulfur",SerialRoute.Kind.ITEM_INPUT,selected,8,input,null),
                new SerialRoute.Node("oxygen",SerialRoute.Kind.FLUID_INPUT,oxygen,24000,null,gas),
                new SerialRoute.Node("water",SerialRoute.Kind.FLUID_INPUT,water,8000,null,liquid),
                new SerialRoute.Node("acid",SerialRoute.Kind.FLUID_OUTPUT,acid,8000,null,output)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRecipeCapacity.Access access=new SerialRecipeCapacity.Access(){
            @Override public boolean hasItemSample(String identity){return sulfur.equals(identity);}
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){
                if(point!=input){throw new AssertionError("替代身份不能改变物品槽");}
                return SerialRecipeConfiguration.Capacity.item(64,64);
            }
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address address,String identity,boolean inputDirection){
                return SerialRecipeConfiguration.Capacity.fluid(8000);
            }
        };
        Map<String,Long> stock=Collections.singletonMap(sulfur,256L),fluids=vector(oxygen,24000,water,8000);
        SerialRoute prior=certify(new SerialRecipeCapacity(plan,route,access,-1));
        SerialRecipePlan.Result noCapacity=SerialRecipePlan.calculate(plan,prior,stock,fluids);
        if(noCapacity.missing.size()!=1||noCapacity.missing.get(0).amount!=8){throw new AssertionError("未经同槽容量核对不能使用替代硫磺");}
        SerialRoute verified=certify(new SerialRecipeCapacity(plan,prior,access,7));
        if(!verified.recipes.group(7).capacities.containsKey(SerialRecipeConfiguration.alternativeItemKey(input,selected,sulfur))){
            throw new AssertionError("同槽硫磺候选不能被独立流体仓坐标排除");
        }
        SerialRecipePlan.Result result=SerialRecipePlan.calculate(plan,verified,stock,fluids);
        if(!result.missing.isEmpty()||!Collections.singletonMap(sulfur,8L).equals(result.machineItemBudgets.get(7).get(selected))
                ||!sulfur.equals(result.batches.get(0).nodes.get(1).identity)){
            throw new AssertionError("256 件已核实的 GT 硫磺应覆盖 8 件并进入实际批次");
        }
        SerialRecipePlan.Result partial=SerialRecipePlan.calculate(plan,verified,Collections.singletonMap(sulfur,3L),fluids);
        if(partial.missing.size()!=1||partial.missing.get(0).amount!=5){
            throw new AssertionError("只补入 3 件候选硫磺后应仅缺 5 件");
        }
        ExecutionPlan.Node only=new ExecutionPlan.Node(7,key,acid,8000,1000,Collections.singletonMap(selected,1L),
                Collections.emptyMap(),vector(oxygen,3000,water,1000),Collections.emptyList(),true,ExecutionPlan.OutputKind.FLUID_MB);
        ExecutionPlan strict=ExecutionPlan.compile("single",Collections.singletonList(only),Collections.singletonList(7));
        SerialRecipePlan.Result noChoice=SerialRecipePlan.calculate(strict,verified,stock,fluids);
        if(noChoice.missing.size()!=1||noChoice.missing.get(0).amount!=8){throw new AssertionError("本次树不允许替代时旧容量不能扩大授权");}
    }

    private static void candidateFluidCapacities()throws Exception {
        GenericFluidPort.Address inlet=new GenericFluidPort.Address("world",0,1,4,0,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","output",1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap("water",1000L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),1,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("output"),
                Collections.emptyMap(),Collections.singletonMap("water",Arrays.asList("water","distilled","denied")));
        ExecutionPlan plan=ExecutionPlan.compile("fluid-capacity",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node node=new SerialRoute.Node("in",SerialRoute.Kind.FLUID_INPUT,"water",1000,null,inlet);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"recipe",Collections.singletonList("in"),Collections.emptyMap());
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(node))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRecipeCapacity.Access access=new SerialRecipeCapacity.Access(){
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){throw new AssertionError();}
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address address,String identity,boolean input){
                if(!input||address!=inlet){throw new AssertionError();}
                return "denied".equals(identity)?null:SerialRecipeConfiguration.Capacity.fluid("water".equals(identity)?2000:1000);
            }
        };
        SerialRoute kept=certify(new SerialRecipeCapacity(plan,route,access,-1));
        if(kept.recipes.group(0).capacities.size()!=1){throw new AssertionError("旧配置不得扩大流体授权");}
        SerialRecipeConfiguration.SlotCandidates explicit=new SerialRecipeConfiguration.SlotCandidates(0,"in",true,true,
                null,inlet,Arrays.asList(new SerialRecipeConfiguration.Candidate(true,"water",1000,"NEI",true),
                        new SerialRecipeConfiguration.Candidate(true,"distilled",1000,"NEI",true)));
        SerialRoute withSlots=kept.withRecipes(kept.recipes.withSlotCandidates(Collections.singletonList(explicit)));
        if(!certify(new SerialRecipeCapacity(plan,withSlots,access,0)).recipes.slotCandidates.equals(withSlots.recipes.slotCandidates)){
            throw new AssertionError("认证其它绑定不得丢失原槽位候选及各自份量");
        }
        Map<String,SerialRecipeConfiguration.Capacity> saved=certify(new SerialRecipeCapacity(plan,kept,access,0)).recipes.group(0).capacities;
        SerialRecipeCapacity.Access delayed=new SerialRecipeCapacity.Access(){
            private boolean pending;
            @Override public boolean capacityPending(){return pending;}
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){throw new AssertionError();}
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address point,String identity,boolean input)throws Exception{
                if(!"water".equals(identity)&&!pending){pending=true;return null;}
                pending=false;return access.fluid(point,identity,input);
            }
        };
        if(!certify(new SerialRecipeCapacity(plan,kept,delayed,0)).recipes.group(0).capacities.keySet().equals(saved.keySet())){
            throw new AssertionError("等待候选回执时不能跳到下一种流体");
        }
        if(saved.size()!=2||!saved.containsKey(SerialRecipeConfiguration.alternativeFluidKey(inlet,"water","distilled"))){
            throw new AssertionError("保存时须逐候选实测流体输入，只保留通过方向检查的身份");
        }
    }

    /** 同一台切割机的水与润滑油单份用量不同。旧存档只证明了润滑油的容量。 */
    private static void recheckSwitchedFluidCapacities()throws Exception {
        String oil="9:lubricant:null",water="5:water:null";
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(18,"cut","wafer",16,8,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(oil,84L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT,
                false,Collections.emptyMap(),8,false,Collections.emptyMap(),Collections.emptyMap(),Collections.singletonList("wafer"),
                Collections.emptyMap(),Collections.singletonMap(oil,Arrays.asList(oil,water)),
                Collections.singletonMap(oil,Collections.singletonMap(water,337L)));
        ExecutionPlan plan=ExecutionPlan.compile("saw",Collections.singletonList(recipe),Collections.singletonList(18));
        GenericFluidPort.Address first=new GenericFluidPort.Address("world",180,15,66,27,0);
        GenericFluidPort.Address second=new GenericFluidPort.Address("world",180,16,66,27,0);
        GenericFluidPort.Address otherFace=new GenericFluidPort.Address("world",180,15,66,27,1);
        SerialRoute.Node inlet=new SerialRoute.Node("first",SerialRoute.Kind.FLUID_INPUT,oil,84,null,first);
        SerialRoute.Node repeat=new SerialRoute.Node("repeat",SerialRoute.Kind.FLUID_INPUT,oil,84,null,first);
        SerialRoute.Node extra=new SerialRoute.Node("second",SerialRoute.Kind.FLUID_INPUT,oil,0,null,second);
        Map<String,SerialRecipeConfiguration.Capacity> old=new LinkedHashMap<>();
        old.put(SerialRecipeConfiguration.fluidKey(first,oil),SerialRecipeConfiguration.Capacity.fluid(8000));
        old.put(SerialRecipeConfiguration.fluidKey(second,oil),SerialRecipeConfiguration.Capacity.fluid(2000));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(18,"cut",Arrays.asList("first","repeat","second"),old);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",180,Arrays.asList(inlet,repeat,extra))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        if(!SerialRecipeCapacity.missingFluids(plan,route,Collections.singletonMap(water,336L)).isEmpty()){
            throw new AssertionError("水不足完整一份时不得为替代候选跑站");
        }
        SerialRecipeConfiguration.SlotCandidates fixed=new SerialRecipeConfiguration.SlotCandidates(18,"second",true,true,
                null,second,Collections.singletonList(new SerialRecipeConfiguration.Candidate(true,oil,84,"NEI",true)));
        SerialRoute restricted=route.withRecipes(route.recipes.withSlotCandidates(Collections.singletonList(fixed)));
        if(SerialRecipeCapacity.missingFluids(plan,restricted).size()!=1){
            throw new AssertionError("不能给显式限制为润滑油的入口申请其它流体容量");
        }
        List<SerialRecipeCapacity.FluidCheck> checks=SerialRecipeCapacity.missingFluids(plan,route,Collections.singletonMap(water,337L));
        if(checks.size()!=2||checks.get(0).required||!water.equals(checks.get(0).identity)
                ||!checks.get(0).coversShortfall(plan,Collections.singleton(18),Collections.singleton(oil))
                ||checks.get(0).coversShortfall(plan,Collections.singleton(18),Collections.singleton("unrelated"))){
            throw new AssertionError("只为缺少的润滑油核水，同一端口去重，额外端口仍可用");
        }
        SerialRecipeCapacity.FluidCheck check=checks.get(0);
        if(check.apply(route,observed(first,water,true,false,8000))!=route
                ||check.apply(route,observed(first,water,true,true,0))!=route){
            throw new AssertionError("方向拒绝或无可确认的物理罐时不能扩权");
        }
        for(GenericFluidPort.Observation wrong:Arrays.asList(observed(otherFace,water,true,true,8000),
                observed(first,oil,true,true,8000),observed(first,water,false,true,8000))){
            try{check.apply(route,wrong);throw new AssertionError("错误身份、方向或面不能套用");}
            catch(IllegalStateException expected){ }
        }
        SerialRoute partial=check.apply(route,observed(first,water,true,true,137));
        SerialRoute verified=checks.get(1).apply(partial,observed(second,water,true,true,200));
        String firstKey=SerialRecipeConfiguration.alternativeFluidKey(first,oil,water);
        String secondKey=SerialRecipeConfiguration.alternativeFluidKey(second,oil,water);
        if(verified.recipes.group(18).capacities.get(firstKey).maximum()!=137
                ||verified.recipes.group(18).capacities.get(secondKey).maximum()!=200
                ||!SerialRecipeCapacity.missingFluids(plan,verified).isEmpty()||route.recipes.group(18).capacities.size()!=2){
            throw new AssertionError("旧油容量不能代替实测水容量，两口各自不足一份也要保留，且不改旧档");
        }
        ExecutionPlan.Node selected=new ExecutionPlan.Node(18,"cut","wafer",16,8,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(water,337L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan changed=ExecutionPlan.compile("switched",Collections.singletonList(selected),Collections.singletonList(18));
        SerialRoute switched=route.withNodes(Collections.singletonList(new SerialRoute.Node("first",SerialRoute.Kind.FLUID_INPUT,water,337,null,first)))
                .withRecipes(route.recipes.withGroup(group.withNodes(Collections.singletonList("first"))));
        List<SerialRecipeCapacity.FluidCheck> required=SerialRecipeCapacity.missingFluids(changed,switched,Collections.emptyMap());
        if(required.size()!=1||!required.get(0).required||!required.get(0).apply(switched,observed(first,water,true,true,2560))
                .recipes.group(18).capacities.containsKey(SerialRecipeConfiguration.fluidKey(first,water))){
            throw new AssertionError("滚轮切换后的主选须重新认证实际输入容量");
        }
        SerialRecipeCapacity.Access elsewhere=new SerialRecipeCapacity.Access(){
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){throw new AssertionError();}
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address point,String identity,boolean input){
                throw new AssertionError("编辑其它配方不能远读切换材料后的流体入口");
            }
        };
        Map<String,SerialRecipeConfiguration.Capacity> onlyWater=Collections.singletonMap(
                SerialRecipeConfiguration.fluidKey(first,water),SerialRecipeConfiguration.Capacity.fluid(8000));
        SerialRoute back=route.withNodes(Collections.singletonList(inlet)).withRecipes(route.recipes.withGroup(
                group.withNodes(Collections.singletonList("first")).withCapacities(onlyWater)));
        SerialRoute retained=certify(new SerialRecipeCapacity(plan,back,elsewhere,7));
        if(!retained.recipes.group(18).capacities.equals(onlyWater)
                ||!SerialRecipeCapacity.missingFluids(plan,retained,Collections.emptyMap()).get(0).required){
            throw new AssertionError("编辑其它配方只能保留旧水容量，新主选必须到站核验");
        }
        ExecutionPlan.Node wash=new ExecutionPlan.Node(19,"wash","washed",1,1,Collections.emptyMap(),Collections.emptyMap(),
                Collections.singletonMap(water,100L),Collections.emptyList(),true,ExecutionPlan.OutputKind.ITEM_COUNT);
        ExecutionPlan shared=ExecutionPlan.compile("shared",Arrays.asList(recipe,wash),Arrays.asList(18,19));
        SerialRoute.Node third=new SerialRoute.Node("wash",SerialRoute.Kind.FLUID_INPUT,water,100,null,first);
        SerialRoute reused=route.withNodes(Arrays.asList(inlet,third)).withRecipes(new SerialRecipeConfiguration(Arrays.asList(
                group.withNodes(Collections.singletonList("first")),new SerialRecipeConfiguration.Group(19,"wash",
                        Collections.singletonList("wash"),Collections.emptyMap()))));
        List<SerialRecipeCapacity.FluidCheck> sharedChecks=SerialRecipeCapacity.missingFluids(shared,reused);
        if(sharedChecks.size()!=1||!sharedChecks.get(0).required||!sharedChecks.get(0).coversShortfall(shared,
                Collections.singleton(18),Collections.singleton(oil))){
            throw new AssertionError("同端口同面同身份的主选和备选须共用一次到站核验");
        }
        SerialRoute both=sharedChecks.get(0).apply(reused,observed(first,water,true,true,337));
        if(!SerialRecipeCapacity.missingFluids(shared,both).isEmpty()
                ||SerialRecipeCapacity.missingFluids(shared.selectConfiguredNodes(Collections.singletonList(18)),reused).get(0).required){
            throw new AssertionError("共用核验须分别回填已配节点，未选范围不能触发主选检查");
        }
    }

    private static GenericFluidPort.Observation observed(GenericFluidPort.Address address,String identity,boolean fill,
            boolean allowed,int capacity)throws Exception {
        java.lang.reflect.Constructor<GenericFluidPort.Tank> tank=GenericFluidPort.Tank.class.getDeclaredConstructor(
                String.class,String.class,int.class,int.class);
        tank.setAccessible(true);
        java.lang.reflect.Constructor<GenericFluidPort.Observation> result=GenericFluidPort.Observation.class.getDeclaredConstructor(
                GenericFluidPort.Address.class,List.class,String.class,Boolean.class,Boolean.class);
        result.setAccessible(true);
        return result.newInstance(address,capacity==0?Collections.emptyList():Collections.singletonList(tank.newInstance(null,null,0,capacity)),
                identity,fill,allowed);
    }

    private static void candidateOutputCapacities()throws Exception {
        Endpoint output=Endpoint.inventory("world",0,1,9,0,3,0,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"candidate","candidate-a",4,2,
                Collections.singletonMap("ore",1L),Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true,
                ExecutionPlan.OutputKind.ITEM_COUNT,false,Collections.emptyMap(),2,false,Collections.emptyMap(),Collections.emptyMap(),
                Arrays.asList("candidate-a","candidate-b"));
        ExecutionPlan plan=ExecutionPlan.compile("candidate-capacity",Collections.singletonList(recipe),Collections.singletonList(0));
        SerialRoute.Node node=new SerialRoute.Node("output",SerialRoute.Kind.ITEM_OUTPUT,"candidate-a",2,output,null);
        Map<String,Long> vector=new LinkedHashMap<>();vector.put("candidate-a",2L);vector.put("candidate-b",2L);
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Collections.singletonList("output"),
                Collections.emptyMap(),vector,Collections.emptyMap());
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(node))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        java.util.Set<String> measured=new java.util.HashSet<>();
        SerialRecipeCapacity.Access access=new SerialRecipeCapacity.Access(){
            @Override public SerialRecipeConfiguration.Capacity item(Endpoint point,String identity){
                measured.add(identity);return SerialRecipeConfiguration.Capacity.item(64,64);
            }
            @Override public SerialRecipeConfiguration.Capacity fluid(GenericFluidPort.Address address,String identity,boolean inputDirection){
                throw new AssertionError("candidate item route cannot inspect fluids");
            }
        };
        certify(new SerialRecipeCapacity(plan,route,access,-1));
        if(!measured.equals(new java.util.HashSet<>(Arrays.asList("candidate-a","candidate-b")))){
            throw new AssertionError("candidate output slot capacity must be measured for every exact identity");
        }
        measured.clear();
        SerialRoute.Node collection=SerialRoute.Node.collection("collection",new SerialRoute.CollectionOutput(
                Collections.singletonList(new SerialRoute.Resource(false,"candidate-a",2)),Collections.singletonList(output),
                Collections.emptyList()));
        SerialRoute collectionRoute=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,
                Collections.singletonList(collection)).withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(0,recipe.recipeKey,Collections.singletonList("collection"),
                                Collections.emptyMap(),vector("candidate-a",2L,"candidate-b",2L),Collections.emptyMap()))));
        certify(new SerialRecipeCapacity(plan,collectionRoute,access,-1));
        SerialRoute empty=route.withNodes(Collections.emptyList()).withRecipes(new SerialRecipeConfiguration(Collections.emptyList()));
        for(SerialRoute next:Arrays.asList(route,collectionRoute)){
            SerialRecipeCapacity save=SerialRecipeCapacity.forEdit(plan,empty,next,0);
            if(save.sampleRequirements().size()!=2||save.sampleRequirements().containsValue(false)){
                throw new AssertionError("新增收货端点应请求每个授权输出候选的完整物品样本 "+save.sampleRequirements());
            }
            measured.clear();
            if(save.poll(access)!=null||save.poll(access)!=null||save.poll(access)==null){
                throw new AssertionError("两个输出候选应依次核对并确认");
            }
        }
        if(!measured.equals(new java.util.HashSet<>(Arrays.asList("candidate-a","candidate-b")))){
            throw new AssertionError("candidate collection slot capacity must be measured for every exact identity");
        }
        Map<String,Long> activeOnly=Collections.singletonMap("candidate-a",2L);
        Map<String,Long> captured=NeiPlanAdapter.verifiedMachineOutputVector(activeOnly,recipe.verifiedOutputAlternatives,2);
        if(!captured.equals(vector("candidate-a",2L,"candidate-b",2L))){
            throw new AssertionError("persisted machine output vector must include every verified alternative");
        }
        try{
            Map<String,Long> extra=vector("candidate-a",2L,"candidate-b",2L);extra.put("foreign",1L);
            NeiPlanAdapter.verifiedMachineOutputVector(extra,recipe.verifiedOutputAlternatives,2);
            throw new AssertionError("unverified machine output identity must be rejected");
        }catch(IllegalArgumentException expected){ }
    }

    private static Map<String,Long> vector(String first,long firstCount,String second,long secondCount){
        Map<String,Long> result=new LinkedHashMap<>();result.put(first,firstCount);result.put(second,secondCount);return result;
    }

    private static SerialRoute certify(SerialRecipeCapacity cursor)throws Exception {
        for(int attempt=0;attempt<12;attempt++){SerialRoute saved=cursor.poll();if(saved!=null){return saved;}}
        throw new AssertionError("认证没有结束");
    }
}
