package org.betterautosteve.inventory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Forge侧面流体端口的只读合同；tankInfo是完整观察集合，绝不把数组下标当作操作地址。 */
public final class GenericFluidPort {
    public static final String ADAPTER="forge-fluid-side";
    public static final int VERSION=1,MAX_TANKS=4096;
    private static final Logger LOG=LogManager.getLogger(GenericFluidPort.class);
    // 只复用成功解析的真实Class元数据；库存、权限、流体与NBT仍每次完整读取。
    private static final ClassValue<ConcurrentMap<List<String>,Field>> FIELDS=new ClassValue<ConcurrentMap<List<String>,Field>>() {
        @Override protected ConcurrentMap<List<String>,Field> computeValue(Class<?> type){return new ConcurrentHashMap<List<String>,Field>();}
    };
    private static final ClassValue<ConcurrentMap<MethodKey,Method>> METHODS=new ClassValue<ConcurrentMap<MethodKey,Method>>() {
        @Override protected ConcurrentMap<MethodKey,Method> computeValue(Class<?> type){return new ConcurrentHashMap<MethodKey,Method>();}
    };
    private final Access access;
    private final String worldKey;
    private final Thread owner=Thread.currentThread();
    private long started;
    private long stageStarted;
    private String stage="begin",tileClass="unknown";
    private int frames,reads,tanks=-1;
    private int work;
    private boolean slowReported;
    private FrameRead reading;
    private Address readingAddress;
    public GenericFluidPort(Object player,String worldKey)throws ReflectiveOperationException {this(new ReflectiveAccess(player,false),worldKey);}
    /** 新鲜度受端点已加载、服务端原生抽取权限及双读校验约束。仅绕过角色的近距条件。 */
    public static GenericFluidPort forRemoteConfiguredSourceRead(Object player,String worldKey)throws ReflectiveOperationException {
        return new GenericFluidPort(new ReflectiveAccess(player,true),worldKey);
    }
    static GenericFluidPort forServerStockRead(Object player,String worldKey,Object visited)throws ReflectiveOperationException {
        return new GenericFluidPort(new ReflectiveAccess(player,true,visited),worldKey);
    }
    GenericFluidPort(Access access,String worldKey){
        if(access==null||worldKey==null||worldKey.isEmpty()){throw new IllegalArgumentException("缺少通用流体端口上下文");}
        this.access=access;this.worldKey=worldKey;
    }
    /** 明确FLUID/侧面协议地址；独立于物品Endpoint，不能把tank编号塞入item slot。 */
    public static final class Address {
        public final String worldKey;public final int dimension,x,y,z,side;
        public Address(String worldKey,int dimension,int x,int y,int z,int side){
            if(worldKey==null||worldKey.isEmpty()||worldKey.length()>1024||side<0||side>5||y<0||y>255
                    ||Math.abs((long)x)>29999984||Math.abs((long)z)>29999984){throw new IllegalArgumentException("流体侧面端口地址无效");}
            this.worldKey=worldKey;this.dimension=dimension;this.x=x;this.y=y;this.z=z;this.side=side;
        }
        public String physicalOwnerId(){return worldKey.length()+":"+worldKey+":"+dimension+":"+x+":"+y+":"+z;}
        public Map<String,Object> toData(){
            Map<String,Object> data=new LinkedHashMap<String,Object>();data.put("resourceKind","FLUID");data.put("adapter",ADAPTER);data.put("adapterVersion",VERSION);
            data.put("worldKey",worldKey);data.put("dimension",dimension);data.put("x",x);data.put("y",y);data.put("z",z);data.put("side",side);
            return Collections.unmodifiableMap(data);
        }
        public static Address fromData(Map<String,Object> data){
            if(data==null||data.size()!=9||!"FLUID".equals(data.get("resourceKind"))||!ADAPTER.equals(data.get("adapter"))
                    ||!(data.get("adapterVersion") instanceof Number)||numberField(data,"adapterVersion")!=VERSION||!(data.get("worldKey") instanceof String)){
                throw new IllegalArgumentException("流体地址协议、版本或字段无效");
            }
            return new Address((String)data.get("worldKey"),numberField(data,"dimension"),numberField(data,"x"),numberField(data,"y"),numberField(data,"z"),numberField(data,"side"));
        }
        private static int numberField(Map<String,Object> data,String key){
            Object value=data.get(key);if(!(value instanceof Integer)&&!(value instanceof Long)){throw new IllegalArgumentException("流体地址须精确整数");}
            long number=((Number)value).longValue();if(number<Integer.MIN_VALUE||number>Integer.MAX_VALUE){throw new IllegalArgumentException("流体地址整数越界");}return (int)number;
        }
    }
    public static final class Tank {
        public final String registryName,nbt,identity;public final int amountMb,capacityMb;
        Tank(String registryName,String nbt,int amountMb,int capacityMb){
            if(capacityMb<0||amountMb<0||amountMb>capacityMb||registryName==null&&(amountMb!=0||nbt!=null)
                    ||registryName!=null&&(registryName.isEmpty()||registryName.length()>1024||nbt==null||nbt.length()>1048576)){
                throw new IllegalArgumentException("流体完整身份、mB数量或容量无效");
            }
            this.registryName=registryName;this.nbt=nbt;this.amountMb=amountMb;this.capacityMb=capacityMb;
            identity=registryName==null?null:registryName.length()+":"+registryName+":"+nbt;
        }
        /** 协议只读回执重建完整流体身份，不授予任何搬运权限。 */
        public static Tank fromIdentity(String identity,int amountMb,int capacityMb){
            if(identity==null){return new Tank(null,null,0,capacityMb);}
            int colon=identity.indexOf(':');
            if(colon<1){throw new IllegalArgumentException("流体身份缺少长度前缀");}
            int length=Integer.parseInt(identity.substring(0,colon));
            int start=colon+1,end=start+length;
            if(length<1||end>=identity.length()||identity.charAt(end)!=':'){throw new IllegalArgumentException("流体身份长度前缀错误");}
            return new Tank(identity.substring(start,end),identity.substring(end+1),amountMb,capacityMb);
        }
        /** 仅从实际观察扣除已预留量，不改变原始身份与物理容量。 */
        public Tank available(int amount){
            if(amount<1||amount>amountMb){throw new IllegalArgumentException("可用流体量须在实际库存范围内");}
            return amount==amountMb?this:new Tank(registryName,nbt,amount,capacityMb);
        }
        private String signature(){return capacityMb+":"+amountMb+":"+identity;}
        public Map<String,Object> toData(){
            Map<String,Object> data=new LinkedHashMap<String,Object>();data.put("registryName",registryName);data.put("nbt",nbt);data.put("identity",identity);
            data.put("amountMb",amountMb);data.put("capacityMb",capacityMb);return Collections.unmodifiableMap(data);
        }
    }
    public static final class Observation {
        public final boolean partialOutput;
        public final int directedTank;
        public final Address address;public final List<Tank> tanks;public final String checkedFluidIdentity;public final Boolean fillDirection,directionAllowed;
        private Observation(Address address,List<Tank> tanks){this(address,tanks,null,null,null);}
        private Observation(Address address,List<Tank> tanks,String identity,Boolean fill,Boolean allowed){this(address,tanks,identity,fill,allowed,false);}
        private Observation(Address address,List<Tank> tanks,String identity,Boolean fill,Boolean allowed,boolean partialOutput){this(address,tanks,identity,fill,allowed,partialOutput,tanks.size()==1?0:-1);}
        private Observation(Address address,List<Tank> tanks,String identity,Boolean fill,Boolean allowed,boolean partialOutput,int directedTank){this.directedTank=directedTank;this.partialOutput=partialOutput;this.address=address;this.tanks=Collections.unmodifiableList(new ArrayList<Tank>(tanks));checkedFluidIdentity=identity;fillDirection=fill;directionAllowed=allowed;}
        /** 只计算当前面上实际对应这一方向的液格。访问许可仍由调用方单独核实。 */
        public long matchingAmount(String identity){
            if(directedTank>=0){
                Tank tank=tanks.get(directedTank);
                return identity.equals(tank.identity)?tank.amountMb:0;
            }
            long total=0;
            for(Tank tank:tanks){if(identity.equals(tank.identity)){total=Math.addExact(total,tank.amountMb);}}
            return total;
        }
        public Map<String,Object> toData(){
            List<Map<String,Object>> rows=new ArrayList<Map<String,Object>>();for(Tank tank:tanks){rows.add(tank.toData());}
            Map<String,Object> data=new LinkedHashMap<String,Object>();data.put("kind","fluid-side-port-observation");data.put("schemaVersion",1);data.put("address",address.toData());
            data.put("unit","mB");data.put("tankInfo",Collections.unmodifiableList(rows));data.put("tankInfoAddressable",false);
            data.put("checkedFluidIdentity",checkedFluidIdentity);data.put("fillDirection",fillDirection);data.put("directionAllowed",directionAllowed);data.put("executable",false);
            return Collections.unmodifiableMap(data);
        }
    }
    /** 仅重建本次配置确认的单个物理液格，不携带其它罐内容或执行许可。 */
    public static Observation confirmedConfigurationTank(Address address,String checked,boolean input,boolean partial,
            String contents,int amount,int capacity){
        if(address==null||capacity<1||input&&partial||contents==null&&amount!=0){
            throw new IllegalArgumentException("流体配置回执的方向、数量或容量无效");
        }
        registryName(checked);
        if(contents!=null){registryName(contents);}
        Tank tank=Tank.fromIdentity(contents,amount,capacity);
        return new Observation(address,Collections.singletonList(tank),checked,input,true,partial);
    }
    /** 仅描述已打开原生窗口里唯一核实的同步液格，不能据此调用服务端流体端口。 */
    public static Observation synchronizedTank(Address address,Object sample,int capacity,String identity,boolean input,
            boolean allowed)throws ReflectiveOperationException {
        if(address==null||capacity<1){throw new IllegalArgumentException("窗口液格地址或容量无效");}
        String id=sampleIdentity(sample);
        int start=id==null?0:id.indexOf(':')+1;
        int end=id==null?0:start+Integer.parseInt(id.substring(0,start-1));
        Tank tank=id==null?new Tank(null,null,0,capacity)
                :new Tank(id.substring(start,end),id.substring(end+1),sample.getClass().getField("amount").getInt(sample),capacity);
        return new Observation(address,Collections.singletonList(tank),identity,input,allowed);
    }
    public Observation capture(Address address)throws ReflectiveOperationException {
        return frame(address).observation;
    }
    /** 共享收货组先选择物理端口，具体流体由后续配方决定。 */
    public Observation captureCollectionPort(Address address)throws ReflectiveOperationException {
        Frame before=frame(address);
        access.requireCollectible(before.tile,null);
        Frame after=frame(address,false);
        if(!before.samePort(after)||!sameLayout(before.observation.tanks,after.observation.tanks)||access.currentTile(address)!=before.tile){
            throw failure("配置收货端口时，储罐或容量布局已改变");
        }
        access.requireCollectible(after.tile,null);
        return after.observation;
    }
    /** null只表示当前完整观察尚未结束；同一实例保留同一目标的实际进度。 */
    public Observation pollCapture(Address address)throws ReflectiveOperationException {return pollCapture(address,null,false);}
    public Observation pollCapture(Address address,String identity,boolean fill)throws ReflectiveOperationException {
        Frame completed=pollFrame(address,identity,fill);
        return completed==null?null:completed.observation;
    }
    /** 已绑定的输入罐只读盘点。结构证据不能用作实际注液或抽液许可。 */
    public Observation pollBoundInput(Address address,String identity)throws ReflectiveOperationException {
        if(identity==null){throw new IllegalArgumentException("缺少已绑定输入流体");}
        Frame completed=pollFrame(address,identity,true,true);
        return completed==null?null:completed.observation;
    }
    private Frame pollFrame(Address address,String identity,boolean fill)throws ReflectiveOperationException {
        return pollFrame(address,identity,fill,false);
    }
    private Frame pollFrame(Address address,String identity,boolean fill,boolean binding)throws ReflectiveOperationException {
        if(reading==null){reading=new FrameRead(address,identity,fill,binding);}
        if(!reading.address.toData().equals(address.toData())||!java.util.Objects.equals(identity,reading.identity)
                ||reading.fill!=fill||reading.binding!=binding){
            discardRead();
            throw failure("流体分片读取目标变化");
        }
        try{Frame result=reading.poll();if(result==null){return null;}reading=null;return result;}
        catch(ReflectiveOperationException|RuntimeException|LinkageError error){reading=null;throw error;}
    }
    public void discardRead(){if(Thread.currentThread()!=owner){throw new IllegalStateException("流体读取线程变化");}reading=null;}
    public Tank pollInputCleanupTank(Address address,boolean separateOutput)throws ReflectiveOperationException {
        Frame before=pollFrame(address,null,false);
        if(before==null){return null;}
        List<Tank> observed=before.observation.tanks;
        // 端口所有可见罐均为空时无需授权抽取。真正排液仍必须认出绑定的实体罐。
        if(observed.isEmpty()||observed.stream().anyMatch(tank->tank.amountMb>0)){
            inputCleanupTarget(before.tile,address,observed,separateOutput);
        }
        Frame after=frame(address,false);
        if(!before.samePort(after)||!sameOrdered(before.observation.tanks,after.observation.tanks)){
            throw failure("核对清理输入罐时，实际储罐已变化");
        }
        return after.observation.tanks.get(0);
    }
    Object inputCleanupTarget(Object tile,Address address,List<Tank> observed,boolean separateOutput)throws ReflectiveOperationException {
        Object result=access.inputCleanupTarget(tile,address,observed,separateOutput);
        if(result==null||access.currentTile(address)!=tile||!access.passiveScope(tile,address)){
            throw failure("无法确认可取回的已绑定输入罐");
        }
        return result;
    }
    FrameRead beginFrameRead(Address address)throws ReflectiveOperationException {return new FrameRead(address,null,false);}
    /** 原生tankInfo回调不可抢占；回调之间让出，最终完整双读和方向规则仍全部核验。 */
    final class FrameRead {
        final Address address;final String identity,name;final boolean fill,binding;
        Object tile,storage;List<Tank> before;int phase,polls;boolean ended;
        FrameRead(Address address,String identity,boolean fill)throws ReflectiveOperationException {
            this(address,identity,fill,false);
        }
        FrameRead(Address address,String identity,boolean fill,boolean binding)throws ReflectiveOperationException {
            this.binding=binding;
            if(Thread.currentThread()!=owner||address==null||!worldKey.equals(address.worldKey)){throw failure("流体分片读取上下文无效");}
            this.address=address;this.identity=identity;this.fill=fill;name=identity==null?null:registryName(identity);
        }
        Frame poll()throws ReflectiveOperationException {
            return pollUntil(access.nanoTime()+2000000L);
        }
        Frame pollUntil(long deadline)throws ReflectiveOperationException {
            if(Thread.currentThread()!=owner||ended||++polls>128){throw failure("流体分片观察已结束或超过有限步骤");}
            try{
                int count=0;
                while(count++<3){
                    switch(phase++){
                        case 0:
                            tile=access.resolve(address);storage=access.storageOwner(tile,address);
                            requireScope();break;
                        case 1:
                            // 跨片后重新核验当前位置、权限及原端口。读取与末次无回调守卫必须在同一片。
                            if(count==1){
                                if(access.resolve(address)!=tile||access.storageOwner(tile,address)!=storage){throw failure("流体分片观察期间物理端口变化");}
                                requireScope();
                            }
                            before=boundedValues(access.read(tile,address));requireScope();break;
                        case 2:
                            // 跨tick只钉物理端口与容量布局；正常来液/耗液在发布时取当前完整值。
                            Frame fresh=identity==null?frame(address):captureDirection(address,identity,name,fill,true,binding?Purpose.BINDING:Purpose.LIVE);
                            if(fresh.tile!=tile||fresh.storage!=storage||!sameLayout(before,fresh.observation.tanks)||access.currentTile(address)!=tile){throw failure("流体分片观察期间物理端口或容量布局变化");}
                            ended=true;return fresh;
                        default:throw failure("流体分片观察阶段无效");
                    }
                    if(access.nanoTime()>=deadline){return null;}
                }
                return null;
            }catch(InvalidStorageException invalid){
                ended=true;
                if(tile!=null){throw new ReflectiveOperationException("流体分片观察期间物理端口变化",invalid);}
                throw invalid;
            }catch(ReflectiveOperationException|RuntimeException|LinkageError error){ended=true;throw error;}
        }
        private void requireScope()throws ReflectiveOperationException {
            if(!access.passiveScope(tile,address)){throw failure("流体分片观察权限变化");}
        }
    }
    /** 配置前只读确认方向能力；不simulate、不搬运流体，结果本身不构成执行授权。 */
    public Observation capture(Address address,String fluidIdentity,boolean fill)throws ReflectiveOperationException {
        String registryName=registryName(fluidIdentity);
        return captureDirection(address,fluidIdentity,registryName,fill,true).observation;
    }
    /** 保存时固定原绑定面，核实实体液格和容量。实际搬运另核原生填排许可。 */
    public Observation captureBindingCapacity(Address address,String fluidIdentity,boolean fill)throws ReflectiveOperationException {
        return captureDirection(address,fluidIdentity,registryName(fluidIdentity),fill,true,Purpose.BINDING).observation;
    }
    /** 只核指定面的抽取能力。GT 双罐只返回输出罐，其他多罐按实际可抽液种核验。 */
    List<Tank> configuredOutputTanks(Address address)throws ReflectiveOperationException {
        Frame before=frame(address);
        List<Tank> all=before.observation.tanks;
        if(all.isEmpty()||all.size()>256){throw failure("指定面储液罐数量超出远端核验范围");}
        int index=access.directedTank(before.tile,false,all);
        List<Tank> selected=index<0?all:Collections.singletonList(all.get(index));
        Map<String,String> identities=new LinkedHashMap<>();
        for(Tank tank:selected){
            if(tank.amountMb>0){identities.put(tank.identity,tank.registryName);}
        }
        Frame after;
        if(identities.isEmpty()){
            after=frame(address,false);
        }else{
            String first=identities.keySet().iterator().next();
            after=captureDirection(address,first,identities.remove(first),false,false,Purpose.LIVE,identities);
            if(!Boolean.TRUE.equals(after.observation.directionAllowed)||after.observation.directedTank!=index){
                throw failure("指定面的流体抽取许可无法核实");
            }
        }
        if(!before.samePort(after)||!sameOrdered(all,after.observation.tanks)||access.currentTile(address)!=before.tile){
            throw failure("核验指定面时流体或端口已改变");
        }
        return selected;
    }
    /** 自动用途独立核六面；只返回一个可用面，旧显式侧面绑定不会自动扩权。 */
    public Observation captureAutomatic(Address anchor,String fluidIdentity,boolean fill)throws ReflectiveOperationException {
        return captureAutomatic(anchor,fluidIdentity,fill,false);
    }
    /** 原生选槽页已核对 widget 对应的真实液格。配置可在旧液未清空时完成，执行仍需原生填排许可。 */
    public Observation captureConfiguredSlotAutomatic(Address anchor,String fluidIdentity,boolean fill)throws ReflectiveOperationException {
        return captureAutomatic(anchor,fluidIdentity,fill,true);
    }
    /** 共用收货须找到所有目标都可用的同一访问面。每面共用一次物理快照，最后重验所选面。 */
    public Observation captureCollectionAutomatic(Address anchor,Set<String> identities,boolean selectedSlot)throws ReflectiveOperationException {
        if(identities==null||identities.isEmpty()||identities.size()>32){throw new IllegalArgumentException("共用收货须提供 1 至 32 种流体");}
        Map<String,String> names=new LinkedHashMap<>();long size=0;
        for(String identity:identities){
            names.put(identity,registryName(identity));size+=identity.length();
            if(size>1048576){throw new IllegalArgumentException("共用收货流体身份累计超限");}
        }
        String first=names.keySet().iterator().next();
        return captureAutomatic(anchor,first,names.remove(first),false,selectedSlot,names);
    }
    private Observation captureAutomatic(Address anchor,String fluidIdentity,boolean fill,boolean selectedSlot)throws ReflectiveOperationException {
        return captureAutomatic(anchor,fluidIdentity,registryName(fluidIdentity),fill,selectedSlot,Collections.emptyMap());
    }
    private Observation captureAutomatic(Address anchor,String fluidIdentity,String name,boolean fill,boolean selectedSlot,
            Map<String,String> others)throws ReflectiveOperationException {
        Purpose purpose=selectedSlot?Purpose.SELECTED:Purpose.AUTOMATIC;
        if(anchor==null){throw new IllegalArgumentException("缺少自动流体端口位置");}
        Frame selected=null;Object physical=null,storage=null;
        for(int side=0;side<6;side++){
            Address address=new Address(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,side);
            Frame current=captureDirection(address,fluidIdentity,name,fill,side==0,purpose,others);
            if(physical==null){physical=current.tile;storage=current.storage;}
            else if(physical!=current.tile||storage!=current.storage){throw failure("自动选面期间流体物理站点改变");}
            if(selected==null&&Boolean.TRUE.equals(current.observation.directionAllowed)&&!current.observation.tanks.isEmpty()){
                selected=current;
            }
        }
        if(selected==null){throw failure(fill?"该流体端口没有可注入的访问面":"该流体端口没有可抽取的访问面");}
        // 较晚面的权限回调不能洗白先前候选；沿原预算重验被选面，不累加各面的库存。
        Frame fresh=captureDirection(selected.observation.address,fluidIdentity,name,fill,false,purpose,others);
        if(fresh.tile!=physical||fresh.storage!=storage||!Boolean.TRUE.equals(fresh.observation.directionAllowed)
                ||!same(selected.observation.tanks,fresh.observation.tanks)){
            throw failure("自动流体访问面最终核验时资源或方向许可改变");
        }
        budget();return fresh.observation;
    }
    /** 按实际内容发现本树材料来源；每种身份只发布一个可抽面，不累加多面重复库存。 */
    public Map<String,Observation> captureSourceAutomatic(Address anchor,Set<String> required)throws ReflectiveOperationException {
        if(anchor==null||required==null||required.isEmpty()||required.size()>512){throw new IllegalArgumentException("来源发现须提供有界本树材料集合");}
        Map<String,String> names=new TreeMap<String,String>();long textSize=0;
        for(String identity:required){
            names.put(identity,registryName(identity));textSize+=identity.length();
            if(textSize>1048576){throw new IllegalArgumentException("来源发现材料身份累计超限");}
        }
        return captureSources(anchor,names,false,null);
    }

    /** 本轮只读盘点的底层储液对象。同频道可由不同方块访问，不能将同一份现货加两次。 */
    public static final class StorageSurvey {
        private final Map<Object,Map<String,Long>> counted=new IdentityHashMap<>();
        public void clear(){counted.clear();}
        private void publish(Object storage,Map<String,Long> visible,Map<String,Observation> result)throws ReflectiveOperationException {
            Map<String,Long> previous=counted.get(storage);
            if(previous!=null){
                for(Map.Entry<String,Long> entry:previous.entrySet()){
                    String id=entry.getKey();
                    Observation current=result.get(id);
                    long amount=current!=null?current.matchingAmount(id):visible.getOrDefault(id,0L);
                    if(amount!=entry.getValue()){
                        throw failure("同一储液对象在盘点期间流体身份或数量改变，请重新核对");
                    }
                }
                result.keySet().removeAll(previous.keySet());
            }
            if(result.isEmpty()){return;}
            Map<String,Long> amounts=counted.computeIfAbsent(storage,key->new LinkedHashMap<>());
            result.forEach((id,row)->amounts.put(id,row.matchingAmount(id)));
        }
    }

    /** 已授权仓储的当前实物，不受任何一棵配方树的材料清单限制。只读核对，不调用填排接口。 */
    public Map<String,Observation> captureStoredFluids(Address anchor)throws ReflectiveOperationException {
        return captureStoredFluids(anchor,null);
    }
    public Map<String,Observation> captureStoredFluids(Address anchor,StorageSurvey survey)throws ReflectiveOperationException {
        if(anchor==null){throw new IllegalArgumentException("缺少流体仓储位置");}
        return captureSources(anchor,new TreeMap<String,String>(),true,survey);
    }
    private Map<String,Observation> captureSources(Address anchor,Map<String,String> names,boolean dynamic,StorageSurvey survey)throws ReflectiveOperationException {
        Map<String,Frame> selected=new LinkedHashMap<String,Frame>();Object physical=null,storage=null;int tanks=0;
        Map<String,Long> visible=new LinkedHashMap<>();
        long textSize=0;
        for(int side=0;side<6;side++){
            Address address=new Address(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,side);
            Frame observed=frame(address,side==0);
            if(physical==null){physical=observed.tile;storage=observed.storage;}
            else if(physical!=observed.tile||storage!=observed.storage){throw failure("来源发现期间物理站点改变");}
            tanks+=observed.observation.tanks.size();
            if(tanks>MAX_TANKS){throw failure("六面来源观察总规模超过4096预算");}
            Set<String> present=new java.util.TreeSet<String>();
            for(Tank tank:observed.observation.tanks){
                if(tank.amountMb==0){continue;}
                if(dynamic&&names.putIfAbsent(tank.identity,tank.registryName)==null){
                    textSize+=tank.identity.length();
                    if(names.size()>512||textSize>1048576){throw failure("仓储流体身份数量或长度超过核验预算");}
                }
                if(names.containsKey(tank.identity)){present.add(tank.identity);}
            }
            for(String identity:present){
                Frame checked=captureDirection(address,identity,names.get(identity),false,false);
                if(checked.tile!=physical||checked.storage!=storage||!same(observed.observation.tanks,checked.observation.tanks)){
                    throw failure("来源方向核验期间完整内容改变");
                }
                if(survey!=null){visible.merge(identity,checked.observation.matchingAmount(identity),Math::max);}
                if(!Boolean.TRUE.equals(checked.observation.directionAllowed)){continue;}
                if(!dynamic){selected.putIfAbsent(identity,checked);continue;}
                // 六面常展示同一份库存。只取一个获准面的可抽量，避免首面只有输入格或少量残液。
                Frame previous=selected.get(identity);
                long best=previous==null?0:previous.observation.matchingAmount(identity);
                if(checked.observation.matchingAmount(identity)>best){selected.put(identity,checked);}
            }
        }
        Map<String,Observation> result=new LinkedHashMap<String,Observation>();
        for(Map.Entry<String,Frame> entry:selected.entrySet()){
            Frame previous=entry.getValue();
            Frame fresh=captureDirection(previous.observation.address,entry.getKey(),names.get(entry.getKey()),false,false);
            if(fresh.tile!=physical||fresh.storage!=storage||!Boolean.TRUE.equals(fresh.observation.directionAllowed)
                    ||dynamic&&fresh.observation.matchingAmount(entry.getKey())!=previous.observation.matchingAmount(entry.getKey())
                    ||!same(previous.observation.tanks,fresh.observation.tanks)){throw failure("来源终验时内容、端口或抽取许可改变");}
            result.put(entry.getKey(),fresh.observation);
        }
        // 较晚身份的方向回调可能改写较早候选，所有方向回调结束后再次核对已选原面。
        for(Observation observation:result.values()){
            Frame fresh=frame(observation.address,false);
            if(fresh.tile!=physical||fresh.storage!=storage||!same(observation.tanks,fresh.observation.tanks)
                    ||dynamic&&observation.directedTank>=0&&!sameOrdered(observation.tanks,fresh.observation.tanks)
                    ||access.currentTile(observation.address)!=physical){throw failure("来源末次回调后较早内容或世界映射改变");}
        }
        if(physical!=null&&access.currentTile(new Address(anchor.worldKey,anchor.dimension,anchor.x,anchor.y,anchor.z,0))!=physical){
            throw failure("来源发现结束时世界端口身份改变");
        }
        budget();
        // 所有面和末次权限回调均已验证，再发布本轮去重结果。读取失败不占用该底层对象。
        if(survey!=null){survey.publish(storage,visible,result);}
        return Collections.unmodifiableMap(result);
    }
    private Frame captureDirection(Address address,String fluidIdentity,String registryName,boolean fill,boolean resetBudget)throws ReflectiveOperationException {
        return captureDirection(address,fluidIdentity,registryName,fill,resetBudget,Purpose.LIVE);
    }
    private enum Purpose { LIVE, AUTOMATIC, SELECTED, BINDING }
    private Frame captureDirection(Address address,String fluidIdentity,String registryName,boolean fill,boolean resetBudget,Purpose purpose)throws ReflectiveOperationException {
        return captureDirection(address,fluidIdentity,registryName,fill,resetBudget,purpose,Collections.emptyMap());
    }
    private Frame captureDirection(Address address,String fluidIdentity,String registryName,boolean fill,boolean resetBudget,
            Purpose purpose,Map<String,String> others)throws ReflectiveOperationException {
        Frame frame=frame(address,resetBudget);
        stage("direction");
        boolean partialOutput=!fill&&access.partialOutput(frame.tile);
        List<Tank> observed=frame.observation.tanks;
        int directedTank=access.directedTank(frame.tile,fill,observed);
        boolean allowed=directionAllowed(frame.tile,address,fluidIdentity,registryName,fill,purpose,observed,directedTank);
        for(Map.Entry<String,String> target:others.entrySet()){
            if(!allowed){break;}
            allowed=directionAllowed(frame.tile,address,target.getKey(),target.getValue(),false,purpose,observed,directedTank);
        }
        budget();
        stage("resolve-direction");Object resolved=access.resolve(address);budget();
        if(resolved!=frame.tile){throw failure("流体方向核验回调后端口资源或玩家权限改变");}
        stage("read-direction");reads++;List<Tank> after=values(access.read(frame.tile,address));budget();
        if(!same(frame.observation.tanks,after)||directedTank>=0&&!observed.get(directedTank).signature().equals(after.get(directedTank).signature())){throw failure("流体方向核验回调后端口资源或玩家权限改变");}
        stage("passive-direction");boolean passive=access.passiveScope(frame.tile,address);budget();
        if(!passive){
            throw failure("流体方向核验回调后端口资源或玩家权限改变");
        }
        // 最后的tank/权限回调可替换世界映射但保留旧tile字段；只读当前映射，不再次调用权限回调。
        stage("mapping-final");
        if(access.currentTile(address)!=frame.tile||access.storageOwner(frame.tile,address)!=frame.storage){throw failure("流体方向核验末次回调后世界端口身份改变");}
        budget();
        return new Frame(frame.tile,frame.storage,new Observation(address,frame.observation.tanks,fluidIdentity,fill,allowed,partialOutput,directedTank));
    }
    private boolean directionAllowed(Object tile,Address address,String identity,String registryName,boolean fill,Purpose purpose,
            List<Tank> observed,int directedTank)throws ReflectiveOperationException {
        boolean configureOutput=!fill&&purpose!=Purpose.LIVE;
        if(configureOutput){access.requireCollectible(tile,identity);}
        boolean allowed=purpose==Purpose.SELECTED?access.configuredSlot(tile,address,registryName,fill,observed)
                :access.allows(tile,address,registryName,fill);
        if(purpose!=Purpose.SELECTED&&!allowed&&configureOutput&&observed.stream().anyMatch(GenericFluidPort::emptyTank)){
            allowed=access.allowsEmptyOutput(tile,address,registryName,observed);
        }
        // GT 以 1 mB 试装或试抽判断方向，满槽、异液会拒绝。仅保存和原位盘点可用物理格结构证明。
        if(!allowed&&purpose==Purpose.BINDING&&directedTank>=0&&observed.get(directedTank).amountMb>0){
            allowed=access.configuredSlot(tile,address,registryName,fill,observed);
        }
        return allowed;
    }
    private static boolean emptyTank(Tank tank){return tank.registryName==null&&tank.capacityMb>0;}
    private static String registryName(String identity){
        if(identity==null||identity.length()>1048576){throw new IllegalArgumentException("完整流体计划身份无效");}
        int colon=identity.indexOf(':');if(colon<1){throw new IllegalArgumentException("完整流体计划身份无效");}
        int length;try{length=Integer.parseInt(identity.substring(0,colon));}catch(NumberFormatException invalid){throw new IllegalArgumentException("完整流体计划身份无效",invalid);}
        int start=colon+1,end;try{end=Math.addExact(start,length);}catch(ArithmeticException invalid){throw new IllegalArgumentException("完整流体计划身份无效",invalid);}
        if(length<1||length>1024||!Integer.toString(length).equals(identity.substring(0,colon))||end>=identity.length()||identity.charAt(end)!=':'||end+1>=identity.length()){
            throw new IllegalArgumentException("完整流体计划身份无效");
        }
        return identity.substring(start,end);
    }
    /** 联合载体事务保留本次真实tile身份；不把该内存帧当作持久授权。 */
    Frame frame(Address address)throws ReflectiveOperationException {
        return frame(address,true);
    }
    private Frame frame(Address address,boolean resetBudget)throws ReflectiveOperationException {
        if(Thread.currentThread()!=owner){throw new IllegalStateException("流体端口只能在创建它的服务端线程访问");}
        if(address==null||!worldKey.equals(address.worldKey)){throw failure("流体端口世界键不符");}
        if(resetBudget){started=access.nanoTime();stageStarted=started;frames=0;reads=0;tanks=-1;stage="begin";tileClass="unknown";work=0;slowReported=false;}
        readingAddress=address;frames++;budget();
        stage("resolve-initial");Object tile=access.resolve(address);Object storage=access.storageOwner(tile,address);tileClass=tile==null?"null":tile.getClass().getName();budget();
        stage("read-initial");reads++;List<Tank> before=values(access.read(tile,address));budget();
        // 原生权限回调也可能改变资源。最后回调之后重新读完整集合，绝不发布早先的数量。
        stage("resolve-recheck");Object resolved=access.resolve(address);budget();
        if(resolved!=tile){throw failure("流体最后权限回调后完整端口资源改变");}
        stage("read-recheck");reads++;List<Tank> after=values(access.read(tile,address));budget();
        if(!same(before,after)){throw failure("流体最后权限回调后完整端口资源改变");}
        stage("passive-scope");boolean passive=access.passiveScope(tile,address);budget();
        if(!passive||storage==null||storage!=access.storageOwner(tile,address)){throw failure("流体端口读取期间玩家、站点或储液位置改变");}
        budget();
        return new Frame(tile,storage,new Observation(address,before));
    }
    static final class Frame {
        final Object tile,storage;final Observation observation;
        Frame(Object tile,Object storage,Observation observation){this.tile=tile;this.storage=storage;this.observation=observation;}
        boolean samePort(Frame other){return tile==other.tile&&storage==other.storage;}
    }
    boolean enoughAtTransferTank(Object tile,boolean fill,Tank requested,List<Tank> tanks)throws ReflectiveOperationException {
        int index=access.directedTank(tile,fill,tanks);
        if(index<0){return true;}
        Tank actual=tanks.get(index);
        if(actual.amountMb>0&&!requested.identity.equals(actual.identity)){return false;}
        long available=fill?(long)actual.capacityMb-actual.amountMb:actual.amountMb;
        return available>=requested.amountMb;
    }
    boolean passive(Object tile,Object storage,Address address)throws ReflectiveOperationException {return access.passiveScope(tile,address)&&storage==access.storageOwner(tile,address);}
    private List<Tank> values(List<Tank> tanks)throws ReflectiveOperationException {
        if(tanks==null||tanks.size()>MAX_TANKS){throw failure("完整流体tankInfo数量超过4096预算");}
        this.tanks=tanks.size();
        List<Tank> result=new ArrayList<Tank>();long chars=0;
        for(Tank tank:tanks){if(tank==null){throw failure("完整流体tankInfo含未知项");}chars+=tank.identity==null?0:tank.identity.length();if(chars>1048576){throw failure("完整流体身份累计超限");}result.add(tank);budget();}
        return result;
    }
    private static List<Tank> boundedValues(List<Tank> tanks)throws ReflectiveOperationException {
        if(tanks==null||tanks.size()>MAX_TANKS){throw failure("完整流体tankInfo数量超过4096预算");}
        List<Tank> result=new ArrayList<Tank>();long characters=0;
        for(Tank value:tanks){if(value==null){throw failure("完整流体tankInfo含未知项");}characters+=value.identity==null?0:value.identity.length();if(characters>1048576){throw failure("完整流体身份累计超限");}result.add(value);}
        return Collections.unmodifiableList(result);
    }
    static boolean sameLayout(List<Tank> first,List<Tank> second){
        if(first.size()!=second.size()){return false;}
        List<Integer> a=new ArrayList<Integer>(),b=new ArrayList<Integer>();
        for(Tank value:first){a.add(value.capacityMb);}for(Tank value:second){b.add(value.capacityMb);}
        Collections.sort(a);Collections.sort(b);return a.equals(b);
    }
    static boolean same(List<Tank> first,List<Tank> second){
        if(first.size()!=second.size()){return false;}List<String> a=new ArrayList<String>(),b=new ArrayList<String>();
        for(Tank value:first){a.add(value.signature());}for(Tank value:second){b.add(value.signature());}
        Collections.sort(a);Collections.sort(b);return a.equals(b);
    }
    static boolean sameOrdered(List<Tank> first,List<Tank> second){
        if(first.size()!=second.size()){return false;}
        for(int index=0;index<first.size();index++){
            if(!first.get(index).signature().equals(second.get(index).signature())){return false;}
        }
        return true;
    }
    private void stage(String next){stage=next;stageStarted=access.nanoTime();}
    private void budget()throws ReflectiveOperationException {
        long now=access.nanoTime(),elapsed=now-started;
        // 已进入有界原生临界段不能因调度/GC累计耗时误判；工作规模与身份上限仍拒绝。
        if(++work>64L*MAX_TANKS*512||frames>4096||reads>16384){throw failure("流体完整核验超过结构工作预算");}
        if(elapsed>50000000L&&!slowReported){
            slowReported=true;
            // 仅超限时记一次有界诊断，不记录背包/NBT，也不重试或改变实际读取次数。
            LOG.warn("event=fluid_read_slow stage={} elapsedNs={} stageNs={} frames={} reads={} tanks={} side={} tileClass={} position={},{},{},{}",
                    stage,elapsed,now-stageStarted,frames,reads,tanks,readingAddress.side,tileClass,
                    readingAddress.dimension,readingAddress.x,readingAddress.y,readingAddress.z);
        }
    }
    static final class ReadBudgetExceeded extends ReadBudgetExceededException {
        private static final long serialVersionUID=1L;
        final String stage,tileClass;final long elapsedNanos,stageNanos;final int frames,reads,tanks,side;
        ReadBudgetExceeded(String stage,long elapsed,long stageElapsed,int frames,int reads,int tanks,int side,String tileClass){
            super("流体读取合作预算超限（"+stage+"，累计"+(elapsed/1000000L)+"ms，本段"+(stageElapsed/1000000L)+"ms，面"+side+"）");
            this.stage=stage;elapsedNanos=elapsed;stageNanos=stageElapsed;this.frames=frames;this.reads=reads;this.tanks=tanks;this.side=side;this.tileClass=tileClass;
        }
    }
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Object resolve(Address address)throws ReflectiveOperationException;
        default Object inputCleanupTarget(Object tile,Address address,List<Tank> observed,boolean separateOutput)throws ReflectiveOperationException{return null;}
        default Object storageOwner(Object tile,Address address)throws ReflectiveOperationException {return tile;}
        default void requireCollectible(Object tile,String identity)throws ReflectiveOperationException { }
        default boolean partialOutput(Object tile)throws ReflectiveOperationException {return false;}
        default Object currentTile(Address address)throws ReflectiveOperationException {throw failure("流体末次端口身份核验未适配");}
        List<Tank> read(Object tile,Address address)throws ReflectiveOperationException;
        default boolean allows(Object tile,Address address,String registryName,boolean fill)throws ReflectiveOperationException {throw failure("流体方向能力未适配");}
        default int directedTank(Object tile,boolean fill,List<Tank> observed)throws ReflectiveOperationException {return observed.size()==1?0:-1;}
        default boolean configuredSlot(Object tile,Address address,String registryName,boolean fill,List<Tank> observed)throws ReflectiveOperationException {return false;}
        default boolean allowsEmptyOutput(Object tile,Address address,String registryName,List<Tank> observed)throws ReflectiveOperationException {
            return false;
        }
        boolean passiveScope(Object tile,Address address)throws ReflectiveOperationException;
    }
    public static boolean nativeOutputHatch(Class<?> type){
        return type!=null&&(ReflectiveAccess.STANDARD_OUTPUT_HATCH.get(type)||"goodgenerator.blocks.tileEntity.AntimatterOutputHatch".equals(type.getName()));
    }
    /** GT 5.09.54.275 的占槽判断早于过滤判定。只核清空后仍生效的配方、锁液及蒸汽限制，不改原罐。 */
    static boolean permitsAfterClearing(Object meta,Object fluid,Object sample,boolean fill,boolean basic)throws ReflectiveOperationException {
        Class<?>[] stack={sample.getClass()};
        if(fill){
            if(!basic){return Boolean.TRUE.equals(call(meta,stack,new Object[]{sample},"isFluidInputAllowed"));}
            Object recipes=call(meta,new Class<?>[0],new Object[0],"getRecipeMap");
            return recipes!=null&&Boolean.TRUE.equals(call(recipes,stack,new Object[]{sample},"containsInput"));
        }
        if(Boolean.TRUE.equals(call(meta,new Class<?>[0],new Object[0],"isFluidLocked"))){
            Object locked=call(meta,new Class<?>[0],new Object[0],"getLockedFluid");
            return locked==null||locked==fluid;
        }
        boolean steam=Boolean.TRUE.equals(findMethod(Class.forName("gregtech.api.util.GTModHandler"),stack,"isSteam").invoke(null,sample));
        return Boolean.TRUE.equals(call(meta,new Class<?>[0],new Object[0],steam?"outputsSteam":"outputsLiquids"));
    }
    private static final class ReflectiveAccess implements Access {
        private static final ClassValue<Boolean> STANDARD_OUTPUT_HATCH=new ClassValue<Boolean>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    ClassLoader loader=type.getClassLoader();
                    Class<?> hatch=Class.forName("gregtech.api.metatileentity.implementations.MTEHatchOutput",false,loader);
                    if(type==hatch){return true;}
                    if(!hatch.isAssignableFrom(type)){return false;}
                    Class<?> side=Class.forName("net.minecraftforge.common.util.ForgeDirection",false,loader);
                    Class<?> fluid=Class.forName("net.minecraftforge.fluids.Fluid",false,loader);
                    Class<?> stack=Class.forName("net.minecraftforge.fluids.FluidStack",false,loader);
                    // 容量允许由子类提供。空罐证明只复用于保持原生液格、侧面、锁和抽取语义的输出仓。
                    return inherits(type,hatch,new Class<?>[0],"getFluid","getDrainableStack","isDrainableStackSeparate",
                            "canTankBeEmptied","isFluidChangingAllowed","isFluidLocked","getLockedFluid","outputsSteam","outputsLiquids")
                            &&inherits(type,hatch,new Class<?>[]{side},"getTankInfo","isLiquidOutput")
                            &&inherits(type,hatch,new Class<?>[]{stack},"setDrainableStack","canStoreFluid")
                            &&inherits(type,hatch,new Class<?>[]{side,fluid},"canDrain")
                            &&inherits(type,hatch,new Class<?>[]{int.class,boolean.class},"drain")
                            &&inherits(type,hatch,new Class<?>[]{side,int.class,boolean.class},"drain")
                            &&inherits(type,hatch,new Class<?>[]{side,stack,boolean.class},"drain")
                            &&inherits(type,hatch,new Class<?>[]{side,stack,int.class,boolean.class},"drain");
                }catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return false;}
            }
        };
        private static boolean inherits(Class<?> type,Class<?> base,Class<?>[] params,String... names)throws NoSuchMethodException {
            for(String name:names){
                if(!type.getMethod(name,params).equals(base.getMethod(name,params))){return false;}
            }
            return true;
        }

        final Object player,world,bag,uuid,capabilities,defaults;
        private InteractionReach.Pose pose;
        final Class<?> handler=Class.forName("net.minecraftforge.fluids.IFluidHandler"),inventory=Class.forName("net.minecraft.inventory.IInventory");
        final Class<?> playerType=Class.forName("net.minecraft.entity.player.EntityPlayer"),stackType=Class.forName("net.minecraft.item.ItemStack");
        final Class<?> fluidStack=Class.forName("net.minecraftforge.fluids.FluidStack"),direction=Class.forName("net.minecraftforge.common.util.ForgeDirection");
        final Class<?> registry=Class.forName("net.minecraftforge.fluids.FluidRegistry"),fluidType=Class.forName("net.minecraftforge.fluids.Fluid");
        final Class<?> tankInfo=Class.forName("net.minecraftforge.fluids.FluidTankInfo");
        final boolean remoteConfiguredSourceRead;
        final Method canFill=handler.getMethod("canFill",direction,fluidType),canDrain=handler.getMethod("canDrain",direction,fluidType);
        final Method orientation=direction.getMethod("getOrientation",int.class),tankInfos=handler.getMethod("getTankInfo",direction);
        final Method stackFluid=fluidStack.getMethod("getFluid"),fluidName=registry.getMethod("getFluidName",fluidType),registeredFluid=registry.getMethod("getFluid",String.class);
        private final Object visited;
        ReflectiveAccess(Object player,boolean remoteConfiguredSourceRead)throws ReflectiveOperationException {
            this(player,remoteConfiguredSourceRead,null);
        }
        ReflectiveAccess(Object player,boolean remoteConfiguredSourceRead,Object visited)throws ReflectiveOperationException {
            this.visited=visited;
            if(!Class.forName("net.minecraft.entity.player.EntityPlayerMP").isInstance(player)){throw failure("流体端口需要真实服务端玩家");}
            this.player=player;this.remoteConfiguredSourceRead=remoteConfiguredSourceRead;
            world=field(player,"worldObj","field_70170_p");bag=field(player,"inventory","field_71071_by");uuid=field(player,"entityUniqueID","field_96093_i");
            capabilities=field(player,"capabilities","field_71075_bZ");defaults=field(player,"inventoryContainer","field_71069_bz");
        }
        @Override public Object resolve(Address a)throws ReflectiveOperationException {
            pose=InteractionReach.pose(player);
            if(!base(a)||!remoteConfiguredSourceRead&&!InteractionReach.canReach(player,a.x,a.y,a.z)){
                throw failure("流体玩家、世界、默认容器、加载或距离不符");
            }
            if(!loaded(a)){throw remoteConfiguredSourceRead?new InventoryLogisticsAdapter.RemoteStockUnavailableException("流体站点未加载"):failure("流体站点未加载");}
            Object tile=tile(a);
            if(!handler.isInstance(tile)){
                if(!NativeBlockAccess.allowed(world,player,playerType,a.x,a.y,a.z)){throw failure("领地或世界规则拒绝读取流体站点");}
                if(tile==null&&!InvalidStorageException.noTileExpected(world,a.x,a.y,a.z)){
                    throw remoteConfiguredSourceRead?new InventoryLogisticsAdapter.RemoteStockUnavailableException("流体站点未加载"):failure("流体站点未加载");
                }
                if(!loaded(a)||tile(a)!=tile){throw failure("流体站点已变化");}
                throw new InvalidStorageException("站点没有正规IFluidHandler能力");
            }
            boolean usable;
            if(inventory.isInstance(tile)){
                if(!NativeBlockAccess.allowed(world,player,playerType,a.x,a.y,a.z)){
                    throw remoteConfiguredSourceRead?new InventoryLogisticsAdapter.RemoteStockUnavailableException("领地或世界规则拒绝远端流体读取"):failure("领地或世界规则拒绝使用流体机器");
                }
                if(remoteConfiguredSourceRead){
                    try{
                        Class<?> base=Class.forName("gregtech.api.metatileentity.BaseMetaTileEntity",false,tile.getClass().getClassLoader());
                        if(tile.getClass()!=base){
                            if(visited!=tile){throw new ServerStockReader.SiteRequired();}
                            GenericInventoryPort.requireExistingGtOwner(tile,uuid);
                            if(!Boolean.TRUE.equals(call(tile,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"))){
                                throw new ServerStockReader.SiteRequired();
                            }
                        }else{
                            GenericInventoryPort.requireRemoteGtOwner(tile,player,uuid);
                            Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
                            if(meta==null||call(meta,new Class<?>[0],new Object[0],"getBaseMetaTileEntity")!=tile
                                    ||!Boolean.TRUE.equals(call(tile,new Class<?>[0],new Object[0],"canAccessData"))
                                    ||((Number)call(tile,new Class<?>[0],new Object[0],"getTimer")).longValue()<=1L
                                    ||!Boolean.TRUE.equals(call(meta,new Class<?>[]{playerType},new Object[]{player},"isAccessAllowed"))){
                                throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("GT远端流体权限未获确认");
                            }
                        }
                        usable=true;
                    }catch(InventoryLogisticsAdapter.RemoteStockUnavailableException unavailable){throw unavailable;}
                    catch(ReflectiveOperationException|RuntimeException unavailable){
                        throw new InventoryLogisticsAdapter.RemoteStockUnavailableException("GT远端流体权限无法核实");
                    }
                }else{
                    GenericInventoryPort.requireExistingGtOwner(tile,uuid);
                    usable=Boolean.TRUE.equals(call(tile,new Class<?>[]{playerType},new Object[]{player},"isUseableByPlayer","func_70300_a"));
                }
            }else{
                if(!NativeFluidStorage.supports(tile)){
                    throw remoteConfiguredSourceRead?new InventoryLogisticsAdapter.RemoteStockUnavailableException("流体端口没有可确认的原生玩家访问权限"):failure("流体端口没有可确认的原生玩家访问权限");
                }
                usable=NativeFluidStorage.allowed(world,player,playerType,a);
            }
            if(!usable
                    ||!Boolean.TRUE.equals(call(player,new Class<?>[]{int.class,int.class,int.class,int.class,stackType},new Object[]{a.x,a.y,a.z,a.side,null},"canPlayerEdit","func_82247_a"))
                    ||!loaded(a)||tile(a)!=tile||!passiveScope(tile,a)){
                throw remoteConfiguredSourceRead?new InventoryLogisticsAdapter.RemoteStockUnavailableException("流体原生访问权限或当前站点变化"):failure("流体原生访问权限或当前站点变化");
            }
            return tile;
        }
        @Override public Object storageOwner(Object tile,Address a)throws ReflectiveOperationException {
            return NativeFluidStorage.backing(tile,world,a);
        }
        @Override public void requireCollectible(Object tile,String identity)throws ReflectiveOperationException {
            if(!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(tile.getClass().getName())){return;}
            Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
            if(meta==null){return;}
            String type=meta.getClass().getName();
            // 反物质仓的原生固定样本与当前库存无关。选格保存也要核对完整流体身份。
            if(identity!=null&&"goodgenerator.blocks.tileEntity.AntimatterOutputHatch".equals(type)
                    &&!identity.equals(sampleIdentity(field(meta,"ANTIMATTER")))){
                throw failure("反物质输出仓只能绑定反物质流体");
            }
            if("gregtech.api.metatileentity.implementations.MTEHatchVoid".equals(type)){
                throw failure("纯虚空输出仓会销毁流体，没有可抽取的液格，无法作为收货端口");
            }
        }
        @Override public boolean partialOutput(Object tile)throws ReflectiveOperationException {
            if(!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(tile.getClass().getName())){return false;}
            Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
            if(meta==null){return false;}
            String standard="gregtech.api.metatileentity.implementations.MTEHatchOutput";
            for(Class<?> c=meta.getClass();c!=null;c=c.getSuperclass()){
                if(c.getName().startsWith("gregtech.common.tileentities.machines.outputme.")){return false;}
                if(standard.equals(c.getName())){return c!=meta.getClass();}
            }
            return false;
        }
        private boolean base(Address a)throws ReflectiveOperationException {
            return field(player,"worldObj","field_70170_p")==world&&field(player,"inventory","field_71071_by")==bag&&field(player,"entityUniqueID","field_96093_i")==uuid
                    &&integer(field(player,"dimension","field_71093_bK"))==a.dimension&&!Boolean.TRUE.equals(field(world,"isRemote","field_72995_K"))
                    &&field(player,"capabilities","field_71075_bZ")==capabilities&&Boolean.TRUE.equals(field(capabilities,"allowEdit","field_75099_e"))
                    &&field(player,"inventoryContainer","field_71069_bz")==defaults&&field(player,"openContainer","field_71070_bA")==defaults
                    &&field(bag,"itemStack","field_70457_g")==null&&pose!=null&&pose.unchanged(player);
        }
        @Override public boolean passiveScope(Object tile,Address a)throws ReflectiveOperationException {
            return base(a)&&field(tile,"worldObj","field_145850_b")==world&&!Boolean.TRUE.equals(field(tile,"tileEntityInvalid","field_145846_f"))
                    &&integer(field(tile,"xCoord","field_145851_c"))==a.x&&integer(field(tile,"yCoord","field_145848_d"))==a.y&&integer(field(tile,"zCoord","field_145849_e"))==a.z;
        }
        private boolean loaded(Address a)throws ReflectiveOperationException{return Boolean.TRUE.equals(call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{a.x,a.y,a.z},"blockExists","func_72899_e"));}
        private Object tile(Address a)throws ReflectiveOperationException{return call(world,new Class<?>[]{int.class,int.class,int.class},new Object[]{a.x,a.y,a.z},"getTileEntity","func_147438_o");}
        @Override public Object currentTile(Address address)throws ReflectiveOperationException {return loaded(address)?tile(address):null;}
        @Override public List<Tank> read(Object tile,Address address)throws ReflectiveOperationException {
            Object side=orientation.invoke(null,address.side);
            Object raw=tankInfos.invoke(tile,side);
            if(!(raw instanceof Object[])){throw failure("流体端口没有完整tankInfo");}Object[] infos=((Object[])raw).clone();
            if(infos.length>MAX_TANKS){throw failure("完整tankInfo超过4096预算");}
            Object[] stacks=new Object[infos.length],tags=new Object[infos.length],fluids=new Object[infos.length];
            List<Tank> result=new ArrayList<Tank>();
            for(int index=0;index<infos.length;index++){
                Object info=infos[index];
                if(info==null||info.getClass()!=tankInfo){throw failure("流体tankInfo条目无效");}
                int capacity=integer(field(info,"capacity"));Object stack=field(info,"fluid");
                stacks[index]=stack;
                if(stack==null){result.add(new Tank(null,null,0,capacity));continue;}
                if(stack.getClass()!=fluidStack){throw failure("流体栈类型未知");}int amount=integer(field(stack,"amount"));Object tag=field(stack,"tag");
                Object fluid=stackFluid.invoke(stack);String name=(String)fluidName.invoke(null,fluid);
                tags[index]=tag;fluids[index]=fluid;
                if(name==null||registeredFluid.invoke(null,name)!=fluid){throw failure("流体注册身份未知");}
                String nbt=canonicalTag(tag);result.add(new Tank(name,nbt,amount,capacity));
                if(integer(field(stack,"amount"))!=amount||field(stack,"tag")!=tag||stackFluid.invoke(stack)!=fluid||!nbt.equals(canonicalTag(tag))){throw failure("流体身份描述期间原栈改变");}
            }
            // 后续tank描述不得偷偷改变较早项；此处复核已获取的全部原始栈和完整NBT。
            for(int index=0;index<infos.length;index++){
                Tank value=result.get(index);Object stack=stacks[index];
                if(field(infos[index],"fluid")!=stack||integer(field(infos[index],"capacity"))!=value.capacityMb
                        ||stack!=null&&(integer(field(stack,"amount"))!=value.amountMb||field(stack,"tag")!=tags[index]
                        ||stackFluid.invoke(stack)!=fluids[index]||!value.nbt.equals(canonicalTag(tags[index])))){
                    throw failure("完整流体描述期间较早tank资源改变");
                }
            }
            return result;
        }
        @Override public boolean allows(Object tile,Address address,String registryName,boolean fill)throws ReflectiveOperationException {
            Object fluid=registeredFluid.invoke(null,registryName);
            if(fluid==null||!registryName.equals(fluidName.invoke(null,fluid))){throw failure("当前计划流体未注册或身份不一致");}
            Object side=orientation.invoke(null,address.side);
            if(!NativeFluidStorage.permitsSide(tile,address.side,fill)){return false;}
            Object allowed=(fill?canFill:canDrain).invoke(tile,side,fluid);
            if(!(allowed instanceof Boolean)){throw failure("流体方向能力返回未知类型");}
            if(registeredFluid.invoke(null,registryName)!=fluid
                    ||!registryName.equals(fluidName.invoke(null,fluid))){throw failure("流体方向回调后注册身份改变");}
            return ((Boolean)allowed).booleanValue();
        }
        @Override public int directedTank(Object tile,boolean fill,List<Tank> observed)throws ReflectiveOperationException {
            if(observed.size()==1){return 0;}
            if(observed.size()!=2||!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(tile.getClass().getName())){return -1;}
            Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
            if(meta!=null&&"gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe".equals(meta.getClass().getName())
                    &&Boolean.TRUE.equals(field(meta,"hasInputFluidSlot"))&&Boolean.TRUE.equals(field(meta,"hasOutputFluidSlot"))){return fill?0:1;}
            return -1;
        }
        @Override public Object inputCleanupTarget(Object tile,Address address,List<Tank> observed,boolean separateOutput)throws ReflectiveOperationException {
            if(!NativeBlockAccess.allowed(world,player,playerType,address.x,address.y,address.z)){
                throw failure("当前玩家无权清理此流体输入");
            }
            if(!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(tile.getClass().getName())){
                if(separateOutput||observed.size()!=1||NativeFluidStorage.networkBacked(tile)){
                    throw failure("此侧面无法确认独立输入罐；保留原液");
                }
                Tank contents=observed.get(0);
                if(contents.amountMb>0&&!allows(tile,address,contents.registryName,false)){throw failure("流体端口不允许取回本轮旧液");}
                return tile;
            }
            Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
            if(meta==null||call(meta,new Class<?>[0],new Object[0],"getBaseMetaTileEntity")!=tile){
                throw failure("原生输入罐的机器身份改变");
            }
            String type=meta.getClass().getName();
            boolean basic="gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe".equals(type);
            boolean hatch="gregtech.api.metatileentity.implementations.MTEHatchInput".equals(type);
            boolean output=basic&&Boolean.TRUE.equals(field(meta,"hasOutputFluidSlot"));
            if((!hatch&&(!basic||!Boolean.TRUE.equals(field(meta,"hasInputFluidSlot"))))
                    ||observed.size()!=(output?2:1)||separateOutput&&!output){
                throw failure("无法确认独立的 GT 实体输入罐；保留原液");
            }
            Object input=call(meta,new Class<?>[0],new Object[0],"getFluidTank");
            Object outputTank=output?call(meta,new Class<?>[0],new Object[0],"getFluidOutputTank"):null;
            if(input==null||!"com.gtnewhorizons.modularui.common.fluid.FluidStackTank".equals(input.getClass().getName())
                    ||output&&(outputTank==null||outputTank==input||outputTank.getClass()!=input.getClass())){
                throw failure("GT 输入罐与收货罐的物理身份不明确");
            }
            Tank contents=observed.get(0);
            Object side=orientation.invoke(null,address.side);
            Object cover=call(tile,new Class<?>[]{direction},new Object[]{side},"getCoverAtSide");
            if(!canAccessSide(tile,meta,side,true)||cover==null){
                throw failure("原输入面的机器或覆盖板访问权限已失效");
            }
            if(contents.amountMb>0){
                Object fluid=registeredFluid.invoke(null,contents.registryName);
                if(fluid==null||!Boolean.TRUE.equals(call(cover,new Class<?>[]{fluidType},new Object[]{fluid},"letsFluidOut"))
                        ||!contents.registryName.equals(fluidName.invoke(null,fluid))){
                    throw failure("覆盖板不允许取回输入罐中的流体");
                }
            }
            // 正式 GT 输入 GUI 调用此实体罐；Forge 的机壳 drain 在双罐机器上只对应输出。
            Object raw=call(input,new Class<?>[0],new Object[0],"getFluid");
            int amount=raw==null?0:integer(field(raw,"amount"));
            if(amount!=contents.amountMb||integer(call(input,new Class<?>[0],new Object[0],"getRealCapacity"))!=contents.capacityMb
                    ||amount>0&&(!contents.identity.equals(sampleIdentity(raw))||basic&&call(meta,new Class<?>[0],new Object[0],"getDrainableStack")==raw)
                    ||call(meta,new Class<?>[0],new Object[0],"getFluidTank")!=input
                    ||output&&call(meta,new Class<?>[0],new Object[0],"getFluidOutputTank")!=outputTank
                    ||call(tile,new Class<?>[]{direction},new Object[]{side},"getCoverAtSide")!=cover
                    ||!canAccessSide(tile,meta,side,true)){
                throw failure("原生输入罐、可见液体或访问许可已变化");
            }
            return input;
        }
        @Override public boolean configuredSlot(Object tile,Address address,String name,boolean fill,List<Tank> observed)throws ReflectiveOperationException {
            if(!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(tile.getClass().getName())){return false;}
            Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
            if(meta==null){return false;}
            String type=meta.getClass().getName();
            int index=0;
            boolean basic="gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe".equals(type);
            if(basic){
                boolean input=Boolean.TRUE.equals(field(meta,"hasInputFluidSlot"));
                boolean output=Boolean.TRUE.equals(field(meta,"hasOutputFluidSlot"));
                if(!(fill?input:output)||observed.size()!=(input?1:0)+(output?1:0)){return false;}
                if(!fill&&input){index=1;}
            }else{
                boolean supported=fill?"gregtech.api.metatileentity.implementations.MTEHatchInput".equals(type)
                        :nativeOutputHatch(meta.getClass());
                if(!supported||observed.size()!=1){return false;}
            }
            if(observed.get(index).capacityMb<=0||!Boolean.TRUE.equals(call(meta,new Class<?>[0],new Object[0],fill?"canTankBeFilled":"canTankBeEmptied"))){return false;}
            Object side=orientation.invoke(null,address.side);
            Object fluid=registeredFluid.invoke(null,name);
            if(fluid==null||!name.equals(fluidName.invoke(null,fluid))||!canAccessSide(tile,meta,side,fill)){return false;}
            Tank contents=observed.get(index);
            if(!fill&&emptyTank(contents)){return allowsEmptyOutput(tile,address,name,observed);}
            if(contents.amountMb>0&&!name.equals(contents.registryName)&&(fill||STANDARD_OUTPUT_HATCH.get(meta.getClass()))){
                Object sample=fluidStack.getConstructor(fluidType,int.class).newInstance(fluid,1);
                if(!permitsAfterClearing(meta,fluid,sample,fill,basic)){return false;}
            }
            Object cover=call(tile,new Class<?>[]{direction},new Object[]{side},"getCoverAtSide");
            return cover!=null&&Boolean.TRUE.equals(call(cover,new Class<?>[]{fluidType},new Object[]{fluid},fill?"letsFluidIn":"letsFluidOut"))
                    &&registeredFluid.invoke(null,name)==fluid&&canAccessSide(tile,meta,side,fill)
                    &&call(tile,new Class<?>[]{direction},new Object[]{side},"getCoverAtSide")==cover;
        }
        @Override public boolean allowsEmptyOutput(Object tile,Address address,String registryName,List<Tank> observed)throws ReflectiveOperationException {
            // GT 的 canDrain 依赖现货。这里仅在配置时证明空输出罐及其原生访问面。
            if(!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(tile.getClass().getName())){return false;}
            Object meta=call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity");
            if(meta==null){return false;}
            boolean hatch=nativeOutputHatch(meta.getClass());
            if(hatch){
                if(observed.size()!=1||!emptyTank(observed.get(0))){return false;}
            }else if(!emptyBasicMachineOutput(meta,observed)){return false;}
            Object side=orientation.invoke(null,address.side);
            if(!canAccessSide(tile,meta,side,false)){return false;}
            Object cover=call(tile,new Class<?>[]{direction},new Object[]{side},"getCoverAtSide");
            Object fluid=registeredFluid.invoke(null,registryName);
            if(cover==null||fluid==null||!Boolean.TRUE.equals(call(cover,new Class<?>[]{fluidType},new Object[]{fluid},"letsFluidOut"))){return false;}
            if(hatch){
                Object sample=fluidStack.getConstructor(fluidType,int.class).newInstance(fluid,1);
                if(!Boolean.TRUE.equals(call(meta,new Class<?>[]{fluidStack},new Object[]{sample},"canStoreFluid"))){return false;}
            }
            return registeredFluid.invoke(null,registryName)==fluid&&registryName.equals(fluidName.invoke(null,fluid))
                    &&canAccessSide(tile,meta,side,false)&&call(tile,new Class<?>[]{direction},new Object[]{side},"getCoverAtSide")==cover;
        }
        private boolean canAccessSide(Object tile,Object meta,Object side,boolean fill)throws ReflectiveOperationException {
            return call(tile,new Class<?>[0],new Object[0],"getMetaTileEntity")==meta
                    &&Boolean.TRUE.equals(call(tile,new Class<?>[0],new Object[0],"canAccessData"))
                    &&((Long)call(tile,new Class<?>[0],new Object[0],"getTimer"))>5L
                    &&Boolean.FALSE.equals(field(tile,fill?"mInputDisabled":"mOutputDisabled"))
                    &&Boolean.TRUE.equals(call(meta,new Class<?>[]{direction},new Object[]{side},fill?"isLiquidInput":"isLiquidOutput"));
        }
        private boolean emptyBasicMachineOutput(Object meta,List<Tank> observed)throws ReflectiveOperationException {
            if(!"gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe".equals(meta.getClass().getName())
                    ||!Boolean.TRUE.equals(field(meta,"hasOutputFluidSlot"))){return false;}
            // 此原生实现先列输入罐（如有），再列输出罐。位置只用于核对布局，事务仍按侧面操作。
            int output=Boolean.TRUE.equals(field(meta,"hasInputFluidSlot"))?1:0;
            if(observed.size()!=output+1||!emptyTank(observed.get(output))){return false;}
            return observed.get(output).capacityMb==integer(call(meta,new Class<?>[0],new Object[0],"getCapacity"))
                    &&Boolean.TRUE.equals(call(meta,new Class<?>[0],new Object[0],"canTankBeEmptied"))
                    &&call(meta,new Class<?>[0],new Object[0],"getDrainableStack")==null;
        }
    }
    /** 与物品身份相同的类型前缀、排序compound、长度编码；不依赖NBT.toString或键迭代顺序。 */
    /** 配置取样只描述隔离副本，不授予任何流体搬运权限。 */
    public static String sampleIdentity(Object sample)throws ReflectiveOperationException {
        if(sample==null){return null;}
        ClassLoader loader=sample.getClass().getClassLoader();
        Class<?> stack=Class.forName("net.minecraftforge.fluids.FluidStack",false,loader),fluid=Class.forName("net.minecraftforge.fluids.Fluid",false,loader),registry=Class.forName("net.minecraftforge.fluids.FluidRegistry",false,loader);
        if(sample.getClass()!=stack||stack.getField("amount").getInt(sample)<1){throw failure("流体样本不是正规正量FluidStack");}
        Object value=stack.getMethod("getFluid").invoke(sample);
        Object name=registry.getMethod("getFluidName",fluid).invoke(null,value);
        if(!(name instanceof String)||registry.getMethod("getFluid",String.class).invoke(null,name)!=value){throw failure("流体样本注册身份改变");}
        return ((String)name).length()+":"+name+":"+canonicalTag(stack.getField("tag").get(sample));
    }

    static String canonicalBytes(byte[] bytes)throws ReflectiveOperationException {
        if(bytes==null){return "null";}if(bytes.length>65536){throw failure("流体NBT字节超限");}
        try{DataInputStream input=new DataInputStream(new ByteArrayInputStream(bytes));String result=tag(input,10,0,new int[1]);if(input.available()!=0){throw failure("流体NBT含尾随数据");}return result;}
        catch(IOException invalid){throw new ReflectiveOperationException("流体NBT无法读取",invalid);}
    }
    static String canonicalTag(Object tag)throws ReflectiveOperationException {
        if(tag==null){return "null";}if(tag.getClass()!=Class.forName("net.minecraft.nbt.NBTTagCompound")){throw failure("流体NBT不是原生compound");}
        BoundedBytes bytes=new BoundedBytes();DataOutputStream out=new DataOutputStream(bytes);
        try{call(tag,new Class<?>[]{DataOutput.class},new Object[]{out},"write","func_74734_a");}
        catch(StackOverflowError invalid){throw new ReflectiveOperationException("流体NBT递归溢出",invalid);}
        return canonicalBytes(bytes.toByteArray());
    }
    private static String tag(DataInputStream input,int type,int depth,int[] nodes)throws IOException,ReflectiveOperationException {
        if(depth>32||++nodes[0]>8192){throw failure("流体NBT深度或节点超限");}
        switch(type){
            case 1:return "b"+input.readByte();case 2:return "s"+input.readShort();case 3:return "i"+input.readInt();case 4:return "l"+input.readLong();
            case 5:{int bits=input.readInt();if(Float.isNaN(Float.intBitsToFloat(bits))){throw failure("NaN流体NBT无法确认等价");}return "f"+Integer.toHexString(bits);}
            case 6:{long bits=input.readLong();if(Double.isNaN(Double.longBitsToDouble(bits))){throw failure("NaN流体NBT无法确认等价");}return "d"+Long.toHexString(bits);}
            case 7:{int length=length(input.readInt());StringBuilder value=new StringBuilder("bytes[");for(int i=0;i<length;i++){value.append(input.readByte()).append(',');}return value.append(']').toString();}
            case 8:return "string"+text(input.readUTF());
            case 9:{int child=input.readUnsignedByte(),length=length(input.readInt());if(child==0&&length!=0){throw failure("非空流体NBT列表类型无效");}StringBuilder value=new StringBuilder("list"+child+"[");for(int i=0;i<length;i++){value.append(tag(input,child,depth+1,nodes)).append(';');}return value.append(']').toString();}
            case 10:{Map<String,String> entries=new TreeMap<String,String>();int child;while((child=input.readUnsignedByte())!=0){String key=input.readUTF();if(entries.containsKey(key)){throw failure("流体NBT重复键");}entries.put(key,tag(input,child,depth+1,nodes));}StringBuilder value=new StringBuilder("compound{");for(Map.Entry<String,String> entry:entries.entrySet()){value.append(text(entry.getKey())).append('=').append(entry.getValue()).append(';');}return value.append('}').toString();}
            case 11:{int length=length(input.readInt());StringBuilder value=new StringBuilder("ints[");for(int i=0;i<length;i++){value.append(input.readInt()).append(',');}return value.append(']').toString();}
            default:throw failure("流体NBT类型未知");
        }
    }
    private static int length(int value)throws ReflectiveOperationException {if(value<0||value>8192){throw failure("流体NBT数组长度超限");}return value;}
    private static String text(String value){return value.length()+":"+value;}
    private static final class BoundedBytes extends ByteArrayOutputStream {
        @Override public synchronized void write(int value){if(count>=65536){throw new IllegalArgumentException("流体NBT字节超限");}super.write(value);}
        @Override public synchronized void write(byte[] bytes,int offset,int length){if(length<0||count>65536-length){throw new IllegalArgumentException("流体NBT字节超限");}super.write(bytes,offset,length);}
    }
    static Object field(Object target,String...names)throws ReflectiveOperationException {
        return findField(target.getClass(),names).get(target);
    }
    private static Field findField(Class<?> target,String...names)throws ReflectiveOperationException {
        ConcurrentMap<List<String>,Field> cache=FIELDS.get(target);List<String> key=Arrays.asList(names.clone());Field cached=cache.get(key);
        if(cached!=null){return cached;}
        for(Class<?> type=target;type!=null;type=type.getSuperclass()){
            for(String name:names){try{Field result=type.getDeclaredField(name);result.setAccessible(true);Field prior=cache.putIfAbsent(key,result);return prior==null?result:prior;}
                catch(NoSuchFieldException absent){/* MCP/SRG字段别名。 */}}
        }
        throw new NoSuchFieldException(names[0]);
    }
    static Object call(Object target,Class<?>[] params,Object[] args,String...names)throws ReflectiveOperationException {
        return findMethod(target.getClass(),params,names).invoke(target,args);
    }
    private static Method findMethod(Class<?> target,Class<?>[] params,String...names)throws ReflectiveOperationException {
        ConcurrentMap<MethodKey,Method> cache=METHODS.get(target);MethodKey key=new MethodKey(params,names);Method cached=cache.get(key);
        if(cached!=null){return cached;}
        for(Class<?> type=target;type!=null;type=type.getSuperclass()){
            for(String name:names){try{Method result=type.getDeclaredMethod(name,params);result.setAccessible(true);Method prior=cache.putIfAbsent(key,result);return prior==null?result:prior;}
                catch(NoSuchMethodException absent){/* MCP/SRG方法别名。 */}}
        }
        throw new NoSuchMethodException(names[0]);
    }
    private static final class MethodKey {
        private final Class<?>[] parameters;private final String[] names;
        MethodKey(Class<?>[] parameters,String[] names){this.parameters=parameters.clone();this.names=names.clone();}
        @Override public int hashCode(){return 31*Arrays.hashCode(parameters)+Arrays.hashCode(names);}
        @Override public boolean equals(Object other){if(!(other instanceof MethodKey)){return false;}MethodKey key=(MethodKey)other;return Arrays.equals(parameters,key.parameters)&&Arrays.equals(names,key.names);}
    }
    private static int integer(Object value)throws ReflectiveOperationException {if(!(value instanceof Integer)){throw failure("流体整数接口类型无效");}return (Integer)value;}
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
}
