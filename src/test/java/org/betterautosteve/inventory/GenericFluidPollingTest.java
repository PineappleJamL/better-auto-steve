package org.betterautosteve.inventory;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/** 慢原生回调只让读取让出，不能把完整合法结果变成超时失败。 */
public final class GenericFluidPollingTest {
    private static int checks;
    private GenericFluidPollingTest(){ }
    public static void main(String[] args)throws Exception {
        Method poll=GenericFluidPort.class.getMethod("pollCapture",GenericFluidPort.Address.class,String.class,boolean.class);
        Fake fake=new Fake();GenericFluidPort port=new GenericFluidPort(fake,"world");
        GenericFluidPort.Observation result=null;int turns=0;
        while(result==null&&turns++<40){result=(GenericFluidPort.Observation)poll.invoke(port,fake.address,"5:water:null",false);}
        check(result!=null&&turns>1&&fake.clock>50000000L,"累计超过50ms仍分片发布完整流体观察");
        check(result.tanks.get(0).amountMb==1000&&Boolean.TRUE.equals(result.directionAllowed),"方向与数量核验保持");
        Fake walking=new Fake();GenericFluidPort moving=new GenericFluidPort(walking,"world");
        GenericFluidPort.Observation observed=null;
        for(int i=0;i<12&&observed==null;i++){
            walking.position++;
            observed=moving.pollCapture(walking.address,"5:water:null",false);
        }
        check(observed!=null&&walking.position>1&&!walking.staleRead,"每片移动仍须以本片触及许可读取并发布完整结果");
        Fake shifted=new Fake();shifted.moveOnRead=true;GenericFluidPort unsafeRead=new GenericFluidPort(shifted,"world");
        boolean movedInCallback=false;
        try{for(int i=0;i<12;i++){if(unsafeRead.pollCapture(shifted.address,"5:water:null",false)!=null){break;}}}
        catch(IllegalStateException|ReflectiveOperationException expected){movedInCallback=true;}
        check(movedInCallback&&shifted.reads==1,"同片读取回调移动玩家仍须在本片拒绝");
        GenericFluidPort.Tank tank=result.tanks.get(0);
        GenericFluidPort.Tank reduced=tank.available(400);
        check(tank.available(1000)==tank&&reduced.amountMb==400&&reduced.identity.equals(tank.identity)
                &&reduced.capacityMb==tank.capacityMb&&tank.amountMb==1000,"扣除预留不改原快照、完整身份或容量");
        for(int amount:new int[]{-1,0,1001}){
            try{tank.available(amount);throw new AssertionError("可用余量越界");}
            catch(IllegalArgumentException expected){checks++;}
        }
        Fake full=new Fake();full.amount=full.capacity;full.structural=true;
        GenericFluidPort bound=new GenericFluidPort(full,"world");
        check(bound.pollBoundInput(full.address,"5:water:null")==null,"已绑定输入罐按现有原生预算分片");
        try{bound.pollCapture(full.address,"5:water:null",true);throw new AssertionError("只读容量读不能沿用为执行许可");}
        catch(ReflectiveOperationException expected){checks++;}
        GenericFluidPort.Observation capacity=null;
        for(int i=0;i<40&&capacity==null;i++){capacity=bound.pollBoundInput(full.address,"5:water:null");}
        check(capacity!=null&&Boolean.TRUE.equals(capacity.directionAllowed)&&capacity.tanks.get(0).amountMb==2000
                &&Boolean.FALSE.equals(bound.capture(full.address,"5:water:null",true).directionAllowed),
                "满输入罐可盘点，执行仍要求真实 canFill");
        int reads=fake.reads;
        check(port.capture(fake.address,"5:water:null",true).tanks.size()==1&&fake.reads>reads,"同步有界读取不因慢时钟拒绝合法结果");
        Fake changed=new Fake();GenericFluidPort invalid=new GenericFluidPort(changed,"world");
        poll.invoke(invalid,changed.address,"5:water:null",false);poll.invoke(invalid,changed.address,"5:water:null",false);changed.amount=900;
        GenericFluidPort.Observation changedResult=null;
        for(int i=0;i<40&&changedResult==null;i++){changedResult=(GenericFluidPort.Observation)poll.invoke(invalid,changed.address,"5:water:null",false);}
        check(changedResult!=null&&changedResult.tanks.get(0).amountMb==900,"跨片机器正常耗液发布当前完整观察");
        for(int kind=0;kind<3;kind++){
            Fake unsafe=new Fake();GenericFluidPort guarded=new GenericFluidPort(unsafe,"world");
            guarded.pollCapture(unsafe.address,"5:water:null",false);guarded.pollCapture(unsafe.address,"5:water:null",false);
            if(kind==0){unsafe.tile=new Object();}else if(kind==1){unsafe.capacity=3000;}else{unsafe.denied=true;}
            boolean rejected=false;
            try{for(int i=0;i<40;i++){if(guarded.pollCapture(unsafe.address,"5:water:null",false)!=null){break;}}}
            catch(IllegalStateException|ReflectiveOperationException expected){rejected=true;}
            check(rejected,"跨片端点替换、容量布局或权限变化仍拒绝："+kind);
        }
        Fake callback=new Fake();GenericFluidPort strict=new GenericFluidPort(callback,"world");callback.mutateDirection=true;
        boolean callbackRejected=false;
        try{for(int i=0;i<40;i++){if(strict.pollCapture(callback.address,"5:water:null",false)!=null){break;}}}
        catch(IllegalStateException|ReflectiveOperationException expected){callbackRejected=true;}
        check(callbackRejected,"同tick方向回调改变流体仍拒绝");
        Fake stopped=new Fake();GenericFluidPort discard=new GenericFluidPort(stopped,"world");
        poll.invoke(discard,stopped.address,"5:water:null",false);
        GenericFluidPort.class.getMethod("discardRead").invoke(discard);
        check(stopped.reads<=1,"取消纯读取不派发实物动作");
        System.out.println("GenericFluidPollingTest: "+checks+" checks passed");
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
    private static final class Fake implements GenericFluidPort.Access {
        Object tile=new Object();final GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,2,3);
        long clock;int amount=1000,reads,capacity=2000;boolean denied,mutateDirection,structural;
        public long nanoTime(){return clock;}
        int position,verified;boolean staleRead,moveOnRead;
        public Object resolve(GenericFluidPort.Address address){clock+=30000000L;verified=position;return tile;}
        public List<GenericFluidPort.Tank> read(Object who,GenericFluidPort.Address at){
            clock+=30000000L;reads++;staleRead|=position!=verified;if(moveOnRead){position++;}
            return Collections.singletonList(new GenericFluidPort.Tank("water","null",amount,capacity));
        }
        public boolean passiveScope(Object who,GenericFluidPort.Address at){clock+=30000000L;return who==tile&&!denied&&position==verified;}
        public boolean allows(Object who,GenericFluidPort.Address at,String name,boolean fill){clock+=30000000L;if(mutateDirection){amount--;}return !structural;}
        public boolean configuredSlot(Object who,GenericFluidPort.Address at,String name,boolean fill,List<GenericFluidPort.Tank> tanks){return structural&&fill;}
        public Object currentTile(GenericFluidPort.Address at){clock+=30000000L;return tile;}
    }
}
