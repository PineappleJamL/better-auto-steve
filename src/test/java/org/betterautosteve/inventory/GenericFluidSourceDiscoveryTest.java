package org.betterautosteve.inventory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 内容发现只读真实单面观察，未调用simulate、fill或drain。 */
public final class GenericFluidSourceDiscoveryTest {
    private static final String WATER="5:water:null",STEAM="5:steam:null",TAGGED="5:water:tag";
    private static int checks;
    private GenericFluidSourceDiscoveryTest() { }
    public static void main(String[] args)throws Exception {
        Fake repeated=new Fake();repeated.allAllowed=true;
        Map<String,GenericFluidPort.Observation> one=capture(repeated,set(WATER));
        check(one.size()==1&&one.get(WATER).address.side==0,"重复六面只保留首个实际可抽面");
        check(one.get(WATER).tanks.size()==1&&one.get(WATER).tanks.get(0).amountMb==1000,"不跨面累加同一1000mB库存");
        check(repeated.sideMask==63&&!repeated.fill&&repeated.calls==7,"六面方向检查与选中面终验均只问canDrain");
        try{one.clear();throw new AssertionError("mutable result");}catch(UnsupportedOperationException expected){checks++;}
        Fake permission=new Fake();permission.allowedSide=4;
        check(capture(permission,set(WATER)).get(WATER).address.side==4,"实际存在的流体按真实许可自动选面");
        Fake denied=new Fake();denied.allowedSide=-1;
        check(capture(denied,set(WATER)).isEmpty(),"全部明确拒绝返回无匹配来源而不伪造绑定");
        Fake empty=new Fake();empty.empty=true;
        check(capture(empty,set(WATER)).isEmpty()&&empty.calls==0,"空tankInfo不猜测来源身份");
        Fake dry=new Fake();dry.amount=0;
        check(capture(dry,set(WATER)).isEmpty()&&dry.calls==0,"无实际液体的空罐不视为材料来源");
        Fake unrelated=new Fake();
        check(capture(unrelated,set(STEAM)).isEmpty()&&unrelated.calls==0,"实际内容不在本树集合时不发方向许可或新增材料");
        Fake nbt=new Fake();nbt.tag="tag";
        check(capture(nbt,set(WATER)).isEmpty(),"同名不同NBT不能匹配无tag计划材料");
        check(capture(nbt,set(TAGGED)).containsKey(TAGGED),"完整NBT身份精确命中后才发现来源");
        Fake multi=new Fake();multi.multiple=true;multi.allAllowed=true;
        Map<String,GenericFluidPort.Observation> two=capture(multi,set(WATER,STEAM));
        check(two.size()==2&&two.get(WATER).address.side==0&&two.get(STEAM).address.side==0,"同面多种材料分别保留单份完整观察");
        check(two.get(WATER).tanks.size()==2&&two.get(STEAM).tanks.size()==2,"不截断完整tankInfo为材料子集");
        Fake absentFirst=new Fake();absentFirst.firstEmpty=true;absentFirst.allAllowed=true;
        check(capture(absentFirst,set(WATER)).get(WATER).address.side==1,"有权限但无实际液体的早面不遮挡后续材料");
        Fake error=new Fake();error.errorSide=3;reject(error,set(WATER),"未知权限异常不能被其他允许面掩盖");
        Fake changed=new Fake();changed.changeSide=5;reject(changed,set(WATER),"较晚回调改变完整资源使整次发现失败");
        Fake replaced=new Fake();replaced.replaceSide=5;reject(replaced,set(WATER),"回调替换世界端口不能借旧字段发布来源");
        Fake revoked=new Fake();revoked.revokeSide=5;reject(revoked,set(WATER),"较晚回调撤销选中面权限终验拒绝");
        Fake budget=new Fake();budget.cost=11000000L;check(capture(budget,set(WATER)).containsKey(WATER),"六面慢回调在结构上限内仍完整发布");
        Fake finalBudget=new Fake();finalBudget.cost=7200000L;check(capture(finalBudget,set(WATER)).containsKey(WATER),"选中面慢终验不能误杀合法结果");
        Fake bound=new Fake();bound.large=true;reject(bound,set(WATER),"六面完整观察总tank数有界");
        Fake split=new Fake();split.split=true;split.allAllowed=true;split.changeEarlierAtFinal=true;
        reject(split,set(WATER,STEAM),"最后身份回调改写较早候选时末次全体复核拒绝");
        invalid(Collections.emptySet());invalid(set("bad"));
        Set<String> tooMany=new LinkedHashSet<String>();for(int i=0;i<513;i++){tooMany.add("1:x:"+i);}invalid(tooMany);
        storedFluids();
        sharedBacking();
        System.out.println("GenericFluidSourceDiscoveryTest: "+checks+" checks passed");
    }
    private static void storedFluids()throws Exception {
        Fake store=new Fake();store.allAllowed=true;
        GenericFluidPort port=new GenericFluidPort(store,"world");
        store.amount=0;
        check(port.captureStoredFluids(store.anchor).isEmpty()&&store.calls==0,"空罐不发方向请求也不伪造库存");
        store.amount=1000;store.multiple=true;store.tag="tag";
        Map<String,GenericFluidPort.Observation> observed=port.captureStoredFluids(store.anchor);
        check(observed.keySet().equals(set(TAGGED,STEAM)),"按当前实物发现所有流体，完整区分同名不同 NBT");
        check(observed.get(TAGGED).matchingAmount(TAGGED)==1000&&observed.get(TAGGED).matchingAmount(WATER)==0,
                "同液六面只保留一次，带标签水不抵扣普通水");
        store.multiple=false;store.tag="null";store.smallerFirst=true;
        GenericFluidPort.Observation water=port.captureStoredFluids(store.anchor).get(WATER);
        check(water.address.side==1&&water.matchingAmount(WATER)==1000&&water.directionAllowed&&!water.fillDirection,
                "换液后重新选择可抽量最大的单面，相同数量只选第一面");
        store.allowedSide=0;store.allAllowed=false;
        check(port.captureStoredFluids(store.anchor).get(WATER).matchingAmount(WATER)==100,"不可抽的较大观察不能覆盖获准数量");
        store.multiple=true;store.onlySteam=true;
        check(port.captureStoredFluids(store.anchor).keySet().equals(set(STEAM)),"只读实际抽取格，不把输入格当库存");
        store.allowedSide=-1;
        check(port.captureStoredFluids(store.anchor).isEmpty(),"全拒绝的方块不形成取液许可");
        store.errorSide=4;
        try{port.captureStoredFluids(store.anchor);throw new AssertionError("权限读取异常不能冒充零库存");}
        catch(ReflectiveOperationException expected){checks++;}
        Fake revoked=new Fake();revoked.revokeSide=5;
        try{new GenericFluidPort(revoked,"world").captureStoredFluids(revoked.anchor);throw new AssertionError("终验须拦住早面许可撤销");}
        catch(ReflectiveOperationException expected){checks++;}
        Fake many=new Fake();many.manyIdentities=true;
        try{new GenericFluidPort(many,"world").captureStoredFluids(many.anchor);throw new AssertionError("超限不能只发布已读的部分库存");}
        catch(ReflectiveOperationException expected){check(many.calls==0,"完整身份超限须在逐项核方向前停止");}
        Fake realAmounts=new Fake();realAmounts.allAllowed=true;realAmounts.linked=true;
        Map<String,GenericFluidPort.Observation> linked=new GenericFluidPort(realAmounts,"world").captureStoredFluids(realAmounts.anchor);
        String chlorine="8:chlorine:null";
        check(linked.size()==2&&linked.get(WATER).matchingAmount(WATER)==76568&&linked.get(chlorine).matchingAmount(chlorine)==105000,
                "本树未列出的链接任务水和氯按实际 mB 核对，不按六面、桶数或图标数量计算");
    }
    private static void sharedBacking()throws Exception {
        GenericFluidPort.StorageSurvey survey=new GenericFluidPort.StorageSurvey();
        Fake first=new Fake(),second=new Fake();
        first.backing=new String("channel");second.backing=first.backing;
        GenericFluidPort a=new GenericFluidPort(first,"world"),b=new GenericFluidPort(second,"world");
        GenericFluidPort.Address other=new GenericFluidPort.Address("world",0,9,4,2,3);
        check(a.captureStoredFluids(first.anchor,survey).containsKey(WATER),"首次观察的共用储液对象提供一份库存");
        check(b.captureStoredFluids(other,survey).isEmpty()&&second.sideMask==63,
                "另一外壳须核完六面权限，同一底层水不重复登记");
        second.errorSide=4;
        try{b.captureStoredFluids(other,survey);throw new AssertionError("去重不能跳过第二个外壳的权限检查");}
        catch(ReflectiveOperationException expected){checks++;}
        second.errorSide=-1;second.amount=900;
        try{b.captureStoredFluids(other,survey);throw new AssertionError("同一底层库存量漂移须停止");}
        catch(ReflectiveOperationException expected){checks++;}
        second.allowedSide=-1;
        try{b.captureStoredFluids(other,survey);throw new AssertionError("即使第二处禁止取液，已观察到的实物数量变化也不得忽略");}
        catch(ReflectiveOperationException expected){checks++;}
        second.allowedSide=0;
        second.backing=new String("channel");
        check(b.captureStoredFluids(other,survey).containsKey(WATER),"字段值相同的独立储液对象分开计数");
        survey.clear();second.backing=first.backing;
        check(b.captureStoredFluids(other,survey).get(WATER).matchingAmount(WATER)==900,"清理后新盘点不继承上轮数量或占用");
        survey.clear();second.allowedSide=-1;second.amount=1000;
        check(b.captureStoredFluids(other,survey).isEmpty()&&a.captureStoredFluids(first.anchor,survey).containsKey(WATER),
                "第一处没有抽取许可不妨碍第二处凭自己的许可提供库存");
    }
    private static Set<String> set(String... values){return new LinkedHashSet<String>(Arrays.asList(values));}
    private static Map<String,GenericFluidPort.Observation> capture(Fake fake,Set<String> required)throws Exception{return new GenericFluidPort(fake,"world").captureSourceAutomatic(fake.anchor,required);}
    private static void reject(Fake fake,Set<String> required,String why)throws Exception{try{capture(fake,required);}catch(ReflectiveOperationException expected){checks++;return;}throw new AssertionError(why);}
    private static void invalid(Set<String> required)throws Exception{try{capture(new Fake(),required);}catch(IllegalArgumentException expected){checks++;return;}throw new AssertionError("应拒绝无界或无效本树集合");}
    private static void check(boolean value,String why){checks++;if(!value){throw new AssertionError(why);}}
    private static final class Fake implements GenericFluidPort.Access {
        final GenericFluidPort.Address anchor=new GenericFluidPort.Address("world",0,1,4,2,3);
        Object tile=new Object();int amount=1000,allowedSide=0,calls,sideMask,errorSide=-1,changeSide=-1,replaceSide=-1,revokeSide=-1;
        Object backing;
        boolean fill,allAllowed,empty,multiple,firstEmpty,large,split,changeEarlierAtFinal,smallerFirst,onlySteam,manyIdentities,linked;
        String tag="null";long now,cost;
        public long nanoTime(){return now;}
        public Object resolve(GenericFluidPort.Address address){return tile;}
        @Override public Object storageOwner(Object value,GenericFluidPort.Address address){return backing==null?value:backing;}
        public Object currentTile(GenericFluidPort.Address address){return tile;}
        public boolean passiveScope(Object value,GenericFluidPort.Address address){return value==tile;}
        @Override public int directedTank(Object value,boolean input,List<GenericFluidPort.Tank> tanks){
            return onlySteam?1:tanks.size()==1?0:-1;
        }
        public List<GenericFluidPort.Tank> read(Object value,GenericFluidPort.Address address){
            if(empty||firstEmpty&&address.side==0){return Collections.emptyList();}
            if(split){return Collections.singletonList(new GenericFluidPort.Tank(address.side==0?"water":"steam","null",address.side==0?amount:1000,2000));}
            if(linked){return Arrays.asList(new GenericFluidPort.Tank("water","null",76568,1000000),
                    new GenericFluidPort.Tank("chlorine","null",105000,1000000));}
            List<GenericFluidPort.Tank> tanks=new ArrayList<GenericFluidPort.Tank>();
            if(manyIdentities){
                for(int i=0;i<513;i++){tanks.add(new GenericFluidPort.Tank("test"+i,"null",1,100));}
                return tanks;
            }
            int count=large?700:1;for(int i=0;i<count;i++){tanks.add(new GenericFluidPort.Tank("water",tag,smallerFirst&&address.side==0?100:amount,2000));}
            if(multiple){tanks.add(new GenericFluidPort.Tank("steam","null",1000,2000));}return tanks;
        }
        public boolean allows(Object value,GenericFluidPort.Address address,String registryName,boolean input)throws ReflectiveOperationException {
            calls++;sideMask|=1<<address.side;fill=input;now+=cost;
            if(address.side==errorSide){throw new ReflectiveOperationException("unknown permission");}
            if(address.side==changeSide){amount=900;}
            if(address.side==replaceSide){tile=new Object();}
            if(address.side==revokeSide){allowedSide=-1;}
            if(changeEarlierAtFinal&&calls==8){amount=900;}
            return allAllowed||address.side==allowedSide;
        }
    }
}
