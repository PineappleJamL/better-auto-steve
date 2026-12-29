package org.betterautosteve.inventory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/** 配置方向来自当前真实侧面能力；回调污染、未知和旧观察均不能冒充成功。 */
public final class GenericFluidDirectionConfigurationTest {
    private static int checks;
    private static Method capture;
    private GenericFluidDirectionConfigurationTest(){ }
    public static void main(String[] args)throws Exception {
        try{capture=GenericFluidPort.class.getMethod("capture",GenericFluidPort.Address.class,String.class,boolean.class);}
        catch(NoSuchMethodException absent){throw new AssertionError("配置只读捕获尚未核当前流体canFill/canDrain",absent);}
        Fake fake=new Fake();GenericFluidPort.Observation value=read(fake,true);
        check("5:water:null".equals(value.toData().get("checkedFluidIdentity")),"绑定方向证据保留完整计划流体身份");
        check(Boolean.TRUE.equals(value.toData().get("fillDirection"))&&Boolean.TRUE.equals(value.toData().get("directionAllowed")),"投入方向发布真实canFill结果");
        check(fake.calls==1&&fake.fill&&fake.side==3&&"water".equals(fake.name),"一次正规核验当前物理面及注册Fluid");
        fake=new Fake();fake.allowed=false;value=read(fake,false);
        check(Boolean.FALSE.equals(value.toData().get("fillDirection"))&&Boolean.FALSE.equals(value.toData().get("directionAllowed")),"来源canDrain=false可展示但不伪造允许");
        check(!fake.fill&&fake.calls==1,"来源查询一次canDrain而非canFill");
        fake=new Fake();fake.changeTank=true;reject(fake,"方向回调改变完整tank集合必须拒绝");
        fake=new Fake();fake.replaceTile=true;reject(fake,"方向回调替换tile必须拒绝");
        fake=new Fake();fake.denied=true;reject(fake,"方向未知必须拒绝");
        fake=new Fake();fake.lateReadTimeout=true;check(read(fake,true)!=null,"慢末次空tank读取仍完整核验成功");
        fake=new Fake();fake.latePassiveTimeout=true;check(read(fake,true)!=null,"慢末次权限回调不误杀合法观察");
        fake=new Fake();fake.lateReadReplace=true;reject(fake,"末次tank读取替换世界tile但旧tile字段有效仍须拒绝");
        fake=new Fake();fake.finalIdentityTimeout=true;check(read(fake,true)!=null,"慢末次映射守卫仍完成合法观察");
        GenericFluidPort.Observation old=new GenericFluidPort(new Fake(),"world").capture(new GenericFluidPort.Address("world",0,1,4,2,3));
        check(old.toData().get("directionAllowed")==null,"旧tank观察不授方向资格");
        String tagged="5:water:compound{1:k=string5000:"+String.join("",Collections.nCopies(5000,"x"))+";}";
        GenericFluidPort.Observation taggedObservation=(GenericFluidPort.Observation)capture.invoke(new GenericFluidPort(new Fake(),"world"),old.address,tagged,true);
        check(tagged.equals(taggedObservation.checkedFluidIdentity),"合法超过4096字符的原NBT身份完整保留，不缩小既有1MiB预算");
        for(String invalid:new String[]{"water","4:water:null","5:water:","05:water:null"}){
            try{capture.invoke(new GenericFluidPort(new Fake(),"world"),old.address,invalid,true);throw new AssertionError("畸形完整流体身份须拒绝");}
            catch(InvocationTargetException expected){check(expected.getCause() instanceof IllegalArgumentException,"畸形身份显式拒绝");}
        }
        System.out.println("GenericFluidDirectionConfigurationTest: "+checks+" checks passed");
    }
    private static GenericFluidPort.Observation read(Fake fake,boolean fill)throws Exception {
        try{return (GenericFluidPort.Observation)capture.invoke(new GenericFluidPort(fake,"world"),fake.address,"5:water:null",fill);}
        catch(InvocationTargetException error){Throwable cause=error.getCause();if(cause instanceof Exception){throw (Exception)cause;}throw error;}
    }
    private static void reject(Fake fake,String reason)throws Exception {
        try{read(fake,true);throw new AssertionError(reason);}catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements GenericFluidPort.Access {
        Object tile=new Object();final Object originalTile=tile;final GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,2,3);
        int calls,reads,passives,amount=1000,side;long now;String name;boolean fill,allowed=true,changeTank,replaceTile,denied,lateReadTimeout,latePassiveTimeout,lateReadReplace,finalIdentityTimeout;
        public long nanoTime(){return now;}
        public Object resolve(GenericFluidPort.Address at){return tile;}
        public List<GenericFluidPort.Tank> read(Object who,GenericFluidPort.Address at){
            reads++;if(lateReadReplace&&reads==3){tile=new Object();}if(lateReadTimeout){if(reads==3){now=50000001L;}return Collections.emptyList();}
            return Collections.singletonList(new GenericFluidPort.Tank("water","null",amount,2000));
        }
        public boolean passiveScope(Object who,GenericFluidPort.Address at){passives++;if(latePassiveTimeout&&passives==2){now=50000001L;}return who==originalTile;}
        public Object currentTile(GenericFluidPort.Address at){if(finalIdentityTimeout){now=50000001L;}return tile;}
        public boolean allows(Object who,GenericFluidPort.Address at,String registryName,boolean input)throws ReflectiveOperationException {
            calls++;side=at.side;name=registryName;fill=input;
            if(denied){throw new ReflectiveOperationException("方向未知");}
            if(changeTank){amount=900;}if(replaceTile){tile=new Object();}
            return allowed;
        }
    }
}
