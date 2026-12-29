package org.betterautosteve.inventory;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class GenericFluidPortTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake switched=new Fake();switched.switchChannel=true;
        try{new GenericFluidPort(switched,"world").capture(switched.address);throw new AssertionError("同壳体同液量但频道储液端点更换必须拒绝");}
        catch(ReflectiveOperationException expected){checks++;}
        Fake fake=new Fake();fake.latePermissionChange=true;
        try{new GenericFluidPort(fake,"world").capture(fake.address);throw new AssertionError("最后原生权限回调改变流体数量后不能发布旧观察");}
        catch(ReflectiveOperationException expected){checks++;}
        fake=new Fake();GenericFluidPort port=new GenericFluidPort(fake,"world");GenericFluidPort.Observation observation=port.capture(fake.address);
        check(observation.tanks.size()==3&&fake.simulates==0&&fake.writes==0,"完整3tank只读，未simulate或写入");
        check(observation.tanks.get(0).amountMb==125&&observation.tanks.get(1).amountMb==1000,"mB实际数量保持");
        check(!observation.tanks.get(0).identity.equals(observation.tanks.get(1).identity),"同名不同NBT流体不合并");
        Map<String,Object> data=observation.toData();check(Boolean.FALSE.equals(data.get("executable"))&&Boolean.FALSE.equals(data.get("tankInfoAddressable")),"观察不授执行权，tankInfo序号不可寻址");
        fake.amount=800;check(observation.tanks.get(0).amountMb==125,"观察是不可变纯数据");
        fake=new Fake();fake.reorder=true;observation=new GenericFluidPort(fake,"world").capture(fake.address);check(observation.tanks.size()==3,"无稳定tank索引，等值集合换序不换端口");
        fake=new Fake();fake.denied=true;try{new GenericFluidPort(fake,"world").capture(fake.address);throw new AssertionError("缺少玩家权限必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
        for(int side:new int[]{-1,6}){try{new GenericFluidPort.Address("world",0,1,4,2,side);throw new AssertionError("流体必须明确正规侧面");}catch(IllegalArgumentException expected){checks++;}}
        GenericFluidPort.Address a=new GenericFluidPort.Address("world",0,1,4,2,0),b=new GenericFluidPort.Address("world",0,1,4,2,5);
        check(a.physicalOwnerId().equals(b.physicalOwnerId())&&!a.toData().equals(b.toData()),"同物理站点不同side是端口而非独立材料份额");
        check(GenericFluidPort.Address.fromData(a.toData()).toData().equals(a.toData()),"FLUID端口版本化纯地址可保存恢复");
        Map<String,Object> wrongAddress=new java.util.LinkedHashMap<String,Object>(a.toData());wrongAddress.put("slot",0);
        try{GenericFluidPort.Address.fromData(wrongAddress);throw new AssertionError("不能把tank编号塞入slot");}catch(IllegalArgumentException expected){checks++;}
        wrongAddress=new java.util.LinkedHashMap<String,Object>(a.toData());wrongAddress.put("side",1.0);
        try{GenericFluidPort.Address.fromData(wrongAddress);throw new AssertionError("不能截断浮点side");}catch(IllegalArgumentException expected){checks++;}
        byte[] first=compound(false,1),reordered=compound(true,1),different=compound(false,2);
        check(GenericFluidPort.canonicalBytes(first).equals(GenericFluidPort.canonicalBytes(reordered)),"NBT compound键顺序规范化");
        check(!GenericFluidPort.canonicalBytes(first).equals(GenericFluidPort.canonicalBytes(different)),"NBT不同值保留身份差异");
        check(!GenericFluidPort.canonicalBytes(null).equals(GenericFluidPort.canonicalBytes(new byte[]{0})),"null与空compound不混淆");
        byte[] trailing=Arrays.copyOf(first,first.length+1);try{GenericFluidPort.canonicalBytes(trailing);throw new AssertionError("NBT尾随数据必须拒绝");}catch(ReflectiveOperationException expected){checks++;}
        fake=new Fake();final GenericFluidPort threaded=new GenericFluidPort(fake,"world");final GenericFluidPort.Address address=fake.address;final boolean[] refused={false};
        Thread wrong=new Thread(()->{try{threaded.capture(address);}catch(IllegalStateException|ReflectiveOperationException expected){refused[0]=true;}});wrong.start();wrong.join(3000);check(!wrong.isAlive()&&refused[0],"跨线程拒绝");
        System.out.println("GenericFluidPortTest: "+checks+" checks");
    }
    private static byte[] compound(boolean reverse,int value)throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
        for(String key:reverse?new String[]{"b","a"}:new String[]{"a","b"}){out.writeByte(3);out.writeUTF(key);out.writeInt("a".equals(key)?value:7);}out.writeByte(0);return bytes.toByteArray();
    }
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
    private static final class Fake implements GenericFluidPort.Access {
        final Object tile=new Object();final GenericFluidPort.Address address=new GenericFluidPort.Address("world",0,1,4,2,3);
        Object channel=new Object();boolean switchChannel;
        public Object storageOwner(Object tile,GenericFluidPort.Address address){return channel;}
        int amount=125,resolves,reads,writes,simulates;boolean latePermissionChange,denied,reorder;
        public long nanoTime(){return 0;}
        public Object resolve(GenericFluidPort.Address address)throws ReflectiveOperationException {
            resolves++;if(denied){throw new ReflectiveOperationException("玩家访问权限不可确认");}if(latePermissionChange&&resolves==2){amount=500;}return tile;
        }
        public List<GenericFluidPort.Tank> read(Object who,GenericFluidPort.Address address){
            reads++;if(switchChannel&&reads==1){channel=new Object();}List<GenericFluidPort.Tank> result=new ArrayList<GenericFluidPort.Tank>();
            result.add(new GenericFluidPort.Tank("water","compound{1:a=i1;}",amount,1000));result.add(new GenericFluidPort.Tank("water","compound{1:a=i2;}",1000,2000));result.add(new GenericFluidPort.Tank(null,null,0,0));
            if(reorder&&reads%2==0){java.util.Collections.reverse(result);}return result;
        }
        public boolean passiveScope(Object who,GenericFluidPort.Address address){return who==tile;}
    }
}
