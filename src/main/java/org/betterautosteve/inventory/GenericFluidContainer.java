package org.betterautosteve.inventory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** 正规Forge容器接口的隔离运算；调用者仍须核真实背包、权限与联合WAL。 */
final class GenericFluidContainer {
    // 只复用真实Class的成功元数据；容量、流体、权限和可变NBT仍逐次读取。
    private static final ClassValue<ConcurrentMap<List<String>,Field>> FIELDS=new ClassValue<ConcurrentMap<List<String>,Field>>() {
        @Override protected ConcurrentMap<List<String>,Field> computeValue(Class<?> type){return new ConcurrentHashMap<List<String>,Field>();}
    };
    private static final ClassValue<ConcurrentMap<MethodKey,Method>> METHODS=new ClassValue<ConcurrentMap<MethodKey,Method>>() {
        @Override protected ConcurrentMap<MethodKey,Method> computeValue(Class<?> type){return new ConcurrentHashMap<MethodKey,Method>();}
    };
    static final class Result {
        final Object after;
        final Object fluid;
        Result(Object after,Object fluid){this.after=after;this.fluid=fluid;}
    }
    private final Class<?> stackType,fluidType,containerType,containers,registry;

    GenericFluidContainer()throws ClassNotFoundException {
        this(Class.forName("net.minecraft.item.ItemStack"),Class.forName("net.minecraftforge.fluids.FluidStack"),
                Class.forName("net.minecraftforge.fluids.IFluidContainerItem"),
                Class.forName("net.minecraftforge.fluids.FluidContainerRegistry"),Class.forName("net.minecraftforge.fluids.FluidRegistry"));
    }
    GenericFluidContainer(Class<?> stackType,Class<?> fluidType,Class<?> containerType,Class<?> containers,Class<?> registry){
        this.stackType=stackType;this.fluidType=fluidType;this.containerType=containerType;this.containers=containers;this.registry=registry;
    }
    Object fluid(String name,int amount)throws Exception {
        if(name==null||amount<1){throw new IllegalArgumentException("流体名称或数量无效");}
        return findMethod(registry,new Class<?>[]{String.class,int.class},"getFluidStack").invoke(null,name,amount);
    }
    Object contained(Object carrier)throws Exception {
        if(carrier==null){return null;}
        Object item=item(carrier),fluid;
        if(containerType.isInstance(item)&&field(carrier,"stackTagCompound","field_77990_d")==null){
            // IC2 的只读查询会懒建空标签。用独立单件承受这次初始化，保留原件的 null 身份。
            Object probe=copyCarrier(carrier);
            fluid=invoke(item,"getFluid",new Class<?>[]{stackType},probe);
            Object tag=field(probe,"stackTagCompound","field_77990_d");
            if(count(probe)!=1||item(probe)!=item||!damage(probe).equals(damage(carrier))
                    ||!emptyTag(tag)){
                throw new IllegalStateException("流体查询改变容器物品、数量或有效标签");
            }
        }else{
            fluid=containerType.isInstance(item)?invoke(item,"getFluid",new Class<?>[]{stackType},carrier)
                    :findMethod(containers,new Class<?>[]{stackType},"getFluidForFilledItem").invoke(null,carrier);
        }
        return fluid==null?null:copyFluid(fluid);
    }
    boolean empty(Object carrier)throws Exception {
        if(carrier==null){return false;}
        if(dynamic(carrier)){
            if(contained(carrier)!=null){return false;}
            // 注册表不指定液种也可能返回满件实装量，不能把这条信息当作空壳证据。
            if(nativeCapacity(carrier)>0){return true;}
        }
        return Boolean.TRUE.equals(findMethod(containers,new Class<?>[]{stackType},"isEmptyContainer").invoke(null,carrier));
    }
    boolean dynamic(Object carrier)throws Exception {return containerType.isInstance(item(carrier));}
    /** 只标记可尝试零散排液的来源。实际尾量仍单独试排，不能仅凭接口类型判断。 */
    boolean partial(Object carrier)throws Exception {
        if(!dynamic(carrier)){return false;}
        Object before=contained(carrier);
        return before!=null&&amount(before)>1&&probeDrain(carrier,1)!=null;
    }
    private int nativeCapacity(Object carrier)throws Exception {
        int result=((Integer)invoke(item(carrier),"getCapacity",new Class<?>[]{stackType},carrier)).intValue();
        if(result<0){throw new IllegalArgumentException("容器接口返回负容量");}
        return result;
    }
    int capacity(Object fluid,Object carrier)throws Exception {
        int result=dynamic(carrier)?nativeCapacity(carrier):0;
        // GT 固定单元也实现动态接口，容量为零时只读对应液体的注册容量，装排仍走原接口。
        if(result==0){result=((Integer)findMethod(containers,new Class<?>[]{fluidType,stackType},"getContainerCapacity").invoke(null,fluid,carrier)).intValue();}
        if(result<0){throw new IllegalArgumentException("容器接口返回负容量");}
        return result;
    }
    Object fill(Object fluid,Object carrier)throws Exception {
        return fill(fluid,carrier,true);
    }
    /** 候选发现允许正规接口拒绝或少接收；正式搬运仍走精确fill。 */
    Object probeFill(Object fluid,Object carrier)throws Exception {
        return fill(fluid,carrier,false);
    }
    private Object fill(Object fluid,Object carrier,boolean exact)throws Exception {
        if(fluid==null||amount(fluid)<1){throw new IllegalArgumentException("填充须明确正量流体");}
        Object copy=copyCarrier(carrier),item=item(copy),before=contained(copy),request=copyFluid(fluid),after;
        Object unchanged=exact?null:copyCarrier(copy);
        int received=amount(fluid);
        if(before!=null&&!equalFluid(before,fluid)){throw new IllegalArgumentException("容器内已有其它流体");}
        if(containerType.isInstance(item)){
            int accepted=((Integer)invoke(item,"fill",new Class<?>[]{stackType,fluidType,boolean.class},copy,request,true)).intValue();
            if(accepted<0||accepted>amount(fluid)||!sameFluid(request,fluid)){throw new IllegalArgumentException("容器接收回执超量或改变流体请求");}
            if(!exact&&accepted==0){
                if(!sameCarrier(copy,unchanged)){throw new IllegalStateException("零接收改变了容器副本");}
                return null;
            }
            if(exact&&accepted!=amount(fluid)){throw new IllegalArgumentException("容器不能精确接收所需流体量");}
            received=accepted;
            after=normalize(copy);
        }else{
            after=findMethod(containers,new Class<?>[]{fluidType,stackType},"fillFluidContainer").invoke(null,request,copy);
            if(after==null&&!exact){
                if(!sameFluid(request,fluid)||!sameCarrier(copy,unchanged)){throw new IllegalStateException("注册拒绝改变容器副本或流体请求");}
                return null;
            }
            if(after==null||after==carrier||after==copy){throw new IllegalArgumentException("注册容器不能接收当前流体");}
            after=registeredResult(carrier,after);
            if(!exact){
                Object trial=contained(after);
                long difference=trial==null?-1L:(long)amount(trial)-(before==null?0L:amount(before));
                if(difference<1||difference>amount(fluid)){throw new IllegalArgumentException("注册试装回执超出所需流体量");}
                received=(int)difference;
            }
        }
        Object actual=contained(after);
        long expected=(before==null?0L:amount(before))+(long)received;
        if(actual==null||!equalFluid(actual,fluid)||amount(actual)!=expected||!sameFluid(request,fluid)){
            throw new IllegalArgumentException("容器填充结果未保存完整流体身份或精确数量");
        }
        return after;
    }
    private boolean sameCarrier(Object first,Object second)throws Exception {
        if(first==null||second==null){return first==second;}
        if(count(first)!=count(second)||item(first)!=item(second)||!damage(first).equals(damage(second))
                ||!java.util.Objects.equals(field(first,"stackTagCompound","field_77990_d"),field(second,"stackTagCompound","field_77990_d"))){return false;}
        Object firstFluid=contained(first),secondFluid=contained(second);
        return firstFluid==null||secondFluid==null?firstFluid==secondFluid:sameFluid(firstFluid,secondFluid);
    }
    Object drain(Object carrier)throws Exception {
        Object full=contained(carrier);if(full==null){return null;}
        return exchangeDrain(carrier,amount(full)).after;
    }
    Object drain(Object carrier,int exactMb)throws Exception {return exchangeDrain(carrier,exactMb).after;}
    Result exchangeDrain(Object carrier,int exactMb)throws Exception {return drain(carrier,exactMb,true);}
    /** 干净拒绝返回 null，成功消耗整件则返回 after 为 null 的有效回执。 */
    Result probeDrain(Object carrier,int exactMb)throws Exception {
        Result result=drain(carrier,exactMb,false);
        return result!=null&&amount(result.fluid)==exactMb?result:null;
    }
    /** 限流接口可先返回较少的量。按这个量重试成功，才签发候选。 */
    Result probeDrainUpTo(Object carrier,int maxMb)throws Exception {
        Result result=drain(carrier,maxMb,false);
        return result==null||amount(result.fluid)==maxMb?result:probeDrain(carrier,amount(result.fluid));
    }
    private Result drain(Object carrier,int exactMb,boolean exact)throws Exception {
        if(exactMb<1){throw new IllegalArgumentException("排液须明确正量");}
        Object copy=copyCarrier(carrier),before=contained(copy),item=item(copy),after,drained;
        if(before==null||amount(before)<exactMb){
            if(!exact){return null;}
            throw new IllegalArgumentException("容器实际流体不足");
        }
        if(containerType.isInstance(item)){
            drained=invoke(item,"drain",new Class<?>[]{stackType,int.class,boolean.class},copy,exactMb,true);
            if(!exact&&(drained==null||amount(drained)==0)){
                if(drained!=null&&!equalFluid(before,drained)||!sameCarrier(copy,copyCarrier(carrier))){
                    throw new IllegalStateException("零排液改变容器副本或流体身份");
                }
                return null;
            }
            after=normalize(copy);
        }else{
            if(amount(before)!=exactMb){
                if(!exact){return null;}
                throw new IllegalArgumentException("该注册容器不能精确排出部分流体");
            }
            if(!Boolean.TRUE.equals(findMethod(containers,new Class<?>[]{stackType},"isFilledContainer").invoke(null,copy))){
                throw new IllegalArgumentException("未注册的满载容器不能推断消耗结果");
            }
            drained=copyFluid(before);
            // 注册表的空载结果可以为null，表示这件容器随流体正常消耗。
            Object result=findMethod(containers,new Class<?>[]{stackType},"drainFluidContainer").invoke(null,copy);
            if(result==carrier||result==copy){throw new IllegalStateException("注册排液未返回隔离结果");}
            after=registeredResult(carrier,result);
        }
        int received=drained==null?0:amount(drained);
        Object remaining=contained(after);int expected=amount(before)-received;
        if(received<1||received>exactMb||exact&&received!=exactMb||!equalFluid(before,drained)
                ||expected==0&&remaining!=null||expected>0&&(remaining==null||amount(remaining)!=expected||!equalFluid(before,remaining))){
            throw new IllegalArgumentException("容器排液结果未守恒或改变完整流体身份");
        }
        return new Result(after,copyFluid(drained));
    }
    private Object registeredResult(Object carrier,Object template)throws Exception {
        Object result=normalize(template);
        if(result==null){return null;}
        Field tags=findField(stackType,"stackTagCompound","field_77990_d");
        Object source=tags.get(carrier),target=tags.get(result);
        if(source==null||source.equals(target)||target!=null&&emptyTag(source)){
            return source!=null&&source==target?copyCarrier(result):result;
        }
        // Forge 按物品和元数据找模板。目标无须保留自身标签时才移植完整源标签，避免覆盖原生数据。
        if(containerType.isInstance(item(result))||!emptyTag(target)){
            throw new IllegalArgumentException("固定流体容器的物品标签与注册结果冲突");
        }
        Object after=copyCarrier(result);
        tags.set(after,tags.get(copyCarrier(carrier)));
        return after;
    }
    private static boolean emptyTag(Object tag)throws Exception {
        return tag==null||tag.equals(tag.getClass().getConstructor().newInstance());
    }
    private Object item(Object carrier)throws Exception {
        if(carrier==null||!stackType.isInstance(carrier)){throw new IllegalArgumentException("缺少原生容器栈");}
        return call(carrier,new Class<?>[0],new Object[0],"getItem","func_77973_b");
    }
    private Object copyCarrier(Object carrier)throws Exception {
        if(carrier==null||count(carrier)!=1){throw new IllegalArgumentException("容器隔离运算须单件副本");}
        Object copy=call(carrier,new Class<?>[0],new Object[0],"copy","func_77946_l");
        if(copy==null||copy==carrier||!stackType.isInstance(copy)||count(copy)!=1
                ||item(copy)!=item(carrier)||!damage(copy).equals(damage(carrier))
                ||!java.util.Objects.equals(field(carrier,"stackTagCompound","field_77990_d"),field(copy,"stackTagCompound","field_77990_d"))
                ||field(carrier,"stackTagCompound","field_77990_d")!=null
                &&field(carrier,"stackTagCompound","field_77990_d")==field(copy,"stackTagCompound","field_77990_d")){
            throw new IllegalStateException("容器副本共享原栈或NBT");
        }
        return copy;
    }
    private Object normalize(Object stack)throws Exception {
        if(stack==null){return null;}int count=count(stack);
        if(count==0){return null;}if(count!=1){throw new IllegalArgumentException("容器派生结果须单件或消耗为空");}return stack;
    }
    private Object copyFluid(Object fluid)throws Exception {
        if(!fluidType.isInstance(fluid)){throw new IllegalArgumentException("流体接口未返回正规FluidStack");}
        Object copy=findMethod(fluidType,new Class<?>[0],"copy").invoke(fluid);
        if(copy==null||copy==fluid||!sameFluid(copy,fluid)||field(fluid,"tag")!=null&&field(fluid,"tag")==field(copy,"tag")){
            throw new IllegalStateException("流体副本共享NBT或改变身份数量");
        }
        return copy;
    }
    private boolean sameFluid(Object first,Object second)throws Exception {return equalFluid(first,second)&&amount(first)==amount(second);}
    private boolean equalFluid(Object first,Object second)throws Exception {
        return Boolean.TRUE.equals(findMethod(fluidType,new Class<?>[]{fluidType},"isFluidEqual").invoke(first,second));
    }
    private static int amount(Object fluid)throws Exception {return ((Integer)field(fluid,"amount")).intValue();}
    private static int count(Object stack)throws Exception {return ((Integer)field(stack,"stackSize","field_77994_a")).intValue();}
    private static Object damage(Object stack)throws Exception {return call(stack,new Class<?>[0],new Object[0],"getItemDamage","func_77960_j");}
    private static Object field(Object object,String... names)throws Exception {
        return findField(object.getClass(),names).get(object);
    }
    static Field findField(Class<?> target,String... names)throws NoSuchFieldException {
        ConcurrentMap<List<String>,Field> cache=FIELDS.get(target);List<String> key=Arrays.asList(names.clone());Field cached=cache.get(key);
        if(cached!=null){return cached;}
        for(Class<?> type=target;type!=null;type=type.getSuperclass()){
            for(String name:names){try{Field field=type.getDeclaredField(name);field.setAccessible(true);Field prior=cache.putIfAbsent(key,field);return prior==null?field:prior;}catch(NoSuchFieldException absent){/* MCP/SRG字段。 */}}
        }
        throw new NoSuchFieldException(names[0]);
    }
    private Object invoke(Object item,String method,Class<?>[] params,Object... args)throws Exception {
        return findMethod(containerType,params,method).invoke(item,args);
    }
    private static Object call(Object object,Class<?>[] params,Object[] args,String... names)throws Exception {
        return findMethod(object.getClass(),params,names).invoke(object,args);
    }
    static Method findMethod(Class<?> type,Class<?>[] params,String... names)throws NoSuchMethodException {
        ConcurrentMap<MethodKey,Method> cache=METHODS.get(type);MethodKey key=new MethodKey(params,names);Method cached=cache.get(key);
        if(cached!=null){return cached;}
        for(String name:names){try{Method method=type.getMethod(name,params);Method prior=cache.putIfAbsent(key,method);return prior==null?method:prior;}catch(NoSuchMethodException absent){/* MCP/SRG方法。 */}}
        throw new NoSuchMethodException(names[0]);
    }
    private static final class MethodKey {
        private final Class<?>[] parameters;private final String[] names;
        MethodKey(Class<?>[] parameters,String[] names){this.parameters=parameters.clone();this.names=names.clone();}
        @Override public int hashCode(){return 31*Arrays.hashCode(parameters)+Arrays.hashCode(names);}
        @Override public boolean equals(Object other){if(!(other instanceof MethodKey)){return false;}MethodKey key=(MethodKey)other;return Arrays.equals(parameters,key.parameters)&&Arrays.equals(names,key.names);}
    }
}
