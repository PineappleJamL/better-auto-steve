package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.plan.ExecutionPlan;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;

/** 复用实际菜单绘制矩形驱动点击，防止弹窗遮盖时把输入送到路线。 */
public final class StorageProfileMenuTest {
    private static final String HERE="nei-group:00000000-0000-0000-0000-000000000011";
    private static final String OTHER="nei-group:00000000-0000-0000-0000-000000000012";
    private static ConfigurationGraphLayout layout;
    private static int checks;
    private static void check(boolean value,String label){
        checks++;
        if(!value){throw new AssertionError(label);}
    }
    public static final class Field {
        public int xPosition,yPosition,width,height;
        private String text="";
        private boolean all;
        boolean focused;
        public void setFocused(boolean value){focused=value;}
        public void setText(String value){text=value;}
        public String getText(){return text;}
        public boolean textboxKeyTyped(char value,int code){
            if(!focused){throw new AssertionError("未聚焦的输入不应送到文本框");}
            if(value==1){all=true;return true;}
            text=(all?"":text)+value;all=false;return true;
        }
        public void mouseClicked(int x,int y,int button){ }
        public void drawTextBox(){ }
    }
    private static final Field input=new Field();
    private static String click(StorageProfileMenu menu,String label)throws Exception {
        for(StorageProfileMenu.Button button:menu.buttons(layout)){
            if(!button.label.equals(label)){continue;}
            Rect r=button.area;
            String action=menu.mouse(layout,r.x+r.width/2,r.y+r.height/2,0,true,0);
            if("pick".equals(action)){menu.blurName();}
            else if(menu.needsName()){menu.focusName(input);}
            return action;
        }
        throw new AssertionError("找不到按钮 "+label);
    }
    private static void type(StorageProfileMenu menu,String value)throws Exception {
        for(int i=0;i<value.length();i++){menu.key(0,value.charAt(i));}
    }
    public static void main(String[] args)throws Exception {
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(new ExecutionPlan.Node(0,
                "press","plate",1,1,Collections.singletonMap("ingot",1L),Collections.emptyMap(),
                Collections.emptyList(),true)),Collections.singletonList(0));
        StationBindings empty=StationBindings.empty(plan,"world","saved","00000000-0000-0000-0000-000000000001",0);
        StationBindings local=empty.addStorageContainer(new ConfigurationDraft.Marker(
                ConfigurationDraft.Role.UNASSIGNED,-1,0,6,64,4,1));
        StationBindings tanks=empty.putFluidStore(new GenericFluidPort.Address("world",0,8,64,4,0));
        Path directory=Files.createTempDirectory(Paths.get("build"),"menu-test-");
        StorageProfiles book;
        try{book=StorageProfiles.load(directory,local);}finally{Files.delete(directory);}
        layout=ConfigurationGraphLayout.create(LogisticsConfigurationGraph.from(local),320,240,2,true);
        StorageProfileMenu menu=new StorageProfileMenu(book,HERE,empty);
        check(menu.buttons(layout).size()==2,"空库仅有独立添加和新建，不展示空管理或转换");
        menu=new StorageProfileMenu(book,HERE,tanks);
        check(menu.buttons(layout).stream().anyMatch(b->b.label.equals("独立仓储转为配置")),"独立流体仓可直接转换");
        menu=new StorageProfileMenu(book,HERE,local);
        check("single".equals(click(menu,"添加独立仓储")),"保留独立添加");
        click(menu,"新建仓储配置");
        check(click(menu,"连续点选").isEmpty(),"先填名称");
        type(menu,"化工区");
        check("pick".equals(click(menu,"连续点选"))&&menu.draft().storageCount()==0,"新配置不继承书签仓储");
        check(!input.focused,"点选期间释放原生文本焦点");
        menu.picked(tanks);menu.focusName(input);
        check(input.focused&&input.getText().equals("化工区"),"返回时恢复原生文本和焦点");
        check("save".equals(click(menu,"完成")),"新建并引用");
        check(menu.library().selected(HERE).contains("化工区")&&book.profiles.isEmpty(),"提交前原库不变");
        check(click(menu,"完成").isEmpty()&&menu.key(1,' ').isEmpty(),"写入期间不能重复提交或取消");
        menu.error("保存失败");
        check(menu.library()==book&&menu.draft().storageCount()==1,"失败可重试");
        click(menu,"完成");
        book=menu.library();
        menu.saved(book,local);
        check(!input.focused,"保存离开编辑页时释放原生焦点");
        check("save".equals(click(menu,"化工区"))&&!menu.library().selected(HERE).contains("化工区"),"勾选解除");
        menu.saved(book,local);
        click(menu,"独立仓储转为配置");
        check(menu.buttons(layout).stream().noneMatch(b->b.label.equals("移除")||b.label.equals("连续点选")),
                "转换仅命名，不可丢失原仓储");
        type(menu,"化工区");
        check(click(menu,"完成").isEmpty()&&menu.library()==book,"同名不能覆盖");
        menu.key(0,(char)1);
        type(menu,"主基地");
        check("convert".equals(click(menu,"完成"))&&menu.library().selected(HERE).size()==2,"转换并保留已有引用");
        book=menu.library().toggle(OTHER,"化工区");
        menu=new StorageProfileMenu(book,HERE,empty);
        check(menu.buttons(layout).stream().noneMatch(b->b.label.equals("独立仓储转为配置")),"无独立仓时隐藏转换");
        click(menu,"管理仓储配置");
        check(menu.buttons(layout).stream().noneMatch(b->b.label.equals("新建仓储配置")),"管理页不重复新建");
        click(menu,"修改");
        menu.key(0,(char)1);
        type(menu,"新化工区");
        click(menu,"移除");
        check(menu.draft().storageCount()==0&&book.profiles.get("化工区").storageCount()==1,"移除只改草稿");
        menu.picked(tanks);
        check("save".equals(click(menu,"完成"))&&menu.library().references("新化工区")==2,"重命名保留全部引用");
        menu.saved(menu.library(),empty);
        click(menu,"删除");
        check(menu.buttons(layout).stream().anyMatch(button->button.label.contains("2 个书签")),"删除前展示影响数");
        check(menu.key(1,' ').isEmpty()&&menu.library().references("新化工区")==2,"Esc 取消删除");
        click(menu,"删除");
        check("save".equals(click(menu,"确认删除"))&&menu.library().selected(OTHER).isEmpty()
                &&menu.library().selected(HERE).contains("主基地"),"仅解除被删引用");
        menu.saved(menu.library(),empty);
        click(menu,"删除");click(menu,"确认删除");menu.saved(menu.library(),empty);
        check(menu.buttons(layout).size()==2&&"single".equals(click(menu,"添加独立仓储")),"删完末项返回下拉");
        menu=new StorageProfileMenu(book,HERE,local);
        click(menu,"新建仓储配置");
        type(menu,"双用途");
        menu.picked(local.putFluidStore(new GenericFluidPort.Address("world",0,6,64,4,0)));
        check(menu.buttons(layout).stream().filter(b->b.label.startsWith("物品＋流体")).count()==1,"同址双用途仅显示一行");
        click(menu,"移除");
        check(menu.draft().storageCount()==0&&menu.library()==book,"移除同址双用途仅影响草稿");
        check(menu.key(1,' ').isEmpty()&&"close".equals(menu.key(1,' ')),"取消新建后回下拉，再次 Esc 退出");
        for(int i=0;i<20;i++){book=book.put(null,"附加组"+i,tanks);}
        for(int width:new int[]{320,480,960}){
            layout=ConfigurationGraphLayout.create(LogisticsConfigurationGraph.from(local),width,240,2,true);
            menu=new StorageProfileMenu(book,HERE,local);
            for(int page=0;page<3;page++){
                java.util.List<StorageProfileMenu.Button> controls=menu.buttons(layout);
                Rect bounds=new Rect(0,0,width,240);
                for(int i=0;i<controls.size();i++){
                    Rect area=controls.get(i).area;
                    check(bounds.encloses(area),"按钮越界");
                    for(int j=i+1;j<controls.size();j++){check(!area.overlaps(controls.get(j).area),"按钮重叠");}
                }
                if(page==0){click(menu,"管理仓储配置");}
                if(page==1){click(menu,"修改");}
            }
            menu.key(1,' ');menu.key(1,' ');
            for(int i=0;i<25;i++){menu.mouse(layout,layout.receiverRect.x+1,layout.receiverRect.y+23,-1,false,-120);}
            check("save".equals(click(menu,"附加组19")),"末组可访问");
        }
        ConfigurationDraft full=ConfigurationDraft.empty("world","saved",empty.playerUuid,0);
        for(int i=0;i<32;i++){full=full.mark(new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,0,i,64,0,1));}
        ConfigurationDraft pick=ConfigurationClient.markStoragePosition(full,true,new int[]{0,56,64,1,2});
        check(full.markers.size()==32&&pick.markers.size()==1&&pick.markers.get(0).x==56,"满位置草稿仍能连续选仓储");
        System.out.println("StorageProfileMenuTest: "+checks+" checks passed");
    }
}
