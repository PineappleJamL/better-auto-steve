package org.betterautosteve.client;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import org.betterautosteve.client.ConfigurationRead.Request;
import org.betterautosteve.inventory.GenericFluidAutomaticAccessTest;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.inventory.GenericFluidPort.Observation;

/** 双端配置沿用单人真实六面核验。回执只携带本次绑定的物理液格。 */
public final class RemoteFluidReadTest {
    private static final String PLAYER="00000000-0000-0000-0000-000000000001";
    private static final String WATER="5:water:null",OIL="3:oil:null";
    private static int checks;
    private RemoteFluidReadTest(){}

    public static void main(String[] args)throws Exception {
        Set<String> fluids=new LinkedHashSet<>(Arrays.asList(WATER,OIL));
        Request group=group(fluids,true);
        Fixture shared=new Fixture().set("shared",true).set("commonSide",4).set("dual",true).set("inputAmount",900);
        Observation output=RemoteFluidRead.capture(shared.port,group);
        check(output.address.side==4&&output.directedTank==1,"整组使用同一可抽取面，点击面不限制选择");
        Observation result=roundTrip(output,group);
        check(result.tanks.size()==1&&result.directedTank==0&&result.matchingAmount(WATER)==1000
                &&SerialRecipeCapacity.tankCapacity(result)==2000,"回执只保留输出液格，不携带其它罐内容");
        check(ConfigurationRead.Result.remoteFluid(group,result).fluid==result,"回执可用于当前原生窗口的配置");
        String tagged="5:water:{name:冷却液}";
        Observation partial=GenericFluidPort.confirmedConfigurationTank(result.address,WATER,false,true,tagged,40,1000);
        Observation decoded=roundTrip(partial,group);
        check(decoded.partialOutput&&decoded.matchingAmount(tagged)==40&&decoded.matchingAmount(WATER)==0,
                "保留部分输出标记与完整 NBT 身份，不混算同名液体");
        shared.set("commonSide",-1);
        reject(()->RemoteFluidRead.capture(shared.port,group),"只有各自独立的面时必须拒绝");
        shared.set("commonSide",4).set("revokeCommon",true);
        reject(()->RemoteFluidRead.capture(shared.port,group),"全组终验撤权后不得发布");
        Fixture hatch=new Fixture().set("amount",0).set("allowedSide",-1).set("emptyOutputSide",2);
        Request empty=group(fluids,false);
        Observation emptyOutput=roundTrip(RemoteFluidRead.capture(hatch.port,empty),empty);
        check(emptyOutput.address.side==2&&emptyOutput.tanks.get(0).identity==null
                &&emptyOutput.tanks.get(0).amountMb==0,"空输出仓保留实际空态和输出面");
        hatch.set("voidOutput",true);
        reject(()->RemoteFluidRead.capture(hatch.port,empty),"纯虚空仓不可作为收货仓");
        Fixture occupied=new Fixture().set("allowedSide",-1).set("selectedSlotSide",5);
        Request input=Request.nativeFluidWindow("t","world","e",PLAYER,"s",0,1,4,2,0,3,OIL,true);
        Observation filled=roundTrip(RemoteFluidRead.capture(occupied.port,input),input);
        check(filled.address.side==5&&filled.fillDirection&&filled.matchingAmount(OIL)==0
                &&filled.matchingAmount(WATER)==1000,"原生输入配置可保留异液，不把现货记成请求的流体");
        Request normal=new Request("t","world","e",PLAYER,"s",0,1,4,2,0,ConfigurationRead.Kind.FLUID,3,OIL,true,false,true);
        reject(()->RemoteFluidRead.capture(occupied.port,normal),"普通配置不得冒用已选原生液格证明");
        Request fixed=new Request("t","world","e",PLAYER,"s",0,1,4,2,0,ConfigurationRead.Kind.FLUID,3,OIL,true);
        occupied.set("allowedSide",2);
        reject(()->RemoteFluidRead.capture(occupied.port,fixed),"显式面不能自动换面");
        check(RemoteFluidRead.capture(occupied.port,normal).address.side==2,"普通自动配置核实际方向");
        for(int i=2;i<32;i++){String name="fluid"+i;fluids.add(name.length()+":"+name+":null");}
        check(RemoteFluidRead.capture(occupied.port,group(fluids,false)).address.side==2,"支持完整 32 项共用收货");
        fluids.add("5:extra:null");
        reject(()->group(fluids,true),"拒绝超过 32 项");
        reject(()->roundTrip(output,input),"拒绝回执方向与请求不符");
        ByteBuf bytes=Unpooled.buffer();
        try{
            RemoteFluidRead.write(bytes,emptyOutput);
            bytes.setByte(0,6);
            reject(()->RemoteFluidRead.read(bytes,empty),"无效访问面");
            bytes.setByte(0,2).readerIndex(0).setInt(3,0);
            reject(()->RemoteFluidRead.read(bytes,empty),"无效容量");
            bytes.readerIndex(0).setInt(3,2000).setInt(7,1);
            reject(()->RemoteFluidRead.read(bytes,empty),"无身份时非零库存不可被默认为空");
            bytes.readerIndex(0).setShort(11,4).writeInt(0);
            reject(()->RemoteFluidRead.read(bytes,empty),"损坏的液体身份不得进入配置");
        }finally{bytes.release();}
        System.out.println("RemoteFluidReadTest: "+checks+" checks passed");
    }

    private static Request group(Set<String> fluids,boolean nativeWindow){
        return Request.collectionFluid("t","world","e",PLAYER,"s",0,1,4,2,0,3,fluids,nativeWindow);
    }
    private static Observation roundTrip(Observation observed,Request request){
        ByteBuf bytes=Unpooled.buffer();
        try{
            RemoteFluidRead.write(bytes,observed);
            Observation result=RemoteFluidRead.read(bytes,request);
            check(!bytes.isReadable(),"单个回执须读完");
            return result;
        }finally{bytes.release();}
    }
    private static void check(boolean ok,String name){if(!ok){throw new AssertionError(name);}checks++;}
    private interface Action {void run()throws Exception;}
    private static void reject(Action action,String name)throws Exception {
        try{action.run();}catch(ReflectiveOperationException|IllegalArgumentException|IllegalStateException expected){checks++;return;}
        throw new AssertionError(name);
    }
    // 复用单人六面模拟器，生产接口继续仅在 inventory 包内开放。
    private static final class Fixture {
        final Object fake;
        final GenericFluidPort port;
        Fixture()throws Exception {
            Class<?> type=Class.forName(GenericFluidAutomaticAccessTest.class.getName()+"$Fake");
            Constructor<?> constructor=type.getDeclaredConstructor();constructor.setAccessible(true);
            fake=constructor.newInstance();
            Constructor<GenericFluidPort> open=GenericFluidPort.class.getDeclaredConstructor(type.getInterfaces()[0],String.class);
            open.setAccessible(true);port=open.newInstance(fake,"world");
        }
        Fixture set(String name,Object value)throws Exception {
            Field field=fake.getClass().getDeclaredField(name);field.setAccessible(true);field.set(fake,value);return this;
        }
    }
}
