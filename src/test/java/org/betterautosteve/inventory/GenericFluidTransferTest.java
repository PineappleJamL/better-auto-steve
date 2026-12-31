package org.betterautosteve.inventory;

import org.betterautosteve.task.WorkbenchTransaction.Stack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

public final class GenericFluidTransferTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        backpackChanges();
        pollingPreparation();dynamicPreparation();obsoleteBeforeWrite();physicalBinding();depletedBeforeWrite();depletedPreparation();initiallyInsufficient();nativeDirectionChanges();
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            Fake fake=new Fake(direction);GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
            check(fake.fills==0&&fake.drains==0&&fake.replaces==0,"prepare不填排或改载体");
            final int[] pendingCalls={0};GenericFluidTransfer.Result result=transfer.execute(request,data->{check(data.equals(request.toData()),"pending验证完整纯请求");pendingCalls[0]++;fake.persisted=true;});
            check(result.confirmed&&result.actualMb==1000&&!transfer.needsRescan(),"真实整份流体与载体联合确认");
            check(fake.replaces==1&&fake.dirties==1&&pendingCalls[0]==3,"同槽变形与通知各一次，三个边界核pending");
            check(fake.bag.get(8).item.equals("private-book")&&fake.bag.get(8).count==1,"private书保留");
            int writes=fake.fills+fake.drains+fake.replaces;
            try{transfer.execute(request,data->{});throw new AssertionError("确认过动作不能再执行");}catch(IllegalStateException expected){checks++;}
            check(fake.fills+fake.drains+fake.replaces==writes,"已确认请求重复零写");
        }
        Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
        try{transfer.execute(request,data->{throw new IllegalStateException("pending落盘失败");});throw new AssertionError("持久失败必须拒绝");}catch(IllegalStateException expected){checks++;}
        check(fake.fills==0&&fake.replaces==0,"未持久pending零真实写入");
        for(int fail=1;fail<=11;fail++){
            if(fail==9){continue;}
            fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);transfer=new GenericFluidTransfer(fake);request=prepare(transfer,fake);fake.failure=fail;
            final Fake current=fake;final int[] scopeCalls={0};GenericFluidTransfer.Result result=transfer.execute(request,data->{current.persisted=true;scopeCalls[0]++;if(current.failure==1&&scopeCalls[0]==2||current.failure==10&&scopeCalls[0]==3){current.bag.set(9,new Stack("late",1,64,64));}});
            check(!result.confirmed&&transfer.needsRescan(),"错误进入UNKNOWN："+fail);
            if(fail==1){check(fake.fills==0,"最后pending回调变更后零填排");}
            if(fail==2){check(result.actualMb==500&&fake.replaces==0,"部分500mB保留实际量，不伪造半桶或回滚");}
            if(fail==3){check(fake.fills==1&&fake.replaces==0,"真实填入后异常保留未知，不补写容器");}
            if(fail==10){check(fake.fills==1&&fake.replaces==0,"容器写前末scope变化不覆盖背包");}
            if(fail==11){check(fake.fills==0&&fake.replaces==0,"侧面canFill拒绝零填排");}
            int writes=fake.fills+fake.replaces;try{transfer.execute(request,data->{});throw new AssertionError("UNKNOWN禁止重试");}catch(IllegalStateException expected){checks++;}
            check(fake.fills+fake.replaces==writes,"未知重复零写："+fail);
        }
        fake=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);transfer=new GenericFluidTransfer(fake);request=prepare(transfer,fake);fake.failure=9;
        final Fake wrongFluid=fake;GenericFluidTransfer.Result result=transfer.execute(request,data->{wrongFluid.persisted=true;});
        check(!result.confirmed&&fake.replaces==0&&fake.drains==1,"错NBT排出进入UNKNOWN，不生成满容器");
        fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);transfer=new GenericFluidTransfer(fake);fake.reserved.set(2,1);
        try{prepare(transfer,fake);throw new AssertionError("private容器不得消耗");}catch(IllegalArgumentException expected){checks++;}
        fake=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);transfer=new GenericFluidTransfer(fake);fake.tankAmount=500;
        try{prepare(transfer,fake);throw new AssertionError("不足整容器量不尝试");}catch(IllegalArgumentException expected){checks++;}
        check(fake.drains==0,"缺流体直接规划拒绝");
        stacked();consumed();partial();fullBackpack();privateAndMalformed();legacy();setterCallbacks();filledResultMerges();inputCleanup();
        emptyReturnMerges();
        System.out.println("GenericFluidTransferTest: "+checks+" checks");
    }
    private static void backpackChanges()throws Exception {
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            Fake live=new Fake(direction);GenericFluidTransfer transfer=new GenericFluidTransfer(live);
            live.bag.set(7,new Stack("clock-1",1,1,64));
            live.bag.set(2,new Stack(live.bag.get(2).item,2,64,64));
            check(transfer.pollPrepare("task","snapshot","moving","episode",1,3,1,0,live.address,direction,2,"5:water:null",1000,live.reserved)==null,"首次观察零写入");
            live.bag.set(7,new Stack("clock-2",1,1,64));
            GenericFluidTransfer.Request request=transfer.pollPrepare("task","snapshot","moving","episode",1,3,1,0,live.address,direction,2,"5:water:null",1000,live.reserved);
            check(request!=null&&"clock-2".equals(request.backpackBefore.get(7).item),"准备采用最新完整背包");
            live.bag.set(7,new Stack("clock-3",1,1,64));
            check(request.compatibleBackpack(live.bag)&&!GenericFluidTransfer.Request.fromData(request.toData()).compatibleBackpack(live.bag),
                    "仅本次现场候选能据最新无关实物继续");
            GenericFluidTransfer.Result result=transfer.execute(request,data->{check(request.toData().equals(data),"WAL 保留原始请求");live.persisted=true;});
            check(result.confirmed&&"clock-3".equals(result.backpackAfter.get(7).item)&&live.fills+live.drains==1,"无关物品在等待落盘时更新，不影响装排液与拆栈");
            check(GenericFluidTransfer.Result.fromData(result.evidence).evidence.equals(result.evidence),"原请求及实际操作基线完整往返");
            Map<String,Object> forged=new LinkedHashMap<>(result.evidence);
            forged.put("operationBefore",request.toData().get("backpackBefore"));
            reject(()->GenericFluidTransfer.Result.fromData(forged),"不同操作前后基线不能伪装成守恒");
            Fake callback=new Fake(direction);callback.bag.set(7,new Stack("clock-1",1,1,64));
            GenericFluidTransfer guarded=new GenericFluidTransfer(callback);GenericFluidTransfer.Request original=prepare(guarded,callback);
            GenericFluidTransfer.Result invalid=guarded.execute(original,data->{
                callback.persisted=true;callback.bag.set(7,new Stack("clock-2",1,1,64));
            });
            check(!invalid.confirmed&&callback.fills+callback.drains+callback.replaces==0,"同刻首次 pending 回调修改无关物品不得当作片间更新");
            for(int slot:new int[]{0,2,8,9}){
                Fake stale=new Fake(direction);stale.bag.set(2,new Stack(stale.bag.get(2).item,2,64,64));
                GenericFluidTransfer blocked=new GenericFluidTransfer(stale);GenericFluidTransfer.Request pending=prepare(blocked,stale);
                stale.bag.set(slot,new Stack(slot==9?"clock":slot==8?"new-book":"changed",1,1,64));
                try{
                    blocked.execute(pending,data->stale.persisted=true);
                    throw new AssertionError("容器、返还槽、占用或预留变化不能沿用旧请求");
                }catch(GenericFluidTransfer.CandidateChangedException expected){checks++;}
                check(!blocked.needsRescan()&&stale.fills+stale.drains+stale.replaces==0,"相关变化只在真实写入前允许重查");
            }
            for(boolean old:new boolean[]{false,true}){
                Fake stale=new Fake(direction);stale.bag.set(7,new Stack(old?"other-carrier":"clock",1,1,64));
                GenericFluidTransfer blocked=new GenericFluidTransfer(stale);GenericFluidTransfer.Request pending=prepare(blocked,stale);
                stale.bag.set(7,new Stack(old?"clock":"other-carrier",1,1,64));
                try{
                    blocked.execute(pending,data->stale.persisted=true);
                    throw new AssertionError("旧或新物品实际为容器时必须先重新核算");
                }catch(GenericFluidTransfer.CandidateChangedException expected){checks++;}
                check(stale.fills+stale.drains+stale.replaces==0&&!blocked.needsRescan(),"其它容器变化不触碰本次端口");
            }
        }
        Fake half=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);half.bag.set(7,new Stack("clock-1",1,1,64));
        GenericFluidTransfer guarded=new GenericFluidTransfer(half);GenericFluidTransfer.Request before=prepare(guarded,half);
        half.bag.set(7,new Stack("clock-2",1,1,64));half.failure=3;
        GenericFluidTransfer.Result unknown=guarded.execute(before,data->half.persisted=true);
        check(!unknown.confirmed&&guarded.needsRescan()&&half.fills==1&&half.replaces==0
                &&GenericFluidTransfer.Result.fromData(unknown.evidence).evidence.equals(unknown.evidence),"操作基线刷新后原生半写保留完整 UNKNOWN 证据");
        reject(()->guarded.execute(before,data->{}),"刷新后半写禁止重试");
    }
    private static void inputCleanup()throws Exception {
        Fake current=new Fake(GenericFluidTransfer.Direction.SEPARATE_INPUT_TANK_TO_CARRIER);
        current.outputName="water";current.outputAmount=1000;
        GenericFluidTransfer transfer=new GenericFluidTransfer(current);
        check(transfer.pollInputCleanupTank(current.address,true).amountMb==1000,"同机单独输出罐不能计作待清理旧液");
        GenericFluidTransfer.Request request=prepare(transfer,current);
        check(GenericFluidTransfer.Request.fromData(request.toData()).direction==current.direction,"独立输入罐要求保存在原请求方向");
        check(transfer.execute(request,data->current.persisted=true).confirmed&&current.tankAmount==0&&current.outputAmount==1000,
                "只抽本轮已证输入罐，同身份输出留原处");
        Fake wrong=new Fake(current.direction);wrong.outputName="water";wrong.outputAmount=1000;wrong.failure=16;
        GenericFluidTransfer protectedTransfer=new GenericFluidTransfer(wrong);
        GenericFluidTransfer.Request guarded=prepare(protectedTransfer,wrong);
        check(!protectedTransfer.execute(guarded,data->wrong.persisted=true).confirmed&&wrong.replaces==0&&protectedTransfer.needsRescan(),
                "错误排到同身份输出即使总量守恒也记未知，绝不生成满容器");
        Fake single=new Fake(current.direction);single.separateOutputAvailable=false;
        GenericFluidTransfer unsupported=new GenericFluidTransfer(single);
        reject(()->unsupported.pollInputCleanupTank(single.address,true),"同机共用罐无法同时承担清理和收货");
        check(single.drains==0&&single.replaces==0,"共用罐阻塞发生在真实排液前");
    }
    private static Fake fullCells(){
        Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);
        fake.bag.set(0,new Stack("empty",56,64,64));fake.bag.set(1,new Stack("empty",60,64,64));
        fake.bag.set(2,new Stack("filled",8,64,64));
        for(int i=0;i<36;i++){if(fake.bag.get(i).count==0){fake.bag.set(i,new Stack("other-"+i,1,64,64));}}
        return fake;
    }
    private static void emptyReturnMerges()throws Exception {
        for(boolean poll:new boolean[]{false,true}){
            Fake fake=fullCells();fake.tankName="chlorine";fake.capacity=8000;
            GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
            for(int i=0;i<8;i++){
                String id="chlorine-"+i;
                GenericFluidTransfer.Request request;
                if(poll){
                    check(transfer.pollPrepare("task","snapshot",id,"episode",1,3,i,0,fake.address,fake.direction,2,"8:chlorine:null",1000,fake.reserved)==null,
                            "单人分片首轮只读");
                    request=transfer.pollPrepare("task","snapshot",id,"episode",1,3,i,0,fake.address,fake.direction,2,"8:chlorine:null",1000,fake.reserved);
                }else{
                    request=transfer.prepare("task","snapshot",id,"episode",1,3,i,0,fake.address,fake.direction,2,"8:chlorine:null",1000,fake.reserved);
                }
                check(request.carrierSlot==(i<7?0:2)&&request.schemaVersion==(i<7?4:2),"拆栈优先合堆，最后一件沿用原槽返还");
                check(GenericFluidTransfer.Request.fromData(request.toData()).toData().equals(request.toData()),"空载体返还请求身份完整往返");
                if(i==0){
                    Map<String,Object> old=new LinkedHashMap<>(request.toData());old.put("schemaVersion",3);
                    reject(()->GenericFluidTransfer.Request.fromData(old),"旧 schema3 不得改释为注液合堆");
                }
                fake.persisted=false;
                GenericFluidTransfer.Result confirmed=transfer.execute(request,data->{check(data.equals(request.toData()),"合堆前冻结双槽和整罐");fake.persisted=true;});
                check(confirmed.confirmed&&GenericFluidTransfer.Result.fromData(confirmed.evidence).confirmed,"逐个单元确认，回放守恒");
            }
            check(fake.tankAmount==8000&&fake.fills==8&&fake.bag.get(0).count==63&&fake.bag.get(1).count==60
                    &&fake.bag.get(2).item.equals("empty")&&fake.bag.get(2).count==1,"满包注液 8000 mB，空单元 116 变 124");
        }
        Fake skipped=fullCells();skipped.reserved.set(0,1);
        GenericFluidTransfer.Request other=prepare(new GenericFluidTransfer(skipped),skipped);
        check(other.carrierSlot==1,"私人物品堆不能合并返还物");
        Map<String,Object> forged=new LinkedHashMap<>(other.toData());forged.put("carrierSlot",0);
        reject(()->GenericFluidTransfer.Request.fromData(forged),"授权不能通过换合堆位置扩大");
        skipped.bag.set(1,new Stack("empty-other-tag",60,64,64));
        reject(()->prepare(new GenericFluidTransfer(skipped),skipped),"异标签和私人物品均不得相加");
        skipped.bag.set(1,new Stack("empty",1,1,64));
        reject(()->prepare(new GenericFluidTransfer(skipped),skipped),"不可堆叠容器不能接收返还");
        skipped.bag.set(1,new Stack("empty",60,64,60));
        reject(()->prepare(new GenericFluidTransfer(skipped),skipped),"返还不能超过该槽上限");
        Fake partial=fullCells();partial.partial=true;partial.bag.set(1,new Stack("half-filled",1,64,64));
        reject(()->prepare(new GenericFluidTransfer(partial),partial),"余液不可误作空载体合堆");
        Fake denied=fullCells();denied.mergeAllowed=false;
        try{prepare(new GenericFluidTransfer(denied),denied);throw new AssertionError("原生拒绝合堆时不借未授权位置");}
        catch(GenericFluidTransfer.ReturnMergeDeniedException expected){checks++;}
        denied.bag.set(17,new Stack(null,0,64,64));
        check(prepare(new GenericFluidTransfer(denied),denied).carrierSlot==17,"原生拒绝合堆后优先用现成空格");
        check(denied.fills==0&&denied.setterWrites==0,"原生拒绝零写入");
        Fake changed=fullCells();GenericFluidTransfer kernel=new GenericFluidTransfer(changed);
        GenericFluidTransfer.Request request=prepare(kernel,changed);changed.mergeAllowed=false;
        check(!kernel.execute(request,data->changed.persisted=true).confirmed&&changed.fills==0,"WAL 后撤权不可注液");
        Fake half=fullCells();half.failure=13;
        GenericFluidTransfer transfer=new GenericFluidTransfer(half);GenericFluidTransfer.Request pending=prepare(transfer,half);
        GenericFluidTransfer.Result unknown=transfer.execute(pending,data->half.persisted=true);
        check(!unknown.confirmed&&half.fills==1&&half.setterWrites==1&&"callback-item".equals(half.bag.get(0).item),
                "首写后回调改变目标栈，保留现场且不覆盖");
        check(!GenericFluidTransfer.Result.fromData(unknown.evidence).confirmed,"半写回放仍为未知");
        reject(()->transfer.execute(pending,data->{}),"合堆未知结果禁止重发");
    }
    private static void filledResultMerges()throws Exception {
        Fake singleLimit=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);
        singleLimit.bag.set(2,new Stack("empty",1,1,64));singleLimit.bag.set(4,new Stack("filled",60,64,64));
        GenericFluidTransfer singleKernel=new GenericFluidTransfer(singleLimit);GenericFluidTransfer.Request single=prepare(singleKernel,singleLimit);
        check(single.schemaVersion==3&&single.expectedBackpack().get(2).stackLimit==64,"源单件不可叠物清空后使用真实空槽64上限");
        GenericFluidTransfer.Result singleResult=singleKernel.execute(single,data->{singleLimit.persisted=true;});
        check(singleResult.confirmed&&singleLimit.bag.get(2).count==0&&singleLimit.bag.get(2).stackLimit==64&&singleLimit.bag.get(4).count==61,
                "不可叠空件装液后可叠结果合堆成功，不误记未知");
        Map<String,Object> negative=new LinkedHashMap<String,Object>(single.toData());
        @SuppressWarnings("unchecked") List<Object> rows=new ArrayList<Object>((List<Object>)negative.get("backpackBefore"));
        Map<String,Object> negativeStack=new LinkedHashMap<String,Object>(single.backpackBefore.get(single.sourceSlot).toData());
        negativeStack.put("count",-1);rows.set(single.sourceSlot,negativeStack);negative.put("backpackBefore",rows);
        reject(()->GenericFluidTransfer.Request.fromData(negative),"schema3存档负槽数量不能通过Stack结构验证");
        for(int count:new int[]{1,32}){
            Fake fake=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);
            fake.bag.set(2,new Stack("empty",count,64,64));fake.bag.set(4,new Stack("filled",60,64,64));fake.bag.set(5,new Stack("filled",2,64,64));
            for(int slot=0;slot<36;slot++){if(fake.bag.get(slot).count==0){fake.bag.set(slot,new Stack("occupied-"+slot,1,64,64));}}
            GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
            check(request.schemaVersion==3&&request.sourceSlot==2&&request.carrierSlot==4,"新装结果优先原有同身份余位堆，单件源也合堆");
            check(request.expectedBackpack().get(2).count==count-1&&request.expectedBackpack().get(4).count==61,"同事务源减一目标加一");
            check(GenericFluidTransfer.Request.fromData(request.toData()).toData().equals(request.toData()),"schema3往返不改身份和数量");
            GenericFluidTransfer.Result result=transfer.execute(request,data->{fake.persisted=true;});
            check(result.confirmed&&fake.tankAmount==0&&fake.bag.get(4).count==61&&fake.bag.get(5).count==2,"只合并新装一件，不整理已有散堆");
            check(fake.bag.get(2).count==count-1&&GenericFluidTransfer.Result.fromData(result.evidence).confirmed,"单件或多件源和合堆确认均守恒");
        }
        Fake exclusions=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);exclusions.bag.set(2,new Stack("empty",2,64,64));
        exclusions.bag.set(0,new Stack("filled-other-nbt",1,64,64));exclusions.bag.set(1,new Stack("filled",64,64,64));
        exclusions.bag.set(3,new Stack("filled",1,64,64));exclusions.reserved.set(3,1);exclusions.bag.set(4,new Stack("filled",1,1,64));
        exclusions.bag.set(5,new Stack("filled",3,64,64));
        GenericFluidTransfer transfer=new GenericFluidTransfer(exclusions);GenericFluidTransfer.Request chosen=prepare(transfer,exclusions);
        check(chosen.carrierSlot==5,"异身份、已满、private、不可堆叠容器均不合堆");
        Map<String,Object> forged=new LinkedHashMap<String,Object>(chosen.toData());forged.put("carrierSlot",3);
        final Map<String,Object> privateTarget=forged;
        reject(()->GenericFluidTransfer.Request.fromData(privateTarget),"schema3不能增加private堆");
        forged=new LinkedHashMap<String,Object>(chosen.toData());forged.put("carrierSlot",0);final Map<String,Object> mismatch=forged;
        reject(()->GenericFluidTransfer.Request.fromData(mismatch),"schema3完整结果身份不符拒绝");
        for(int failure:new int[]{12,13,14}){
            Fake half=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);half.bag.set(2,new Stack("empty",1,64,64));half.bag.set(4,new Stack("filled",10,64,64));half.failure=failure;
            GenericFluidTransfer kernel=new GenericFluidTransfer(half);GenericFluidTransfer.Request request=prepare(kernel,half);
            GenericFluidTransfer.Result result=kernel.execute(request,data->{half.persisted=true;});
            check(!result.confirmed&&half.setterWrites==1&&half.bag.get(2).count==0,"合堆首写后异常停止，不继续覆盖目标："+failure);
            check(failure==13?"callback-item".equals(half.bag.get(4).item):half.bag.get(4).count==10,"目标原堆或回调新物保留："+failure);
            check(GenericFluidTransfer.Result.fromData(result.evidence).evidence.equals(result.evidence),"合堆半写unknown证据完整往返");
            reject(()->kernel.execute(request,data->{}),"合堆unknown禁止重发");
        }
    }
    private static void nativeDirectionChanges()throws Exception {
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            for(boolean preparation:new boolean[]{false,true}){
                Fake fake=new Fake(direction);fake.nativeDirection=true;
                GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=null;
                if(preparation){
                    check(transfer.pollPrepare("task","snapshot","native-short","episode",1,3,1,0,fake.address,direction,2,"5:water:null",1000,fake.reserved)==null,"方向原生模型初始准备足量");
                }else{request=prepare(transfer,fake);}
                fake.tankAmount=direction!=GenericFluidTransfer.Direction.CARRIER_TO_TANK?0:4000;
                try{
                    if(preparation){transfer.pollPrepare("task","snapshot","native-short","episode",1,3,1,0,fake.address,direction,2,"5:water:null",1000,fake.reserved);}
                    else{transfer.execute(request,data->fake.persisted=true);}
                    throw new AssertionError("空罐canDrain=false或满罐canFill=false应取消旧候选");
                }catch(GenericFluidTransfer.CandidateChangedException expected){checks++;}
                check(fake.permittedCalls==1&&!transfer.needsRescan(),"实际调用原生方向观察，false不伪装成执行许可");
                check(fake.fills+fake.drains+fake.replaces==0,"方向false旧候选零真实写入");
            }
            Fake fresh=new Fake(direction);GenericFluidTransfer strict=new GenericFluidTransfer(fresh);
            GenericFluidTransfer.Request request=prepare(strict,fresh);fresh.failure=11;
            check(!strict.execute(request,data->fresh.persisted=true).confirmed&&strict.needsRescan(),"内容未变化的新鲜候选撤权仍UNKNOWN停止");
            check(fresh.fills+fresh.drains+fresh.replaces==0,"新鲜方向撤权零实际写入");
            Fake throwing=new Fake(direction);GenericFluidTransfer broken=new GenericFluidTransfer(throwing);
            GenericFluidTransfer.Request prior=prepare(broken,throwing);throwing.tankAmount+=500;throwing.failure=15;
            check(!broken.execute(prior,data->throwing.persisted=true).confirmed&&broken.needsRescan(),"过时分支方向调用抛错不能记为可重试取消");
        }
    }
    private static void initiallyInsufficient()throws Exception {
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            for(boolean exhausted:new boolean[]{false,true}){
                Fake fake=new Fake(direction);fake.strictSample=true;fake.nativeDirection=true;
                fake.tankAmount=direction!=GenericFluidTransfer.Direction.CARRIER_TO_TANK?(exhausted?0:500):(exhausted?4000:3500);
                GenericFluidTransfer transfer=new GenericFluidTransfer(fake);boolean obsolete=false;
                try{transfer.pollPrepare("task","snapshot","first-short","episode",1,3,1,0,fake.address,direction,2,"5:water:null",1000,fake.reserved);}
                catch(GenericFluidTransfer.CandidateChangedException expected){obsolete=true;}
                check(obsolete&&!transfer.needsRescan(),"首次完整观察已不足或耗尽只取消本轮只读准备："+direction+"/"+exhausted);
                check(fake.candidateCalls==0&&fake.fills+fake.drains+fake.replaces==0,"首次不足不构造样本或取得实物操作资格");
                fake.tankAmount=direction!=GenericFluidTransfer.Direction.CARRIER_TO_TANK?1500:0;
                check(transfer.pollPrepare("task","snapshot","first-restored","episode",1,3,1,0,fake.address,direction,2,"5:water:null",1000,fake.reserved)==null,"首次不足结束后允许新身份重新观察");
                transfer.discardRead();
            }
        }
    }
    private static void depletedPreparation()throws Exception {
        for(int changed=0;changed<3;changed++){
            for(boolean denied:new boolean[]{false,true}){
                Fake fake=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);fake.strictSample=true;fake.nativeDirection=true;
                GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
                check(transfer.pollPrepare("task","snapshot","preparing","episode",1,3,1,0,fake.address,fake.direction,2,"5:water:null",1000,fake.reserved)==null,"初始足量观察等待下片");
                if(changed==0){fake.tankAmount=0;}else if(changed==1){fake.tankAmount=500;}else{fake.tankName="lava";}
                if(denied){fake.failure=11;}
                boolean obsolete=false,rejected=false;
                try{transfer.pollPrepare("task","snapshot","preparing","episode",1,3,1,0,fake.address,fake.direction,2,"5:water:null",1000,fake.reserved);}
                catch(GenericFluidTransfer.CandidateChangedException expected){obsolete=true;}
                catch(IllegalStateException expected){rejected=true;}
                check(obsolete&&!rejected,"准备内容已变化时方向false仍只取消零动作旧候选");
                check(fake.fills+fake.drains+fake.replaces==0&&!transfer.needsRescan(),"准备取消零写且尚无WAL/UNKNOWN");
                if(!denied){
                    fake.tankName="water";fake.tankAmount=1500;
                    check(transfer.pollPrepare("task","snapshot","next-preparing","episode",1,3,1,0,fake.address,fake.direction,2,"5:water:null",1000,fake.reserved)==null,"恢复来液后能开始新只读准备");
                    transfer.discardRead();
                }
            }
        }
    }
    private static void depletedBeforeWrite()throws Exception {
        for(int changed=0;changed<2;changed++){
            for(boolean denied:new boolean[]{false,true}){
                Fake fake=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);fake.strictSample=true;fake.nativeDirection=true;
                GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
                if(changed==0){fake.tankAmount=0;}else{fake.tankName="lava";}
                if(denied){fake.failure=11;}
                int derivations=fake.candidateCalls;
                try{transfer.execute(request,data->fake.persisted=true);throw new AssertionError("已耗尽或换种只取消原未执行候选");}
                catch(GenericFluidTransfer.CandidateChangedException expected){checks++;}
                check(!transfer.needsRescan(),"内容已变化且方向false仍只取消旧候选，不产生UNKNOWN或新执行许可");
                check(fake.candidateCalls==derivations,"已过期候选不再从当前罐体取样");
                check(fake.fills+fake.drains+fake.replaces==0,"已耗尽、换种或撤权时填排与载体零写入");
            }
        }
    }
    private static void physicalBinding()throws Exception {
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            for(boolean differentContents:new boolean[]{false,true}){
                Fake fake=new Fake(direction);GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
                GenericFluidTransfer.Request request=prepare(transfer,fake);fake.replaced=true;
                if(differentContents){fake.tankAmount+=500;}
                GenericFluidTransfer.Result result=transfer.execute(request,data->fake.persisted=true);
                check(!result.confirmed&&transfer.needsRescan(),"WAL期间同址替换物理端口应停止，即使布局与内容相同："+direction+"/"+differentContents);
                check(fake.fills+fake.drains+fake.replaces==0,"替换端口不能取得原请求执行资格");
            }
            Fake channel=new Fake(direction);GenericFluidTransfer switched=new GenericFluidTransfer(channel);
            GenericFluidTransfer.Request request=prepare(switched,channel);channel.storage=new Object();
            GenericFluidTransfer.Result rejected=switched.execute(request,data->channel.persisted=true);
            check(!rejected.confirmed&&channel.fills+channel.drains+channel.replaces==0,
                    "外壳和液量相同，频道换绑仍在真实写入前终止");
            Fake restored=new Fake(direction);GenericFluidTransfer transfer=new GenericFluidTransfer(restored);
            GenericFluidTransfer.Request live=prepare(transfer,restored),parsed=GenericFluidTransfer.Request.fromData(live.toData());
            check(parsed.toData().equals(live.toData()),"历史请求协议与证据仍可无损解析");
            final int[] pendingCalls={0};
            reject(()->transfer.execute(parsed,data->pendingCalls[0]++),"解析历史请求不能恢复现场执行资格");
            check(restored.fills+restored.drains+restored.replaces==0&&pendingCalls[0]==0,"记录解析不授予重新落盘或填排权限");
        }
    }
    private static void obsoleteBeforeWrite()throws Exception {
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            Fake fake=new Fake(direction);GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
            GenericFluidTransfer.Request request=prepare(transfer,fake);fake.tankAmount+=500;
            try{transfer.execute(request,data->fake.persisted=true);throw new AssertionError("过期候选须报告尚未执行");}
            catch(GenericFluidTransfer.CandidateChangedException expected){checks++;}
            check(fake.fills+fake.drains+fake.replaces==0&&!transfer.needsRescan(),"过期候选零真实写且不置UNKNOWN");
            GenericFluidTransfer.Request refreshed=transfer.prepare("task","snapshot","fresh-action","episode",1,3,2,0,fake.address,direction,2,"5:water:null",1000,fake.reserved);
            check(transfer.execute(refreshed,data->fake.persisted=true).confirmed,"新观察及新动作身份可正常提交");
            Fake denied=new Fake(direction);GenericFluidTransfer blocked=new GenericFluidTransfer(denied);
            GenericFluidTransfer.Request original=prepare(blocked,denied);denied.tankAmount+=500;denied.failure=11;
            try{blocked.execute(original,data->denied.persisted=true);throw new AssertionError("内容和方向同时变化须取消原零动作请求");}
            catch(GenericFluidTransfer.CandidateChangedException expected){checks++;}
            check(!blocked.needsRescan(),"取消过时请求不授予新方向权限");
            check(denied.fills+denied.drains+denied.replaces==0,"权限拒绝仍零写");
        }
        Fake changed=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);GenericFluidTransfer transfer=new GenericFluidTransfer(changed);
        GenericFluidTransfer.Request request=prepare(transfer,changed);changed.tankAmount=500;changed.bag.set(9,new Stack("late-private",1,64,64));
        try{transfer.execute(request,data->changed.persisted=true);throw new AssertionError("罐体和背包同时变化不能沿用旧请求");}
        catch(GenericFluidTransfer.CandidateChangedException expected){checks++;}
        check(!transfer.needsRescan()&&changed.fills+changed.drains+changed.replaces==0,"罐体和空位在首次写入前变化，可明确确认零动作");
    }
    private static void dynamicPreparation()throws Exception {
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            Fake fake=new Fake(direction);GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
            GenericFluidTransfer.Request request=null;
            for(int tick=0;tick<20&&request==null;tick++){
                fake.tankAmount=1500+tick;
                request=transfer.pollPrepare("task","snapshot","dynamic-action","episode",1,3,1,0,fake.address,direction,2,"5:water:null",1000,fake.reserved);
            }
            check(request!=null&&request.tanksBefore.get(0).amountMb==fake.tankAmount,"持续来液的准备冻结最后同tick数量");
            check(fake.fills+fake.drains+fake.replaces==0,"变化观察和准备零实际写入");
            check(transfer.execute(request,data->fake.persisted=true).confirmed,"当前候选仍完成一次联合提交");
        }
    }
    private static void pollingPreparation()throws Exception {
        Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
        GenericFluidTransfer.Request request=null;
        for(int tick=0;tick<10&&request==null;tick++){
            request=transfer.pollPrepare("task","snapshot","poll-action","episode",1,3,1,0,fake.address,fake.direction,2,"5:water:null",1000,fake.reserved);
            check(fake.fills==0&&fake.drains==0&&fake.replaces==0,"分片准备不改实物");
        }
        check(request!=null&&request.actionId.equals("poll-action"),"完整准备保留同一action身份");
        GenericFluidTransfer.Result result=transfer.execute(request,data->fake.persisted=true);
        check(result.confirmed&&fake.fills==1&&fake.replaces==1,"准备后联合提交填排和载体各一次");
        GenericFluidTransfer.Request completed=request;
        reject(()->transfer.execute(completed,data->{}),"分片准备请求完成后仍不重发");
        Fake wrong=new Fake(GenericFluidTransfer.Direction.TANK_TO_CARRIER);GenericFluidTransfer pending=new GenericFluidTransfer(wrong);
        check(pending.pollPrepare("task","snapshot","fixed","episode",1,3,1,0,wrong.address,wrong.direction,2,"5:water:null",1000,wrong.reserved)==null,"尚未完成返回busy");
        reject(()->pending.pollPrepare("task","snapshot","changed","episode",1,3,1,0,wrong.address,wrong.direction,2,"5:water:null",1000,wrong.reserved),"等待期间动作身份变化拒绝");
        pending.discardRead();check(wrong.fills==0&&wrong.drains==0,"丢弃准备零动作");
    }
    private static void stacked()throws Exception {
        for(GenericFluidTransfer.Direction direction:GenericFluidTransfer.Direction.values()){
            Fake fake=new Fake(direction);fake.bag.set(2,new Stack(direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?"filled":"empty",32,64,64));
            GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
            check(request.schemaVersion==2&&request.sourceSlot==2&&request.carrierSlot==0,"堆叠容器冻结源槽和独立返还槽");
            check(request.unitBefore().count==1&&request.unitBefore().item.equals(fake.bag.get(2).item),"整叠来源只取得单件身份");
            check(request.expectedBackpack().get(2).count==31&&request.expectedBackpack().get(0).count==1,"期望背包保留31件并派生1件");
            GenericFluidTransfer.Result result=transfer.execute(request,data->{check(data.equals(request.toData()),"堆叠pending冻结完整双槽结果");fake.persisted=true;});
            check(result.confirmed&&fake.bag.get(2).count==31&&fake.bag.get(0).item.equals(direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?"empty":"filled"),"堆叠单件投入或取液守恒");
            check(fake.bag.get(8).item.equals("private-book")&&fake.bag.get(8).count==1,"堆叠操作保留其它private槽");
            check(GenericFluidTransfer.Result.fromData(result.evidence).evidence.equals(result.evidence),"堆叠确认结果完整往返");
        }
        Fake half=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);half.bag.set(2,new Stack("filled",32,64,64));half.failure=12;
        GenericFluidTransfer transfer=new GenericFluidTransfer(half);GenericFluidTransfer.Request request=prepare(transfer,half);
        GenericFluidTransfer.Result result=transfer.execute(request,data->{half.persisted=true;});
        check(!result.confirmed&&result.actualMb==1000&&half.bag.get(2).count==31&&half.bag.get(0).count==0,"双槽写一半异常保留实际效果UNKNOWN");
        check(GenericFluidTransfer.Result.fromData(result.evidence).evidence.equals(result.evidence),"半写UNKNOWN证据可重放保留");
        int writes=half.fills+half.replaces;reject(()->transfer.execute(request,data->{}),"半写UNKNOWN不得重发");
        check(half.fills+half.replaces==writes,"UNKNOWN重试零额外写");
    }
    private static void setterCallbacks()throws Exception {
        for(int failure:new int[]{13,14}){
            Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);fake.bag.set(2,new Stack("filled",32,64,64));fake.failure=failure;
            GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
            GenericFluidTransfer.Result result=transfer.execute(request,data->{fake.persisted=true;});
            check(!result.confirmed&&transfer.needsRescan()&&result.actualMb==1000,"首setter回调改变联合资源进入UNKNOWN："+failure);
            check(fake.setterWrites==1&&fake.bag.get(2).count==31,"只写源余量，不继续写返还结果："+failure);
            if(failure==13){check("callback-item".equals(fake.bag.get(request.carrierSlot).item),"首setter加入返还槽的物品没有被覆盖");}
            else{check("callback-item".equals(fake.bag.get(9).item)&&fake.bag.get(request.carrierSlot).count==0,"首setter改变别槽后保留现场，不生成返还物");}
            check(GenericFluidTransfer.Result.fromData(result.evidence).evidence.equals(result.evidence),"setter回调UNKNOWN保存完整实际证据："+failure);
            int writes=fake.setterWrites+fake.fills;reject(()->transfer.execute(request,data->{}),"setter回调UNKNOWN禁止重发");
            check(fake.setterWrites+fake.fills==writes,"setter回调UNKNOWN重试零额外写："+failure);
        }
    }
    private static void consumed()throws Exception {
        for(int count:new int[]{1,12}){
            Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);fake.consumed=true;fake.bag.set(2,new Stack("filled",count,64,64));
            GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
            check(request.carrierAfter.count==0&&request.carrierAfter.item==null,"正规消耗结果明确为空栈");
            GenericFluidTransfer.Result result=transfer.execute(request,data->{fake.persisted=true;});
            check(result.confirmed&&fake.bag.get(2).count==count-1,"消耗型仅减少1件不虚构空容器");
            check(GenericFluidTransfer.Result.fromData(result.evidence).confirmed,"消耗型确认codec兼容");
        }
        Fake full=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);full.consumed=true;full.bag.set(2,new Stack("filled",12,64,64));
        for(int slot=0;slot<36;slot++){if(full.bag.get(slot).count==0){full.bag.set(slot,new Stack("occupied-"+slot,1,64,64));}}
        GenericFluidTransfer transfer=new GenericFluidTransfer(full);GenericFluidTransfer.Request request=prepare(transfer,full);
        check(request.carrierSlot==2&&request.sourceSlot==2&&request.expectedBackpack().get(2).count==11,"满背包消耗型只递减原堆不占返还槽");
        GenericFluidTransfer.Result result=transfer.execute(request,data->{full.persisted=true;});
        check(result.confirmed&&full.bag.get(2).count==11&&full.bag.get(0).item.equals("occupied-0"),"满背包正规消耗成功并保留其它全部槽");
    }
    private static void partial()throws Exception {
        Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);fake.partial=true;fake.bag.set(2,new Stack("filled",32,64,64));
        GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
        GenericFluidTransfer.Request request=transfer.prepare("task","snapshot","partial","episode",1,3,1,0,fake.address,fake.direction,2,"5:water:null",500,fake.reserved);
        GenericFluidTransfer.Result result=transfer.execute(request,data->{fake.persisted=true;});
        check(result.confirmed&&fake.tankAmount==500&&fake.bag.get(2).count==31&&"half-filled".equals(fake.bag.get(request.carrierSlot).item),"32件中只取500mB，31件及单件余液保留");
        check(result.actualMb==500&&GenericFluidTransfer.Result.fromData(result.evidence).request.amountMb==500,"部分量按实际500mB确认且往返");
    }
    private static void fullBackpack()throws Exception {
        Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);fake.bag.set(2,new Stack("filled",32,64,64));
        for(int slot=0;slot<36;slot++){if(fake.bag.get(slot).count==0){fake.bag.set(slot,new Stack("occupied-"+slot,1,64,64));}}
        GenericFluidTransfer transfer=new GenericFluidTransfer(fake);reject(()->prepare(transfer,fake),"返还无空槽必须在pending前拒绝");
        check(fake.fills==0&&fake.drains==0&&fake.replaces==0&&!transfer.needsRescan(),"满背包规划失败零真实写且不制造UNKNOWN");
    }
    private static void privateAndMalformed()throws Exception {
        Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);fake.bag.set(2,new Stack("filled",32,64,64));
        GenericFluidTransfer transfer=new GenericFluidTransfer(fake);GenericFluidTransfer.Request request=prepare(transfer,fake);
        Map<String,Object> privateResult=new LinkedHashMap<String,Object>(request.toData());privateResult.put("carrierSlot",8);
        reject(()->GenericFluidTransfer.Request.fromData(privateResult),"private返还槽不能被覆盖");
        fake.reserved.set(2,1);reject(()->prepare(transfer,fake),"堆叠来源含private不消耗");
        Map<String,Object> missing=new LinkedHashMap<String,Object>(request.toData());missing.remove("sourceSlot");reject(()->GenericFluidTransfer.Request.fromData(missing),"schema2缺sourceSlot拒绝");
        Map<String,Object> extra=new LinkedHashMap<String,Object>(request.toData());extra.put("hidden",1);reject(()->GenericFluidTransfer.Request.fromData(extra),"schema2未知字段拒绝");
        Map<String,Object> same=new LinkedHashMap<String,Object>(request.toData());same.put("carrierSlot",request.sourceSlot);reject(()->GenericFluidTransfer.Request.fromData(same),"schema2整叠同槽变形拒绝");
        Map<String,Object> outside=new LinkedHashMap<String,Object>(request.toData());outside.put("sourceSlot",36);reject(()->GenericFluidTransfer.Request.fromData(outside),"schema2源槽越界拒绝");
        Map<String,Object> future=new LinkedHashMap<String,Object>(request.toData());future.put("schemaVersion",3);reject(()->GenericFluidTransfer.Request.fromData(future),"未来版本拒绝");
        Map<String,Object> after=new LinkedHashMap<String,Object>(request.toData());after.put("carrierAfter",new Stack("empty",2,64,64).toData());reject(()->GenericFluidTransfer.Request.fromData(after),"派生多件结果拒绝");
    }
    private static void legacy()throws Exception {
        Fake fake=new Fake(GenericFluidTransfer.Direction.CARRIER_TO_TANK);GenericFluidTransfer transfer=new GenericFluidTransfer(fake);
        GenericFluidTransfer.Request current=prepare(transfer,fake);Map<String,Object> data=new LinkedHashMap<String,Object>(current.toData());
        data.put("schemaVersion",1);data.remove("sourceSlot");GenericFluidTransfer.Request old=GenericFluidTransfer.Request.fromData(data);
        check(old.schemaVersion==1&&old.sourceSlot==old.carrierSlot&&old.toData().equals(data),"schema1同槽请求不静默升级可完整往返");
        reject(()->transfer.execute(old,scope->{fake.persisted=true;}),"schema1历史记录不得取得新的执行资格");
        check(fake.fills+fake.drains+fake.replaces==0,"schema1证据解析保持零真实写入");
        GenericFluidTransfer.Result result=transfer.execute(current,scope->{fake.persisted=true;});
        Map<String,Object> legacyResult=new LinkedHashMap<String,Object>(result.evidence);legacyResult.put("request",data);
        check(result.confirmed&&GenericFluidTransfer.Result.fromData(legacyResult).request.schemaVersion==1,"schema1历史确认事实仍可核验解析");
        Map<String,Object> forged=new LinkedHashMap<String,Object>(data);forged.put("sourceSlot",1);reject(()->GenericFluidTransfer.Request.fromData(forged),"schema1不得借新字段改变含义");
    }
    private interface Operation {void run()throws Exception;}
    private static void reject(Operation operation,String reason)throws Exception {try{operation.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(reason);}
    private static GenericFluidTransfer.Request prepare(GenericFluidTransfer transfer,Fake fake)throws Exception {
        return transfer.prepare("task","snapshot","action","episode",1,3,1,0,fake.address,fake.direction,2,"5:water:null",1000,fake.reserved);
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements GenericFluidTransfer.Access {
        Object storage=new Object();final Object tile=new Object(),other=new Object();final GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,2,3);
        final GenericFluidTransfer.Direction direction;final List<Stack> bag=new ArrayList<Stack>();final List<Integer> reserved=new ArrayList<Integer>();
        int tankAmount,fills,drains,replaces,dirties,failure,setterWrites,candidateCalls,permittedCalls,outputAmount=200;
        boolean persisted,consumed,partial,replaced,strictSample,nativeDirection,separateOutputAvailable=true;
        String tankName="water",outputName="lava";
        int capacity=4000;
        boolean mergeAllowed=true;
        public boolean allowReturnMerge(GenericFluidTransfer.State state,int source,int target,GenericFluidTransfer.Candidate candidate){
            return mergeAllowed&&!partial;
        }
        Fake(GenericFluidTransfer.Direction direction){this.direction=direction;tankAmount=direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?0:1000;
            for(int i=0;i<36;i++){bag.add(new Stack(null,0,64,64));reserved.add(0);}bag.set(2,new Stack(direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?"filled":"empty",1,64,64));bag.set(8,new Stack("private-book",1,1,64));reserved.set(8,1);
        }
        public GenericFluidTransfer.State capture(GenericFluidPort.Address address){
            List<GenericFluidPort.Tank> tanks=new ArrayList<GenericFluidPort.Tank>();tanks.add(new GenericFluidPort.Tank(tankAmount==0?null:tankName,tankAmount==0?null:"null",tankAmount,capacity));
            tanks.add(new GenericFluidPort.Tank(outputAmount==0?null:outputName,outputAmount==0?null:"null",outputAmount,1000));
            return new GenericFluidTransfer.State(replaced||failure==8&&fills>0?other:tile,storage,bag,tanks,null);
        }
        public GenericFluidPort.Tank pollInputCleanupTank(GenericFluidPort.Address address,boolean requireSeparateOutput){
            if(requireSeparateOutput&&!separateOutputAvailable){throw new IllegalStateException("无法确认独立输入液罐");}
            return capture(address).tanks.get(0);
        }
        public GenericFluidTransfer.Candidate candidate(GenericFluidTransfer.State state,GenericFluidPort.Address address,GenericFluidTransfer.Direction direction,int slot,String identity,int amount){
            candidateCalls++;
            if(strictSample&&direction!=GenericFluidTransfer.Direction.CARRIER_TO_TANK
                    &&(tankAmount==0||!identity.equals(state.tanks.get(0).identity))){throw new IllegalArgumentException("当前真实端口没有匹配完整流体身份");}
            return new GenericFluidTransfer.Candidate(consumed?new Stack(null,0,64,64):new Stack(partial?"half-filled":direction==GenericFluidTransfer.Direction.CARRIER_TO_TANK?"empty":"filled",1,64,64),new GenericFluidPort.Tank(tankName,"null",amount,amount),null);
        }
        public boolean stable(GenericFluidTransfer.State state){return true;}
        public java.util.Set<String> carriers(GenericFluidTransfer.State state,List<Stack> previous){
            if("other-carrier".equals(state.backpack.get(7).item)&&(previous==null||!previous.get(7).sameValue(state.backpack.get(7)))){
                return Collections.singleton("other-carrier");
            }
            return Collections.emptySet();
        }
        public boolean candidateStable(GenericFluidTransfer.Candidate candidate){return failure!=7;}
        public boolean permitted(GenericFluidTransfer.State state,GenericFluidPort.Address address,GenericFluidTransfer.Direction direction,GenericFluidTransfer.Candidate candidate){
            permittedCalls++;
            if(failure==15){throw new IllegalStateException("原生方向查询异常");}
            return failure!=11&&(!nativeDirection||(direction!=GenericFluidTransfer.Direction.CARRIER_TO_TANK
                    ?tankAmount>0&&candidate.fluid.identity.equals(state.tanks.get(0).identity)
                    :tankAmount<4000&&(tankAmount==0||candidate.fluid.identity.equals(state.tanks.get(0).identity))));
        }
        public int fill(GenericFluidTransfer.State state,GenericFluidPort.Address address,GenericFluidTransfer.Candidate candidate)throws Exception {
            check(persisted,"真实fill前必须已持久pending");fills++;tankAmount+=failure==2?500:failure==4?1100:candidate.fluid.amountMb;
            if(failure==3){throw new ReflectiveOperationException("native fill wrote then threw");}
            if(failure==5){bag.set(8,new Stack(null,0,64,64));}
            return failure==2?500:candidate.fluid.amountMb;
        }
        public GenericFluidPort.Tank drain(GenericFluidTransfer.State state,GenericFluidPort.Address address,GenericFluidTransfer.Candidate candidate){
            check(persisted,"真实drain前必须已持久pending");drains++;
            if(failure==16){outputAmount-=candidate.fluid.amountMb;}else{tankAmount-=candidate.fluid.amountMb;}
            return new GenericFluidPort.Tank("water",failure==9?"compound{1:x=i1;}":"null",candidate.fluid.amountMb,candidate.fluid.amountMb);
        }
        public void replaceCarrier(GenericFluidTransfer.State state,int slot,GenericFluidTransfer.Candidate candidate){replaces++;bag.set(slot,candidate.after);}
        public void replaceCarrier(GenericFluidTransfer.State state,GenericFluidTransfer.Request request,GenericFluidTransfer.Candidate candidate)throws Exception {
            replaces++;
            GenericFluidTransfer.replacePlannedCarrier(this,state,request,candidate,(slot,remainder)->{
                Stack next=remainder?request.expectedBackpack().get(request.sourceSlot):request.expectedBackpack().get(request.carrierSlot);
                setterWrites++;bag.set(slot,next.count==0?new Stack(null,0,64,next.slotLimit):next);
                if(remainder&&failure==12){throw new ReflectiveOperationException("source changed before result write failed");}
                if(remainder&&failure==13){bag.set(request.carrierSlot,new Stack("callback-item",1,64,64));}
                if(remainder&&failure==14){bag.set(9,new Stack("callback-item",1,64,64));}
            });
        }
        public void dirty(GenericFluidTransfer.State state){dirties++;if(failure==6){tankAmount++;}}
    }
}
