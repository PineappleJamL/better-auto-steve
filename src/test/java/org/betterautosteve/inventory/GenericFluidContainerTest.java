package org.betterautosteve.inventory;

import java.util.LinkedHashMap;
import java.util.Map;

/** 通过协议替身核适配语义，不代替实际模组接口的游戏验收。 */
public final class GenericFluidContainerTest {
    private static int checks;
    private GenericFluidContainerTest() { }
    public static void main(String[] args)throws Exception {
        GenericFluidContainer adapter=new GenericFluidContainer(Stack.class,Fluid.class,Container.class,Registry.class,Fluids.class);
        Stack cell=new Stack(new Dynamic(){
            @Override public Fluid getFluid(Stack stack){
                if(stack.stackTagCompound==null){stack.stackTagCompound=new LinkedHashMap<String,String>();}
                return stack.fluid;
            }
        },null,1);
        cell.stackTagCompound=null;
        check(adapter.contained(cell)==null&&cell.stackTagCompound==null,"空单元查询可以初始化自己的标签，原件保持无标签");
        check(adapter.empty(cell)&&cell.stackTagCompound==null,"空单元容量探测保持原件");
        Stack original=new Stack(new Dynamic(),new Fluid("water",1000),1);
        GenericFluidContainer.Result partial=adapter.exchangeDrain(original,500);
        check(original.fluid.amount==1000&&((Stack)partial.after).fluid.amount==500&&((Fluid)partial.fluid).amount==500,"部分排液保留原件和剩余流体");
        check(((Stack)partial.after)!=original&&((Stack)partial.after).stackTagCompound!=original.stackTagCompound,"排液隔离原栈与NBT");
        Stack empty=(Stack)adapter.drain(original);
        check(adapter.empty(empty)&&adapter.contained(original)!=null,"整件排空正常返回原容器");
        Stack filled=(Stack)adapter.fill(new Fluid("water",500),(Stack)partial.after);
        check(filled.fluid.amount==1000&&((Stack)partial.after).fluid.amount==500,"部分装液精确守恒且不改输入");
        check(adapter.capacity(null,empty)==1000,"接口容量不依赖注册表");
        reject(()->adapter.fill(new Fluid("lava",10),original),"混液拒绝");
        reject(()->adapter.fill(new Fluid("water",1001),empty),"不足容量拒绝部分接受");
        reject(()->adapter.drain(original,1001),"不足流体拒绝");
        reject(()->adapter.drain(new Stack(new Dynamic(),new Fluid("water",1000),32),500),"调用方必须先构造单件隔离栈");
        Stack bucket=new Stack("bucket-full",new Fluid("water",1000),1);
        reject(()->adapter.drain(bucket,500),"注册整件容器不假造半桶");
        Stack bucketEmpty=(Stack)adapter.drain(bucket,1000);
        check("bucket-empty".equals(bucketEmpty.getItem())&&bucket.fluid.amount==1000,"注册空容器返回且原输入不变");
        check(((Stack)adapter.fill(new Fluid("water",1000),bucketEmpty)).fluid.amount==1000,"注册表填充回退保持");
        fixedItemTags(adapter);
        Stack consumed=new Stack("consumed",new Fluid("water",1000),1);
        check(adapter.exchangeDrain(consumed,1000).after==null,"消耗型注册容器无虚构空件");
        check(adapter.contained(new Stack("unknown",null,1))==null&&!adapter.empty(new Stack("unknown",null,1)),"未知物品不能冒认空载体");
        Stack bad=new Stack(new Dynamic(){@Override public Fluid drain(Stack stack,int amount,boolean act){Fluid result=super.drain(stack,amount,act);result.amount--;return result;}},new Fluid("water",1000),1);
        reject(()->adapter.drain(bad,500),"接口少排回执拒绝");
        check(bad.fluid.amount==1000,"异常回调仍不改变真实输入");
        Stack wrong=new Stack(new Dynamic(){@Override public Fluid drain(Stack stack,int amount,boolean act){Fluid result=super.drain(stack,amount,act);result.name="lava";return result;}},new Fluid("water",1000),1);
        reject(()->adapter.drain(wrong,500),"接口改变流体身份拒绝");
        Stack leaking=new Stack(new Dynamic(){@Override public Fluid drain(Stack stack,int amount,boolean act){Fluid result=super.drain(stack,amount,act);stack.fluid=null;return result;}},new Fluid("water",1000),1);
        reject(()->adapter.drain(leaking,500),"部分排液丢弃余液拒绝");
        Stack shared=new Stack(new Dynamic(),new Fluid("water",1000),1){@Override public Stack copy(){return this;}};
        reject(()->adapter.drain(shared,500),"共享原栈副本拒绝");
        Stack sharedTag=new Stack(new Dynamic(),new Fluid("water",1000),1){@Override public Stack copy(){Stack copy=super.copy();copy.stackTagCompound=stackTagCompound;return copy;}};
        reject(()->adapter.drain(sharedTag,500),"共享NBT副本拒绝");
        Stack tagged=new Stack(new Dynamic(),new Fluid("water",1000),1);tagged.fluid.tag.put("grade","clean");
        GenericFluidContainer.Result taggedResult=adapter.exchangeDrain(tagged,500);
        check(((Fluid)taggedResult.fluid).tag.equals(tagged.fluid.tag)&&((Fluid)taggedResult.fluid).tag!=tagged.fluid.tag,"完整流体NBT保留且隔离");
        candidateFill(adapter);
        fixedInterface(adapter);
        candidateDrain(adapter);
        System.out.println("GenericFluidContainerTest: "+checks+" checks passed");
    }
    // GT MetaBaseItem 同时暴露接口和注册流体。固定单元没有动态容量，非整份排液直接返回 null。
    private static final class FixedCell extends Dynamic {
        final int capacity;
        FixedCell(int capacity){this.capacity=capacity;}
        @Override public int getCapacity(Stack stack){return 0;}
        @Override public int fill(Stack stack,Fluid fluid,boolean act){
            if(stack.fluid!=null||!"sulfuricacid".equals(fluid.name)||fluid.amount<capacity){return 0;}
            if(act){stack.fluid=fluid.copy();stack.fluid.amount=capacity;}
            return capacity;
        }
        @Override public Fluid drain(Stack stack,int amount,boolean act){
            if(amount<stack.fluid.amount){return null;}
            return super.drain(stack,amount,act);
        }
    }
    private static void fixedInterface(GenericFluidContainer adapter)throws Exception {
        Stack ambiguous=new Stack(new Dynamic(){
            @Override public int getCapacity(Stack stack){return 0;}
        },null,1);
        ambiguous.stackTagCompound.put("registry","full");
        check(!adapter.empty(ambiguous),"注册表只报满件容量但未认定空壳时，不能按空容器覆盖");
        for(int capacity:new int[]{144,750,1000,2500,16000}){
            Stack cell=new Stack(new FixedCell(capacity),new Fluid("sulfuricacid",capacity),1);
            cell.stackTagCompound=null;
            check(!adapter.partial(cell),"GT 固定单元不能按接口类型当作可零散排液 "+capacity);
            check(adapter.probeDrain(cell,capacity/2)==null&&cell.fluid.amount==capacity&&cell.stackTagCompound==null,
                    "接口返回 null 时原件与标签保持不变 "+capacity);
            reject(()->adapter.exchangeDrain(cell,capacity/2),"正式转移仍须精确排液");
            GenericFluidContainer.Result result=adapter.exchangeDrain(cell,capacity);
            check(((Fluid)result.fluid).amount==capacity&&cell.fluid.amount==capacity,
                    "整件容量按实装量核验且不修改原件 "+capacity);
            check(adapter.empty(result.after)&&adapter.capacity(cell.fluid,result.after)==capacity,
                    "实现接口但容量为零时核实空壳注册与当前流体容量 "+capacity);
            check(adapter.capacity(new Fluid("water",capacity),result.after)==0
                    &&adapter.probeFill(new Fluid("water",capacity),result.after)==null,
                    "该液种不适用于固定空壳 "+capacity);
            check(adapter.probeFill(new Fluid("sulfuricacid",capacity-1),result.after)==null
                    &&adapter.probeFill(cell.fluid,result.after)!=null,"固定空壳按接口核验整份试装 "+capacity);
        }
    }
    private static void candidateDrain(GenericFluidContainer adapter)throws Exception {
        Stack bucket=new Stack("bucket-full",new Fluid("water",1000),1);
        check(adapter.probeDrain(bucket,500)==null&&adapter.probeDrain(bucket,1001)==null,"注册桶无法半排或多排");
        check(adapter.probeDrain(new Stack("consumed",bucket.fluid,1),1000).after==null,"消耗型整件返回有效回执，区别于拒绝");
        Stack dynamic=new Stack(new Dynamic(),new Fluid("water",700),1);
        check(adapter.partial(dynamic)&&((Stack)adapter.probeDrain(dynamic,333).after).fluid.amount==367,
                "动态容器按实装量零散排液");
        Stack zero=new Stack(new Dynamic(){
            @Override public Fluid drain(Stack stack,int amount,boolean act){return new Fluid(stack.fluid.name,0);}
        },new Fluid("water",700),1);
        check(adapter.probeDrain(zero,500)==null,"无副作用的零排量回执是干净拒绝");
        reject(()->adapter.exchangeDrain(zero,500),"正式排液不能接受零排量");
        for(int i=0;i<5;i++){
            final int mode=i;
            Stack dirty=new Stack(new Dynamic(){
                @Override public Fluid drain(Stack stack,int amount,boolean act){
                    if(mode==0){stack.stackTagCompound.put("owner","other");}
                    if(mode==1){stack.stackSize=0;}
                    if(mode==2){stack.fluid.amount--;}
                    if(mode==3){return new Fluid("lava",0);}
                    if(mode==4){return new Fluid("water",amount-1);}
                    return null;
                }
            },new Fluid("water",700),1);
            reject(()->adapter.probeDrain(dirty,500),"拒绝或少排时标签、数量、液种、守恒异常须上报 "+mode);
            check(dirty.fluid.amount==700&&dirty.stackSize==1&&dirty.stackTagCompound.isEmpty(),"回调异常原件仍不变");
        }
        Stack limited=new Stack(new Dynamic(){
            @Override public Fluid drain(Stack stack,int amount,boolean act){return super.drain(stack,Math.min(amount,250),act);}
        },new Fluid("water",700),1);
        check(adapter.probeDrain(limited,500)==null&&limited.fluid.amount==700,
                "守恒但只允许少排时跳过精确候选，不误报守恒异常");
        GenericFluidContainer.Result allowed=adapter.probeDrainUpTo(limited,500);
        check(((Fluid)allowed.fluid).amount==250&&((Stack)allowed.after).fluid.amount==450,"限流接口重试精确量后保留余量");
        reject(()->adapter.exchangeDrain(limited,500),"正式排液不能接受少排");
        Stack unstable=new Stack(new Dynamic(){
            @Override public Fluid drain(Stack stack,int amount,boolean act){return amount<=250?null:super.drain(stack,250,act);}
        },new Fluid("water",700),1);
        check(adapter.probeDrainUpTo(unstable,500)==null,"少排后按真实量重试被拒绝，不签发候选");
    }
    private static void fixedItemTags(GenericFluidContainer adapter)throws Exception {
        Stack named=new Stack("bucket-empty",null,1);
        named.stackTagCompound.put("display.Name","自定义桶");
        named.stackTagCompound.put("owner","player");
        Fluid water=new Fluid("water",1000);
        Stack filled=(Stack)adapter.fill(water,named);
        check(filled.stackTagCompound.equals(named.stackTagCompound)&&filled.stackTagCompound!=named.stackTagCompound,
                "固定容器装液保留完整物品标签且隔离原栈");
        Stack trial=(Stack)adapter.probeFill(new Fluid("water",1500),named);
        check(trial.fluid.amount==1000&&trial.stackTagCompound.equals(named.stackTagCompound),"试装与正式装液使用相同的标签结果");
        Stack drained=(Stack)adapter.drain(filled,1000);
        check(drained.stackTagCompound.equals(named.stackTagCompound)&&drained.stackTagCompound!=filled.stackTagCompound
                &&filled.fluid.amount==1000&&named.fluid==null,"排液返还保留完整物品标签且不改原件");

        Stack templateEmpty=new Stack("template-empty",null,1);
        Stack templateFilled=(Stack)adapter.fill(water,templateEmpty);
        check("template".equals(templateFilled.stackTagCompound.get("owner")),"无有效源标签时保留注册目标标签");
        templateEmpty.stackTagCompound.put("owner","template");
        check(((Stack)adapter.fill(water,templateEmpty)).stackTagCompound.equals(templateEmpty.stackTagCompound),"目标已有相同标签可安全装液");
        templateEmpty.stackTagCompound.put("owner","player");
        reject(()->adapter.fill(water,templateEmpty),"装液标签冲突拒绝覆盖注册目标");
        templateFilled.stackTagCompound.put("owner","player");
        reject(()->adapter.drain(templateFilled,1000),"排液标签冲突拒绝覆盖注册目标");
        check("player".equals(templateEmpty.stackTagCompound.get("owner"))&&"player".equals(templateFilled.stackTagCompound.get("owner")),
                "冲突处理不修改空件和满件");

        Stack tagless=new Stack("null-tag-empty",null,1);
        check(((Stack)adapter.fill(water,tagless)).stackTagCompound.isEmpty(),"存在的空标签不会变成无标签");
        tagless.stackTagCompound=null;
        check(((Stack)adapter.fill(water,tagless)).stackTagCompound==null,"无标签不会无故生成标签");
        Stack consumable=new Stack("consumed",water,1);
        consumable.stackTagCompound.put("display.Name","一次性胶囊");
        check(adapter.exchangeDrain(consumable,1000).after==null,"正常消耗的注册容器不虚构标签返还件");
    }
    private static void candidateFill(GenericFluidContainer adapter)throws Exception {
        Stack refuses=new Stack(new Dynamic(){@Override public int fill(Stack stack,Fluid fluid,boolean act){return 0;}},null,1);
        check(adapter.probeFill(new Fluid("acid",1000),refuses)==null&&refuses.fluid==null,"拒绝目标流体是零动作不适用候选");
        reject(()->adapter.fill(new Fluid("acid",1000),refuses),"正式填充仍拒绝零接收");
        Stack limited=new Stack(new Dynamic(){@Override public int fill(Stack stack,Fluid fluid,boolean act){Fluid portion=fluid.copy();portion.amount=Math.min(250,portion.amount);return super.fill(stack,portion,act);}},null,1);
        Stack trial=(Stack)adapter.probeFill(new Fluid("acid",1000),limited);
        check(trial.fluid.amount==250&&limited.fluid==null,"试装返回守恒的真实少接收量，不修改真实空件");
        reject(()->adapter.fill(new Fluid("acid",1000),limited),"正式填充不把少接收当精确成功");
        Stack dirtyReject=new Stack(new Dynamic(){@Override public int fill(Stack stack,Fluid fluid,boolean act){stack.stackTagCompound.put("changed","yes");return 0;}},null,1);
        reject(()->adapter.probeFill(new Fluid("acid",1000),dirtyReject),"零接收改副本身份仍异常");
        Stack dirtyRequest=new Stack(new Dynamic(){@Override public int fill(Stack stack,Fluid fluid,boolean act){fluid.amount--;return 0;}},null,1);
        reject(()->adapter.probeFill(new Fluid("acid",1000),dirtyRequest),"零接收改流体请求仍异常");
        Stack wrong=new Stack(new Dynamic(){@Override public int fill(Stack stack,Fluid fluid,boolean act){int amount=super.fill(stack,fluid,act);stack.fluid.name="lava";return amount;}},null,1);
        reject(()->adapter.probeFill(new Fluid("acid",1000),wrong),"试装身份错误不可当不适用吞掉");
        Stack over=new Stack(new Dynamic(){@Override public int fill(Stack stack,Fluid fluid,boolean act){return 1001;}},null,1);
        reject(()->adapter.probeFill(new Fluid("acid",1000),over),"试装超量回执仍异常");
        check(adapter.probeFill(new Fluid("acid",500),new Stack("bucket-empty",null,1))==null,"固定注册容器量不足返回不适用");
    }
    private static void check(boolean value,String message){if(!value){throw new AssertionError(message);}checks++;}
    private interface Operation {void run()throws Exception;}
    private static void reject(Operation operation,String message)throws Exception {
        try{operation.run();}catch(IllegalArgumentException|IllegalStateException expected){checks++;return;}throw new AssertionError(message);
    }
    public interface Container {
        Fluid getFluid(Stack stack);
        int getCapacity(Stack stack);
        int fill(Stack stack,Fluid fluid,boolean act);
        Fluid drain(Stack stack,int amount,boolean act);
    }
    public static class Dynamic implements Container {
        public Fluid getFluid(Stack stack){return stack.fluid;}
        public int getCapacity(Stack stack){return 1000;}
        public int fill(Stack stack,Fluid fluid,boolean act){int accepted=Math.min(fluid.amount,1000-(stack.fluid==null?0:stack.fluid.amount));if(act){if(stack.fluid==null){stack.fluid=fluid.copy();stack.fluid.amount=accepted;}else{stack.fluid.amount+=accepted;}}return accepted;}
        public Fluid drain(Stack stack,int amount,boolean act){Fluid result=stack.fluid.copy();result.amount=Math.min(amount,stack.fluid.amount);if(act){stack.fluid.amount-=result.amount;if(stack.fluid.amount==0){stack.fluid=null;}}return result;}
    }
    public static class Stack {
        private final Object item;
        public int stackSize;
        public Map<String,String> stackTagCompound=new LinkedHashMap<String,String>();
        public Fluid fluid;
        Stack(Object item,Fluid fluid,int count){this.item=item;this.fluid=fluid;stackSize=count;}
        public Object getItem(){return item;}
        public int getItemDamage(){return 0;}
        public Stack copy(){Stack copy=new Stack(item,fluid==null?null:fluid.copy(),stackSize);copy.stackTagCompound=stackTagCompound==null?null:new LinkedHashMap<String,String>(stackTagCompound);return copy;}
    }
    public static final class Fluid {
        public String name;
        public int amount;
        public Map<String,String> tag=new LinkedHashMap<String,String>();
        Fluid(String name,int amount){this.name=name;this.amount=amount;}
        public Fluid copy(){Fluid copy=new Fluid(name,amount);copy.tag=new LinkedHashMap<String,String>(tag);return copy;}
        public boolean isFluidEqual(Fluid other){return other!=null&&name.equals(other.name)&&tag.equals(other.tag);}
    }
    public static final class Registry {
        private Registry() { }
        public static Fluid getFluidForFilledItem(Stack stack){return stack.fluid;}
        public static boolean isEmptyContainer(Stack stack){return stack.getItem() instanceof FixedCell&&stack.fluid==null||"bucket-empty".equals(stack.getItem())||"template-empty".equals(stack.getItem())||"null-tag-empty".equals(stack.getItem());}
        public static boolean isFilledContainer(Stack stack){return "bucket-full".equals(stack.getItem())||"template-full".equals(stack.getItem())||"consumed".equals(stack.getItem());}
        public static Stack drainFluidContainer(Stack stack){
            if("consumed".equals(stack.getItem())){return null;}
            if("template-full".equals(stack.getItem())){return template("template-empty",null);}
            return new Stack("bucket-empty",null,1);
        }
        public static Stack fillFluidContainer(Fluid fluid,Stack stack){
            if(!isEmptyContainer(stack)||fluid.amount<1000){return null;}
            Fluid contents=new Fluid(fluid.name,1000);
            if("template-empty".equals(stack.getItem())){return template("template-full",contents);}
            Stack result=new Stack("bucket-full",contents,1);
            if("null-tag-empty".equals(stack.getItem())){result.stackTagCompound=null;}
            return result;
        }
        private static Stack template(String item,Fluid fluid){
            Stack result=new Stack(item,fluid,1);result.stackTagCompound.put("owner","template");return result;
        }
        public static int getContainerCapacity(Fluid fluid,Stack stack){
            if(stack.stackTagCompound!=null&&"full".equals(stack.stackTagCompound.get("registry"))){return 144;}
            if(stack.getItem() instanceof FixedCell){
                return fluid!=null&&"sulfuricacid".equals(fluid.name)?((FixedCell)stack.getItem()).capacity:0;
            }
            return isEmptyContainer(stack)?1000:0;
        }
    }
    public static final class Fluids {
        private Fluids() { }
        public static Fluid getFluidStack(String name,int amount){return new Fluid(name,amount);}
    }
}
