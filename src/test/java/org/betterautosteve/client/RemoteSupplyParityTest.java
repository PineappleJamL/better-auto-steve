package org.betterautosteve.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.ToNumberPolicy;
import com.google.gson.reflect.TypeToken;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.betterautosteve.client.ChainPreflight.Job;
import org.betterautosteve.client.NeiPlanAdapter.RouteSelections;
import org.betterautosteve.inventory.GenericFluidPort.Tank;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteStore;
import org.betterautosteve.task.SupplyLink;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

/** r18 原树及三棵下级树的脱敏快照。只复现文件授权、链接和调度预检，不模拟实际加工。 */
public final class RemoteSupplyParityTest {
    private static final Path SOURCE=Paths.get("src/test/fixtures/r18-supply");
    private static final Gson JSON=new GsonBuilder().setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE).create();
    private static final String WORLD="00000000-0000-0000-0000-000000000901";
    private static final String PLAYER="00000000-0000-0000-0000-000000000902";
    private static final String RUBBER="13:molten.rubber:null";
    private final Map<String,RouteSelections> trees=new LinkedHashMap<>();
    private final Map<String,List<WorkbenchSelection>> benches=new LinkedHashMap<>();
    private final Map<Path,byte[]> originals=new LinkedHashMap<>();
    private final Path stations;

    private static String scope(int id){
        return String.format(java.util.Locale.ROOT,"nei-group:00000000-0000-0000-0000-%012d",id);
    }
    private RemoteSupplyParityTest(Path folder)throws Exception {
        stations=Files.createDirectory(folder.resolve("stations"));
        copy("storage.json","storage-profiles-"+PLAYER+"-180.json");
        for(int id:new int[]{32612,32602,1426,23355}){
            String name=id+".json";
            JsonObject data=JsonParser.parseString(new String(Files.readAllBytes(SOURCE.resolve(name)),StandardCharsets.UTF_8)).getAsJsonObject();
            copy(name,"serial-bookmark-group-v2-"+data.get("scope").getAsString()+".json");
            ExecutionPlan plan=ExecutionPlan.fromData(JSON.fromJson(data.get("plan"),new TypeToken<Map<String,Object>>(){}.getType()));
            List<WorkbenchSelection> crafts=new ArrayList<>();
            List<GenericMachineSelection> machines=new ArrayList<>();
            for(ExecutionPlan.Step step:plan.treeSteps){
                if(step.node.recipeKey.contains("ShapedRecipeHandler")){crafts.add(craft(step.node));}
                else{machines.add(GenericMachineSelection.fromCapturedNode(plan,step.node.id));}
            }
            benches.put(scope(id),crafts);
            trees.put(scope(id),RouteSelections.configurationPlan(plan,crafts,machines));
        }
    }
    private void copy(String name,String file)throws Exception {
        byte[] bytes=Files.readAllBytes(SOURCE.resolve(name));
        originals.put(Files.write(stations.resolve(file),bytes),bytes);
    }

    // 只取原树确认的选材。九格顺序来自原始配方，未捕获的替代材料不参与测试。
    private static WorkbenchSelection craft(ExecutionPlan.Node node)throws Exception {
        int[] slots=node.output.contains(":32612:")?new int[]{27305,152,28880,21305,5142,32602,28880,122,1426}:
                new int[]{1467,1442,23306,1442,23355,1442,23306,1442,1467};
        List<String> grid=new ArrayList<>();
        List<WorkbenchSelection.Material> materials=new ArrayList<>();
        for(String id:node.inputsPerRun.keySet()){
            materials.add(new WorkbenchSelection.Material(id,Collections.singletonList(id),id,Collections.singleton(id),
                    id.contains("gt.metatool.")));
        }
        for(int slot:slots){
            grid.add(node.inputsPerRun.keySet().stream().filter(id->id.endsWith(":"+slot+":null")).findFirst().get());
        }
        return WorkbenchSelection.select(node,grid,materials);
    }

    private Map<SupplyLink,Job> read(Path folder,Job parent,List<SupplyMaterial> rows){
        List<String> groups=new ArrayList<>();
        List<RouteSelections> candidates=new ArrayList<>();
        for(SupplyLink link:parent.route.supplyLinks){
            groups.add(link.treeScope);candidates.add(trees.get(link.treeScope));
        }
        TaskRuntimeHost.SupplyMatches matches=TaskRuntimeHost.readSupplyBatch(folder,candidates,rows,Collections.emptyList(),
                WORLD,"episode",PLAYER,180,new HashSet<>(),groups,Collections.emptyList());
        Map<SupplyLink,Job> result=new LinkedHashMap<>();
        for(TaskRuntimeHost.StoredSupplyRoute hit:matches.routes){
            String group=groups.get(hit.index);
            for(SupplyMaterial row:rows){
                SupplyLink key=SupplyLinkSearch.link(row,hit.target,group);
                if(key!=null){result.put(key,new Job(group,trees.get(group).plan,hit.route,null,hit.stations,hit.target));}
            }
        }
        return result;
    }

    private void exercise(String action)throws Exception {
        String main=scope(32612);
        ExecutionPlan plan=trees.get(main).plan;
        SerialRoute route=SerialRouteStore.readForSupply(stations,plan,WORLD,PLAYER,180,main);
        assert route!=null&&route.nodes.size()==18&&route.catalystBindings.size()==5;
        StationBindings storage=StorageProfileOperation.resolve(stations,plan,WORLD,"episode",PLAYER,180,main,null);
        assert storage!=null;
        Job root=new Job(main,plan,route,null,storage,null);
        RemoteChain chain=new RemoteChain(root,benches.get(main),new RemoteChain.Catalog(){
            public Map<SupplyLink,Job> search(Job parent,List<SupplyMaterial> rows){
                assert read(stations.getParent(),parent,rows).isEmpty():"运行目录不能提供补料授权";
                return read(stations,parent,rows);
            }
            public void cancel(){}
        });
        for(int i=0;!chain.tick();i++){assert i<32;}
        assert chain.jobs().size()==4:"应发现 4 棵树，实际 "+chain.jobs().size();
        assert chain.links().get(main).size()==2&&chain.links().get(scope(32602)).size()==1;
        int recipes=0;
        for(Job job:chain.jobs()){
            recipes+=job.plan.treeSteps.size();
            assert job.route.configurationProblem(job.plan).isEmpty();
            for(SupplyLink link:job.route.supplyLinks){
                Job child=chain.links().get(job.scope).get(link);
                assert child!=null&&child.scope.equals(link.treeScope)&&child.target.recipeKey.equals(link.recipeKey);
                assert SerialRouteStore.sameRoute(child.route,SerialRouteStore.readForSupply(stations,child.plan,WORLD,PLAYER,180,child.scope));
            }
        }
        assert recipes==16;
        if("cancel".equals(action)){preflight(chain,32,action);}
        preflight(chain,1,action);
        if("save".equals(action)){return;}
        for(Map.Entry<Path,byte[]> file:originals.entrySet()){assert Arrays.equals(file.getValue(),Files.readAllBytes(file.getKey()));}
        System.out.println("RemoteSupplyParityTest OK trees=4 recipes=16 links=3");
    }
    private void preflight(RemoteChain chain,int available,String action)throws Exception{
        RemoteSchedule schedule=new RemoteSchedule(chain.jobs(),chain.links(),benches);
        java.util.function.Predicate<org.betterautosteve.network.RemoteProtocol.Query> allowed=
                org.betterautosteve.network.RemoteProtocolTest.readScope(WORLD,180,schedule.stock.scope(WORLD,180,chain.jobs()));
        List<Stack> bag=new ArrayList<>();
        for(Job job:chain.jobs()){
            for(ExecutionPlan.Step step:job.plan.treeSteps){
                for(String mold:step.node.catalysts.keySet()){bag.add(new Stack(mold,1,64,64));}
            }
        }
        for(String id:Arrays.asList("11303","11305","11306","11054")){bag.add(new Stack("23:gregtech:gt.metaitem.01:"+id+":null","11303".equals(id)?available:32,64,64));}
        bag.add(new Stack("20:minecraft:gold_ingot:0:null",4,64,64));
        bag.add(new Stack("23:gregtech:gt.metatool.01:152:null",1,1,64));
        bag.add(new Stack("23:gregtech:gt.metatool.01:122:null",1,1,64));
        bag.add(new Stack("carrier",1,1,64));
        while(bag.size()<36){bag.add(new Stack(null,0,64,64));}
        int stores=0,tanks=0;
        for(int i=0;i<128;i++){
            if(schedule.initialStockReady()){
                RemoteShortageUiTest.verify(stations,chain,schedule,available,action,bag);
                if(available==1){return;}
            }
            RemoteOp op=schedule.next();
            if(op==null){continue;}
            if(op.write()){
                assert stores>0&&tanks==1:"必须读到共享超级缸，且只能算一次";
                assert op.kind==RemoteOp.Kind.INSTALL||op.kind==RemoteOp.Kind.FEED||op.kind==RemoteOp.Kind.FLUID_TAKE;
                return;
            }
            if(op.kind==RemoteOp.Kind.READ){
                assert allowed.test(RemoteProtocolClient.stockRequest(op,WORLD,180,false,schedule.survey(),7,1)):
                        "本轮已配置端口未登记 "+RemoteScheduleStock.where(op);
            }
            Map<Integer,Stack> slots=new LinkedHashMap<>();
            for(int slot:op.readSlots){slots.put(slot,new Stack(null,0,64,64));}
            if(op.item!=null&&op.item.doubleChestAxis!=0){stores++;}
            boolean rubber=op.fluid!=null&&op.x()==5&&op.y()==66&&op.z()==19;
            if(rubber){tanks++;assert (schedule.survey()&org.betterautosteve.network.RemoteProtocol.Query.OPTIONAL_FLUID)!=0;}
            if(op.fluid!=null&&op.x()==19&&op.y()==64&&op.z()==20){assert schedule.survey()==0;}
            schedule.accept(new RemoteOp.Result(op.kind==RemoteOp.Kind.BAG?bag:Collections.emptyList(),slots,
                    rubber?Collections.singletonMap(RUBBER,40464L):Collections.emptyMap(),Collections.emptyMap(),0,null,
                    op.fluid==null?null:Tank.fromIdentity(null,0,16000)));
        }
        throw new AssertionError("完整补料树没有可启动批次");
    }
    public static void main(String[] args)throws Exception {
        Path dir=Files.createTempDirectory(Paths.get("build"),"r18-supply-");
        RemoteSupplyParityTest test=new RemoteSupplyParityTest(dir);
        try{test.exercise("cancel");test.exercise("once");test.exercise("save");}
        finally{
            for(Path file:test.originals.keySet()){Files.deleteIfExists(file);}
            Files.delete(test.stations);
            Files.delete(dir);
        }
    }
}
