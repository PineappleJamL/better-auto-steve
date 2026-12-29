package org.betterautosteve.dev;

import org.betterautosteve.client.PlayerInventoryReader;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 新流体物流验收设施：两只独立原箱、原生LV Mixer与Super Tank；不投料或造产物。 */
public final class DevFluidLogisticsFixture {
    public interface Scope { void verify()throws ReflectiveOperationException; }
    enum Kind { SOURCE, DEPOSIT, MIXER, TANK, ROOF }
    static final class Point {
        final int x,y,z;final Kind kind;
        Point(int x,int y,int z,Kind kind){this.x=x;this.y=y;this.z=z;this.kind=kind;}
    }
    static final class Context {
        final Object world;final int dimension;final double[] pose;final boolean remote;
        Context(Object world,int dimension,double[] pose,boolean remote){this.world=world;this.dimension=dimension;this.pose=pose;this.remote=remote;}
    }
    interface Access {
        default long nanoTime(){return System.nanoTime();}
        Context context(Object player)throws ReflectiveOperationException;
        boolean safe(Object world,Point point)throws ReflectiveOperationException;
        boolean roofSafe(Object world,Point point)throws ReflectiveOperationException;
        boolean placeRoof(Object world,Point point)throws ReflectiveOperationException;
        boolean verifyRoof(Object world,Point point)throws ReflectiveOperationException;
        boolean rainShield(Object world,Point machine)throws ReflectiveOperationException;
        Object[] supplies()throws ReflectiveOperationException;
        String materialIdentity(Object resource)throws ReflectiveOperationException;
        boolean place(Object player,Object world,Point point,Object[] supplies)throws ReflectiveOperationException;
        Object tile(Object world,Point point)throws ReflectiveOperationException;
        void verify(Object[] tiles,Object[] supplies,int seeded)throws ReflectiveOperationException;
        void seed(Object[] tiles,Object[] supplies,int stage)throws ReflectiveOperationException;
        default void passive(Context expected,Object[] tiles,Object[] supplies,int seeded)throws ReflectiveOperationException {throw failure("缺少初始设施最终被动守卫");}
    }
    private final Access access;
    private boolean attempted;
    private long started;
    private Scope scope;
    public DevFluidLogisticsFixture(){this(new ReflectiveAccess());}
    DevFluidLogisticsFixture(Access access){if(access==null){throw new IllegalArgumentException("缺少流体物流初始设施接口");}this.access=access;}
    public synchronized Map<String,Object> prepare(Object player,String worldKey,ExecutionPlan plan,Scope scope)throws ReflectiveOperationException {
        if(attempted){throw failure("流体物流设施已尝试，不重建、不补料");}attempted=true;started=access.nanoTime();
        if(player==null||worldKey==null||worldKey.isEmpty()||scope==null){throw failure("缺少真实玩家、当前Host世界键或scope");}
        this.scope=scope;budget();Context initial=snapshot(access.context(player));require(initial,snapshot(access.context(player)));
        Object[] supplies=access.supplies();
        if(supplies==null||supplies.length!=5||supplies[0]==null||supplies[1]==null||supplies[2]==null||supplies[3]==null||supplies[4]==null){throw failure("固定空桶、面粉、电池与机器资源缺失");}
        validatePlan(plan,access.materialIdentity(supplies[1]));
        List<Point> points=find(initial);List<Point> roof=roof(points);Object[] tiles=new Object[4];
        // GT 5.09.54.275还检查四邻列降水高度；完整十字顶必须先于任何设施放置。
        for(Point point:roof){if(!withinReach(initial,point)||!access.roofSafe(initial.world,point)){throw failure("防雨顶无完整已加载近距空气位，不覆盖");}}
        int covered=0;
        for(Point point:roof){
            roofReferences(initial,roof,covered);access.verify(tiles,supplies,0);require(initial,snapshot(access.context(player)));budget();
            if(!withinReach(initial,point)||!access.roofSafe(initial.world,point)){throw failure("防雨顶首写前空气位或实体改变");}
            roofReferences(initial,roof,covered);access.verify(tiles,supplies,0);require(initial,snapshot(access.context(player)));budget();
            if(!access.roofSafe(initial.world,point)){throw failure("最后回调后防雨顶目标不再是已加载且无实体空气，禁止覆盖");}
            access.passive(initial,tiles,supplies,0);
            if(!access.placeRoof(initial.world,point)){throw failure("防雨顶原生放置结果未知，保留部分现场，不重发");}
            roofReferences(initial,roof,++covered);require(initial,snapshot(access.context(player)));budget();
        }
        shelter(initial,points,roof);
        for(int index=0;index<4;index++){
            shelter(initial,points,roof);
            references(initial,points,tiles,index);access.verify(tiles,supplies,0);
            Point point=points.get(index);if(!access.safe(initial.world,point)){throw failure("首写前空气位改变，不覆盖");}
            references(initial,points,tiles,index);access.verify(tiles,supplies,0);require(initial,snapshot(access.context(player)));budget();shelter(initial,points,roof);access.passive(initial,tiles,supplies,0);
            if(!access.place(player,initial.world,point,supplies)){throw failure("原生设施放置结果未知，保留部分现场");}
            tiles[index]=access.tile(initial.world,point);if(tiles[index]==null){throw failure("原实体未知");}
            references(initial,points,tiles,index+1);access.verify(tiles,supplies,0);require(initial,snapshot(access.context(player)));budget();
        }
        for(int stage=0;stage<4;stage++){
            shelter(initial,points,roof);
            references(initial,points,tiles,4);access.verify(tiles,supplies,stage);
            references(initial,points,tiles,4);access.verify(tiles,supplies,stage);require(initial,snapshot(access.context(player)));budget();shelter(initial,points,roof);access.passive(initial,tiles,supplies,stage);
            access.seed(tiles,supplies,stage);
            references(initial,points,tiles,4);access.verify(tiles,supplies,stage+1);require(initial,snapshot(access.context(player)));budget();
        }
        shelter(initial,points,roof);references(initial,points,tiles,4);access.verify(tiles,supplies,4);require(initial,snapshot(access.context(player)));budget();access.verify(tiles,supplies,4);shelter(initial,points,roof);access.passive(initial,tiles,supplies,4);
        Map<String,Object> result=new LinkedHashMap<String,Object>();
        result.put("testFixture",true);result.put("fluidLogisticsFixture",true);result.put("executable",false);
        for(int i=0;i<4;i++){
            Point point=points.get(i);String key=i==0?"source":i==1?"deposit":i==2?"mixer":"tank";
            result.put(key,Endpoint.inventory(worldKey,initial.dimension,point.x,point.y,point.z,i<2?27:i==2?13:3,0,-1).toData());
        }
        Point mixer=points.get(2),tank=points.get(3);
        result.put("station",result.get("mixer"));
        result.put("sourceFluid",new GenericFluidPort.Address(worldKey,initial.dimension,tank.x,tank.y,tank.z,1).toData());
        result.put("inputFluid",new GenericFluidPort.Address(worldKey,initial.dimension,mixer.x,mixer.y,mixer.z,1).toData());
        result.put("presetMaterials",Arrays.asList("minecraft:bucket=1@source0","canonical dustWheat=1@source1"));
        result.put("independentPresetPower","Battery_RE_LV_Lithium=1; initial charge API 32000; mixer slot1");
        result.put("presetWaterMb",1000);result.put("suggestedInputSlot",5);result.put("suggestedOutputSlot",11);result.put("suggestedDepositSlot",0);
        result.put("rainShelterBlocks",roof.size());result.put("rainShelterHeightOffset",2);
        result.put("machineInputEmpty",true);result.put("machineOutputEmpty",true);result.put("observedOn","server-thread");
        return Collections.unmodifiableMap(result);
    }
    private List<Point> find(Context context)throws ReflectiveOperationException {
        List<Point> result=new ArrayList<Point>();int x=(int)Math.floor(context.pose[0]),y=(int)Math.floor(context.pose[1]),z=(int)Math.floor(context.pose[2]);
        for(int dx=-3;dx<=3&&result.size()<4;dx++){for(int dz=-3;dz<=3&&result.size()<4;dz++){
            budget();Point point=new Point(x+dx,y,z+dz,Kind.values()[result.size()]);
            double rx=point.x+0.5-context.pose[0],ry=point.y+0.5-context.pose[1],rz=point.z+0.5-context.pose[2];
            if(y<1||y>253||Math.floorMod(point.x,16)==0||Math.floorMod(point.x,16)==15
                    ||Math.floorMod(point.z,16)==0||Math.floorMod(point.z,16)==15||rx*rx+ry*ry+rz*rz>12.25){continue;}
            boolean separate=true;for(Point prior:result){if(Math.abs(point.x-prior.x)+Math.abs(point.z-prior.z)<=1){separate=false;break;}}
            if(separate&&access.safe(context.world,point)){
                boolean roofFits=true;
                if(point.kind==Kind.MIXER||point.kind==Kind.TANK){for(Point ceiling:roofFor(point)){
                    if(!withinReach(context,ceiling)||!access.roofSafe(context.world,ceiling)){roofFits=false;break;}
                }}
                if(roofFits){result.add(point);}
            }
        }}if(result.size()!=4){throw failure("触及范围无四处安全已加载空气位，不挖地");}return result;
    }
    private static List<Point> roofFor(Point machine){
        List<Point> result=new ArrayList<Point>();
        for(int[] offset:new int[][]{{0,0},{0,-1},{0,1},{-1,0},{1,0}}){result.add(new Point(machine.x+offset[0],machine.y+2,machine.z+offset[1],Kind.ROOF));}
        return result;
    }
    private static List<Point> roof(List<Point> points){
        List<Point> result=new ArrayList<Point>();
        for(int index=2;index<4;index++){for(Point point:roofFor(points.get(index))){
            boolean duplicate=false;for(Point prior:result){if(prior.x==point.x&&prior.y==point.y&&prior.z==point.z){duplicate=true;break;}}
            if(!duplicate){result.add(point);}
        }}return result;
    }
    private static boolean withinReach(Context context,Point point){
        double x=point.x+0.5-context.pose[0],y=point.y+0.5-context.pose[1],z=point.z+0.5-context.pose[2];
        return x*x+y*y+z*z<=12.25;
    }
    private void roofReferences(Context context,List<Point> roof,int count)throws ReflectiveOperationException {
        budget();for(int index=0;index<count;index++){if(!access.verifyRoof(context.world,roof.get(index))){throw failure("防雨顶原方块/元数据/已加载或无实体条件改变");}}
    }
    private void shelter(Context context,List<Point> points,List<Point> roof)throws ReflectiveOperationException {
        roofReferences(context,roof,roof.size());
        if(!access.rainShield(context.world,points.get(2))||!access.rainShield(context.world,points.get(3))){throw failure("GT本列或四邻列降水高度未受顶遮挡，停止初始写入");}
        // 环境getter可能回调；旧高度不能掩盖刚被拆除的原屋顶。
        roofReferences(context,roof,roof.size());
    }
    /** 只核环境高度，不访问机器运行、能量、进度或天气配置。 */
    static boolean rainShieldFields(Object world,int x,int y,int z)throws ReflectiveOperationException {
        Method height=method(world.getClass(),new Class<?>[]{int.class,int.class},"getPrecipitationHeight","func_72874_g");
        if(((Number)height.invoke(world,x,z)).intValue()<y+2){return false;}
        for(int[] offset:new int[][]{{0,-1},{0,1},{-1,0},{1,0}}){
            if(((Number)height.invoke(world,x+offset[0],z+offset[1])).intValue()<y+1){return false;}
        }return true;
    }
    private void references(Context context,List<Point> points,Object[] tiles,int count)throws ReflectiveOperationException {
        for(int index=0;index<count;index++){if(access.tile(context.world,points.get(index))!=tiles[index]){throw failure("初始设施原实体改变");}}
    }
    private void budget()throws ReflectiveOperationException {scope.verify();if(access.nanoTime()-started>500000000L){throw failure("初始设施合作预算耗尽，不继续写入");}}
    private static Context snapshot(Context value)throws ReflectiveOperationException {
        if(value==null||value.world==null||value.remote||value.pose==null||value.pose.length!=5){throw failure("须真实服务端世界与完整姿态");}
        double[] pose=value.pose.clone();for(double coordinate:pose){if(!Double.isFinite(coordinate)||Math.abs(coordinate)>29999996){throw failure("玩家姿态无效");}}
        return new Context(value.world,value.dimension,pose,false);
    }
    private static void require(Context expected,Context actual)throws ReflectiveOperationException {
        if(expected.world!=actual.world||expected.dimension!=actual.dimension||!Arrays.equals(expected.pose,actual.pose)){throw failure("玩家世界、维度、脚位或视角改变");}
    }
    private static ReflectiveOperationException failure(String reason){return new ReflectiveOperationException(reason);}
    static boolean matchesWaterDelegate(Object delegate,Object water,Class<?> expected)throws ReflectiveOperationException {
        return delegate!=null&&delegate.getClass()==expected&&field(delegate,"fluid")==water&&"water".equals(field(delegate,"name"));
    }
    static void chargeInitialBattery(Object battery,Class<?> stack,Class<?> handler)throws ReflectiveOperationException {
        Object accepted=handler.getMethod("chargeElectricItem",stack,int.class,int.class,boolean.class,boolean.class)
                .invoke(null,battery,32000,1,true,false);
        // 本版GT包装器返回实际充入量加tier附加值：32000 + 1；随后仍被动核精确32000标签。
        if(!(accepted instanceof Integer)||((Integer)accepted).intValue()!=32001){throw failure("新电池固定32000初始充电未确认，不重发");}
    }
    private static void validatePlan(ExecutionPlan plan,String material)throws ReflectiveOperationException {
        if(plan==null||plan.steps.size()!=1||plan.roots.size()!=1){throw failure("流体夹具需要当前真实完整单节点面团计划");}
        ExecutionPlan.Step step=plan.steps.get(0);ExecutionPlan.Node node=step.node;
        if(!plan.roots.contains(node.id)||!recipeHandler(node.recipeKey).equals("gt.recipe.mixer")||!node.dependencies.isEmpty()||!node.returnsPerRun.isEmpty()||step.runs!=1
                ||!"23:gregtech:gt.metaitem.02:32559:null".equals(node.output)||node.outputPerRun!=2
                ||!node.inputsPerRun.equals(Collections.singletonMap(material,1L))
                ||!node.fluidInputsMbPerRun.equals(Collections.singletonMap("5:water:null",1000L))){throw failure("当前NEI路线不是单份canonical面粉1加水1000mB产面团2；不改树或预置");}
    }
    private static String recipeHandler(String recipeKey)throws ReflectiveOperationException {
        // 不把RecipeId JSON与handler名混为一谈；严格读取且拒绝重复键和尾随内容。
        try(com.google.gson.stream.JsonReader reader=new com.google.gson.stream.JsonReader(new java.io.StringReader(recipeKey))){
            reader.setLenient(false);reader.beginObject();String handler="";java.util.Set<String> keys=new java.util.HashSet<String>();
            while(reader.hasNext()){
                String key=reader.nextName();if(!keys.add(key)||keys.size()>8){throw failure("当前配方身份JSON重复键或超限");}
                if("handlerName".equals(key)){
                    if(reader.peek()!=com.google.gson.stream.JsonToken.STRING){throw failure("当前配方handler不是文本");}handler=reader.nextString();
                }else{reader.skipValue();}
            }
            reader.endObject();if(reader.peek()!=com.google.gson.stream.JsonToken.END_DOCUMENT){throw failure("当前配方身份JSON有尾随内容");}return handler;
        }catch(java.io.IOException|IllegalStateException invalid){throw failure("当前配方身份JSON无效");}
    }
    private static final class ReflectiveAccess implements Access {
        private final DevChestFixture.ReflectiveAccess safe=new DevChestFixture.ReflectiveAccess();
        private final PlayerInventoryReader reader=new PlayerInventoryReader();
        private final Object[] expectedTiles=new Object[4],expectedMetas=new Object[4],expectedArrays=new Object[4],expectedCovers=new Object[4];
        private Object[] originals;private Raw[] guards;private ChargedTag charge;
        private Object expectedPlayer,expectedBag,expectedMain,expectedDefaults,ownerName,ownerUuid,noCover,water;
        private Object expectedCapabilities,expectedUuid,expectedWorld;private Context expectedContext;
        private Object[] expectedBagSlots;private Raw[] expectedBagGuards;
        private final Point[] expectedPoints=new Point[4];
        private Map<String,Object> expectedInventory;
        @Override public Context context(Object player)throws ReflectiveOperationException {
            Object world=safe.world(player),bag=field(player,"inventory","field_71071_by"),main=field(bag,"mainInventory","field_70462_a");
            Object defaults=field(player,"inventoryContainer","field_71069_bz");
            if(expectedBagSlots==null){
                if(!(main instanceof Object[])||(((Object[])main).length!=36&&((Object[])main).length!=37)){throw failure("初始完整主背包布局未知");}
                expectedBagSlots=((Object[])main).clone();expectedBagGuards=new Raw[expectedBagSlots.length];
                for(int i=0;i<expectedBagSlots.length;i++){if(expectedBagSlots[i]!=null){expectedBagGuards[i]=new Raw(expectedBagSlots[i],2);}}
                expectedCapabilities=field(player,"capabilities","field_71075_bZ");expectedUuid=field(player,"entityUniqueID","field_96093_i");expectedWorld=world;
                expectedContext=new Context(world,((Number)field(player,"dimension","field_71093_bK")).intValue(),pose(player),false);
            }
            Map<String,Object> current=reader.capture(player);
            if(!Boolean.TRUE.equals(current.get("ready"))||field(player,"openContainer","field_71070_bA")!=defaults
                    ||!Boolean.TRUE.equals(field(field(player,"capabilities","field_71075_bZ"),"allowEdit","field_75099_e"))){throw failure("设施只允许空cursor、默认容器及可编辑玩家");}
            if(expectedPlayer==null){
                expectedPlayer=player;expectedBag=bag;expectedMain=main;expectedDefaults=defaults;expectedInventory=current;
                ownerName=method(player.getClass(),new Class<?>[0],"getDisplayName").invoke(player);
                ownerUuid=method(player.getClass(),new Class<?>[0],"getUniqueID","func_110124_au").invoke(player);
                noCover=Class.forName("gregtech.api.covers.CoverRegistry").getField("NO_COVER").get(null);
            }
            if(player!=expectedPlayer||bag!=expectedBag||main!=expectedMain||defaults!=expectedDefaults||!expectedInventory.equals(current)){throw failure("预置期间完整主背包或身份变化");}
            Object dragging=field(defaults,"dragSlots","field_94537_h");
            if(number(field(defaults,"dragEvent","field_94536_g"))!=0||dragging==null||dragging.getClass()!=java.util.HashSet.class||!((java.util.Set<?>)dragging).isEmpty()){throw failure("默认容器仍有拖拽");}
            return new Context(world,safe.dimension(world),new double[]{number(field(player,"posX","field_70165_t")),number(field(player,"posY","field_70163_u")),
                    number(field(player,"posZ","field_70161_v")),number(field(player,"rotationYaw","field_70177_z")),number(field(player,"rotationPitch","field_70125_A"))},safe.remote(world));
        }
        private double[] pose(Object player)throws ReflectiveOperationException {
            return new double[]{number(field(player,"posX","field_70165_t")),number(field(player,"posY","field_70163_u")),number(field(player,"posZ","field_70161_v")),
                    number(field(player,"rotationYaw","field_70177_z")),number(field(player,"rotationPitch","field_70125_A"))};
        }
        @Override public void passive(Context expected,Object[] tiles,Object[] supplies,int seeded)throws ReflectiveOperationException {
            if(expectedPlayer==null||field(expectedPlayer,"worldObj","field_70170_p")!=expectedWorld||expected.world!=expectedWorld
                    ||number(field(expectedPlayer,"dimension","field_71093_bK"))!=expectedContext.dimension||Boolean.TRUE.equals(field(expectedWorld,"isRemote","field_72995_K"))
                    ||field(expectedPlayer,"entityUniqueID","field_96093_i")!=expectedUuid||field(expectedPlayer,"inventory","field_71071_by")!=expectedBag
                    ||field(expectedBag,"mainInventory","field_70462_a")!=expectedMain||field(expectedPlayer,"capabilities","field_71075_bZ")!=expectedCapabilities
                    ||!Boolean.TRUE.equals(field(expectedCapabilities,"allowEdit","field_75099_e"))||field(expectedPlayer,"inventoryContainer","field_71069_bz")!=expectedDefaults
                    ||field(expectedPlayer,"openContainer","field_71070_bA")!=expectedDefaults||field(expectedBag,"itemStack","field_70457_g")!=null
                    ||!Arrays.equals(expectedContext.pose,pose(expectedPlayer))||!Arrays.equals(expected.pose,expectedContext.pose)){throw failure("最后回调后玩家、姿态、容器或权限改变");}
            Object drag=field(expectedDefaults,"dragSlots","field_94537_h");
            if(number(field(expectedDefaults,"dragEvent","field_94536_g"))!=0||drag==null||drag.getClass()!=java.util.HashSet.class||!((java.util.Set<?>)drag).isEmpty()){throw failure("最后回调后默认容器有拖拽");}
            Object[] bag=(Object[])expectedMain;
            for(int i=0;i<bag.length;i++){if(bag[i]!=expectedBagSlots[i]||expectedBagGuards[i]!=null&&!expectedBagGuards[i].unchanged()){throw failure("最后回调后完整主背包/private改变");}}
            verify(tiles,supplies,seeded);
        }
        @Override public boolean safe(Object world,Point point)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)||!safe.exists(world,point.x,point.y+1,point.z)||!safe.exists(world,point.x,point.y-1,point.z)){return false;}
            if(point.kind==Kind.SOURCE||point.kind==Kind.DEPOSIT){for(int[] offset:new int[][]{{1,0},{-1,0},{0,1},{0,-1}}){
                if(!safe.exists(world,point.x+offset[0],point.y,point.z+offset[1])||safe.chest(world,point.x+offset[0],point.y,point.z+offset[1])){return false;}
            }}
            return safe.air(world,point.x,point.y,point.z)&&safe.air(world,point.x,point.y+1,point.z)&&safe.support(world,point.x,point.y-1,point.z)&&safe.entityFree(world,point.x,point.y,point.z);
        }
        @Override public boolean roofSafe(Object world,Point point)throws ReflectiveOperationException {
            return point.kind==Kind.ROOF&&point.y>=3&&point.y<=255&&safe.exists(world,point.x,point.y,point.z)
                    &&safe.air(world,point.x,point.y,point.z)&&safe.entityFree(world,point.x,point.y,point.z)
                    &&method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,point.x,point.y,point.z)==null;
        }
        @Override public boolean placeRoof(Object world,Point point)throws ReflectiveOperationException {
            Class<?> block=Class.forName("net.minecraft.block.Block");Object cobble=block();
            return Boolean.TRUE.equals(method(world.getClass(),new Class<?>[]{int.class,int.class,int.class,block,int.class,int.class},"setBlock","func_147465_d")
                    .invoke(world,point.x,point.y,point.z,cobble,0,3));
        }
        private Object block()throws ReflectiveOperationException {
            Class<?> blocks=Class.forName("net.minecraft.init.Blocks");
            try{return blocks.getField("cobblestone").get(null);}catch(NoSuchFieldException srg){return blocks.getField("field_150347_e").get(null);}
        }
        @Override public boolean verifyRoof(Object world,Point point)throws ReflectiveOperationException {
            return safe.exists(world,point.x,point.y,point.z)
                    &&method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getBlock","func_147439_a").invoke(world,point.x,point.y,point.z)==block()
                    &&((Number)method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getBlockMetadata","func_72805_g").invoke(world,point.x,point.y,point.z)).intValue()==0
                    &&method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,point.x,point.y,point.z)==null;
        }
        @Override public boolean rainShield(Object world,Point machine)throws ReflectiveOperationException {return rainShieldFields(world,machine.x,machine.y,machine.z);}
        @Override public Object[] supplies()throws ReflectiveOperationException {
            Class<?> item=Class.forName("net.minecraft.item.Item"),stack=Class.forName("net.minecraft.item.ItemStack"),list=Class.forName("gregtech.api.enums.ItemList");
            Object bucket=Class.forName("cpw.mods.fml.common.registry.GameRegistry").getMethod("findItem",String.class,String.class).invoke(null,"minecraft","bucket");
            if(!item.isInstance(bucket)){throw failure("空桶注册缺失");}
            Object[] values=new Object[5];values[0]=stack.getConstructor(item,int.class,int.class).newInstance(bucket,1,0);
            Class<?> prefixes=Class.forName("gregtech.api.enums.OrePrefixes"),materials=Class.forName("gregtech.api.enums.Materials");
            values[1]=Class.forName("gregtech.api.util.GTOreDictUnificator").getMethod("get",prefixes,Object.class,long.class)
                    .invoke(null,prefixes.getField("dust").get(null),materials.getField("Wheat").get(null),1L);
            for(int i=2;i<5;i++){
                Object entry=list.getField(i==2?"Battery_RE_LV_Lithium":i==3?"Machine_LV_Mixer":"Super_Tank_LV").get(null);
                values[i]=list.getMethod("get",long.class,Object[].class).invoke(entry,1L,new Object[0]);
            }
            originals=values.clone();guards=new Raw[5];for(int i=0;i<5;i++){guards[i]=new Raw(values[i]);if(guards[i].count!=1||guards[i].item!=guards[i].referant){throw failure("固定资源数量或注册委托不符");}}
            if(!"minecraft:bucket".equals(guards[0].name)||guards[0].damage!=0
                    ||!"gregtech:gt.metaitem.01".equals(guards[2].name)||guards[2].damage!=32518
                    ||guards[3].damage!=581||guards[4].damage!=130
                    ||guards[3].item.getClass()!=Class.forName("gregtech.common.blocks.ItemMachines")||guards[4].item!=guards[3].item){throw failure("精确本版桶、电池或机器资源身份不符");}
            chargeInitialBattery(values[2],stack,Class.forName("gregtech.api.util.GTModHandler"));
            guards[2]=new Raw(values[2],1);charge=new ChargedTag(field(values[2],"stackTagCompound","field_77990_d"));
            Class<?> registry=Class.forName("net.minecraftforge.fluids.FluidRegistry"),fluid=Class.forName("net.minecraftforge.fluids.Fluid");
            water=registry.getMethod("getFluid",String.class).invoke(null,"water");
            if(!fluid.isInstance(water)||!"water".equals(registry.getMethod("getFluidName",fluid).invoke(null,water))){throw failure("正规水流体注册缺失");}
            return values;
        }
        @Override public String materialIdentity(Object resource)throws ReflectiveOperationException {
            Object value=reader.captureStack(resource).get("identity");if(!(value instanceof String)){throw failure("canonical面粉完整身份缺失");}return (String)value;
        }
        @Override public boolean place(Object player,Object world,Point point,Object[] supplies)throws ReflectiveOperationException {
            if(point.kind==Kind.SOURCE||point.kind==Kind.DEPOSIT){return safe.place(world,point.x,point.y,point.z);}
            Object stack=supplies[point.kind==Kind.MIXER?3:4],item=field(stack,"item","field_151002_e");
            boolean placed=Boolean.TRUE.equals(method(item.getClass(),new Class<?>[]{Class.forName("net.minecraft.item.ItemStack"),Class.forName("net.minecraft.entity.player.EntityPlayer"),
                    Class.forName("net.minecraft.world.World"),int.class,int.class,int.class,int.class,float.class,float.class,float.class,int.class},"placeBlockAt")
                    .invoke(item,stack,player,world,point.x,point.y,point.z,1,0.5F,0.5F,0.5F,0));
            if(!placed){return false;}Object tile=rawTile(world,point);Class<?> direction=Class.forName("net.minecraftforge.common.util.ForgeDirection");
            if(point.kind==Kind.MIXER){Object meta=field(tile,"mMetaTileEntity");
                if(!Boolean.TRUE.equals(method(meta.getClass(),new Class<?>[]{direction},"setMainFacing").invoke(meta,direction.getField("NORTH").get(null)))){throw failure("Mixer原生主面设置未确认");}
            }
            method(tile.getClass(),new Class<?>[]{direction},"setFrontFacing").invoke(tile,direction.getField("SOUTH").get(null));return true;
        }
        private Object rawTile(Object world,Point point)throws ReflectiveOperationException {
            return method(world.getClass(),new Class<?>[]{int.class,int.class,int.class},"getTileEntity","func_147438_o").invoke(world,point.x,point.y,point.z);
        }
        @Override public Object tile(Object world,Point point)throws ReflectiveOperationException {
            if(!safe.exists(world,point.x,point.y,point.z)){return null;}Object tile=rawTile(world,point);int index=point.kind.ordinal();
            if(tile==null||tile.getClass()!=Class.forName(index<2?"net.minecraft.tileentity.TileEntityChest":"gregtech.api.metatileentity.BaseMetaTileEntity")
                    ||field(tile,"worldObj","field_145850_b")!=world||number(field(tile,"xCoord","field_145851_c"))!=point.x
                    ||number(field(tile,"yCoord","field_145848_d"))!=point.y||number(field(tile,"zCoord","field_145849_e"))!=point.z){throw failure("设施不是原坐标精确实体");}
            Object meta=index<2?null:field(tile,"mMetaTileEntity");
            if(index>=2&&(meta==null||meta.getClass()!=Class.forName(index==2?"gregtech.api.metatileentity.implementations.MTEBasicMachineWithRecipe":"gregtech.common.tileentities.storage.MTESuperTank")
                    ||number(field(tile,"mID"))!=(index==2?581:130)||field(meta,"mBaseMetaTileEntity")!=tile
                    ||!Boolean.TRUE.equals(field(tile,"mMetaTileEntityValid"))||Boolean.TRUE.equals(field(tile,"isDead")))){throw failure("GT设施原meta或生命周期未认证");}
            Object[] array=(Object[])field(index<2?tile:meta,index<2?"chestContents":"mInventory",index<2?"field_145985_p":"mInventory");
            int size=((Number)method(tile.getClass(),new Class<?>[0],"getSizeInventory","func_70302_i_").invoke(tile)).intValue();
            if(size!=(index<2?27:index==2?13:3)||(index<2?array.length!=27&&array.length!=36:array.length!=size)){throw failure("初始设施库存布局未认证");}
            if(expectedTiles[index]==null){expectedTiles[index]=tile;expectedMetas[index]=meta;expectedArrays[index]=array;expectedPoints[index]=point;if(index>=2){expectedCovers[index]=field(tile,"covers");}}
            if(expectedTiles[index]!=tile||expectedMetas[index]!=meta||expectedArrays[index]!=array){throw failure("设施原实体/meta/库存数组改变");}
            return tile;
        }
        @Override public void verify(Object[] tiles,Object[] supplies,int seeded)throws ReflectiveOperationException {
            if(originals==null||supplies==null||supplies.length!=5){throw failure("固定资源证据缺失");}
            for(int i=0;i<5;i++){if(supplies[i]!=originals[i]||!guards[i].unchanged()){throw failure("固定资源身份或原始栈改变");}}
            if(charge!=null&&!charge.unchanged()){throw failure("初始固定电池NBT改变");}
            for(int i=0;i<4;i++){
                if(tiles[i]==null){continue;}if(tiles[i]!=expectedTiles[i]){throw failure("初始设施引用改变");}
                Point point=expectedPoints[i];
                if(field(tiles[i],"worldObj","field_145850_b")!=expectedWorld||Boolean.TRUE.equals(field(tiles[i],"tileEntityInvalid","field_145846_f"))
                        ||number(field(tiles[i],"xCoord","field_145851_c"))!=point.x||number(field(tiles[i],"yCoord","field_145848_d"))!=point.y||number(field(tiles[i],"zCoord","field_145849_e"))!=point.z){throw failure("最后回调后原设施坐标或生命周期改变");}
                Object meta=i<2?null:field(tiles[i],"mMetaTileEntity");
                if(meta!=expectedMetas[i]||field(i<2?tiles[i]:meta,i<2?"chestContents":"mInventory",i<2?"field_145985_p":"mInventory")!=expectedArrays[i]){throw failure("原设施meta或库存引用改变");}
                Object[] array=(Object[])expectedArrays[i];
                for(int slot=0;slot<array.length;slot++){
                    Object expected=i==0&&slot==0&&seeded>=1?supplies[0]:i==0&&slot==1&&seeded>=2?supplies[1]:i==2&&slot==1&&seeded>=4?supplies[2]:null;
                    if(array[slot]!=expected){throw failure("初始完整库存非预期；不覆盖、不补料、不造产物");}
                }
                if(i>=2){
                    if(field(meta,"mBaseMetaTileEntity")!=tiles[i]||number(field(tiles[i],"mID"))!=(i==2?581:130)
                            ||!Boolean.TRUE.equals(field(tiles[i],"mMetaTileEntityValid"))||Boolean.TRUE.equals(field(tiles[i],"isDead"))
                            ||!ownerName.equals(field(tiles[i],"mOwnerName"))||!ownerUuid.equals(field(tiles[i],"mOwnerUuid"))){throw failure("GT原生owner或生命周期改变");}
                    Object[] covers=(Object[])field(tiles[i],"covers");if(covers!=expectedCovers[i]||covers.length!=6||number(field(tiles[i],"validCoversMask"))!=0){throw failure("初始cover数组改变");}
                    for(Object cover:covers){if(cover!=noCover){throw failure("新设施存在cover");}}
                    Class<?> direction=Class.forName("net.minecraftforge.common.util.ForgeDirection");
                    if(field(tiles[i],"mFacing")!=direction.getField("SOUTH").get(null)||i==2&&field(meta,"mMainFacing")!=direction.getField("NORTH").get(null)){throw failure("GT初始朝向改变");}
                    verifyFluid(meta,i==3&&seeded>=3?1000:0);
                }
            }
        }
        private void verifyFluid(Object meta,int expected)throws ReflectiveOperationException {
            Object fluid=field(meta,"mFluid");
            if(expected==0){if(fluid!=null){throw failure("初始机器/罐应为空");}}
            else if(fluid==null||fluid.getClass()!=Class.forName("net.minecraftforge.fluids.FluidStack")||number(field(fluid,"amount"))!=expected
                    ||field(fluid,"tag")!=null||field(fluid,"fluid")!=water||!waterDelegate(fluid)){throw failure("初始源罐不是正规无tag水1000mB");}
            if(meta==expectedMetas[2]&&field(meta,"mOutputFluid")!=null){throw failure("初始Mixer流体输出必须为空");}
        }
        private boolean waterDelegate(Object fluid)throws ReflectiveOperationException {
            Object delegate=field(fluid,"fluidDelegate");
            // Forge FluidStack独立使用FluidRegistry.FluidDelegate，不是ItemStack的通用Delegate。
            return matchesWaterDelegate(delegate,water,Class.forName("net.minecraftforge.fluids.FluidRegistry$FluidDelegate"));
        }
        @Override public void seed(Object[] tiles,Object[] supplies,int stage)throws ReflectiveOperationException {
            context(expectedPlayer);verify(tiles,supplies,stage);passive(expectedContext,tiles,supplies,stage);
            if(stage==2){
                Object meta=expectedMetas[3],tank=method(meta.getClass(),new Class<?>[0],"getFluidTank").invoke(meta);
                Class<?> fluidType=Class.forName("net.minecraftforge.fluids.Fluid"),fluidStack=Class.forName("net.minecraftforge.fluids.FluidStack");
                Object fluid=fluidStack.getConstructor(fluidType,int.class).newInstance(water,1000);
                // 新放置BaseTile的侧面接口等待自然tick才启用；初始资源经其正规IFluidTank注入，不改tick或mFluid字段。
                Class<?> tankApi=Class.forName("net.minecraftforge.fluids.IFluidTank");
                if(!tankApi.isInstance(tank)){throw failure("初始源罐未提供正规IFluidTank");}
                passive(expectedContext,tiles,supplies,stage);
                if(((Number)tankApi.getMethod("fill",fluidStack,boolean.class).invoke(tank,fluid,true)).intValue()!=1000){throw failure("初始水1000mB的正规fill结果未知，不重发");}
            }else{
                Object target=tiles[stage==3?2:0];int slot=stage==3?1:stage;
                method(target.getClass(),new Class<?>[]{int.class,Class.forName("net.minecraft.item.ItemStack")},"setInventorySlotContents","func_70299_a").invoke(target,slot,supplies[stage==3?2:stage]);
                method(target.getClass(),new Class<?>[0],"markDirty","func_70296_d").invoke(target);
            }
        }
    }
    /** 只检查新电池的固定初始资源标签，不访问机器运行或存储能量状态。 */
    private static final class ChargedTag {
        final Object tag,map,value;final Field mapField,data;
        ChargedTag(Object tag)throws ReflectiveOperationException {
            Class<?> compound=Class.forName("net.minecraft.nbt.NBTTagCompound"),number=Class.forName("net.minecraft.nbt.NBTTagLong");
            if(tag==null||tag.getClass()!=compound){throw failure("初始电池缺少精确标签");}this.tag=tag;mapField=findField(compound,"tagMap","field_74784_a");map=mapField.get(tag);
            if(!org.betterautosteve.client.NativeNbtMap.isSupportedExact(map,compound.getClassLoader())||((Map<?,?>)map).size()!=1){throw failure("初始电池标签包含未知内容："+(map==null?"null":map.getClass().getName()));}
            value=((Map<?,?>)map).get("GT.ItemCharge");if(value==null||value.getClass()!=number){throw failure("固定电池初始量标签未知");}
            data=findField(number,"data","field_74753_a");if(data.getLong(value)!=32000L){throw failure("固定电池初始充电量不符");}
        }
        boolean unchanged()throws IllegalAccessException{return mapField.get(tag)==map&&((Map<?,?>)map).size()==1&&((Map<?,?>)map).get("GT.ItemCharge")==value&&data.getLong(value)==32000L;}
    }
    private static double number(Object value)throws ReflectiveOperationException {if(!(value instanceof Number)){throw failure("原生字段不是数值");}return ((Number)value).doubleValue();}
    private static Object field(Object owner,String...names)throws ReflectiveOperationException{return findField(owner.getClass(),names).get(owner);}
    private static Field findField(Class<?> owner,String...names)throws ReflectiveOperationException {
        for(;owner!=null;owner=owner.getSuperclass()){for(String name:names){try{Field result=owner.getDeclaredField(name);result.setAccessible(true);return result;}catch(NoSuchFieldException absent){/* 精确MCP/SRG别名。 */}}}
        throw failure("GT设施原生字段缺失");
    }
    private static Method method(Class<?> owner,Class<?>[] parameters,String...names)throws ReflectiveOperationException {
        for(String name:names){try{return owner.getMethod(name,parameters);}catch(NoSuchMethodException absent){/* 精确MCP/SRG别名。 */}}throw failure("GT设施原生方法缺失");
    }
    /** 不调用Item/NBT钩子；固定材料必须保持同原始栈和注册委托。 */
    private static final class Raw {
        final Object stack,item,delegate,referant,name,type,tag;
        final int count,damage;
        final Field itemField,countField,damageField,tagField,delegateField,referantField,nameField,typeField;
        Raw(Object stack)throws ReflectiveOperationException {this(stack,0);}
        Raw(Object stack,int tagMode)throws ReflectiveOperationException {
            this.tagMode=tagMode;
            Class<?> stackType=Class.forName("net.minecraft.item.ItemStack"),itemType=Class.forName("net.minecraft.item.Item"),delegateType=Class.forName("cpw.mods.fml.common.registry.RegistryDelegate$Delegate");
            if(stack==null||stack.getClass()!=stackType){throw failure("材料不是精确原生ItemStack");}this.stack=stack;
            itemField=findField(stackType,"item","field_151002_e");countField=findField(stackType,"stackSize","field_77994_a");
            damageField=findField(stackType,"itemDamage","field_77991_e");tagField=findField(stackType,"stackTagCompound","field_77990_d");
            delegateField=findField(stackType,"delegate");item=itemField.get(stack);count=countField.getInt(stack);damage=damageField.getInt(stack);
            delegate=delegateField.get(stack);tag=tagField.get(stack);
            if(tagMode==0&&tag!=null||tagMode==1&&tag==null||delegate==null||delegate.getClass()!=delegateType||!Modifier.isFinal(delegateType.getModifiers())){throw failure("资源NBT或注册委托不符");}
            referantField=findField(delegateType,"referant");nameField=findField(delegateType,"name");typeField=findField(delegateType,"type");
            referant=referantField.get(delegate);name=nameField.get(delegate);type=typeField.get(delegate);
            if(!itemType.isInstance(item)||!itemType.isInstance(referant)||type!=itemType){throw failure("原生注册物品类型不符");}
            nbt=tagMode==2&&tag!=null?new Nbt(tag,0,new int[]{0,0}):null;
        }
        boolean unchanged()throws IllegalAccessException {
            if(nbt!=null&&!nbt.unchanged()){return false;}
            return itemField.get(stack)==item&&countField.getInt(stack)==count&&damageField.getInt(stack)==damage&&tagField.get(stack)==tag
                    &&delegateField.get(stack)==delegate&&referantField.get(delegate)==referant&&nameField.get(delegate)==name&&typeField.get(delegate)==type;
        }
        private final int tagMode;
        private final Nbt nbt;
    }
    /** 只冻结精确原版NBT字段；终检不调用NBT.copy/equals/write或物品钩子。 */
    private static final class Nbt {
        final Object tag,collection,value;final Field data;final String kind;
        final List<Object> keys=new ArrayList<Object>(),children=new ArrayList<Object>();final List<Nbt> nested=new ArrayList<Nbt>();
        Nbt(Object tag,int depth,int[] budget)throws ReflectiveOperationException {
            this.tag=tag;String prefix="net.minecraft.nbt.NBTTag",name=tag.getClass().getName();
            if(depth>32||++budget[0]>8192||!name.startsWith(prefix)||tag.getClass()!=Class.forName(name)){throw failure("初始私人物品NBT形状或深度未知");}
            kind=name.substring(prefix.length());
            if("Compound".equals(kind)){
                data=findField(tag.getClass(),"tagMap","field_74784_a");collection=data.get(tag);value=null;
                if(!org.betterautosteve.client.NativeNbtMap.isSupportedExact(collection,DevFluidLogisticsFixture.class.getClassLoader())){throw failure("初始NBT映射未知："+(collection==null?"null":collection.getClass().getName()));}
                for(Map.Entry<?,?> entry:((Map<?,?>)collection).entrySet()){
                    if(!(entry.getKey() instanceof String)||entry.getValue()==null){throw failure("初始NBT键值未知");}
                    budget[1]+=((String)entry.getKey()).length();keys.add(entry.getKey());children.add(entry.getValue());nested.add(new Nbt(entry.getValue(),depth+1,budget));
                }
            }else if("List".equals(kind)){
                data=findField(tag.getClass(),"tagList","field_74747_a");collection=data.get(tag);value=field(tag,"tagType","field_74746_b");
                if(collection==null||collection.getClass()!=ArrayList.class||((List<?>)collection).size()>8192){throw failure("初始NBT列表未知");}
                for(Object child:(List<?>)collection){if(child==null){throw failure("初始NBT列表空值");}children.add(child);nested.add(new Nbt(child,depth+1,budget));}
            }else{
                collection=null;String alias="Byte".equals(kind)?"field_74756_a":"Short".equals(kind)?"field_74752_a":"Int".equals(kind)?"field_74748_a":"Long".equals(kind)?"field_74753_a":"Float".equals(kind)?"field_74750_a":"Double".equals(kind)?"field_74755_a":"String".equals(kind)?"field_74751_a":"ByteArray".equals(kind)?"field_74754_a":"IntArray".equals(kind)?"field_74749_a":null;
                if(alias==null){throw failure("初始NBT标量类型未知");}
                data=findField(tag.getClass(),"ByteArray".equals(kind)?"byteArray":"IntArray".equals(kind)?"intArray":"data",alias);Object raw=data.get(tag);
                if(raw instanceof byte[]){value=((byte[])raw).clone();budget[1]+=((byte[])raw).length;}
                else if(raw instanceof int[]){value=((int[])raw).clone();budget[1]+=((int[])raw).length*4;}
                else{value=raw;if(raw instanceof String){budget[1]+=((String)raw).length();}}
            }
            if(budget[1]>65536){throw failure("初始私人物品NBT内容超限");}
        }
        boolean unchanged()throws IllegalAccessException {
            Object current=data.get(tag);
            if(collection!=null){
                if(current!=collection){return false;}
                if("Compound".equals(kind)){
                    Map<?,?> map=(Map<?,?>)current;if(map.size()!=keys.size()){return false;}
                    for(int i=0;i<keys.size();i++){if(map.get(keys.get(i))!=children.get(i)||!nested.get(i).unchanged()){return false;}}
                }else{
                    List<?> list=(List<?>)current;if(list.size()!=children.size()){return false;}
                    try{if(!value.equals(field(tag,"tagType","field_74746_b"))){return false;}}catch(ReflectiveOperationException invalid){return false;}
                    for(int i=0;i<children.size();i++){if(list.get(i)!=children.get(i)||!nested.get(i).unchanged()){return false;}}
                }return true;
            }
            return value instanceof byte[]?current instanceof byte[]&&Arrays.equals((byte[])value,(byte[])current)
                    :value instanceof int[]?current instanceof int[]&&Arrays.equals((int[])value,(int[])current):java.util.Objects.equals(value,current);
        }
    }
}
