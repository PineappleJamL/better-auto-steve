package org.betterautosteve.inventory;

import java.util.Arrays;
import java.util.List;
import org.betterautosteve.inventory.GenericFluidPort.Address;
import org.betterautosteve.inventory.GenericFluidPort.Tank;

/** 用有向双罐的公开接口合同检查实体输出格。输入与输出可为同液，不可相加。 */
public final class OutputTankReadTest {
    private static final Address AT=new Address("world",0,3,4,1,2);
    private static final String WATER="5:water:null";
    private static final class Dual implements GenericFluidPort.Access {
        final Tank input=new Tank("oil","null",3000,4000);
        Tank output=new Tank("oil","null",500,4000);
        boolean denied,ambiguous,changed;
        public Object resolve(Address at){return this;}
        public Object currentTile(Address at){return this;}
        public boolean passiveScope(Object tile,Address at){return tile==this;}
        public List<Tank> read(Object tile,Address at){
            return Arrays.asList(input,changed&&at.side!=AT.side?new Tank("oil","null",800,4000):output);
        }
        public int directedTank(Object tile,boolean fill,List<Tank> tanks){return ambiguous?-1:fill?0:1;}
        public boolean allows(Object tile,Address at,String name,boolean fill){
            return !denied&&!fill&&"oil".equals(name)&&at.side!=AT.side;
        }
        public boolean configuredSlot(Object tile,Address at,String name,boolean fill,List<Tank> tanks){return !fill;}
    }
    private static void rejected(Dual dual,String reason)throws Exception {
        try{OutputTankRead.read(new GenericFluidPort(dual,"world"),AT,WATER);throw new AssertionError(reason);}
        catch(ReflectiveOperationException expected){/* 必须在授权和数量核实之前拒绝。 */}
    }
    public static void main(String[] args)throws Exception {
        Dual dual=new Dual();
        Tank tank=OutputTankRead.read(new GenericFluidPort(dual,"world"),AT,WATER);
        if(tank.amountMb!=500||!"3:oil:null".equals(tank.identity)){throw new AssertionError("只能核准实体输出罐");}
        dual.denied=true;rejected(dual,"异液无原生许可不能抽取");
        dual.denied=false;dual.ambiguous=true;rejected(dual,"多罐不明不能猜测输出");
        dual.ambiguous=false;dual.changed=true;rejected(dual,"换面后实物不一致不能抽取");
        dual.changed=false;dual.output=new Tank(null,null,0,4000);
        if(OutputTankRead.read(new GenericFluidPort(dual,"world"),AT,WATER).amountMb!=0){
            throw new AssertionError("空输出罐不能误收同机输入");
        }
        System.out.println("OutputTankReadTest passed");
    }
}
