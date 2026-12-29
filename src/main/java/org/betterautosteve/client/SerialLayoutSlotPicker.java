package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** 远处只用发行包的纹理和已核实的槽位坐标，界面不持有真实容器。 */
final class SerialLayoutSlotPicker {
    enum Shape {
        CHEST(27,168),FURNACE(3,166),ULV_INPUT_BUS(2,166);
        final int count,height;
        Shape(int count,int height){this.count=count;this.height=height;}
        ConfigurationGraphLayout.Rect slot(int index){
            switch(this){
                case CHEST:return new ConfigurationGraphLayout.Rect(7+index%9*18,17+index/9*18,18,18);
                case FURNACE:
                    return index==0?new ConfigurationGraphLayout.Rect(55,16,18,18):
                            index==1?new ConfigurationGraphLayout.Rect(55,52,18,18):new ConfigurationGraphLayout.Rect(115,34,18,18);
                case ULV_INPUT_BUS:
                    return index==0?new ConfigurationGraphLayout.Rect(79,34,18,18):new ConfigurationGraphLayout.Rect(133,62,18,18);
                default:throw new IllegalStateException();
            }
        }
        static Shape identify(Object tile,int count)throws ReflectiveOperationException {
            if(tile==null){return null;}
            String type=tile.getClass().getName();
            if(count==CHEST.count&&"net.minecraft.tileentity.TileEntityChest".equals(type)){return CHEST;}
            if(count==FURNACE.count&&"net.minecraft.tileentity.TileEntityFurnace".equals(type)){return FURNACE;}
            if(count!=ULV_INPUT_BUS.count||!"gregtech.api.metatileentity.BaseMetaTileEntity".equals(type)){return null;}
            Object meta=ConfigurationClient.NativeUi.method(tile.getClass(),new Class<?>[0],"getMetaTileEntity").invoke(tile);
            if(meta==null||!"gregtech.api.metatileentity.implementations.MTEHatchInputBus".equals(meta.getClass().getName())){return null;}
            // GTNH 2.9.1 的 meta ID 70 才使用已核对的 ULV 单格布局。
            return Integer.valueOf(70).equals(ConfigurationClient.NativeUi.method(tile.getClass(),new Class<?>[0],"getMetaTileID").invoke(tile))
                    &&ConfigurationClient.NativeUi.method(meta.getClass(),new Class<?>[0],"getBaseMetaTileEntity").invoke(meta)==tile?ULV_INPUT_BUS:null;
        }
    }

    static final class Layout {
        final int x,y,width,height;
        final boolean available;
        final ConfigurationGraphLayout.Rect cancel,confirm;
        Layout(int width,int height,Shape shape){
            this.width=width;this.height=height;
            x=(width-176)/2;y=(height-shape.height-28)/2;
            available=width>=196&&y>=20;
            int bottom=y+shape.height+6;
            cancel=new ConfigurationGraphLayout.Rect(x,bottom,76,20);
            confirm=new ConfigurationGraphLayout.Rect(x+92,bottom,84,20);
        }
        ConfigurationGraphLayout.Rect slot(Shape shape,int index){
            ConfigurationGraphLayout.Rect local=shape.slot(index);
            return new ConfigurationGraphLayout.Rect(x+local.x,y+local.y,local.width,local.height);
        }
    }

    final ConfigurationRead.Result read;
    final Shape shape;
    final String title;
    private final Endpoint[] slots;
    private Endpoint selected;
    SerialInputPopup popup;

    SerialLayoutSlotPicker(ConfigurationRead.Result read,Shape shape,String title,boolean input,Endpoint previous){
        if(!read.request.serialInventoryLayout||read.remoteSlotShape!=shape||read.configurationEndpoints.size()!=shape.count){
            throw new IllegalArgumentException("远处选槽需要匹配的布局证据");
        }
        this.read=read;this.shape=shape;this.title=title;
        slots=new Endpoint[shape.count];
        for(int slot=0;slot<slots.length;slot++){
            if(shape==Shape.FURNACE&&slot!=(input?0:2)||shape==Shape.ULV_INPUT_BUS&&slot!=0){continue;}
            slots[slot]=firstBinding(slot);
        }
        if(previous!=null){
            Endpoint earlier=endpoint(previous.slot)==null?null:SerialRouteGraph.itemSlot(read,previous.slot,previous.side);
            if(earlier!=null&&previous.sameInventorySlot(earlier)){selected=earlier;}
        }
    }
    void editInputs(SerialItemInputDraft draft,ConfigurationGraphPanel.Icon icon){
        popup=new SerialInputPopup(draft.forMachine(read.inventoryEndpoint(0)),icon);
    }
    SerialItemInputDraft inputs(){return popup==null?null:popup.draft;}
    Endpoint selected(){return popup==null?selected:popup.first();}
    boolean hasEligibleSlot(){
        for(Endpoint endpoint:slots){if(endpoint!=null){return true;}}
        return false;
    }
    Endpoint endpoint(int slot){return slot>=0&&slot<slots.length?slots[slot]:null;}
    Endpoint verifiedSelection(ConfigurationRead.Result current){
        if(popup!=null){
            if(current.remoteSlotShape!=shape||popup.target!=null){return null;}
            for(org.betterautosteve.task.SerialRoute.Node node:popup.draft.nodes()){
                Endpoint saved=node.item;
                if(endpoint(saved.slot)==null||!saved.sameInventorySlot(SerialRouteGraph.itemSlot(current,saved.slot,saved.side))){return null;}
            }
            return popup.first();
        }
        if(selected==null||current.remoteSlotShape!=shape){return null;}
        Endpoint endpoint=SerialRouteGraph.itemSlot(current,selected.slot,selected.side);
        return selected.sameInventorySlot(endpoint)?endpoint:null;
    }
    private Endpoint firstBinding(int slot){
        Endpoint preferred=SerialRouteGraph.itemSlot(read,slot,read.request.side);
        if(preferred!=null){return preferred;}
        for(int side:read.inventorySides.keySet()){
            Endpoint available=SerialRouteGraph.itemSlot(read,slot,side);
            if(available!=null){return available;}
        }
        return null;
    }
    int mouse(Layout layout,double x,double y,int button,boolean down){
        return mouse(layout,x,y,button,down,0);
    }
    int mouse(Layout layout,double x,double y,int button,boolean down,int wheel){
        if(!layout.available){return SerialNativeSlotPicker.NONE;}
        if(popup!=null&&popup.mouse(layout.width,layout.height,x,y,button,down,wheel)){return SerialNativeSlotPicker.NONE;}
        if(!down||button!=0&&(button!=1||popup==null)){return SerialNativeSlotPicker.NONE;}
        if(button==0&&layout.cancel.contains(x,y)){return SerialNativeSlotPicker.CANCEL;}
        if(popup!=null&&button==0&&layout.confirm.contains(x,y)&&selected()!=null){return SerialNativeSlotPicker.DONE;}
        for(int slot=0;slot<shape.count;slot++){
            if(layout.slot(shape,slot).contains(x,y)){
                Endpoint endpoint=endpoint(slot);
                if(popup!=null){popup.slot(endpoint,button);}
                else if(endpoint!=null){selected=endpoint;return SerialNativeSlotPicker.DONE;}
                break;
            }
        }
        return SerialNativeSlotPicker.NONE;
    }

    static final class Textures {
        private final Map<String,Object> resources=new HashMap<>();
        private final Object manager;
        private final Constructor<?> resource;
        private final Method bind,draw,color;
        private Object bound;
        Textures(ConfigurationClient.NativeUi ui)throws ReflectiveOperationException {
            Class<?> location=Class.forName("net.minecraft.util.ResourceLocation");
            resource=location.getConstructor(String.class);
            manager=ConfigurationClient.NativeUi.method(ui.minecraft.getClass(),new Class<?>[0],"getTextureManager","func_110434_K").invoke(ui.minecraft);
            bind=ConfigurationClient.NativeUi.method(manager.getClass(),new Class<?>[]{location},"bindTexture","func_110577_a");
            draw=ConfigurationClient.NativeUi.method(Class.forName("net.minecraft.client.gui.Gui"),
                    new Class<?>[]{int.class,int.class,float.class,float.class,int.class,int.class,float.class,float.class},
                    "drawModalRectWithCustomSizedTexture","func_146110_a");
            color=Class.forName("com.gtnewhorizons.angelica.glsm.GLSMCurrentAttribs").getMethod("glColor4f",
                    float.class,float.class,float.class,float.class);
        }
        void begin()throws ReflectiveOperationException{bound=null;color.invoke(null,1F,1F,1F,1F);}
        void draw(String name,int x,int y,int u,int v,int width,int height,int textureWidth,int textureHeight)throws ReflectiveOperationException {
            Object location=resources.get(name);
            if(location==null){location=resource.newInstance(name);resources.put(name,location);}
            if(bound!=location){bind.invoke(manager,location);bound=location;}
            draw.invoke(null,x,y,(float)u,(float)v,width,height,(float)textureWidth,(float)textureHeight);
        }
    }
}
