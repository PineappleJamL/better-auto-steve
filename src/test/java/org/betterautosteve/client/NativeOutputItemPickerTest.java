package org.betterautosteve.client;

import java.util.HashSet;
import java.util.Set;

/** 列表读取有界；选择只产生完整身份，不读写世界或改变NEI物品。 */
public final class NativeOutputItemPickerTest {
    private static int checks;
    public static void main(String[] args)throws Exception {
        Fake catalogue=new Fake(10000);NativeOutputItemPicker refinement=new NativeOutputItemPicker(catalogue);
        refinement.query("item 9");while(!refinement.complete()){refinement.scan();}
        int lookups=catalogue.names;refinement.query("item 99");while(!refinement.complete()){refinement.scan();}
        check(refinement.matches()==111&&catalogue.names==lookups,"延长搜索词复用本目录的标准化名称与匹配集");
        catalogue.language="new";refinement.scan();while(!refinement.complete()){refinement.scan();}
        check(catalogue.names==lookups+10000&&refinement.matches()==0,"语言切换使整个目录的名称和候选失效");
        Fake source=new Fake(1031);NativeOutputItemPicker picker=new NativeOutputItemPicker(source);
        check(source.names==0&&source.copies==0&&source.identities==0,"构造不全表扫描或序列化");
        picker.scan();check(picker.scanned()<=128&&picker.scanned()>0&&!picker.complete(),"每次扫描最多128个候选");
        while(!picker.complete()){int before=source.names;picker.scan();check(source.names-before<=128,"增量扫描持续有界");}
        check(picker.matches()==1031,"全部候选可到达，不截断末页");
        Set<Integer> reached=new HashSet<Integer>();
        for(int page=0;page<picker.pages();page++){
            picker.page(page);
            for(int cell=0;cell<8;cell++){NativeOutputItemPicker.Entry row=picker.row(cell);if(row!=null){check(reached.add(row.index),"各页单选条目不重复");}}
        }
        check(reached.size()==1031&&source.identities==0,"翻页和绘制不生成或改写检测身份");
        picker.page(0);NativeOutputItemPicker.Entry cached=picker.row(0);int copies=source.copies;
        check(cached==picker.row(0)&&source.copies==copies,"静止帧复用已复制候选");
        check(picker.choose(0).equals("15:example:variant:7:compound{4:name=string3:原值;}"),"选择保留完整NBT身份，不能只用注册名或damage");
        check(source.identities==1&&source.lastCopy!=cached.stack&&source.copies==copies+1,"保存重新复制原候选，不使用交给renderer的展示栈");
        picker.query("ITEM 1030");while(!picker.complete()){picker.scan();}
        check(picker.matches()==1&&picker.row(0).index==1030,"大小写无关搜索可找到末项");
        check(picker.row(1)==null&&picker.choose(1)==null,"空白行不选择前后候选");
        check(picker.key(1,'\0')&&picker.matches()==1,"Esc仅请求关闭列表，不改变候选/物品");
        picker.key(14,'\0');check(picker.query().equals("ITEM 103"),"搜索退格只更改搜索文本");
        picker.key(211,'\0');check(picker.query().isEmpty(),"Delete清空搜索");
        for(int i=0;i<140;i++){picker.key(0,'a');}check(picker.query().length()==128,"搜索文本有128字符上限");
        reject(()->new NativeOutputItemPicker(new Fake(262145)));
        source.changed=true;reject(()->picker.scan());
        for(int width:new int[]{112,266,532}){
            ConfigurationGraphLayout.Rect area=new ConfigurationGraphLayout.Rect(9,5,width,224);
            SerialItemSamples.Layout layout=new SerialItemSamples.Layout(area,2,true);
            if(width<266){check(!layout.available,"极小GUI显示尺寸提示，不压缩成小字");continue;}
            check(area.encloses(layout.sample())&&area.encloses(layout.confirm())&&area.encloses(layout.cancel()),"小窗和缩放后样本槽和操作按钮均可达");
            check(area.encloses(layout.candidate(SerialItemSamples.VISIBLE_CANDIDATES-1))&&!layout.candidate(0).overlaps(layout.sample()),"树候选位于样本左侧且最后一格在小窗可达");
            check(area.encloses(layout.backpack(35))&&area.encloses(layout.catalog(7))
                    && layout.backpack(0).y>layout.catalog(7).y+layout.catalog(7).height,"完整背包位于目录下方");
        }
        System.out.println("NativeOutputItemPickerTest: "+checks+" checks");
    }
    private interface Action{void run()throws Exception;}
    private static void reject(Action action)throws Exception {try{action.run();throw new AssertionError("应拒绝");}catch(IllegalArgumentException|IllegalStateException expected){checks++;}}
    private static void check(boolean value,String reason){checks++;if(!value){throw new AssertionError(reason);}}
    private static final class Fake implements NativeOutputItemPicker.Source {
        final int count;int names,copies,identities;Object lastCopy;boolean changed;String language="";
        Fake(int count){this.count=count;}
        public int size(){if(changed){throw new IllegalStateException("源已更新");}return count;}
        public String language(){return language;}
        public String name(int index){names++;return (language.isEmpty()?"Item ":"物品 ")+index;}
        public Object copy(int index){copies++;return new Object();}
        public String identity(Object copy){identities++;lastCopy=copy;return "15:example:variant:7:compound{4:name=string3:原值;}";}
    }
}
