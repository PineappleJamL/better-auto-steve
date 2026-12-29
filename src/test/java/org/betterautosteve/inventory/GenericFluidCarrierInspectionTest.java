package org.betterautosteve.inventory;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.UUID;

/** 注册表协议只操作隔离副本；仓储或本人载体槽与完整背包必须仍是同一现场。 */
public final class GenericFluidCarrierInspectionTest {
    private static final String FLUID="5:water:null";
    private static int checks;
    private GenericFluidCarrierInspectionTest() {}
    public static void main(String[] args)throws Exception {
        // 运行期RED保持测试可编译：先证明生产入口尚缺，再补同一方法。
        try {GenericFluidTransfer.class.getMethod("inspectCarrier",Endpoint.class,String.class,int.class);}
        catch(NoSuchMethodException absent){throw new AssertionError("缺少真实共享仓储载体检查入口",absent);}
        Fixture f=new Fixture();Stack carrier=f.inspect(FLUID,1000);
        check("empty{owner=7}".equals(carrier.item)&&carrier.count==1,"单件身份完整，不把仓储栈总量当作载体数量");
        check(f.source.slots[0].count==4&&f.player.inventory.mainInventory[8].count==1,"检查不消耗源栈或私人书");
        check(f.fillCalls==1&&f.drainCalls==1&&f.tankCalls==0&&f.writes==0,"只调用注册表派生，不触实际罐体或库存写入");
        Fixture copyGetter=new Fixture();copyGetter.copyGetter=true;
        Stack copied=copyGetter.inspect(FLUID,1000);
        check("empty{owner=7}".equals(copied.item)&&copyGetter.source.slots[0].count==4,"稳定copy型仓储getter不因对象引用不同被拒绝");
        Fixture changedCopy=new Fixture();changedCopy.copyGetter=true;changedCopy.bad=6;
        reject(()->changedCopy.inspect(FLUID,1000),"copy型getter仍必须拒绝源库存完整身份晚变");
        Fixture changedCopyCount=new Fixture();changedCopyCount.copyGetter=true;changedCopyCount.bad=9;
        reject(()->changedCopyCount.inspect(FLUID,1000),"copy型getter仍必须拒绝源库存数量晚变");
        Fixture lateCopyCount=new Fixture();lateCopyCount.copyGetter=true;lateCopyCount.bad=13;
        reject(()->lateCopyCount.inspect(FLUID,1000),"copy型getter最后scope改变源数量也必须拒绝");
        for(int bad=1;bad<=13;bad++){
            Fixture broken=new Fixture();broken.bad=bad;
            reject(()->broken.inspect(FLUID,1000),"非法注册pair或最后回调变化必须拒绝："+bad);
            check(broken.writes==0&&broken.tankCalls==0,"拒绝也不写库存或罐体："+bad);
        }
        f=new Fixture();final Fixture noncanonical=f;
        reject(()->noncanonical.inspect("5:water:compound{1:x=i1;}",1000),"非null流体NBT不借显示null证明资格");
        reject(()->noncanonical.inspect("05:water:null",1000),"长度前缀必须规范");
        reject(()->noncanonical.inspect(FLUID,999),"整份容器量不等于请求不得接受");
        reject(()->noncanonical.inspect(FLUID,0),"零量不执行注册表调用");
        Fixture hidden=new Fixture();hidden.hidden=true;
        reject(()->hidden.inspect(FLUID,1000),"未对当前侧面公开的物理槽不可作为载体来源");
        Fixture privateBag=new Fixture();privateBag.endpoint=Endpoint.player("world",0,privateBag.player.entityUniqueID.toString(),"player-main",1,8);
        reject(()->privateBag.inspect(FLUID,1000),"背包普通书不能凭注册结果冒充原身份空载体");
        Fixture capacity=new Fixture();
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection selected=capacity.inspectAmount(FLUID,2000);
        check(selected!=null&&selected.amountMb==1000&&selected.empty.count==1,"正规容量将大需求拆成注册整件量，不能硬编码总需求");
        check(capacity.source.slots[0].count==4&&capacity.writes==0&&capacity.tankCalls==0,"容量发现不写库存或罐体");
        check(capacity.inspectAmount(FLUID,999)==null,"剩余不足正规整件容量不能截断填充");
        Fixture ordinary=new Fixture();ordinary.bad=1;check(ordinary.inspectAmount(FLUID,2000)==null,"普通非容器返回不适用，允许继续有界选槽");
        Fixture lateCapacity=new Fixture();lateCapacity.bad=14;
        reject(()->lateCapacity.inspectAmount(FLUID,2000),"容量查询改变源库存不能被后续重读吞掉");
        Fixture offhand=new Fixture();
        offhand.player.inventory.mainInventory=java.util.Arrays.copyOf(offhand.player.inventory.mainInventory,37);
        Raw excluded=new Raw("private-offhand",1);offhand.player.inventory.mainInventory[36]=excluded;
        check(offhand.inspectAmount(FLUID,1000).amountMb==1000,"已认证37项原数组可发现36主背包载体");
        check(offhand.player.inventory.mainInventory[36]==excluded&&offhand.writes==0,"载体资格检查不触副手");
        offhand.bad=8;
        reject(()->offhand.inspectAmount(FLUID,1000),"37项原数组在注册回调后替换仍拒绝");
        Fixture unsupported=new Fixture();
        unsupported.player.inventory.mainInventory=java.util.Arrays.copyOf(unsupported.player.inventory.mainInventory,38);
        reject(()->unsupported.inspectAmount(FLUID,1000),"载体资格不接受未知38项原数组");
        Fixture lateMain=new Fixture();
        lateMain.player.inventory.mainInventory=java.util.Arrays.copyOf(lateMain.player.inventory.mainInventory,37);lateMain.bad=15;
        reject(()->lateMain.inspectAmount(FLUID,1000),"37项布局注册回调替换主槽35仍拒绝");
        backpackCarriers();
        filledBackpackCarriers();
        combinationMetadata();
        fixedInterfaceCarrier();
        fillDiscovery();
        refillDiscovery();
        reusesCarrierSearch();
        observesBackpackFluid();
        System.out.println("GenericFluidCarrierInspectionTest: "+checks+" checks");
    }
    private static void refillDiscovery()throws Exception {
        Fixture stored=new Fixture();stored.filledMode=true;stored.flexible=true;stored.probeAmount=1000;
        stored.initial=400;stored.source.slots[0]=new Raw("partial{owner=7}",1);
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection refill=stored.inspectAmount(FLUID,1000);
        check(refill!=null&&refill.initialMb==400&&refill.amountMb==600&&stored.writes==0,
                "仓库同液余量只能续装空余的600mB，检查不写仓储");
        stored.initial=1000;check(stored.inspectAmount(FLUID,1000)==null,"仓储满件不借");
        stored.initial=400;stored.bad=11;check(stored.inspectAmount(FLUID,1000)==null,"仓储异种不借");
        stored.bad=7;reject(()->stored.inspectAmount(FLUID,1000),"仓储续装探测时改包必须拒绝");
        Fixture tagged=new Fixture();tagged.filledMode=true;tagged.flexible=true;tagged.probeAmount=1000;
        tagged.initial=400;tagged.source.slots[0]=new Raw("partial{owner=7}",1);
        String clean="5:water:compound{1:x=i1;}";
        tagged.sample=clean;tagged.storedIdentity=clean;
        check(tagged.inspectAmount(clean,1000).amountMb==600&&tagged.writes==0,"同标签水仅按真实样本试装余量");
        tagged.storedIdentity="5:water:compound{1:x=i2;}";
        check(tagged.inspectAmount(clean,1000)==null,"同名水的标签不同不得续装");
        tagged.sample=null;reject(()->tagged.inspectAmount(clean,1000),"缺少真实液体样本不得按名称重建标签");
        tagged.sample=FLUID;reject(()->tagged.inspectAmount(clean,1000),"错误的液体样本不能签发试装许可");
        Fixture f=new Fixture();f.useFilledBackpack();f.flexible=true;f.probeAmount=1000;
        for(int initial=50;initial<1000;initial+=50){
            f.player.inventory.mainInventory[0]=new Raw("partial{owner=7}",1);
            f.initial=initial;
            org.betterautosteve.task.TaskRuntime.FluidCarrierSelection selected=f.inspectAmount(FLUID,50);
            check(selected!=null&&selected.amountMb==50&&selected.initialMb==initial&&f.lastProbeAmount==initial+50,
                    "连续续装只计算本次增加的50mB，原量 "+initial);
        }
        check(f.inspectAmount(FLUID,300).amountMb==50,"只探测剩余容量");
        f.initial=1000;check(f.inspectAmount(FLUID,50)==null,"满容器跳过");
        f.initial=50;f.bad=11;check(f.inspectAmount(FLUID,50)==null,"异种流体跳过");
        f.bad=0;f.probeAmount=25;int calls=f.fillCalls;
        check(f.inspectAmount(FLUID,50).amountMb==25&&f.fillCalls==calls+2,"少接收按增量重新精确验证");
        f.bad=7;reject(()->f.inspectAmount(FLUID,50),"检查余液时改包必须拒绝");
    }
    private static void fillDiscovery()throws Exception {
        Fixture refused=new Fixture();refused.useBackpack();refused.flexible=true;refused.probeReject=true;
        check(refused.inspectAmount(FLUID,1000)==null&&refused.writes==0&&refused.player.inventory.mainInventory[0].count==1,
                "正规空件拒绝当前流体时允许继续选下一候选且零写");
        Fixture limited=new Fixture();limited.useBackpack();limited.flexible=true;limited.probeAmount=250;
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection selected=limited.inspectAmount(FLUID,1000);
        check(selected!=null&&selected.amountMb==250&&selected.partial&&limited.fillCalls==2,
                "少接收只在实际量再次精确试装后成为候选");
        Fixture secondRefusal=new Fixture();secondRefusal.useBackpack();secondRefusal.flexible=true;secondRefusal.probeAmount=250;secondRefusal.reprobeReject=true;
        check(secondRefusal.inspectAmount(FLUID,1000)==null&&secondRefusal.fillCalls==2,
                "第一次少接收但实际量重试拒绝时跳过，不派发未经精确验证的动作");
        Fixture lateRefusal=new Fixture();lateRefusal.useBackpack();lateRefusal.flexible=true;lateRefusal.probeReject=true;lateRefusal.bad=7;
        reject(()->lateRefusal.inspectAmount(FLUID,1000),"零接收仍须拒绝回调改变真实背包");
        Fixture wrong=new Fixture();wrong.useBackpack();wrong.flexible=true;wrong.probeAmount=250;wrong.bad=11;
        reject(()->wrong.inspectAmount(FLUID,1000),"少接收改变完整流体身份仍异常");
    }
    private static void fixedInterfaceCarrier()throws Exception {
        Fixture cell=new Fixture();cell.useFilledBackpack();cell.flexible=true;cell.fixed=true;
        check(cell.inspectFilled(FLUID,500)==null&&cell.drainCalls==1&&cell.writes==0,
                "固定单元正常拒绝尾量时跳过该件，不能误报守恒异常或真实扣液");
        check(!cell.inspectFilled(FLUID,2500).partial,"实现动态接口的固定满单元只能整排");
        cell.step=250;
        check(cell.inspectFilled(FLUID,500).amountMb==500&&cell.inspectFilled(FLUID,201)==null,
                "按步长排液的接口用真实尾量核验");
        cell.bad=21;
        reject(()->cell.inspectFilled(FLUID,201),"试排拒绝后仍须核背包稳定性");
        Fixture shell=new Fixture();shell.useBackpack();shell.flexible=true;shell.fixed=true;
        check(!shell.inspectAmount(FLUID,2500).partial,"实现动态接口的固定空单元只能整装");
    }
    private static void combinationMetadata()throws Exception {
        Fixture fixed=new Fixture();fixed.useFilledBackpack();
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection full=fixed.inspectFilled(FLUID,Integer.MAX_VALUE);
        check(!full.partial&&full.returnsContainer&&!full.requiresEmptySlot&&full.amountMb==1000,"固定满桶提供不可拆和原槽返还信息");
        check(full.returnedCarrierKnown&&full.returnedCarrierEmpty&&"empty{owner=7}".equals(full.returnedCarrier.item)
                &&full.returnedCarrier.stackLimit==64,"只读排液探针携带真实空容器身份与堆叠上限");
        Fixture flexible=new Fixture();flexible.useFilledBackpack();flexible.flexible=true;
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection part=flexible.inspectFilled(FLUID,200);
        check(part.partial&&part.returnsContainer&&!part.requiresEmptySlot&&part.containedAmountMb==1000,"动态部分排液明确能力及单件真实余量");
        check(part.returnedCarrierKnown&&!part.returnedCarrierEmpty&&"residual{owner=7}".equals(part.returnedCarrier.item),
                "部分排液保留未清空余液容器身份，不能将其标作可合堆空载体");
        check(flexible.inspectFilled(FLUID,Integer.MAX_VALUE).partial,"最大值探测不丢失动态载体部分能力");
        fixed.player.inventory.mainInventory[0].count=2;
        check(fixed.inspectFilled(FLUID,Integer.MAX_VALUE).requiresEmptySlot,"堆叠固定满桶返还需要另一个背包槽");
        Fixture empty=new Fixture();empty.useBackpack();empty.player.inventory.mainInventory[0].count=2;
        check(empty.inspectAmount(FLUID,Integer.MAX_VALUE).requiresEmptySlot&&!empty.inspectAmount(FLUID,Integer.MAX_VALUE).partial,"固定空容器装液也声明拆栈返还空间");
        for(int slot=1;slot<36;slot++){
            fixed.player.inventory.mainInventory[slot]=new Raw("other-"+slot,1);
            empty.player.inventory.mainInventory[slot]=new Raw("other-"+slot,1);
        }
        check(fixed.inspectFilled(FLUID,Integer.MAX_VALUE)==null,"满包堆叠固定输入容器无返还位时不作为可行候选");
        check(empty.inspectAmount(FLUID,Integer.MAX_VALUE)==null,"满包堆叠固定输出容器无拆栈位时不作为可行候选");
        empty.player.inventory.mainInventory[5]=new Raw("filled{owner=7}",63);
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection merged=empty.inspectAmount(FLUID,Integer.MAX_VALUE);
        check(merged!=null&&merged.filledAfter!=null&&"filled{owner=7}".equals(merged.filledAfter.item),
                "满包有同身份满载余位时输出候选保留真实装液结果");
        empty.player.inventory.mainInventory[5]=new Raw("filled{owner=8}",63);
        check(empty.inspectAmount(FLUID,Integer.MAX_VALUE)==null,"满包不同NBT身份余位不能假作合堆空间");
        Fixture consumed=new Fixture();consumed.useFilledBackpack();consumed.flexible=true;consumed.consumed=true;
        consumed.player.inventory.mainInventory[0].count=2;
        for(int slot=1;slot<36;slot++){consumed.player.inventory.mainInventory[slot]=new Raw("other-"+slot,1);}
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection gone=consumed.inspectFilled(FLUID,Integer.MAX_VALUE);
        check(!gone.returnsContainer&&!gone.requiresEmptySlot,"真实消耗型没有返还容器则不要求额外槽");
    }
    private static void backpackCarriers()throws Exception {
        Fixture own=new Fixture();own.useBackpack();
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection selected=own.inspectAmount(FLUID,2000);
        check(selected!=null&&selected.amountMb==1000&&"empty{owner=7}".equals(selected.empty.item),"本人主背包单件可发现正规整件容量");
        check(own.player.inventory.mainInventory[0].count==1&&own.source.slots[0].count==4&&own.writes==0,"背包检查只派生副本，不借取仓储或改变玩家物品");
        check(own.inspectAmount(FLUID,999)==null,"背包剩余量不足整件容量不伪造部分桶");
        check("empty{owner=7}".equals(own.inspect(FLUID,1000).item),"背包精确整件资格复用同一完整身份契约");
        Fixture stacked=new Fixture();stacked.useBackpack();stacked.player.inventory.mainInventory[0].count=2;
        check(stacked.inspectAmount(FLUID,1000).amountMb==1000&&stacked.player.inventory.mainInventory[0].count==2,
                "堆叠空容器只检查隔离单件容量，实际源栈数量不变");
        Fixture foreign=new Fixture();foreign.useBackpack();foreign.endpoint=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000002","player-main",1,0);
        reject(()->foreign.inspectAmount(FLUID,1000),"其它玩家槽不能借本玩家背包帧获得资格");
        Fixture dimension=new Fixture();dimension.useBackpack();dimension.endpoint=Endpoint.player("world",1,dimension.player.entityUniqueID.toString(),"player-main",1,0);
        reject(()->dimension.inspectAmount(FLUID,1000),"背包来源必须匹配玩家真实维度");
        Fixture adapter=new Fixture();adapter.useBackpack();adapter.endpoint=Endpoint.player("world",0,adapter.player.entityUniqueID.toString(),"other",1,0);
        reject(()->adapter.inspectAmount(FLUID,1000),"其它适配器不能假作主背包");
        Fixture offhand=new Fixture();offhand.useBackpack();offhand.endpoint=Endpoint.player("world",0,offhand.player.entityUniqueID.toString(),"player-main",1,36);
        reject(()->offhand.inspectAmount(FLUID,1000),"副手不属于36槽载体授权");
        for(int mutation:new int[]{7,8,15,16,17}){
            Fixture changed=new Fixture();changed.useBackpack();changed.bad=mutation;
            reject(()->changed.inspectAmount(FLUID,1000),"背包原数组、其它槽或源栈最后变化必须拒绝："+mutation);
        }
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static void filledBackpackCarriers()throws Exception {
        Fixture own=new Fixture();own.useFilledBackpack();
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection selected=own.inspectFilled(FLUID,2000);
        check(selected!=null&&selected.amountMb==1000&&"filled{owner=7}".equals(selected.empty.item),"满载材料保留完整原身份并发现整件mB");
        check(own.player.inventory.mainInventory[0].count==1&&own.writes==0&&own.tankCalls==0,"满载资格检查不写玩家库存或机器");
        check(own.inspectFilled(FLUID,999)==null,"满载材料不能裁成少于整件的量");
        Fixture flexible=new Fixture();flexible.useFilledBackpack();flexible.flexible=true;
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection partial=flexible.inspectFilled(FLUID,200);
        check(partial.amountMb==200&&partial.containedAmountMb==1000,"可部分排液的候选保留未截断的真实单件余量");
        check(own.inspectFilled("4:lava:null",2000)==null,"完整流体身份不符不作为材料候选");
        Fixture empty=new Fixture();empty.useFilledBackpack();empty.player.inventory.mainInventory[0]=new Raw("empty{owner=7}",1);
        check(empty.inspectFilled(FLUID,2000)==null,"空容器不算满载材料");
        Fixture stacked=new Fixture();stacked.useFilledBackpack();stacked.player.inventory.mainInventory[0].count=2;
        check(stacked.inspectFilled(FLUID,2000).amountMb==1000&&stacked.player.inventory.mainInventory[0].count==2,
                "堆叠满容器只提议一件流体量，不在资格检查中拆分或写入");
        Fixture storage=new Fixture();storage.filledMode=true;
        reject(()->storage.inspectFilled(FLUID,2000),"满载材料检查不能扩展为仓储借桶权限");
        Fixture foreign=new Fixture();foreign.useFilledBackpack();foreign.endpoint=Endpoint.player("world",0,"00000000-0000-0000-0000-000000000002","player-main",1,0);
        reject(()->foreign.inspectFilled(FLUID,2000),"其它玩家满载槽不授材料资格");
        Fixture dimension=new Fixture();dimension.useFilledBackpack();dimension.endpoint=Endpoint.player("world",1,dimension.player.entityUniqueID.toString(),"player-main",1,0);
        reject(()->dimension.inspectFilled(FLUID,2000),"满载材料须同真实维度");
        for(int mutation:new int[]{3,5,7,8,15,17,19,20}){
            Fixture changed=new Fixture();changed.useFilledBackpack();changed.bad=mutation;
            reject(()->changed.inspectFilled(FLUID,2000),"注册回调改变副本、背包或可逆身份必须拒绝："+mutation);
        }
        Fixture nullLate=new Fixture();nullLate.useFilledBackpack();nullLate.bad=18;
        reject(()->nullLate.inspectFilled(FLUID,2000),"不适用返回前仍须拒绝回调改变背包");
        Fixture mismatchLate=new Fixture();mismatchLate.useFilledBackpack();mismatchLate.bad=7;
        reject(()->mismatchLate.inspectFilled("4:lava:null",2000),"身份不匹配返回前不能省掉完整终检");
    }
    private static void observesBackpackFluid()throws Exception {
        Fixture f=new Fixture();f.useFilledBackpack();
        f.player.inventory.mainInventory[0].count=2;
        f.player.inventory.mainInventory[1]=new Raw("filled{owner=8}",1);
        java.util.List<Stack> expected=new java.util.ArrayList<Stack>();
        for(Raw value:f.player.inventory.mainInventory){
            expected.add(new Stack(value==null?null:value.item,value==null?0:value.count,64,64));
        }
        GenericFluidTransfer.CarrierRegistry registry=(GenericFluidTransfer.CarrierRegistry)java.lang.reflect.Proxy.newProxyInstance(
                GenericFluidTransfer.class.getClassLoader(),new Class<?>[]{GenericFluidTransfer.CarrierRegistry.class},
                (proxy,method,args)->f.invoke(method.getName(),args));
        check(GenericFluidTransfer.inspectBackpackFluid(f.player,"world",f.items,f.endpoint,expected,registry).get(FLUID)==3000,
                "实际毫桶按主背包堆叠数量累加");
        check(f.drainCalls==0&&f.fillCalls==0&&f.writes==0,"现货核对无需排液、填充或改动真实背包");
        f.bad=7;
        reject(()->GenericFluidTransfer.inspectBackpackFluid(f.player,"world",f.items,f.endpoint,expected,registry),
                "拒绝查询回调造成的背包变化");
    }
    private static void reusesCarrierSearch()throws Exception {
        Fixture f=new Fixture();f.useFilledBackpack();f.flexible=true;
        for(int slot=0;slot<36;slot++){f.player.inventory.mainInventory[slot]=new Raw(slot==35?"filled{owner=7}":"ordinary-"+slot,1);}
        GenericFluidTransfer.CarrierRegistry registry=(GenericFluidTransfer.CarrierRegistry)java.lang.reflect.Proxy.newProxyInstance(
                GenericFluidTransfer.class.getClassLoader(),new Class<?>[]{GenericFluidTransfer.CarrierRegistry.class},
                (proxy,method,args)->f.invoke(method.getName(),args));
        for(int slot=0;slot<36;slot++){
            GenericFluidTransfer.inspectFilledCarrierAmount(f.player,"world",f.items,f.bagSlot(slot),FLUID,200,registry);
        }
        int old=f.slotReads;
        GenericInventoryPort.PlayerRead search=f.items.beginBackpackSearch(f.bagSlot(0));
        f.slotReads=0;
        while(search.poll()==null){/* 模拟连续检索片。 */}
        for(int slot=0;slot<36;slot++){
            org.betterautosteve.task.TaskRuntime.FluidCarrierSelection selected=
                    GenericFluidTransfer.inspectBackpackCarrier(search,f.bagSlot(slot),FLUID,200,true,registry);
            check(slot==35?selected!=null&&selected.amountMb==200&&selected.containedAmountMb==1000:selected==null,
                    "共享检索保留原生容器资格及真实单件余量 "+slot);
        }
        check(f.slotReads==72&&old>f.slotReads,"满包36个流体候选仅在开始双读主槽");
        System.out.println("Full backpack fluid candidates: slot reads "+old+" -> "+f.slotReads);
        f.bad=7;
        try{GenericFluidTransfer.inspectBackpackCarrier(search,f.bagSlot(35),FLUID,200,true,registry);throw new AssertionError("必须拒绝晚回调改包");}
        catch(IllegalStateException expected){checks++;}
    }
    private interface Work {void run()throws Exception;}
    private static void reject(Work operation,String reason)throws Exception {
        checks++;try{operation.run();throw new AssertionError(reason);}catch(IllegalArgumentException|IllegalStateException expected){/* 严格拒绝。 */}
    }
    public static final class Player {public final UUID entityUniqueID=UUID.fromString("00000000-0000-0000-0000-000000000001");public final Inventory inventory=new Inventory(36);public int dimension;}
    public static final class Inventory {public Raw[] mainInventory;final Raw[] slots;Inventory(int size){slots=new Raw[size];mainInventory=slots;}}
    private static final class Raw {final String item;int count;Raw(String item,int count){this.item=item;this.count=count;}}
    private static final class Guard {final Raw raw;final String item;final int count;Guard(Raw raw){this.raw=raw;item=raw.item;count=raw.count;}}
    private static final class Fluid {final String identity;int amount;Fluid(String identity,int amount){this.identity=identity;this.amount=amount;}}
    private static final class Fixture implements GenericInventoryPort.Access {
        final Player player=new Player();final Inventory source=new Inventory(3);final GenericInventoryPort items=new GenericInventoryPort(this,"world");
        Endpoint endpoint=Endpoint.inventory("world",0,1,4,2,3,0,3);int initial,bad,fillCalls,drainCalls,tankCalls,writes,slotReads,probeAmount=-1,lastProbeAmount=1000;boolean hidden,copyGetter,filledMode,flexible,consumed,probeReject,reprobeReject;
        String sample,storedIdentity=FLUID;
        boolean fixed;int step=1000;
        Fixture(){source.slots[0]=new Raw("empty{owner=7}",4);source.slots[2]=new Raw("source-other",1);player.inventory.mainInventory[8]=new Raw("private-book",1);}
        void useBackpack(){endpoint=Endpoint.player("world",0,player.entityUniqueID.toString(),"player-main",1,0);player.inventory.mainInventory[0]=new Raw("empty{owner=7}",1);}
        void useFilledBackpack(){useBackpack();filledMode=true;player.inventory.mainInventory[0]=new Raw("filled{owner=7}",1);}
        Endpoint bagSlot(int slot){return Endpoint.player("world",0,player.entityUniqueID.toString(),"player-main",1,slot);}
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection inspectFilled(String identity,int amount)throws Exception {
            return (org.betterautosteve.task.TaskRuntime.FluidCarrierSelection)invokeInspect("inspectFilledCarrierAmount",identity,amount);
        }
        Stack inspect(String identity,int amount)throws Exception {
            return (Stack)invokeInspect("inspectCarrier",identity,amount);
        }
        org.betterautosteve.task.TaskRuntime.FluidCarrierSelection inspectAmount(String identity,int amount)throws Exception {
            return (org.betterautosteve.task.TaskRuntime.FluidCarrierSelection)invokeInspect("inspectCarrierAmount",identity,amount);
        }
        Object invokeInspect(String methodName,String identity,int amount)throws Exception {
            Class<?> registryType;
            try {registryType=Class.forName("org.betterautosteve.inventory.GenericFluidTransfer$CarrierRegistry");}
            catch(ClassNotFoundException absent){throw new AssertionError("缺少生产注册表协议",absent);}
            Object registry=java.lang.reflect.Proxy.newProxyInstance(registryType.getClassLoader(),new Class<?>[]{registryType},(proxy,method,args)->invoke(method.getName(),args));
            Method inspect=GenericFluidTransfer.class.getDeclaredMethod(methodName,Object.class,String.class,GenericInventoryPort.class,Endpoint.class,String.class,int.class,registryType);
            inspect.setAccessible(true);
            try{return inspect.invoke(null,player,"world",items,endpoint,identity,amount,registry);}
            catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw (Error)cause;}
        }
        Object invoke(String name,Object[] args){
            if("flexible".equals(name)||"dynamic".equals(name)){return flexible;}
            if("partial".equals(name)||"partialFill".equals(name)){return flexible&&!fixed;}
            if("probeDrain".equals(name)){
                int amount=(Integer)args[1];
                if(fixed&&amount%step!=0){
                    drainCalls++;
                    if(bad==21){player.inventory.mainInventory[8]=new Raw("reject-late",1);}
                    return null;
                }
                return new GenericFluidContainer.Result(invoke("drain",args),new Fluid(FLUID,amount));
            }
            if("capacity".equals(name)){if(bad==14){source.slots[0].count++;}if(bad==16){player.inventory.mainInventory[0].count++;}return 1000;}
            if("taggedFluid".equals(name)){return sample==null?null:new Fluid(sample,(Integer)args[1]);}
            if("fluid".equals(name)){return new Fluid(FLUID,(Integer)args[1]);}
            if("empty".equals(name)){return filledMode?((Raw)args[0]).item.startsWith("empty"):bad!=1;}
            if("fill".equals(name)||"probeFill".equals(name)){
                fillCalls++;
                if("probeFill".equals(name)&&(probeReject||reprobeReject&&fillCalls>1)){
                    if(bad==7){player.inventory.mainInventory[8]=new Raw("reject-late",1);}return null;
                }
                if(bad==2){return args[1];}if(bad==3){((Raw)args[1]).count=2;}
                lastProbeAmount=probeAmount<0?1000:initial+Math.min(probeAmount,((Fluid)args[0]).amount);
                return new Raw(bad==19?"filled{owner=8}":"filled{owner=7}",1);
            }
            if("drain".equals(name)){drainCalls++;if(bad==4){return new Raw("empty",1);}if(bad==5){((Raw)args[0]).count=2;}
                if(consumed){return null;}if(args.length==2&&(Integer)args[1]<1000){return new Raw("residual{owner=7}",1);}return new Raw("empty{owner=7}",1);}
            if("contained".equals(name)){
                if(((Raw)args[0]).item.startsWith("partial")){
                    if(bad==7){player.inventory.mainInventory[8]=new Raw("changed",1);}
                    return new Fluid(bad==11?"4:lava:null":storedIdentity,initial);
                }
                if(filledMode&&!((Raw)args[0]).item.startsWith("filled")){return null;}
                if(bad==18){player.inventory.mainInventory[8]=new Raw("null-late",1);return null;}
                if(bad==20){((Raw)args[0]).count=2;}
                if(bad==6){source.slots[2]=new Raw("source-changed",1);}
                if(bad==7){player.inventory.mainInventory[8]=new Raw("changed-private",1);}
                if(bad==8){player.inventory.mainInventory=player.inventory.mainInventory.clone();}
                if(bad==9){source.slots[0].count++;}
                if(bad==10){source.slots[0]=new Raw("empty{owner=8}",4);}
                if(bad==11){return new Fluid("4:lava:null",1000);}
                if(bad==15){player.inventory.mainInventory[35]=new Raw("late-private",1);}
                if(bad==17){player.inventory.mainInventory[0]=new Raw("empty{owner=7}",1);}
                return new Fluid(sample==null?FLUID:sample,lastProbeAmount);
            }
            if("describeFluid".equals(name)){
                Fluid fluid=(Fluid)args[0];
                return new GenericFluidPort.Tank(fluid.identity.startsWith("5:water:")?"water":"lava",
                        fluid.identity.substring(fluid.identity.indexOf(':',2)+1),fluid.amount,fluid.amount);
            }
            throw new AssertionError(name);
        }
        public long nanoTime(){return 0;}
        public Object resolve(Endpoint e){return e.playerUuid==null?source:player.inventory;}
        public int size(Object inventory){return inventory==source?3:36;}
        public int limit(Object inventory){return 64;}
        public int[] accessible(Object inventory,int side,int size){if(hidden&&inventory==source){return new int[]{1,2};}int[] result=new int[size];for(int i=0;i<size;i++){result[i]=i;}return result;}
        public Object stack(Object inventory,int slot){slotReads++;Raw value=inventory==source?source.slots[slot]:player.inventory.mainInventory[slot];return inventory==source&&copyGetter&&value!=null?new Raw(value.item,value.count):value;}
        public Object playerArray(Object inventory){return player.inventory.mainInventory;}
        public boolean playerSlotsSame(Object inventory,Object array,Object[] expected){
            if(inventory!=player.inventory||array!=player.inventory.mainInventory){return false;}
            for(int slot=0;slot<36;slot++){if(expected[slot]!=player.inventory.mainInventory[slot]){return false;}}
            return true;
        }
        public GenericInventoryPort.Value describe(Object stack,int limit){Raw raw=(Raw)stack;return new GenericInventoryPort.Value(raw==null?null:raw.item,raw==null?0:raw.count,64,limit);}
        public Object freeze(Object raw){return raw==null?null:new Guard((Raw)raw);}
        public boolean stable(Object value){if(value==null){return true;}Guard guard=(Guard)value;return guard.count==guard.raw.count&&guard.item.equals(guard.raw.item);}
        public Object copy(Object raw,int count){Raw value=(Raw)raw;return new Raw(value.item,count);}
        public boolean passiveScope(Object inventory,Endpoint e){
            if(bad==12&&fillCalls>0&&inventory==source){player.inventory.mainInventory[8]=new Raw("scope-private",1);}
            if(bad==13&&fillCalls>0&&inventory==source){source.slots[0].count++;}
            return true;
        }
        public boolean extractAllowed(Object inventory,Endpoint e,Object stack){return true;}
        public boolean insertAllowed(Object inventory,Endpoint e,Object stack){return true;}
        public Object decr(Object inventory,int slot,int count){writes++;throw new AssertionError("不应写库存");}
        public void put(Object inventory,int slot,Object stack){writes++;throw new AssertionError("不应写库存");}
        public void dirty(Object inventory){writes++;throw new AssertionError("不应通知库存变更");}
    }
}
