package org.betterautosteve.inventory;

import java.util.Arrays;
import java.util.List;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;

public final class ServerStockReaderTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Access f=new Access();GenericFluidPort port=new GenericFluidPort(f,"world");
        List<Tank> found=ServerStockReader.fluids(port,f.address,null);
        check(found.size()==1&&found.get(0)==f.out,"抽取只返回获准的输出罐");
        f.input=true;
        found=ServerStockReader.fluids(port,f.address,f.in.identity);
        check(found.size()==1&&found.get(0)==f.in,"注入只返回指定输入罐");
        f.allowed=false;
        reject(port,f,f.in.identity);
        f.input=false;
        reject(port,f,null);
        f.allowed=true;f.directed=false;f.input=true;
        reject(port,f,f.in.identity);
        f.input=false;f.directed=true;f.changed=true;
        reject(port,f,null);
        f.changed=false;f.loaded=true;f.empty=true;
        found=ServerStockReader.fluids(port,f.address,null);
        check(found.size()==1&&found.get(0).amountMb==0,"输出罐为空，不能将输入液算作可取");
        f.tooMany=true;f.directed=false;
        reject(port,f,null);
        f.loaded=false;int reads=f.reads;
        reject(port,f,null);
        check(f.reads==reads,"未加载拒绝在读取之前");
        automaticFaces();
        System.out.println("ServerStockReaderTest: "+checks+" checks");
    }
    private static void automaticFaces()throws Exception {
        Auto f=new Auto();
        GenericFluidPort port=new GenericFluidPort(f,"world");
        Address clicked=new Address("world",180,19,64,20,3);
        check(port.captureConfiguredSlotAutomatic(clicked,f.rubber.identity,true).address.side==0,"单人已核实的液格自动选面");
        check(ServerStockReader.automaticFluids(port,clicked,f.rubber.identity).get(0)==f.in,"专服从正面点选也应识别实际输入罐");
        List<Tank> output=ServerStockReader.automaticFluids(port,clicked,null);
        check(output.size()==1&&output.get(0)==f.out,"不同面显示相同输出只计一次，排除输入罐");
        GenericFluidPort.Observation chosen=ServerFluidTransfer.select(port,clicked,f.rubber.identity,true);
        check(chosen.address.side==0&&ServerFluidTransfer.limit(chosen,144,true)==144,"实投在同一合法输入面复核 144 mB");
        check(ServerFluidTransfer.select(port,clicked,f.out.identity,false).address.side!=3,"收液不沿用机器正面");
        check(ServerFluidTransfer.select(port,clicked,f.rubber.identity,false)==null,"空输出等待且不试抽");
        f.clickAllowed=true;
        check(ServerFluidTransfer.select(port,clicked,f.rubber.identity,true).address.side==3,"已允许的原面优先");
        f.clickAllowed=false;
        GenericFluidPort.StorageSurvey survey=new GenericFluidPort.StorageSurvey();
        Address alias=new Address("world",180,24,64,20,1);
        check(ServerStockReader.automaticFluids(port,clicked,null,survey).size()==1,"本轮第一个储液位置可用");
        check(ServerStockReader.automaticFluids(port,alias,null,survey).isEmpty(),"相同底层储液对象不能跨坐标双算");
        survey.clear();
        check(ServerStockReader.automaticFluids(port,alias,null,survey).size()==1,"新一轮重新核验同一频道");
        f.denied=true;
        try{ServerFluidTransfer.select(port,clicked,f.out.identity,false);throw new AssertionError("现货拒绝抽取不能当作空罐等待");}
        catch(ServerFluidTransfer.Blocked expected){checks++;}
        check(ServerFluidTransfer.select(port,clicked,f.rubber.identity,false)==null,"没有目标液体时仍可等待");
        try{ServerStockReader.automaticFluids(port,clicked,f.rubber.identity);throw new AssertionError("全拒绝不能猜测输入面");}
        catch(ReflectiveOperationException expected){checks++;}
        check(clicked.side==3,"不改写保存的旧配置");
    }
    private static final class Auto implements GenericFluidPort.Access {
        final Tank rubber=new Tank("molten.rubber","null",144,16000);
        final Tank in=new Tank(null,null,0,16000),out=new Tank("water","null",1000,16000);
        boolean denied,clickAllowed;
        public Object resolve(Address at){return this;}
        public Object currentTile(Address at){return this;}
        public boolean passiveScope(Object tile,Address at){return tile==this;}
        public List<Tank> read(Object tile,Address at){return Arrays.asList(in,out);}
        public int directedTank(Object tile,boolean fill,List<Tank> tanks){return fill?0:1;}
        public boolean allows(Object tile,Address at,String name,boolean fill){
            return !denied&&(fill?(at.side==0||at.side==3&&clickAllowed)&&name.equals("molten.rubber"):at.side!=3&&name.equals("water"));
        }
        public boolean configuredSlot(Object tile,Address at,String name,boolean fill,List<Tank> tanks){
            return allows(tile,at,name,fill);
        }
    }
    private static void reject(GenericFluidPort port,Access f,String input)throws Exception {
        try{ServerStockReader.fluids(port,f.address,input);throw new AssertionError("未经核准的液格不应返回");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void check(boolean condition,String message){checks++;if(!condition){throw new AssertionError(message);}}
    private static final class Access implements GenericFluidPort.Access {
        final Address address=new Address("world",0,1,5,3,2);
        final Tank in=new Tank("water","none",500,1000),out=new Tank("steam","none",250,1000);
        boolean directed=true,input,loaded=true,allowed=true,changed,empty,tooMany;
        int reads;
        public Object resolve(Address target)throws ReflectiveOperationException {
            if(target!=address){throw new AssertionError("禁止换面");}
            if(!loaded){throw new ReflectiveOperationException("未加载");}
            return this;
        }
        public boolean passiveScope(Object tile,Address target){return loaded&&target==address;}
        public Object currentTile(Address target){return this;}
        public List<Tank> read(Object tile,Address target){
            reads++;if(target!=address){throw new AssertionError("禁止换面");}
            if(tooMany){return java.util.Collections.nCopies(257,in);}
            return Arrays.asList(in,empty?new Tank(null,null,0,1000):out);
        }
        public int directedTank(Object tile,boolean fill,List<Tank> observed){return directed?(fill?0:1):-1;}
        public boolean allows(Object tile,Address target,String name,boolean fill){
            if(fill!=input||target!=address||!(input?in:out).registryName.equals(name)){throw new AssertionError("授权方向错误");}
            if(changed){loaded=false;}return allowed;
        }
    }
}
