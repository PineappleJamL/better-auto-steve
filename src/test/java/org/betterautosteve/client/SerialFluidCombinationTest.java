package org.betterautosteve.client;

import java.util.Arrays;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidTransfer;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.SerialRoute;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.TaskRuntime.FluidCarrierSelection;
import org.betterautosteve.task.WorkbenchTransaction.Stack;

public final class SerialFluidCombinationTest {
    private static void fixedCarrierSplit(){
        SerialFluidCombination.Carrier gt=new SerialFluidCombination.Carrier(6,3,1000,1000,false,true);
        List<SerialFluidCombination.Carrier> units=Collections.singletonList(gt);
        check(SerialFluidCombination.plan(units,2500,36)==null,"固定单元不支持直接投出尾量");
        check(SerialFluidCombination.exchangeTail(units,gt,2500)==500,"三只整件中只换装一只");
        check(SerialFluidCombination.exchangeTail(units,gt,500)==500,"最后一只可以大于当前缺量");
        check(SerialFluidCombination.exchangeTail(units,gt,3500)==0,"换装不能变出缺少的液体");
        SerialFluidCombination.Carrier odd=new SerialFluidCombination.Carrier(3,1,720,720,false,true);
        check(SerialFluidCombination.exchangeTail(Arrays.asList(odd,gt),odd,1450)==450,"按真实规格组合尾量");
        check(SerialFluidCombination.exchangeTail(Arrays.asList(gt,odd),gt,1720)==0,"可精确组合时不换装");
    }

    public static void main(String[] args)throws Exception {
        SerialFluidCombination.Carrier stacked=new SerialFluidCombination.Carrier(0,2,250,250,false,true);
        SerialFluidCombination.Carrier consumed=new SerialFluidCombination.Carrier(1,1,500,500,false,false);
        List<SerialFluidCombination.Use> plan=SerialFluidCombination.plan(Arrays.asList(stacked,consumed),1000,0);
        check(plan!=null&&plan.get(0).total==500&&plan.get(1).total==500,"满包可以先消耗固定载体再拆栈");
        check(!plan.get(0).canStart(0)&&plan.get(1).canStart(0),"零空位只能先执行不需要返还槽的动作");
        check(SerialFluidCombination.plan(Arrays.asList(stacked,consumed),750,0)!=null,"消耗载体腾位后可只取叠栈一件");
        check(SerialFluidCombination.plan(Arrays.asList(stacked),500,0)==null,"缺返还槽时拒绝拆栈");
        SerialFluidCombination.Carrier dynamic=new SerialFluidCombination.Carrier(0,2,1000,1000,true,true);
        SerialFluidCombination.Carrier fixed=new SerialFluidCombination.Carrier(1,1,750,750,false,true);
        plan=SerialFluidCombination.plan(Arrays.asList(dynamic,fixed),1500,1);
        check(plan!=null&&plan.size()==1&&plan.get(0).total==1500&&plan.get(0).firstAmount()==1000&&plan.get(0).tailAmount()==500,
                "叠栈空间允许时优先使用更早载体的可行最大用量");
        chlorineReturn();
        fixedCarrierSplit();
        filledStackSpace();
        drainedCarrierMergeNeedsCompatibleReturn();
        dynamicInputScan();
        inputOrderAndRemainder();
        reuseNewFilledStack();
        scheduleBacktracksBeforeUnstackableResult();
        nextQuantityCandidate();
        acidOutput(3);
        acidOutput(12);
        acidOutput(27);
        missingTailDoesNotPermuteWholeCells();
        crowdedAcidOutput();
        mixedAcidOutput();
        longScheduleDoesNotUseCallStack();
        rejectObviousSpaceDeadEnd();
        System.out.println("SerialFluidCombinationTest: passed");
    }

    private static void chlorineReturn(){
        List<Stack> bag=new ArrayList<>(Collections.nCopies(36,new Stack("occupied",64,64,64)));
        bag.set(0,new Stack("empty",56,64,64));bag.set(1,new Stack("empty",60,64,64));
        bag.set(35,new Stack("chlorine",8,64,64));
        SerialFluidCombination.Carrier source=new SerialFluidCombination.Carrier(35,8,1000,1000,false,true,
                new Stack("empty",1,64,64),true);
        List<SerialFluidCombination.Use> plan=SerialFluidCombination.planInput(Collections.singletonList(source),8000,bag);
        check(plan!=null,"满背包 8 个氯气单元应直接返还到同身份空单元堆");
        List<Stack> after=SerialFluidCombination.afterInput(plan,bag);
        check(after.get(0).count==64&&after.get(1).count==60&&after.get(35).count==0
                &&bag.get(35).count==8,"投料后 124 个空单元，试排未修改原背包");
        bag.set(0,new Stack("empty",64,64,64));
        check(SerialFluidCombination.planInput(Collections.singletonList(source),8000,bag)==null,"余量 4 不足以拆出前 7 件");
    }

    private static void acidOutput(int groups){
        List<Stack> bag=new ArrayList<>();
        List<SerialFluidCombination.Carrier> options=new ArrayList<>();
        for(int i=0;i<36;i++){
            if(i>=groups){bag.add(i<27?new Stack("other"+i,1,64,64):new Stack(null,0,64,64));continue;}
            // 三摞按落盘数量对照。散栈反例混用不同结果身份，不假定当时的真实分布。
            int count=i==0?56:i==1?12:i==2?8:2;
            boolean fixed=groups==3&&i==1;
            bag.add(new Stack("cell:"+i,count,64,64));
            options.add(new SerialFluidCombination.Carrier(i,count,1000,0,!fixed,true,
                    new Stack("acid:"+i,1,64,64)));
        }
        List<SerialFluidCombination.Use> proposed=SerialFluidCombination.planQuantities(options,12000,bag);
        check(proposed.size()==1&&proposed.get(0).total==12000,"整量无需拆为多个未核尾量");
        List<SerialFluidCombination.Use> checked=SerialFluidCombination.plan(options,12000,bag);
        List<SerialFluidCombination.PlannedMove> moves=SerialFluidCombination.schedule(checked,bag);
        check(moves.size()==12&&moves.stream().allMatch(move->move.slot==0&&move.amount==1000),
                "盐酸按原槽优先收取12件，忽略无用的尾量排列");
        List<Stack> after=SerialFluidCombination.afterFill(checked,bag);
        check(after.get(0).count==44&&after.get(27).count==12&&"acid:0".equals(after.get(27).item)
                &&bag.get(0).count==56&&bag.get(27).count==0,"收液守恒且不写原背包");
    }
    private static void missingTailDoesNotPermuteWholeCells(){
        List<Stack> bag=new ArrayList<>();
        List<SerialFluidCombination.Use> uses=new ArrayList<>();
        for(int i=0;i<36;i++){
            bag.add(i<14?new Stack("cell",1,64,64):new Stack(null,0,64,64));
            if(i<14){uses.add(new SerialFluidCombination.Use(new SerialFluidCombination.Carrier(
                    i,1,1000,0,true,true,new Stack("acid",1,64,64)),i==13?500:1000));}
        }
        check(SerialFluidCombination.schedule(uses,bag)==null,"未实测尾量不能通过排程或穷举其它整件顺序");
        SerialFluidCombination.Carrier last=uses.get(13).carrier;
        last.recordTail(500,true);last.recordTailResult(500,new Stack("acid:500",1,64,64));
        check(SerialFluidCombination.schedule(uses,bag).size()==14,"尾量经接口试装后允许收取");
    }
    private static void crowdedAcidOutput(){
        List<Stack> bag=new ArrayList<>();
        List<SerialFluidCombination.Carrier> options=new ArrayList<>();
        for(int i=0;i<36;i++){
            bag.add(new Stack("empty",64,64,64));
            options.add(new SerialFluidCombination.Carrier(i,64,1000,0,true,true,new Stack("acid",1,64,64)));
        }
        check(SerialFluidCombination.plan(options,12000,bag)==null,"满包没有可拆栈的第一步");
        bag.set(35,new Stack("empty",1,64,64));
        options.set(35,new SerialFluidCombination.Carrier(35,1,1000,0,true,true,new Stack("acid",1,64,64)));
        List<SerialFluidCombination.Use> plan=SerialFluidCombination.plan(options,12000,bag);
        List<SerialFluidCombination.PlannedMove> moves=SerialFluidCombination.schedule(plan,bag);
        check(moves.size()==12&&moves.get(0).slot==35&&moves.get(1).slot==0,
                "先原位装满最后一个单件，再用其它堆叠补齐");
    }
    private static void mixedAcidOutput(){
        List<Stack> bag=Arrays.asList(new Stack("cell-A",2,64,64),new Stack("cell-B",2,64,64),new Stack(null,0,64,64));
        SerialFluidCombination.Carrier smaller=new SerialFluidCombination.Carrier(1,2,750,0,false,true,new Stack("acid:750",1,64,64));
        for(boolean partial:new boolean[]{false,true}){
            SerialFluidCombination.Carrier larger=new SerialFluidCombination.Carrier(0,2,1000,0,partial,true,new Stack("acid:1000",1,64,64));
            List<SerialFluidCombination.Carrier> options=Arrays.asList(larger,smaller);
            if(partial){
                check(SerialFluidCombination.planQuantities(options,1500,bag).get(0).tailAmount()==500,"动态容器先试装尾量");
                larger.recordTail(500,false);
                larger.recordTail(750,false);
            }
            List<SerialFluidCombination.Use> plan=SerialFluidCombination.plan(options,1500,bag);
            check(plan.size()==1&&plan.get(0).carrier==smaller&&plan.get(0).total==1500,
                    "优先槽不能凑齐或拒绝尾量时，仍可回溯到两件750 mB");
        }
    }
    private static void dynamicInputScan()throws Exception {
        List<Stack> bag=new ArrayList<>();
        for(int i=0;i<36;i++){bag.add(i<31?new Stack("occupied"+i,1,64,64):new Stack(null,0,64,64));}
        bag.set(25,new Stack("oxygen",52,64,64));bag.set(27,new Stack("oxygen",64,64,64));
        bag.set(28,new Stack("oxygen",22,64,64));bag.set(30,new Stack("empty",6,64,64));
        bag.set(0,new Stack("empty",62,64,64));
        for(int slot:new int[]{1,4,5}){bag.set(slot,new Stack("empty",64,64,64));}
        List<SerialFluidCombination.Use> uses=scanInput(bag,6000,true);
        check(uses!=null&&uses.size()==1&&uses.get(0).total==6000,
                "三组氧气单元与五个空格，动态排液接口必须复用每次注液确认后释放的空间");
        List<Stack> after=SerialFluidCombination.afterInput(uses,bag);
        check(after!=null&&after.get(25).count==46&&after.get(0).count==64&&after.get(30).count==10
                &&after.get(31).count==0&&bag.get(25).count==52,"投液后余量、先前空单元和新空单元逐笔合并，原背包不变");
        check(scanInput(bag,6000,false)==null,"未知返还身份不借用相同外观的空单元");
        for(int slot=32;slot<36;slot++){bag.set(slot,new Stack("occupied"+slot,1,64,64));}
        uses=scanInput(bag,5500,true);
        check(uses!=null&&uses.get(0).tailAmount()==500&&uses.get(0).carrier.tailVerified(500),
                "仅一个周转位时前五个空单元合堆，末件按真实返回的半满单元核验");
        after=SerialFluidCombination.afterInput(uses,bag);
        check(after!=null&&"oxygen-500".equals(after.get(31).item)&&after.get(30).count==9&&after.get(25).count==46,
                "余液占用独立槽，不能按排空结果合堆");
        bag.set(31,new Stack("occupied31",1,64,64));
        check(scanInput(bag,6000,true)!=null,"满包时已核实空载体可直接返还至同身份栈");
        check(scanInput(bag,6000,false)==null,"满包时未知返还物不得借用合堆空间");
        bag.set(0,new Stack("other-empty",64,64,64));bag.set(30,new Stack("other-empty",64,64,64));
        bag.set(28,new Stack("oxygen",1,64,64));
        uses=scanInput(bag,6000,true);
        check(uses!=null&&uses.get(0).carrier.slot==28,"满包先排单件，后续拆栈直接合入已排空的真实容器");
    }

    private static void inputOrderAndRemainder(){
        List<Stack> bag=new ArrayList<>();
        for(int i=0;i<36;i++){bag.add(new Stack("occupied"+i,1,64,64));}
        bag.set(0,new Stack("A",3,64,64));bag.set(1,new Stack("B",3,64,64));
        bag.set(2,new Stack("empty",2,64,64));bag.set(3,new Stack(null,0,64,64));
        SerialFluidCombination.Carrier a=new SerialFluidCombination.Carrier(0,3,1000,1000,false,true,
                new Stack("unstackable",1,1,64),true);
        SerialFluidCombination.Carrier b=new SerialFluidCombination.Carrier(1,3,750,750,false,true,
                new Stack("empty",1,64,64),true);
        List<SerialFluidCombination.Use> uses=SerialFluidCombination.planInput(Arrays.asList(a,b),1750,bag);
        check(uses!=null&&uses.get(0).carrier==a,"先用A后，B能直接返还同身份栈，保持原槽序");
        List<Stack> after=SerialFluidCombination.afterInput(uses,bag);
        check(after.get(2).count==3&&"unstackable".equals(after.get(3).item),"模拟结果吻合可执行的首笔动作");
        SerialFluidCombination.Carrier partial=new SerialFluidCombination.Carrier(0,3,1000,1000,true,false);
        List<SerialFluidCombination.Carrier> carriers=Collections.singletonList(partial);
        uses=SerialFluidCombination.planInputForProbe(carriers,500,bag);
        check(uses!=null&&SerialFluidCombination.afterInput(uses,bag)==null,"尾量尚未探明时不能把试排结果用于后续入口");
        partial.recordTail(500,true);
        check(SerialFluidCombination.planInput(carriers,500,bag)==null,"排空即消耗的载体分量排放也必须核实余液返还");
        partial.recordTailResult(500,new Stack("A-500",1,64,64));
        uses=SerialFluidCombination.planInput(carriers,500,bag);
        check("A-500".equals(SerialFluidCombination.afterInput(uses,bag).get(3).item),"分量排放依据实际余液保留容器");
        bag.set(3,new Stack("occupied",1,64,64));
        check(SerialFluidCombination.planInput(carriers,500,bag)==null,"满包不能假定排空即消耗的载体分量排放后也会消失");
    }

    @SuppressWarnings("unchecked")
    private static List<SerialFluidCombination.Use> scanInput(List<Stack> bag,int amount,boolean known)throws Exception {
        SerialRouteWorldPort.Access access=(SerialRouteWorldPort.Access)Proxy.newProxyInstance(
                SerialFluidCombinationTest.class.getClassLoader(),new Class<?>[]{SerialRouteWorldPort.Access.class},
                (proxy,method,args)->{
                    if("exchange".equals(method.getName())){return null;}
                    if("carrierProbesPerStep".equals(method.getName())){return 1;}
                    if(!"probeCarrier".equals(method.getName())){throw new AssertionError(method.getName());}
                    Stack source=bag.get(((Endpoint)args[1]).slot);
                    if(!"oxygen".equals(source.item)){return null;}
                    int mb=Math.min(1000,(Integer)args[3]);
                    Stack result=known?new Stack(mb==1000?"empty":"oxygen-"+(1000-mb),1,64,64):null;
                    return new FluidCarrierSelection(new Stack("oxygen",1,64,64),mb,1000,true,true,source.count>1,
                            null,result,known&&mb==1000,known);
                });
        GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,25,66,26,0);
        SerialRoute.Node node=new SerialRoute.Node("oxygen",SerialRoute.Kind.FLUID_INPUT,"6:oxygen:null",amount,null,address);
        SerialRoute route=new SerialRoute("world","00000000-0000-0000-0000-000000000001",0,Collections.singletonList(node));
        ExecutionPlan.Node recipe=new ExecutionPlan.Node(0,"recipe","product",1,1,Collections.emptyMap(),
                Collections.emptyMap(),Collections.emptyList(),true);
        SerialRouteWorldPort port=new SerialRouteWorldPort(access,()->0L,route,
                ExecutionPlan.compile("batch",Collections.singletonList(recipe),Collections.singletonList(0)),"episode",null);
        Method method=SerialRouteWorldPort.class.getDeclaredMethod("scanCombination",GenericFluidTransfer.class,
                String.class,long.class,List.class,boolean.class);
        method.setAccessible(true);
        for(int i=0;i<100;i++){
            Object scan=method.invoke(port,null,node.identity,(long)amount,bag,true);
            if(scan==null){continue;}
            Field plan=scan.getClass().getDeclaredField("plan");plan.setAccessible(true);
            return (List<SerialFluidCombination.Use>)plan.get(scan);
        }
        throw new AssertionError("载体扫描未在有界轮次内完成");
    }
    private static void rejectObviousSpaceDeadEnd(){
        List<Stack> bag=new ArrayList<>();List<SerialFluidCombination.Use> uses=new ArrayList<>();
        for(int i=0;i<36;i++){bag.add(new Stack("occupied"+i,64,64,64));}
        for(int i=0;i<20;i++){
            bag.set(i,new Stack("empty"+i,2,64,64));
            uses.add(new SerialFluidCombination.Use(new SerialFluidCombination.Carrier(i,2,1000,1000,false,true,new Stack("full"+i,1,1,64)),1000));
        }
        for(int i=31;i<36;i++){bag.set(i,new Stack(null,0,64,64));}
        long started=System.nanoTime();
        check(SerialFluidCombination.schedule(uses,bag)==null,"20种不可堆结果而只有5空槽直接按最终空间下界拒绝，不枚举动作排列");
        System.out.println("Unstackable dead-end schedule ns="+(System.nanoTime()-started));
    }
    private static void longScheduleDoesNotUseCallStack(){
        List<Stack> bag=new ArrayList<>();List<SerialFluidCombination.Use> uses=new ArrayList<>();
        for(int slot=0;slot<32;slot++){
            bag.add(new Stack("empty"+slot,64,64,64));
            SerialFluidCombination.Carrier carrier=new SerialFluidCombination.Carrier(slot,64,1000,1000,false,true,new Stack("full",1,64,64));
            uses.add(new SerialFluidCombination.Use(carrier,64000));
        }
        for(int slot=32;slot<36;slot++){bag.add(new Stack(null,0,64,64));}
        List<SerialFluidCombination.PlannedMove> moves=SerialFluidCombination.schedule(uses,bag);
        check(moves!=null&&moves.size()==2048,"32来源每槽64件的2048动作使用显式栈调度，不栈溢出");
        check(moves.get(0).slot==0&&moves.get(63).slot==0&&moves.get(64).slot==1,"长批次仍优先稳定槽序并可复用新结果堆");
    }
    private static void nextQuantityCandidate(){
        List<Stack> bag=new ArrayList<>();for(int i=0;i<36;i++){bag.add(new Stack("occupied"+i,64,64,64));}
        bag.set(0,new Stack("empty-A",3,64,64));bag.set(1,new Stack("empty-B",1,64,64));bag.set(2,new Stack(null,0,64,64));
        SerialFluidCombination.Carrier a=new SerialFluidCombination.Carrier(0,3,1000,1000,true,true,new Stack("full-A1000",1,1,64));
        SerialFluidCombination.Carrier b=new SerialFluidCombination.Carrier(1,1,750,750,false,true,new Stack("full-B750",1,64,64));
        List<SerialFluidCombination.Carrier> carriers=Arrays.asList(a,b);
        List<SerialFluidCombination.Use> first=SerialFluidCombination.planQuantities(carriers,1500,bag);
        check(first.size()==1&&first.get(0).total==1500,"首选数量组合优先较早来源");
        List<SerialFluidCombination.Use> next=SerialFluidCombination.planQuantities(carriers,1500,bag,Arrays.asList(first));
        check(next!=null&&next.size()==2&&next.get(0).total==750&&next.get(1).total==750,"合法但不可放的完整数量vector被排除后探索另一尾量，不否定其接口能力");
    }
    private static void scheduleBacktracksBeforeUnstackableResult(){
        List<Stack> bag=new ArrayList<>();for(int i=0;i<36;i++){bag.add(new Stack("occupied"+i,64,64,64));}
        bag.set(0,new Stack("empty-A",2,64,64));bag.set(1,new Stack("empty-B",2,64,64));bag.set(2,new Stack(null,0,64,64));
        SerialFluidCombination.Carrier a=new SerialFluidCombination.Carrier(0,2,1000,1000,false,true,new Stack("full-A",1,1,64));
        SerialFluidCombination.Carrier b=new SerialFluidCombination.Carrier(1,2,750,750,false,true,new Stack("full-B",1,64,64));
        List<SerialFluidCombination.Use> plan=SerialFluidCombination.plan(Arrays.asList(a,b),2500,bag);
        check(plan!=null&&plan.get(0).total==1000&&plan.get(1).total==1500,"数量方案A一件加B两件在单空槽下仍合法");
        List<SerialFluidCombination.PlannedMove> moves=SerialFluidCombination.schedule(plan,bag);
        check(moves!=null&&moves.size()==3&&moves.get(0).slot==1&&moves.get(1).slot==1&&moves.get(2).slot==0,
                "先A会占唯一空槽死锁，回溯为先B两件合堆腾源槽再A");
        check(bag.get(0).count==2&&bag.get(1).count==2&&bag.get(2).count==0,"动作顺序回溯不修改真实背包快照");
    }
    private static void reuseNewFilledStack(){
        List<Stack> bag=new ArrayList<>();for(int i=0;i<36;i++){bag.add(new Stack("occupied"+i,64,64,64));}
        bag.set(0,new Stack("empty",3,64,64));bag.set(1,new Stack(null,0,64,64));
        Stack full=new Stack("water1000",1,64,64);
        SerialFluidCombination.Carrier carrier=new SerialFluidCombination.Carrier(0,3,1000,1000,false,true,full);
        List<SerialFluidCombination.Use> plan=SerialFluidCombination.plan(Arrays.asList(carrier),3000,bag);
        check(plan!=null,"一空位先生成装液堆后复用该堆，可以处理三件空载体");
        List<SerialFluidCombination.PlannedMove> moves=SerialFluidCombination.schedule(plan,bag);
        check(moves!=null&&moves.size()==3&&moves.stream().allMatch(move->move.slot==0&&move.amount==1000),"真实单件调度可完成三次合堆，不凭空借格");
        List<Stack> filled=SerialFluidCombination.afterFill(plan,bag);
        check(filled.get(0).count==0&&filled.get(1).count==3&&bag.get(0).count==3,"预测装液复用真实顺序和同身份合堆，不回写原快照");
        bag.set(0,new Stack("empty",2,64,64));bag.set(1,new Stack("occupied",64,64,64));
        bag.set(5,new Stack("water1000",63,64,64));bag.set(7,new Stack("water500",63,64,64));
        carrier=new SerialFluidCombination.Carrier(0,2,1000,1000,true,true,full);
        carrier.recordTail(500,true);carrier.recordTailResult(500,new Stack("water500",1,64,64));
        plan=SerialFluidCombination.plan(Arrays.asList(carrier),1500,bag);
        check(plan!=null,"满包分别有1000及500结果堆余量时1500尾量组合合法");
        moves=SerialFluidCombination.schedule(plan,bag);
        check(moves!=null&&moves.size()==2&&moves.get(0).amount==1000&&moves.get(1).amount==500,"满包调度真实分配不同液量结果到对应堆");
    }
    private static void filledStackSpace(){
        List<Stack> bag=new ArrayList<>();for(int i=0;i<36;i++){bag.add(new Stack("occupied"+i,64,64,64));}
        bag.set(0,new Stack("empty",2,64,64));bag.set(5,new Stack("water1000:NBT-A",63,64,64));
        Stack filled=new Stack("water1000:NBT-A",1,64,64);
        SerialFluidCombination.Carrier source=new SerialFluidCombination.Carrier(0,2,1000,1000,false,true,filled);
        List<SerialFluidCombination.Use> result=SerialFluidCombination.plan(Arrays.asList(source),1000,bag);
        check(result!=null&&result.get(0).canStart(bag),"满包已有同身份装液堆余量时可拆一件合入");
        check(SerialFluidCombination.plan(Arrays.asList(source),2000,bag)!=null,"整叠最后一件可原位替换，不制造额外槽");
        bag.set(1,new Stack("empty",2,64,64));
        SerialFluidCombination.Carrier second=new SerialFluidCombination.Carrier(1,2,1000,1000,false,true,filled);
        SerialFluidCombination.Carrier different=new SerialFluidCombination.Carrier(1,2,750,750,false,true,new Stack("water750",1,64,64));
        check(SerialFluidCombination.plan(Arrays.asList(source,different),1750,bag)==null,"目标堆的一格不能替代另一个液量结果所需位置");
        bag.set(5,new Stack("water1000:NBT-B",63,64,64));
        check(SerialFluidCombination.plan(Arrays.asList(source),1000,bag)==null,"NBT不同不算合堆容量");
        bag.set(5,new Stack("water500:NBT-A",63,64,64));
        check(SerialFluidCombination.plan(Arrays.asList(source),1000,bag)==null,"不同液量结果身份不算同一堆");
        bag.set(5,new Stack("water1000:NBT-A",64,64,64));
        check(SerialFluidCombination.plan(Arrays.asList(source),1000,bag)==null,"已满目标堆不提供虚拟容量");
        bag.set(5,new Stack("water500:NBT-A",63,64,64));
        SerialFluidCombination.Carrier partial=new SerialFluidCombination.Carrier(0,2,1000,1000,true,true,filled);
        result=SerialFluidCombination.planQuantities(Arrays.asList(partial),500,bag);
        check(result!=null&&!result.get(0).canStart(bag),"未知尾量只形成待核候选，不取得真实执行资格");
        check(SerialFluidCombination.plan(Arrays.asList(partial),500,bag)==null,"未精确取得尾量身份前最终规划拒绝借用其它液量堆");
        partial.recordTailResult(500,new Stack("water500:NBT-A",1,64,64));
        result=SerialFluidCombination.plan(Arrays.asList(partial),500,bag);
        check(result!=null&&result.get(0).canStart(bag),"精确尾量结果可合入真实同液量堆");
        check(bag.get(0).count==2&&bag.get(5).count==63,"规划只读背包，不修改库存");
    }

    private static void drainedCarrierMergeNeedsCompatibleReturn(){
        List<Stack> bag=new ArrayList<>();for(int i=0;i<36;i++){bag.add(new Stack("occupied"+i,64,64,64));}
        bag.set(0,new Stack("filled-container",4,64,64));bag.set(1,new Stack(null,0,64,64));bag.set(2,new Stack(null,0,64,64));
        SerialFluidCombination.Carrier source=new SerialFluidCombination.Carrier(0,4,1000,1000,false,true,
                new Stack("empty-container",1,64,64),true);
        check(SerialFluidCombination.plan(Arrays.asList(source),4000,2)==null,
                "不模拟回执后的合堆时，旧容量下界拒绝四件注液");
        List<SerialFluidCombination.Use> plan=SerialFluidCombination.planInput(Arrays.asList(source),4000,bag);
        check(plan!=null&&plan.get(0).total==4000,"同身份空载体按每件落盘后自动合堆，可在一格临时空间内完成整批注液");
        List<Stack> matchingBag=new ArrayList<>(bag);matchingBag.set(1,new Stack("empty-container",62,64,64));matchingBag.set(2,new Stack(null,0,64,64));
        check(SerialFluidCombination.planInput(Arrays.asList(source),4000,matchingBag)!=null,
                "与已验证空容器完全同身份的现有堆可提供真实合并空间");
        List<Stack> nbtBag=new ArrayList<>();for(int i=0;i<36;i++){nbtBag.add(new Stack("occupied"+i,64,64,64));}
        nbtBag.set(0,new Stack("filled-container",4,64,64));
        nbtBag.set(1,new Stack("empty-container{owner=other}",64,64,64));nbtBag.set(2,new Stack("occupied",64,64,64));
        check(SerialFluidCombination.planInput(Arrays.asList(source),4000,nbtBag)==null,
                "返回容器NBT不同于现存堆时不能借用其堆叠空间");
        nbtBag.set(1,new Stack("empty-container",31,32,64));
        check(SerialFluidCombination.planInput(Arrays.asList(source),4000,nbtBag)==null,
                "返回容器堆叠上限不同于现存堆时不能借用容量");
        SerialFluidCombination.Carrier unstackable=new SerialFluidCombination.Carrier(0,4,1000,1000,false,true,
                new Stack("single-empty",1,1,64),true);
        check(SerialFluidCombination.planInput(Arrays.asList(unstackable),4000,bag)==null,
                "返回物品不可堆叠时不能预估合堆释放槽位");
        List<Stack> limitedBag=new ArrayList<>(bag);
        limitedBag.set(1,new Stack(null,0,64,1));limitedBag.set(2,new Stack(null,0,64,1));
        check(SerialFluidCombination.planInput(Arrays.asList(source),4000,limitedBag)==null,
                "目标槽位上限为一时不能预估堆叠释放槽位");
    }

    private static void check(boolean condition,String message){if(!condition){throw new AssertionError(message);}}
}
