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
        System.out.println("ServerStockReaderTest: "+checks+" checks");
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
