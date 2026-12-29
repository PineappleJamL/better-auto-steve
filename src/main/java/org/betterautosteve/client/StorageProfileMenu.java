package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.inventory.GenericFluidPort;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 仓储下拉及管理弹窗。保存回执返回前只保留候选库，世界点选也只更新本次草稿。 */
final class StorageProfileMenu {
    private enum Page { LIST,MANAGE,EDIT,DELETE }
    private enum Action { LABEL,SINGLE,CREATE,MANAGE,TOGGLE,CONVERT,EDIT,DELETE,CONFIRM,NAME,PICK,REMOVE,DONE,BACK }
    private static final int ROW=19;
    private final String scope;
    private final Set<String> activeScopes;
    private StorageProfiles book,pending;
    private StationBindings independent,draft;
    private final List<String> names=new ArrayList<>();
    private final List<Integer> counts=new ArrayList<>();
    private Set<String> selected;
    private final List<Member> members=new ArrayList<>();
    private Page page=Page.LIST,parent=Page.LIST;
    private String original,name="",error="";
    private int references,offset,returnOffset;
    private boolean convert;
    private NameField input;
    private Method disableDepth;

    StorageProfileMenu(StorageProfiles library,String scope,StationBindings independent){
        this(library,scope,independent,null);
    }
    StorageProfileMenu(StorageProfiles library,String scope,StationBindings independent,Set<String> activeScopes){
        this.scope=scope;this.activeScopes=activeScopes;
        saved(library,independent);
    }

    StorageProfiles library(){return pending==null?book:pending;}
    StationBindings draft(){return draft;}

    void saved(StorageProfiles reloaded,StationBindings local){
        book=reloaded;independent=local;pending=null;
        selected=book.selected(scope);
        names.clear();counts.clear();
        book.profiles.forEach((key,value)->{names.add(key);counts.add(value.storageCount());});
        if(page==Page.EDIT||page==Page.DELETE){back();}
        if(page==Page.MANAGE&&names.isEmpty()){back();}
        error="";
    }

    void error(String message){pending=null;error=message==null?"仓储配置保存失败":message;}

    private static final class Member {
        final ConfigurationDraft.Marker marker;
        boolean item,fluid;
        Member(int dimension,int x,int y,int z){
            marker=new ConfigurationDraft.Marker(ConfigurationDraft.Role.UNASSIGNED,-1,dimension,x,y,z,1);
        }
        String label(){
            return (item?(fluid?"物品＋流体":"物品"):"流体")+"  ("+marker.x+", "+marker.y+", "+marker.z+")";
        }
    }

    void picked(StationBindings updated){
        draft=updated;
        Map<String,Member> byPosition=new LinkedHashMap<>();
        for(Endpoint at:draft.storageContainers){
            byPosition.computeIfAbsent(at.x+","+at.y+","+at.z,k->new Member(draft.dimension,at.x,at.y,at.z)).item=true;
        }
        for(GenericFluidPort.Address at:draft.fluidStores()){
            byPosition.computeIfAbsent(at.x+","+at.y+","+at.z,k->new Member(draft.dimension,at.x,at.y,at.z)).fluid=true;
        }
        members.clear();members.addAll(byPosition.values());
        error="";
    }

    private void edit(String key,boolean converting){
        StationBindings value=key!=null?book.profiles.get(key):converting?independent.storageOnly()
                :StationBindings.empty(independent.plan,independent.worldKey,independent.episode,
                        independent.playerUuid,independent.dimension);
        if(converting&&value.storageCount()==0){error="没有可转换的独立仓储";return;}
        parent=page;returnOffset=offset;offset=0;page=Page.EDIT;
        original=key;name=key==null?"":key;convert=converting;
        references=key==null?0:book.references(key,activeScopes);
        picked(value);
    }

    private String back(){
        if(page==Page.LIST){return "close";}
        if(page==Page.MANAGE){page=Page.LIST;offset=0;}
        else{page=parent;offset=returnOffset;}
        blurName();error="";draft=null;members.clear();
        return "";
    }

    /** 原生文本框取得 lwjgl3ify 文本焦点，中文合成、选区、粘贴均由游戏处理。 */
    private static final class NameField {
        final Object field;
        final Method focus,typing,text,click,draw;
        final java.lang.reflect.Field x,y,width,height;
        NameField(Object field,String initial)throws ReflectiveOperationException {
            this.field=field;
            Class<?> type=field.getClass();
            focus=ConfigurationClient.NativeUi.method(type,new Class<?>[]{boolean.class},"setFocused","func_146195_b");
            typing=ConfigurationClient.NativeUi.method(type,new Class<?>[]{char.class,int.class},"textboxKeyTyped","func_146201_a");
            text=ConfigurationClient.NativeUi.method(type,new Class<?>[0],"getText","func_146179_b");
            click=ConfigurationClient.NativeUi.method(type,new Class<?>[]{int.class,int.class,int.class},"mouseClicked","func_146192_a");
            draw=ConfigurationClient.NativeUi.method(type,new Class<?>[0],"drawTextBox","func_146194_f");
            x=ConfigurationClient.NativeUi.field(type,"xPosition","field_146209_f");
            y=ConfigurationClient.NativeUi.field(type,"yPosition","field_146210_g");
            width=ConfigurationClient.NativeUi.field(type,"width","field_146218_h");
            height=ConfigurationClient.NativeUi.field(type,"height","field_146219_i");
            ConfigurationClient.NativeUi.method(type,new Class<?>[]{String.class},"setText","func_146180_a").invoke(field,initial);
            focus.invoke(field,true);
        }
        void bounds(Rect area)throws IllegalAccessException {
            x.setInt(field,(int)area.x+1);y.setInt(field,(int)area.y+1);
            width.setInt(field,(int)area.width-2);height.setInt(field,(int)area.height-2);
        }
    }
    boolean needsName(){return page==Page.EDIT&&input==null;}
    void focusName(Object field)throws ReflectiveOperationException {
        if(needsName()){input=new NameField(field,name);}
    }
    void focusName(ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
        if(!needsName()){return;}
        Class<?> type=Class.forName("net.minecraft.client.gui.GuiTextField");
        focusName(type.getConstructor(ui.font.getType(),int.class,int.class,int.class,int.class)
                .newInstance(ui.font.get(ui.minecraft),0,0,240,15));
    }
    void blurName(){
        if(input==null){return;}
        try{input.focus.invoke(input.field,false);}
        catch(ReflectiveOperationException failed){throw new IllegalStateException("无法释放名称输入焦点",failed);}
        finally{input=null;}
    }
    String key(int key,char ch)throws ReflectiveOperationException {
        if(pending!=null){return "";}
        if(key==1){return back();}
        if(input!=null){
            input.typing.invoke(input.field,ch,key);
            name=(String)input.text.invoke(input.field);error="";
        }
        return "";
    }

    String mouse(ConfigurationGraphLayout layout,double x,double y,int button,boolean down,int wheel)throws ReflectiveOperationException {
        if(pending!=null){return "";}
        Panel panel=new Panel(layout);
        if(wheel!=0){
            if(panel.bounds.contains(x,y)){offset=Math.max(0,Math.min(panel.total-panel.rows,offset-Integer.signum(wheel)));}
            return "";
        }
        if(!down||button!=0){return "";}
        if(!panel.bounds.contains(x,y)){return page==Page.LIST?"close":"";}
        for(Button control:panel.controls){
            if(control.area.contains(x,y)){
                if(control.action==Action.NAME&&input!=null){
                    input.bounds(control.area);input.click.invoke(input.field,(int)x,(int)y,button);
                    input.focus.invoke(input.field,true);return "";
                }
                try{return activate(control);}
                catch(IllegalArgumentException|IllegalStateException invalid){error(invalid.getMessage());return "";}
            }
        }
        return "";
    }

    private String activate(Button button){
        int index=button.index;
        switch(button.action){
            case SINGLE:return "single";
            case CREATE:edit(null,false);break;
            case MANAGE:page=Page.MANAGE;offset=0;error="";break;
            case TOGGLE:pending=book.toggle(scope,names.get(index));return "save";
            case CONVERT:edit(null,true);break;
            case EDIT:edit(names.get(index),false);break;
            case DELETE:
                original=names.get(index);references=book.references(original,activeScopes);
                parent=page;returnOffset=offset;offset=0;page=Page.DELETE;error="";break;
            case CONFIRM:pending=book.delete(original);return "save";
            case NAME:break;
            case PICK:
            case DONE:
                StorageProfiles.validateName(name);
                if(!name.equals(original)&&book.profiles.containsKey(name)){error="已有同名仓储配置";break;}
                if(button.action==Action.PICK){error="";return "pick";}
                if(members.isEmpty()){error="请先连续点选至少一个仓储";break;}
                StorageProfiles changed=book.put(original,name,draft);
                pending=original==null?changed.toggle(scope,name):changed;
                return convert?"convert":"save";
            case REMOVE:picked(draft.removeStorageContainer(members.get(index).marker));break;
            case BACK:return back();
            default:break;
        }
        return "";
    }

    static final class Button {
        final Action action;
        final String label;
        final Rect area;
        final int index;
        Button(Action action,String label,int x,int y,int width,int index){
            this.action=action;this.label=label;this.area=new Rect(x,y,width,ROW-2);this.index=index;
        }
    }

    List<Button> buttons(ConfigurationGraphLayout layout){return new Panel(layout).controls;}

    /** 只生成可见行，绘制、滚动与点击使用相同的裁剪范围。 */
    private final class Panel {
        final List<Button> controls=new ArrayList<>();
        final Rect bounds;
        final int rows,total;
        final String hint;
        Panel(ConfigurationGraphLayout layout){
            boolean list=page==Page.LIST,editing=page==Page.EDIT;
            int width=Math.min(layout.screenWidth-8,list?212:286);
            int left=list?(int)(layout.receiverRect.x+layout.receiverRect.width)-width:(layout.screenWidth-width)/2;
            left=Math.max(4,Math.min(layout.screenWidth-width-4,left));
            int anchor=(int)(layout.receiverRect.y+layout.receiverRect.height)+1;
            boolean canConvert=list&&(!independent.storageContainers.isEmpty()||!independent.fluidStores().isEmpty());
            int fixed=list?2+(canConvert?1:0)+(names.isEmpty()?0:1):page==Page.MANAGE?2:editing?3:4;
            int base=(list&&names.isEmpty()&&error.isEmpty()?9:24)+fixed*ROW;
            total=editing?members.size():page==Page.DELETE?0:names.size();
            int available=layout.screenHeight-(list?anchor+4:8);
            rows=Math.min(total,Math.min(8,Math.max(1,(available-base)/ROW)));
            offset=Math.max(0,Math.min(offset,total-rows));
            int height=base+rows*ROW;
            int top=list?Math.min(anchor,layout.screenHeight-height-4):(layout.screenHeight-height)/2;
            bounds=new Rect(left,top,width,height);
            int x=left+5,y=top+5,w=width-10;
            String help="";
            if(list){
                add(Action.SINGLE,"添加独立仓储",x,y,w);
                add(Action.CREATE,"新建仓储配置",x,y+ROW,w);
                y+=2*ROW;
                if(canConvert){add(Action.CONVERT,"独立仓储转为配置",x,y,w);y+=ROW;}
                if(!names.isEmpty()){add(Action.MANAGE,"管理仓储配置",x,y,w);y+=ROW;help="可多选，勾选即保存";}
            }else if(page==Page.MANAGE){
                add(Action.LABEL,"管理仓储配置",x,y,w);
                y+=ROW;help="修改将同步到引用书签";
            }else if(editing){
                add(Action.LABEL,convert?"独立仓储转为配置":original==null?"新建仓储配置":"修改仓储配置",x,y,w);
                add(Action.LABEL,"名称",x,y+ROW,32);
                add(Action.NAME,name,x+34,y+ROW,w-34);
                y+=2*ROW;
                help=convert?"转换后本书签改为引用该配置":original==null?"填写名称后连续点选，Esc 回到此处":"将同步到 "+references+" 个书签";
            }else{
                add(Action.LABEL,"删除仓储配置",x,y,w);
                add(Action.LABEL,original,x,y+ROW,w);
                add(Action.LABEL,"将解除 "+references+" 个书签的引用",x,y+2*ROW,w);
                y+=3*ROW;
            }
            for(int i=offset;i<offset+rows;i++,y+=ROW){
                if(list){controls.add(new Button(Action.TOGGLE,names.get(i),x,y,w,i));}
                else if(editing){
                    add(Action.LABEL,members.get(i).label(),x,y,convert?w:w-46);
                    if(!convert){controls.add(new Button(Action.REMOVE,"移除",x+w-44,y,44,i));}
                }else{
                    add(Action.LABEL,names.get(i),x,y,w-92);
                    controls.add(new Button(Action.EDIT,"修改",x+w-90,y,44,i));
                    controls.add(new Button(Action.DELETE,"删除",x+w-44,y,44,i));
                }
            }
            if(page==Page.MANAGE){add(Action.BACK,"返回",x+w-68,y,68);}
            if(page==Page.DELETE||editing){
                if(editing&&!convert){add(Action.PICK,"连续点选",x,y,100);}
                add(editing?Action.DONE:Action.CONFIRM,editing?"完成":"确认删除",x+w-140,y,70);
                add(Action.BACK,"取消",x+w-68,y,68);
            }
            if(rows<total){help="滚轮 "+(offset+1)+"–"+(offset+rows)+"/"+total+"  "+help;}
            hint=error.isEmpty()?help:error;
        }
        void add(Action action,String label,int x,int y,int width){controls.add(new Button(action,label,x,y,width,-1));}
    }

    void draw(ConfigurationClient.NativeUi ui,ConfigurationGraphLayout layout,int mx,int my)throws ReflectiveOperationException {
        if(disableDepth==null){disableDepth=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMDepthStencilAlpha").getMethod("disableDepthTest");}
        Panel panel=new Panel(layout);
        Rect r=panel.bounds;
        ui.push.invoke(null,0x46101);
        try{
            disableDepth.invoke(null);
            if(page!=Page.LIST){ui.rectangle.invoke(null,0,0,layout.screenWidth,layout.screenHeight,MonitorStyle.SCRIM);}
            MonitorStyle.bevel(ui.rectangle,(int)r.x,(int)r.y,(int)r.width,(int)r.height,MonitorStyle.PANEL,false);
            String tip="";
            for(Button control:panel.controls){
                boolean hover=control.area.contains(mx,my);
                drawButton(ui,control,hover);
                if(hover&&ui.textWidth(control.label)>control.area.width-(control.action==Action.TOGGLE?60:8)){
                    tip=control.label;
                }
            }
            ui.text(panel.hint,(int)r.x+6,(int)(r.y+r.height)-14,(int)r.width-12,error.isEmpty()?MonitorStyle.MUTED:MonitorStyle.RED);
            if(!tip.isEmpty()){
                int split=tip.offsetByCodePoints(0,Math.min(16,tip.codePointCount(0,tip.length())));
                ui.paint(Arrays.asList(tip.substring(0,split),tip.substring(split)),
                        Math.max(5,Math.min(mx+8,layout.screenWidth-174)),my>42?my-32:my+18,164);
            }
        }finally{ui.pop.invoke(null);}
    }

    private void drawButton(ConfigurationClient.NativeUi ui,Button control,boolean hover)throws ReflectiveOperationException {
        Rect r=control.area;
        int x=(int)r.x,y=(int)r.y,w=(int)r.width,h=(int)r.height;
        Action action=control.action;
        boolean field=action==Action.NAME,toggle=action==Action.TOGGLE,checked=toggle&&selected.contains(control.label);
        if(action!=Action.LABEL){
            if(field&&input!=null){input.bounds(r);input.draw.invoke(input.field);return;}
            int face=field?MonitorStyle.WHITE
                    :hover?MonitorStyle.HOVER:checked?MonitorStyle.SELECTED:MonitorStyle.BUTTON;
            MonitorStyle.bevel(ui.rectangle,x,y,w,h,face,field||checked);
        }
        int color=action==Action.DELETE||action==Action.CONFIRM?MonitorStyle.RED:checked?MonitorStyle.BLUE:MonitorStyle.INK;
        String label=control.label;
        if(toggle){
            String count=counts.get(control.index)+" 处";
            int space=ui.textWidth(count)+6;
            ui.text(count,x+w-space,y+4,space,MonitorStyle.MUTED);
            w-=space;label=(checked?"[x] ":"[ ] ")+label;
        }else if(field){
            label+="|";
            while(label.length()>1&&ui.textWidth(label)>w-8){label=label.substring(label.offsetByCodePoints(0,1));}
        }
        int pad=action==Action.LABEL||field||toggle?4:Math.max(4,(w-ui.textWidth(label))/2);
        ui.text(label,x+pad,y+4,w-8,color);
    }
}
