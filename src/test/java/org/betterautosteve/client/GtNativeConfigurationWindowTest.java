package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.List;

/** GT原生窗与原八槽库存不同形状；只发布实际显示的39槽映射。 */
public final class GtNativeConfigurationWindowTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        ConfigurationRead.Kind kind;
        try {kind=ConfigurationRead.Kind.valueOf("GT_STEAM_FURNACE");}
        catch(IllegalArgumentException absent){throw new AssertionError("GT原生配置请求必须显式区分原版炉",absent);}
        Fake access=new Fake(kind);NativeConfigurationWindow window=create(access);window.open();
        NativeConfigurationWindow.Ticket ticket=window.ticket();
        check(ticket.machineSlotCount==8&&ticket.slots.size()==39,"八个库存槽不能误作44个显示槽");
        for(int i=0;i<39;i++){
            NativeConfigurationWindow.SlotMapping slot=ticket.slots.get(i);
            int physical=i<27?i+9:i<36?i-27:i==36?5:i==37?6:3;
            check(slot.windowSlot==i&&slot.physicalSlot==physical&&slot.playerInventory==(i<36),"逐项真实映射 "+i);
        }
        window.tick();window.close();check(access.opens==1&&access.closes==1,"一次开关且tick不重开");
        for(int mode=0;mode<7;mode++){
            Fake invalid=new Fake(kind);invalid.mode=mode+1;NativeConfigurationWindow rejected=create(invalid);
            reject(()->rejected.open());
            check(rejected.ticket().state==NativeConfigurationWindow.State.FAILED&&invalid.closes==1,"错误完整图仍保留关闭责任 "+mode);
        }
        Fake changed=new Fake(kind);NativeConfigurationWindow active=create(changed);active.open();changed.mode=6;
        reject(()->active.tick());check(changed.closes==1,"打开后的真实槽引用替换退出");
        for(int phase=0;phase<3;phase++){
            Fake late=new Fake(kind);NativeConfigurationWindow closing=create(late);closing.open();
            if(phase==0){late.handler=new Object();}
            if(phase==1){late.current=late.defaults;late.handler=new Object();}
            if(phase==2){late.replaceOnClose=true;}
            reject(()->closing.close());check(closing.ticket().state==NativeConfigurationWindow.State.FAILED&&!closing.ticket().error.isEmpty(),"关闭前、已回默认和关闭回调后的handler变化都不授保存 "+phase);
        }
        System.out.println("GtNativeConfigurationWindowTest: "+checks+" checks passed");
    }
    private static NativeConfigurationWindow create(Fake value){return new NativeConfigurationWindow(value,value.world,value.request,11);}
    private static final class Fake implements NativeConfigurationWindow.Access {
        final Object world=new Object(),defaults=new Object(),tile=new Object(),container=new Object();
        final ConfigurationRead.Request request;final List<Object> refs=new ArrayList<Object>();
        Object current=defaults,handler=new Object();int opens,closes,mode;boolean replaceOnClose;
        Fake(ConfigurationRead.Kind kind){request=new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,2,4,3,0,kind);for(int i=0;i<39;i++){refs.add(new Object());}}
        public Object world(){return world;}public Object currentContainer(){return current;}public Object defaultContainer(){return defaults;}
        public boolean cursorEmpty(){return true;}public boolean clean(Object value){return true;}
        public Object validate(ConfigurationRead.Request value){return tile;}public void read(ConfigurationRead.Request value){}
        public void open(ConfigurationRead.Request value,Object selected){opens++;current=container;}
        public boolean owns(Object value,Object selected,ConfigurationRead.Kind kind){return value==container;}
        public NativeConfigurationWindow.Frame frame(Object value,Object selected,ConfigurationRead.Kind kind){
            List<NativeConfigurationWindow.SlotMapping> mapping=new ArrayList<NativeConfigurationWindow.SlotMapping>();
            List<Object> objects=new ArrayList<Object>(refs);
            for(int i=0;i<39;i++){int physical=i<27?i+9:i<36?i-27:i==36?5:i==37?6:3;
                if(mode==1&&i==36){physical=0;}if(mode==2&&i==37){physical=5;}if(mode==3&&i==38){physical=7;}if(mode==4&&i==35){physical=36;}
                mapping.add(new NativeConfigurationWindow.SlotMapping(mode==7&&i==37?38:i,physical,mode==5&&i==38||i<36));}
            if(mode==6){objects.set(38,objects.get(36));}
            return new NativeConfigurationWindow.Frame(7,mapping,objects,new GtNativeConfigurationSlots.Snapshot(tile,java.util.Collections.<GtNativeConfigurationSlots.Entry>emptyList(),handler));
        }
        public void close(){closes++;current=defaults;if(replaceOnClose){handler=new Object();}}
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception{try{action.run();throw new AssertionError("应拒绝错误GT槽图");}catch(IllegalStateException expected){checks++;}}
    private static void check(boolean value,String message){checks++;if(!value){throw new AssertionError(message);}}
}
