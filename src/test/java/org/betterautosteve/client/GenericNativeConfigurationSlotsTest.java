package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 纯协议假端口不加载游戏；验证动态布局、显示子集与公开回指，不读写ItemStack。 */
public final class GenericNativeConfigurationSlotsTest {
    private static int checks;
    private GenericNativeConfigurationSlotsTest() { }
    public static void main(String[] args)throws Exception {
        directAndInterleaved();
        furnaceDisplayInventory();
        delegatedHandler();
        sourceBackref();
        explicitHandlerMapping();
        unpositionedServerSlots();
        invisibleSlotsAreNotEndpoints();
        refusedMappings();
        changingIdentity();
        System.out.println("GenericNativeConfigurationSlotsTest: "+checks+" checks passed");
    }
    private static void unpositionedServerSlots()throws Exception {
        Fake f=new Fake();
        Object handler=f.handler(null,72);
        f.link=new GenericNativeConfigurationSlots.Link(f.tile,new Object(),handler);
        f.add(f.empty,handler,17);
        f.raw(0).x=Integer.MIN_VALUE;
        f.raw(0).y=Integer.MIN_VALUE;
        GenericNativeConfigurationSlots.Snapshot server=GenericNativeConfigurationSlots.capture(f,f.container,f.bag,f.tile,true);
        check(server.entries.get(0).physical==17&&server.entries.get(0).inventory==f.tile&&server.stablePhysical(),
                "服务端MUI2无布局时仍可认证真实物品槽和关闭身份");
        reject(f,"客户端必须完成布局才能按坐标选槽");
        f.raw(0).y=0;
        try{GenericNativeConfigurationSlots.capture(f,f.container,f.bag,f.tile,true);throw new AssertionError("单轴未布局不属于MUI2原生初始槽");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void furnaceDisplayInventory()throws Exception {
        Fake f=new Fake();Object displayed=new Object();f.sizes.put(displayed,3);f.sizes.put(f.tile,3);
        for(int slot=0;slot<3;slot++){f.add(displayed,null,slot);}
        for(int slot=9;slot<36;slot++){f.add(f.bag,null,slot);}
        for(int slot=0;slot<9;slot++){f.add(f.bag,null,slot);}
        reject(f,"原版39槽显示库存不同于world tile，直接按world owner捕获必须拒绝而非猜测归属");
        GenericNativeConfigurationSlots.Snapshot view=GenericNativeConfigurationSlots.capture(f,f.container,f.bag,displayed);
        check(view.machineSlotCount==3&&view.entries.size()==39&&view.entries.get(2).inventory==displayed
                &&view.entries.get(3).player&&view.entries.get(3).physical==9&&view.entries.get(38).physical==8,
                "经精确原生GUI显示所有者证明后，3机器槽与36主包槽保持完整实际索引");
        f.raw(0).inventory=f.tile;
        try{GenericNativeConfigurationSlots.capture(f,f.container,f.bag,displayed);throw new AssertionError("混入world tile或另一display不能蒙混");}
        catch(ReflectiveOperationException expected){checks++;}
    }
    private static void invisibleSlotsAreNotEndpoints()throws Exception {
        Fake f=new Fake();f.add(f.tile,null,71);f.add(f.tile,null,1);f.raw(1).phantom=true;
        f.add(f.empty,null,2);f.raw(2).enabled=false;
        GenericNativeConfigurationSlots.Snapshot snapshot=f.capture();
        check(snapshot.entries.get(0).physical==71&&snapshot.entries.get(1).physical==-1
                &&snapshot.entries.get(2).physical==-1,"ghost与禁用槽可随正规窗口显示，但不授编辑权");
        f.raw(1).phantom=false;
        check(!snapshot.sameIdentity(f.capture()),"ghost切换成真实可用槽必须重新认证");
    }
    private static void directAndInterleaved()throws Exception {
        Fake f=new Fake();f.add(f.bag,null,8);f.add(f.tile,null,71);f.add(f.bag,null,0);f.add(f.tile,null,17);
        GenericNativeConfigurationSlots.Snapshot s=f.capture();
        check(s.machineSlotCount==72&&s.entries.size()==4,"显示子集不截完整72槽，也不假设count+36");
        check(s.entries.get(0).player&&s.entries.get(0).physical==8&&!s.entries.get(1).player&&s.entries.get(1).physical==71,
                "玩家任意穿插，真实索引不等于窗口顺序");
        check(s.entries.get(1).inventory==f.tile&&s.entries.get(2).inventory==f.bag,"票据库存归一为当前真实tile/bag");
        check(s.container==f.container&&s.tile==f.tile&&s.bag==f.bag&&s.stablePhysical(),"同对象关闭责任和物理身份可复核");
        check(s.entries.get(3).windowSlot==3&&s.entries.get(3).x==62&&s.entries.get(3).y==24,"原生槽号和坐标原样保存");
        rejectMutation(()->s.entries.clear(),"票据显示集合不可变");
    }
    private static void delegatedHandler()throws Exception {
        Fake f=new Fake();Object handler=f.handler(null,72);Object meta=new Object();f.link=new GenericNativeConfigurationSlots.Link(f.tile,meta,handler);
        f.add(f.bag,null,0);f.add(f.empty,handler,17);f.add(f.empty,handler,71);
        GenericNativeConfigurationSlots.Snapshot s=f.capture();
        check(s.entries.get(1).inventory==f.tile&&s.entries.get(2).physical==71,"正规公开双向委托允许null source handler，非型号白名单");
        check(s.sameIdentity(f.capture()),"公开handler和delegate身份稳定");
        f.link=new GenericNativeConfigurationSlots.Link(f.tile,new Object(),handler);
        check(!s.sameIdentity(f.capture()),"替换delegate即使handler相同也不继承旧票据");
    }
    private static void sourceBackref()throws Exception {
        Fake f=new Fake();Object h=f.handler(f.tile,72),personal=f.handler(f.bag,37);
        f.add(f.empty,h,6);f.add(f.bag,personal,35);f.add(f.empty,h,70);
        GenericNativeConfigurationSlots.Snapshot s=f.capture();
        check(s.entries.size()==3&&s.entries.get(1).player,"MUI公开source回指与37范围只显示主背包35可接受");
        check(s.entries.get(0).physical==6&&s.entries.get(2).physical==70,"未知机器类别依正规接口映射");
    }
    private static void explicitHandlerMapping()throws Exception {
        Fake f=new Fake();Object h=f.handler(null,37);f.mapped.put(h,f.bag);
        f.add(f.tile,null,17);f.add(f.empty,h,35);
        check(f.capture().entries.get(1).inventory==f.bag,"MUI2没有source时用公开逐槽物理归属证明主背包");
        f.raw(1).index=36;reject(f,"公开逐槽证明仍不授副手36");
    }
    private static void refusedMappings()throws Exception {
        Fake f=new Fake();f.add(f.tile,null,72);reject(f,"机器物理槽越界");
        f=new Fake();f.add(f.tile,null,0);f.add(f.bag,null,36);reject(f,"玩家副手不能随37长度扩权");
        f=new Fake();f.add(f.tile,null,1);f.add(f.tile,null,1);reject(f,"重复机器物理槽");
        f=new Fake();f.add(f.tile,null,1);f.add(f.bag,null,0);f.add(f.bag,null,0);reject(f,"重复玩家物理槽");
        f=new Fake();f.add(f.tile,null,1);f.list.add(f.list.get(0));reject(f,"重复原生槽对象");
        f=new Fake();f.add(f.tile,null,1);f.raw(0).phantom=true;reject(f,"phantom/ghost不是可配置真实槽");
        f=new Fake();f.add(f.tile,null,1);f.raw(0).enabled=false;reject(f,"禁用槽不能当显示可编辑槽");
        f=new Fake();f.add(f.tile,null,1);f.raw(0).known=false;reject(f,"未知或覆盖物理索引协议");
        f=new Fake();f.add(f.tile,null,1);f.raw(0).number=3;reject(f,"窗口真实slotNumber与序列不符");
        f=new Fake();f.add(f.tile,null,1);f.raw(0).x=-1000;reject(f,"隐藏坐标不能当可显示编辑格");
        f=new Fake();Object h=f.handler(null,72);f.add(f.empty,h,1);reject(f,"没有公开backref且无委托的handler不能猜");
        f=new Fake();h=f.handler(f.bag,37);f.add(f.tile,h,1);reject(f,"tile与bag双owner冲突");
        f=new Fake();Object foreign=new Object();f.sizes.put(foreign,72);h=f.handler(f.tile,72);f.add(foreign,h,1);reject(f,"非空第三库存不冒充占位backing");
        f=new Fake();h=f.handler(f.tile,9);f.add(f.empty,h,1);reject(f,"范围wrapper不能凭回指猜成本体物理索引");
        f=new Fake();f.sizes.put(f.tile,4097);f.add(f.tile,null,1);reject(f,"完整布局受4096预算限制");
        f=new Fake();f.add(f.bag,null,1);reject(f,"仅玩家槽不能证明机器归属");
        f=new Fake();h=f.handler(null,72);f.link=new GenericNativeConfigurationSlots.Link(new Object(),new Object(),h);f.add(f.empty,h,1);reject(f,"公开委托owner不同不能授当前机器");
        f=new Fake();h=f.handler(null,72);f.link=new GenericNativeConfigurationSlots.Link(f.tile,new Object(),h);f.mapped.put(h,f.bag);f.add(f.empty,h,1);reject(f,"公开槽归属与委托不同owner拒绝");
    }
    private static void changingIdentity()throws Exception {
        Fake f=new Fake();f.add(f.tile,null,17);Fake layoutTarget=f;f.onSlot=()->layoutTarget.sizes.put(layoutTarget.tile,73);reject(f,"getter回调改变完整布局");
        f=new Fake();f.add(f.tile,null,17);Fake target=f;f.onSlot=()->target.raw(0).index=18;reject(f,"getter回调改变早期物理槽");
        f=new Fake();f.add(f.tile,null,17);GenericNativeConfigurationSlots.Snapshot s=f.capture();
        f.raw(0).x++;check(!s.sameIdentity(f.capture()),"坐标改变失效旧点击几何");
        check(s.samePhysicalIdentity(f.capture()),"重新布局仍保持物理槽身份");
        f.raw(0).index++;check(!s.samePhysicalIdentity(f.capture()),"重新布局也不能继承另一个物理槽");
        f=new Fake();f.add(f.tile,null,17);s=f.capture();f.sizes.put(f.bag,38);check(!s.sameIdentity(f.capture()),"玩家完整布局改变也失效旧图");
    }
    private static final class Data {
        Object inventory,handler;int index,number,x,y;boolean known=true,phantom,enabled=true;
        GenericNativeConfigurationSlots.Raw value(){return new GenericNativeConfigurationSlots.Raw(inventory,handler,index,number,x,y,known,phantom,enabled);}
    }
    private static final class Fake implements GenericNativeConfigurationSlots.Access {
        final Object container=new Object(),tile=new Object(),bag=new Object(),empty=new Object();
        final List<Object> list=new ArrayList<Object>();final Map<Object,Data> data=new IdentityHashMap<Object,Data>();
        final Map<Object,Integer> sizes=new IdentityHashMap<Object,Integer>();final Map<Object,Object> sources=new IdentityHashMap<Object,Object>();
        final Map<Object,Object> mapped=new IdentityHashMap<Object,Object>();
        GenericNativeConfigurationSlots.Link link;Runnable onSlot;
        Fake(){sizes.put(tile,72);sizes.put(bag,37);sizes.put(empty,0);}
        Object handler(Object source,int count){Object h=new Object();sizes.put(h,count);sources.put(h,source);return h;}
        void add(Object inventory,Object handler,int index){Object slot=new Object();Data d=new Data();d.inventory=inventory;d.handler=handler;d.index=index;d.number=list.size();d.x=8+18*list.size();d.y=24;list.add(slot);data.put(slot,d);}
        Data raw(int index){return data.get(list.get(index));}
        GenericNativeConfigurationSlots.Snapshot capture()throws ReflectiveOperationException{return GenericNativeConfigurationSlots.capture(this,container,bag,tile);}
        public List<?> slots(Object current){return list;}
        public int inventorySize(Object inventory){return sizes.get(inventory);}
        public GenericNativeConfigurationSlots.Raw slot(Object slot){GenericNativeConfigurationSlots.Raw value=data.get(slot).value();if(onSlot!=null){Runnable action=onSlot;onSlot=null;action.run();}return value;}
        public Object sourceInventory(Object handler){return sources.get(handler);}
        public int handlerSize(Object handler){return sizes.get(handler);}
        public boolean slotFromInventory(Object handler,int index,Object inventory,int physical){return index==physical&&mapped.get(handler)==inventory;}
        public GenericNativeConfigurationSlots.Link link(Object tile){return link;}
    }
    private static void reject(Fake f,String message)throws Exception {checks++;try{f.capture();}catch(ReflectiveOperationException expected){return;}throw new AssertionError(message);}
    private static void rejectMutation(Runnable mutation,String message){checks++;try{mutation.run();}catch(UnsupportedOperationException expected){return;}throw new AssertionError(message);}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
