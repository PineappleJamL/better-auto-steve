package org.betterautosteve.client;

import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer.Contents;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRecipeConfiguration;
import org.betterautosteve.task.SerialRecipePlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.SerialRouteRun;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ShortageLogTest {
    private static final String TIN="10:molten.tin:null";
    private static int checks;
    private static void check(boolean value,String reason){
        if(!value){throw new AssertionError(reason);}
        checks++;
    }
    public static void main(String[] args)throws Exception{
        GenericFluidPort.Address tank=new GenericFluidPort.Address("world",0,4,4,0,1);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(
                new SerialRoute.Node("tin",SerialRoute.Kind.FLUID_INPUT,TIN,288,null,tank)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(
                        new SerialRecipeConfiguration.Group(7,"recipe",Collections.singletonList("tin"),Collections.emptyMap()))));
        List<String> records=new ArrayList<>();
        ShortageLog log=new ShortageLog(records::add);
        log.context("run-22",1);
        log.record("execution","task-1",route,0,TIN,true,14400,144,21600,14256,false);
        check(records.size()==1,"必须记录真实缺料");
        String line=records.get(0);
        check(line.contains("run=run-22 source=linked ordinal=1 mode=execution task=task-1"),"需要与链接计时日志关联");
        check(line.contains("recipe=7 nodeIndex=0 material=molten.tin unit=mB required=14400 missing=144"),"保留材料和配方");
        check(line.contains("physical=21600 reserved=7344 available=14256"),"区分实物、预留和可用锡量");
        String item="23:gregtech:gt.metaitem.01:32703:compound{secret}";
        log.context("next",0);
        log.record("preflight","task-2",route,-1,item,false,4,2,5,2,true);
        String partial=records.get(1);
        check(partial.contains("source=main ordinal=0 mode=preflight")&&partial.contains("recipe=unknown nodeIndex=-1"),"重置上下文，未知配方不可猜");
        check(partial.contains("material=gregtech:gt.metaitem.01@32703#nbt-")&&partial.contains("unit=item"),"保留物品注册名和损伤值");
        check(partial.contains("coverage=partial")&&!partial.contains("secret"),"局部盘点需明确，隐藏物品标签");
        check(partial.contains("reservedIncludesRestrictions=true"),"中途差额含流体和工具限制，不代表真实链预留");
        log.record("input","task-2",route,0,TIN,true,288,72,-1,-1,false);
        check(records.get(2).contains("physical=unknown reserved=unknown available=unknown"),"投料缺口不能伪造盘点余额");
        String tagged="10:molten.tin:compound{privateData}";
        SerialRouteRun.Missing need=SerialRouteRun.Missing.preflight(tagged,true,144,14400);
        String scope="nei-group:85d14068-0000-0000-0000-000000000001";
        String blocked=ShortageLog.blocked("next",scope,need);
        check(blocked.contains("run=next scope="+scope)&&blocked.contains("material=molten.tin#nbt-")
                &&blocked.contains("required=14400 missing=144")&&!blocked.contains("privateData"),"终止日志保留数量且不泄露流体标签");
        check(!ShortageLog.blocked("next","evil\nsecret",SerialRouteRun.Missing.preflight("secret\nraw",true,1,1))
                .contains("secret"),"不拼接非规范材料和上下文");
        ShortageLog unavailable=new ShortageLog(value->{throw new IllegalStateException("日志不可用");});
        unavailable.context("run",0);
        unavailable.record("execution","task",route,0,TIN,true,288,72,216,216,false);
        parallel(route);
        finalShortages();
        wholeCarrier(tank);
        System.out.println("ShortageLogTest passed "+checks);
    }

    private static void finalShortages(){
        List<String> records=new ArrayList<>();
        SupplyMaterial tin=new SupplyMaterial(TIN,true,0,2016,Collections.emptyMap(),false,2592,false);
        ChainPreflight.Need need=new ChainPreflight.Need(SerialRouteRun.Missing.preflight(TIN,true,2016,2592),
                tin,new ShortageLog.Stock(6,5184,5184,576,576,false));
        ChainReport report=new ChainReport(Collections.singletonList(tin),Collections.emptyList(),Collections.emptyList());
        ShortageLog.report("run-22",report,Collections.singletonList(need),records::add);
        check(records.size()==1&&records.get(0).contains("material=molten.tin unit=mB required=2592 missing=2016")
                &&records.get(0).contains("ordinal=6")&&records.get(0).contains("physical=5184 reserved=4608 available=576")
                &&records.get(0).contains(" name="),"最终报告记录真实链预留、数量、名称与来源 "+records);
        records.clear();
        ChainPreflight.Need other=new ChainPreflight.Need(need.missing,tin,new ShortageLog.Stock(8,5472,5184,576,432,true));
        ShortageLog.report("run-22",new ChainReport(Arrays.asList(tin,tin),Collections.emptyList(),Collections.emptyList()),
                Arrays.asList(need,other),records::add);
        check(records.size()==3&&records.get(0).contains("missing=4032 sources=2")
                &&records.get(0).contains("physical=unknown")&&records.get(2).contains("coverage=partial")
                &&records.get(2).contains("physical=5472 reserved=4608 available=432 inPlace=288 restricted=144"),
                "同料多源只汇总净缺口，原位和整件限制不能混入链预留 "+records);
        check(new ShortageLog.Stock(6,0,0,0,0,true).fields().contains("coverage=partial physical=unknown"),
                "不完整盘点中未见实物，不能断言库存为零");
        ShortageLog.report("run-22",report,Collections.singletonList(need),line->{throw new IllegalStateException("日志失败");});
    }

    private static void parallel(SerialRoute route){
        List<String> lines=new ArrayList<>();
        SerialRouteTiming parent=new SerialRouteTiming(()->0L,lines::add);
        SerialRouteTiming child=new SerialRouteTiming(()->0L,lines::add);
        ShortageLog log=new ShortageLog(lines::add);
        for(int owner:new int[]{0,3}){
            parent.context("parallel",owner);
            for(boolean borrowed:new boolean[]{true,false}){
                lines.clear();
                child.context("parallel",1001,parent,borrowed);
                log.context("parallel",child.source());
                log.record("execution","task",route,0,TIN,true,288,72,216,216,false);
                child.inventory(false);child.finish("BLOCKED");
                String source=borrowed&&owner==0?"main":"linked";
                String branch=borrowed?"same_tree":"linked";
                check(lines.size()==2&&lines.stream().allMatch(line->line.contains("source="+source+" ordinal=1001")
                        &&line.contains("parallel="+branch+" ownerOrdinal="+owner)),"副批来源和主端口序号必须一致 "+lines);
            }
        }
        child.context("normal",0);
        child.inventory(false);child.finish("COMPLETED");
        check(!lines.get(2).contains("ownerOrdinal="),"后续非并行上下文不继承副批来源");
    }

    /** 同一个单元优先作为整件投料，里面的锡仍是实物，但不能再次供液。 */
    private static void wholeCarrier(GenericFluidPort.Address tank)throws Exception{
        SerialRouteWorldPortTest.FakeAccess access=new SerialRouteWorldPortTest.FakeAccess();
        access.realFluid=true;access.autoProduce=false;access.fluidTotals=Collections.emptyMap();
        access.knownCarrierContents.put("filled",new Contents(TIN,216,true));
        access.bag.set(2,new Stack("filled",1,64,64));
        Endpoint slot=Endpoint.inventory("world",0,4,4,0,2,0,1);
        Endpoint out=slot.inventorySlot(2,1,1);
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"root","product",1,1,Collections.singletonMap("filled",1L),
                Collections.emptyMap(),Collections.singletonMap(TIN,144L),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("whole",Collections.singletonList(recipe),Collections.singletonList(0));
        Map<String,SerialRecipeConfiguration.Capacity> limits=new LinkedHashMap<>();
        limits.put(SerialRecipeConfiguration.itemKey(slot,"filled"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.itemKey(out,"product"),SerialRecipeConfiguration.Capacity.item(64,64));
        limits.put(SerialRecipeConfiguration.fluidKey(tank,TIN),SerialRecipeConfiguration.Capacity.fluid(4000));
        SerialRecipeConfiguration.Group group=new SerialRecipeConfiguration.Group(0,"root",Arrays.asList("in","fluid","out"),limits);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Arrays.asList(
                new SerialRoute.Node("in",SerialRoute.Kind.ITEM_INPUT,"filled",1,slot,null),
                new SerialRoute.Node("fluid",SerialRoute.Kind.FLUID_INPUT,TIN,144,null,tank),
                new SerialRoute.Node("out",SerialRoute.Kind.ITEM_OUTPUT,"product",1,out,null)))
                .withRecipes(new SerialRecipeConfiguration(Collections.singletonList(group)));
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        for(int i=0;i<100&&port.goalMet()==null;i++){access.sequence++;}
        SerialRouteRun.Missing need=port.preflightMissing();
        check(need!=null&&need.identity.equals(TIN)&&need.amount==144,"整件占用后不能重复供液");
        check(port.monitor.snapshot().rows.stream().anyMatch(row->TIN.equals(row.identity)&&row.stock==216&&row.missing==144),
                "扣减可用量不能改写实物读数");
        SerialRouteWorldPort linked=new SerialRouteWorldPort(access,()->access.sequence,route,plan,"episode",null);
        ChainStock stock=new ChainStock();
        SerialRecipePlan.Result result=null;
        for(int i=0;i<100&&result==null;i++){
            access.sequence++;result=linked.pollPreflight(stock,Collections.emptyMap());
        }
        check(result!=null,"预检必须在预算内完成");
        ChainPreflight.Job job=new ChainPreflight.Job("root",plan,route,null,null,null);
        ChainPreflight.Scan scan=ChainPreflight.Scan.read(job,linked,result);
        check(scan.needs.size()==1&&scan.needs.get(0).stock!=null&&scan.needs.get(0).stock.fields()
                .contains("physical=216 reserved=0 available=0 inPlace=0 restricted=216"),
                "预检整件占用只属于本步骤限制，不能冒充上级预留");
    }
}
