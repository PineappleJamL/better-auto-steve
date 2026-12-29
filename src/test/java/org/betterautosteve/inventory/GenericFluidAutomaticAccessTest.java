package org.betterautosteve.inventory;

import java.util.Collections;
import java.util.List;

/** 自动访问面只生成当前只读证据，不累加多面库存，也不代替执行时核验。 */
public final class GenericFluidAutomaticAccessTest {
    private static int checks;
    private GenericFluidAutomaticAccessTest() { }
    public static void main(String[] args) throws Exception {
        Fake source = new Fake(); source.allowedSide = 4;
        GenericFluidPort.Observation observed = capture(source, false);
        check(observed.address.side == 4 && Boolean.FALSE.equals(observed.fillDirection), "自动找到可抽取的面");
        check(observed.tanks.size() == 1 && observed.tanks.get(0).amountMb == 1000, "多面不累加同一罐库存");
        check(source.calls == 7 && source.mask == 63 && !source.fill, "六面有界检查并终验选中面");
        Fake input = new Fake(); input.allowedSide = 1;
        check(capture(input, true).address.side == 1 && input.fill, "输入独立按canFill择面");
        Fake first = new Fake(); first.allAllowed = true;
        check(capture(first, false).address.side == 0, "多个允许面确定选择且不扩大到多面同时搬运");
        Fake denied = new Fake(); denied.allowedSide = -1; reject(denied, "全部拒绝不能伪造可用面");
        Fake occupied=new Fake();occupied.allowedSide=-1;occupied.selectedSlotSide=2;
        GenericFluidPort configured=new GenericFluidPort(occupied,"world");
        GenericFluidPort.Observation binding=configured.captureConfiguredSlotAutomatic(occupied.anchor,"5:water:null",true);
        check(binding.address.side==2&&Boolean.TRUE.equals(binding.directionAllowed),"选定的原生液格可保留现货并绑定原生可用面");
        check(!Boolean.TRUE.equals(configured.capture(binding.address,"5:water:null",true).directionAllowed),"配置结构证明不授实际注液许可");
        occupied.amount=2000;
        check(Boolean.TRUE.equals(configured.captureBindingCapacity(binding.address,"5:water:null",true).directionAllowed),
                "满罐同液仍可按已选实体输入格保存容量");
        occupied.dual=true;occupied.inputAmount=400;
        GenericFluidPort.Observation inputCapacity=configured.captureBindingCapacity(binding.address,"5:water:null",true);
        check(Boolean.TRUE.equals(inputCapacity.directionAllowed)&&inputCapacity.directedTank==0
                &&inputCapacity.tanks.get(0).amountMb==400&&inputCapacity.matchingAmount("5:water:null")==0,
                "输入格有盐水时保留实际库存，不把输出格的水计入输入");
        GenericFluidPort.Observation outputCapacity=configured.captureBindingCapacity(binding.address,"9:saltwater:null",false);
        check(Boolean.TRUE.equals(outputCapacity.directionAllowed)&&outputCapacity.directedTank==1
                &&outputCapacity.tanks.get(1).amountMb==2000&&outputCapacity.matchingAmount("9:saltwater:null")==0,
                "输出格有水时可保存盐水收货绑定，保持物理方向");
        check(Boolean.FALSE.equals(configured.capture(binding.address,"9:saltwater:null",false).directionAllowed)
                &&Boolean.FALSE.equals(configured.capture(binding.address,"5:water:null",true).directionAllowed),
                "有液时保存容量的结构证明不授执行许可");
        occupied.selectedSlotSide=3;
        check(Boolean.FALSE.equals(configured.captureBindingCapacity(binding.address,"5:water:null",true).directionAllowed)
                &&Boolean.FALSE.equals(configured.captureBindingCapacity(binding.address,"9:saltwater:null",false).directionAllowed),
                "原面被撤销时，有液也不能借另一面的结构确认保存");
        occupied.selectedSlotSide=-1;
        try{configured.captureConfiguredSlotAutomatic(occupied.anchor,"5:water:null",true);throw new AssertionError("没有真实方向");}
        catch(ReflectiveOperationException expected){checks++;}
        Fake shared=new Fake();shared.shared=true;
        GenericFluidPort groupPort=new GenericFluidPort(shared,"world");
        java.util.Set<String> targets=new java.util.LinkedHashSet<>(java.util.Arrays.asList("5:water:null","3:oil:null"));
        for(boolean selected:new boolean[]{true,false}){
            shared.commonSide=4;
            GenericFluidPort.Observation common=groupPort.captureCollectionAutomatic(shared.anchor,targets,selected);
            check(common.address.side==4&&"5:water:null".equals(common.checkedFluidIdentity),
                    "共用输出选取全部目标均获准的同一访问面，不能只看第一个资源："+selected);
            shared.revokeCommon=true;
            try{groupPort.captureCollectionAutomatic(shared.anchor,targets,selected);throw new AssertionError("终验须重验全部目标");}
            catch(ReflectiveOperationException expected){checks++;}
            shared.revokeCommon=false;shared.oilRevoked=false;shared.commonSide=-1;
            try{groupPort.captureCollectionAutomatic(shared.anchor,targets,selected);throw new AssertionError("各面分别允许一种不能拼成同面授权");}
            catch(ReflectiveOperationException expected){checks++;}
        }
        Filter filter=new Filter();Sample sample=new Sample();
        check(!GenericFluidPort.permitsAfterClearing(filter,sample,sample,true,true),"机器异液清空后仍须通过配方输入过滤");
        filter.machineAllowed=true;
        check(GenericFluidPort.permitsAfterClearing(filter,sample,sample,true,true),"机器清空后可用的候选可以绑定");
        check(!GenericFluidPort.permitsAfterClearing(filter,sample,sample,true,false),"输入仓保留原生过滤");
        filter.hatchAllowed=true;
        check(GenericFluidPort.permitsAfterClearing(filter,sample,sample,true,false),"输入仓可接收候选可绑定");
        filter.locked=new Object();
        check(!GenericFluidPort.permitsAfterClearing(filter,sample,sample,false,false),"异液不能越过输出仓锁定流体");
        filter.locked=sample;
        check(GenericFluidPort.permitsAfterClearing(filter,sample,sample,false,false),"目标符合锁定时可绑定");
        filter.locked=null;
        check(GenericFluidPort.permitsAfterClearing(filter,sample,sample,false,false),"尚未指定目标的锁可接收目标");
        Fake trash=new Fake();trash.voidOutput=true;
        GenericFluidPort trashPort=new GenericFluidPort(trash,"world");
        check(!trashPort.capture(trash.anchor).tanks.isEmpty(),"能力观察保留可见的虚空罐信息");
        try{trashPort.captureCollectionPort(trash.anchor);throw new AssertionError("虚空仓不能加入共享收货组");}
        catch(ReflectiveOperationException expected){check(expected.getMessage().contains("纯虚空"),"共享收货组提示虚空仓原因");}
        trash.voidOutput=false;
        check(trashPort.captureCollectionPort(trash.anchor).address.side==trash.anchor.side,"共享收货组保留选中的访问面");
        Fake empty = new Fake(); empty.empty = true; reject(empty, "没有tankInfo不能作为已确认端口");
        Fake hatch = new Fake(); hatch.amount = 0; hatch.allowedSide = -1; hatch.emptyOutputSide = 4;
        GenericFluidPort.Observation emptyOutput = capture(hatch, false);
        check(emptyOutput.address.side == 4 && emptyOutput.tanks.get(0).amountMb == 0 && hatch.outputChecks == 7,
                "空输出仓自动选面，并在保存前再次核验");
        check(Boolean.FALSE.equals(new GenericFluidPort(hatch, "world").capture(emptyOutput.address, "5:water:null", false).directionAllowed),
                "实际抽取仍以原生 canDrain 为准");
        reject(hatch, true, "空输出仓的配置能力不能用于流体输入");
        hatch.amount = 1000; reject(hatch, "已有流体时不得替代原生 canDrain");
        hatch.amount = 0; hatch.revokeOutputAfterScan = true; hatch.outputChecks = 0;
        reject(hatch, "保存前输出面许可撤销必须拒绝");
        Fake machine = new Fake(); machine.dual = true; machine.amount = 0;
        machine.allowedSide = -1; machine.emptyOutputSide = 3;
        GenericFluidPort.Observation machineOutput = capture(machine, false);
        check(machineOutput.address.side == 3 && machineOutput.tanks.size() == 2
                && machineOutput.tanks.get(1).amountMb == 0, "双罐 GT 单方块空输出可绑定");
        machine.inputAmount = 500;
        check(capture(machine, false).tanks.get(0).amountMb == 500, "输入罐有液不阻断空输出绑定");
        GenericFluidPort livePort = new GenericFluidPort(machine, "world");
        check(Boolean.FALSE.equals(livePort.capture(machineOutput.address, "5:water:null", false).directionAllowed),
                "已绑定的空输出仍没有实际抽取权限");
        GenericFluidPort.Observation saving=livePort.captureBindingCapacity(machineOutput.address,"5:water:null",false);
        check(saving.address.side==3&&Boolean.TRUE.equals(saving.directionAllowed)&&saving.directedTank==1
                &&saving.tanks.get(saving.directedTank).capacityMb==2000,"保存精炼胶类双罐配方时能核实空输出物理罐容量");
        machine.emptyOutputSide=4;
        check(Boolean.FALSE.equals(livePort.captureBindingCapacity(machineOutput.address,"5:water:null",false).directionAllowed),
                "保存只核原绑定面，即使另一个面允许也不能自动改绑");
        check(Boolean.FALSE.equals(livePort.captureBindingCapacity(machineOutput.address,"5:water:null",true).directionAllowed),
                "输出结构证明不得作为输入方向许可");
        machine.emptyOutputSide=3;
        check(livePort.captureSourceAutomatic(machine.anchor, Collections.singleton("5:water:null")).isEmpty(),
                "配置能力不会把空输出当成共享仓储现货");
        machine.inputAmount = 0; machine.amount = 700;
        reject(machine, "只有输入罐为空时不能据此绑定尚未获准的输出");
        check(Boolean.FALSE.equals(livePort.captureBindingCapacity(machineOutput.address,"5:water:null",false).directionAllowed),
                "只有输入罐为空时保存也不能越过输出许可");
        machine.amount = 0; machine.emptyOutputSide = -1;
        reject(machine, "未经原生侧面确认的双罐机器仍拒绝");
        Fake unknown = new Fake(); unknown.unknownSide = 3; reject(unknown, "未知权限不能被另一成功面掩盖");
        Fake total = new Fake(); total.cost = 11000000L; check(capture(total,false).address.side==0&&total.calls==7,"六面完整核验累计超过50ms仍合法完成");
        Fake finalLate = new Fake(); finalLate.cost = 7200000L;
        check(capture(finalLate,false).address.side==0&&finalLate.calls==7,"慢终验仍完成全部正规核验");
        Fake finalAllowed = new Fake(); finalAllowed.cost = 7000000L;
        check(capture(finalAllowed, false).address.side == 0 && finalAllowed.calls == 7,
                "同一预算内完成六面与终验可以发布观察");
        Fake revoked = new Fake(); revoked.revokeAfterSide = 5;
        reject(revoked, "较晚面撤销已选面方向许可必须拒绝");
        Fake changed = new Fake(); changed.allowedSide = 0; changed.changeAfterSide = 5;
        reject(changed, "后续面回调改变已选面库存必须拒绝");
        Fake replaced = new Fake(); replaced.replaceAfterSide = 5;
        reject(replaced, "扫描期间物理站点变化不能换站续读");
        Fake original = new Fake(); original.allowedSide = 2;
        GenericFluidPort port = new GenericFluidPort(original, "world");
        GenericFluidPort.Observation fixed = port.capture(original.anchor, "5:water:null", false);
        check(fixed.address.side == 3 && Boolean.FALSE.equals(fixed.directionAllowed) && original.calls == 1,
                "原显式侧面入口不获得自动扩面授权");
        System.out.println("GenericFluidAutomaticAccessTest: " + checks + " checks passed");
    }
    private static GenericFluidPort.Observation capture(Fake fake, boolean fill) throws Exception {
        return new GenericFluidPort(fake, "world").captureAutomatic(fake.anchor, "5:water:null", fill);
    }
    private static void reject(Fake fake, String reason) throws Exception {
        reject(fake, false, reason);
    }
    private static void reject(Fake fake, boolean fill, String reason) throws Exception {
        try { capture(fake, fill); } catch (ReflectiveOperationException expected) { checks++; return; }
        throw new AssertionError(reason);
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
    private static final class Sample { }
    private static final class Filter {
        boolean machineAllowed,hatchAllowed;Object locked;
        public Filter getRecipeMap(){return this;}
        public boolean containsInput(Sample sample){return machineAllowed;}
        public boolean isFluidInputAllowed(Sample sample){return hatchAllowed;}
        public boolean isFluidLocked(){return true;}
        public Object getLockedFluid(){return locked;}
    }
    private static final class Fake implements GenericFluidPort.Access {
        boolean voidOutput;
        public void requireCollectible(Object tile,String identity)throws ReflectiveOperationException {
            if(voidOutput){throw new ReflectiveOperationException("纯虚空仓");}
        }
        boolean shared,revokeCommon,oilRevoked;
        int selectedSlotSide=-1,commonSide=-1;
        private boolean sharedSide(String name,int side){
            if(revokeCommon&&side==5){oilRevoked=true;}
            return side==commonSide&&!("oil".equals(name)&&oilRevoked)||side==("water".equals(name)?0:1);
        }
        public boolean configuredSlot(Object tile,GenericFluidPort.Address address,String name,boolean fill,List<GenericFluidPort.Tank> tanks){return shared?sharedSide(name,address.side):address.side==selectedSlotSide;}

        final GenericFluidPort.Address anchor = new GenericFluidPort.Address("world", 0, 1, 4, 2, 3);
        final Object original = new Object(); Object tile = original;
        int allowedSide = 0, unknownSide = -1, changeAfterSide = -1, replaceAfterSide = -1, revokeAfterSide = -1;
        int calls, mask, amount = 1000; long now, cost;
        int emptyOutputSide = -1, outputChecks, inputAmount;
        boolean revokeOutputAfterScan;
        boolean fill, allAllowed, empty, dual;
        public long nanoTime() { return now; }
        public Object resolve(GenericFluidPort.Address address) { return tile; }
        public Object currentTile(GenericFluidPort.Address address) { return tile; }
        public boolean passiveScope(Object value, GenericFluidPort.Address address) { return value == tile; }
        public List<GenericFluidPort.Tank> read(Object value, GenericFluidPort.Address address) {
            if (empty) { return Collections.emptyList(); }
            GenericFluidPort.Tank output = tank("water", amount);
            return dual ? java.util.Arrays.asList(tank("saltwater", inputAmount), output) : Collections.singletonList(output);
        }
        public int directedTank(Object value,boolean input,List<GenericFluidPort.Tank> tanks){return tanks.isEmpty()?-1:dual&&!input?1:0;}
        private GenericFluidPort.Tank tank(String name, int stock) {
            return stock == 0 ? new GenericFluidPort.Tank(null, null, 0, 2000) : new GenericFluidPort.Tank(name, "null", stock, 2000);
        }
        public boolean allows(Object value, GenericFluidPort.Address address, String registryName, boolean input)
                throws ReflectiveOperationException {
            calls++; mask |= 1 << address.side; fill = input; now += cost;
            if (address.side == unknownSide) { throw new ReflectiveOperationException("unknown"); }
            if (address.side == changeAfterSide) { amount = 900; }
            if (address.side == replaceAfterSide) { tile = new Object(); }
            if (address.side == revokeAfterSide) { allowedSide = -1; }
            return shared?sharedSide(registryName,address.side):allAllowed || address.side == allowedSide;
        }
        public boolean allowsEmptyOutput(Object value, GenericFluidPort.Address address, String registryName, List<GenericFluidPort.Tank> observed) {
            outputChecks++;
            return amount == 0 && address.side == emptyOutputSide && !(revokeOutputAfterScan && outputChecks > 6);
        }
    }
}
