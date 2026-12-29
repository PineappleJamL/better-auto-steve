package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.List;

/** 动态原生窗口可只显示机器部分槽，玩家槽不必排列在末尾。 */
public final class GenericNativeWindowTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake a=new Fake();NativeConfigurationWindow w=window(a);w.open();
        check(w.ticket().machineSlotCount==72&&w.ticket().slots.size()==5,"真实完整72槽与五个可见槽分别保存");
        check(w.ticket().slots.get(0).playerInventory&&w.ticket().slots.get(1).physicalSlot==17,"玩家槽可穿插而不改机器物理号");
        w.tick();w.close();check(a.closed==1,"同原生窗口正常关闭");
        for(int mode=1;mode<=3;mode++){
            Fake bad=new Fake();bad.mode=mode;boolean refused=false;
            try{window(bad).open();}catch(IllegalStateException expected){refused=true;}
            check(refused&&bad.closed==1,"重复机器槽、机器越界、玩家副手不授配置权 "+mode);
        }
        Fake changed=new Fake();NativeConfigurationWindow active=window(changed);active.open();changed.count=73;
        boolean refused=false;try{active.tick();}catch(IllegalStateException expected){refused=true;}
        check(refused,"活动窗口完整布局变化失效");
        Fake manual=new Fake();manual.manual=true;NativeConfigurationWindow awaiting=window(manual);awaiting.open();
        check(awaiting.ticket().state==NativeConfigurationWindow.State.WAITING&&manual.current==manual.defaults,"手动协议只等待，不打开窗口");
        check(awaiting.tick().state==NativeConfigurationWindow.State.WAITING,"未打开时不发布可编辑票据");
        java.lang.reflect.Field created=ConfigurationRead.Request.class.getDeclaredField("createdNanos");created.setAccessible(true);
        created.setLong(awaiting.ticket().request,System.nanoTime()-60000000000L);
        check(awaiting.tick().state==NativeConfigurationWindow.State.WAITING,"玩家迟于15秒手动打开时仍保留同一等待票据");
        manual.current=manual.opened;
        check(awaiting.tick().state==NativeConfigurationWindow.State.OPEN,"正常打开后才确认机器窗口");
        awaiting.close();check(manual.closed==1,"只关闭已认领的机器窗口");
        Fake wrong=new Fake();wrong.manual=true;NativeConfigurationWindow mismatched=window(wrong);mismatched.open();wrong.current=new Object();
        refused=false;try{mismatched.tick();}catch(IllegalStateException expected){refused=true;}
        check(refused&&wrong.closed==0,"错开普通窗口不授配置权，也不关闭玩家窗口");
        System.out.println("GenericNativeWindowTest: "+checks+" checks");
    }
    private static NativeConfigurationWindow window(Fake a){return new NativeConfigurationWindow(a,a.world,
            new ConfigurationRead.Request("token","world","episode","00000000-0000-0000-0000-000000000001","snapshot",0,1,4,3,1,ConfigurationRead.Kind.INVENTORY,2),1);}
    private static void check(boolean ok,String message){checks++;if(!ok){throw new AssertionError(message);}}
    private static final class Fake implements NativeConfigurationWindow.Access {
        final Object world=new Object(),tile=new Object(),defaults=new Object(),opened=new Object();
        final List<Object> references=new ArrayList<Object>();Object current=defaults;int count=72,mode,closed;boolean manual;
        Fake(){for(int i=0;i<5;i++){references.add(new Object());}}
        public Object world(){return world;}
        public Object currentContainer(){return current;}
        public Object defaultContainer(){return defaults;}
        public boolean cursorEmpty(){return true;}
        public boolean clean(Object c){return true;}
        public Object validate(ConfigurationRead.Request r){return tile;}
        public void read(ConfigurationRead.Request r){}
        public void open(ConfigurationRead.Request r,Object t){current=opened;}
        public boolean manualOpen(ConfigurationRead.Request r,Object t){return manual;}
        public boolean owns(Object c,Object t,ConfigurationRead.Kind k){return c==opened&&t==tile;}
        public NativeConfigurationWindow.Frame frame(Object c,Object t,ConfigurationRead.Kind k){
            List<NativeConfigurationWindow.SlotMapping> slots=new ArrayList<NativeConfigurationWindow.SlotMapping>();
            int[] physical={mode==3?36:9,17,0,mode==2?72:70,mode==1?17:6};
            for(int i=0;i<5;i++){slots.add(new NativeConfigurationWindow.SlotMapping(i,physical[i],i==0||i==2));}
            return new NativeConfigurationWindow.Frame(7,slots,references,count);
        }
        public void close(){closed++;current=defaults;}
    }
}
