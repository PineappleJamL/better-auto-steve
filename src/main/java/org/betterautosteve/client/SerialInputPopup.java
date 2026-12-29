package org.betterautosteve.client;

import org.betterautosteve.client.ConfigurationGraphLayout.Rect;
import org.betterautosteve.task.SerialRoute.Node;
import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.ArrayList;
import java.util.List;

/** 原生选槽和远处布局共用同一份临时绑定及物品选择。 */
final class SerialInputPopup {
    static final class Layout {
        final Rect panel,cancel;
        final int rows;
        final boolean available;

        Layout(int width,int height,int count){
            rows=Math.max(0,Math.min(Math.min(count,12),(height-78)/22));
            available=width>=210&&rows>0;
            int w=Math.min(352,width-16),h=rows*22+66;
            panel=new Rect((width-w)/2,(height-h)/2,w,h);
            cancel=new Rect(panel.x+w-70,panel.y+h-26,62,20);
        }

        Rect row(int index){return new Rect(panel.x+7,panel.y+20+22*index,panel.width-14,21);}
    }

    final SerialItemInputDraft draft;
    final ConfigurationGraphPanel.Icon icon;
    final List<String> items;
    Endpoint target;
    String selected;
    String notice="";
    int offset;

    SerialInputPopup(SerialItemInputDraft draft,ConfigurationGraphPanel.Icon icon){
        this.draft=draft;
        this.icon=icon;
        items=new ArrayList<>(draft.requirements.keySet());
        if(items.isEmpty()){throw new IllegalArgumentException("配方缺少物品输入");}
    }

    void slot(Endpoint endpoint,int button){
        if(target!=null||endpoint==null){return;}
        notice="";
        if(button==1){draft.unbind(endpoint.slot);return;}
        if(button!=0){return;}
        target=endpoint;
        Node existing=draft.bound(endpoint.slot);
        selected=existing==null?null:existing.identity;
        offset=Math.max(0,items.indexOf(selected));
    }

    Layout layout(int width,int height){
        Layout layout=new Layout(width,height,items.size());
        offset=Math.min(offset,items.size()-layout.rows);
        return layout;
    }

    boolean cancel(){
        if(target==null){return false;}
        target=null;selected=null;notice="";
        return true;
    }

    boolean mouse(int width,int height,double x,double y,int button,boolean down,int wheel){
        if(target==null){return false;}
        Layout layout=layout(width,height);
        if(!layout.available){return true;}
        if(wheel!=0){
            offset=Math.max(0,Math.min(items.size()-layout.rows,offset-Integer.signum(wheel)));
        }else if(button==0&&down){
            if(layout.cancel.contains(x,y)){
                cancel();
            }else{
                for(int index=0;index<layout.rows;index++){
                    if(layout.row(index).contains(x,y)){
                        try{
                            draft.bind(target,items.get(offset+index));
                            target=null;
                            notice="";
                        }catch(IllegalArgumentException invalid){notice=invalid.getMessage();}
                        break;
                    }
                }
            }
        }
        return true;
    }

    Endpoint first(){
        List<Node> nodes=draft.nodes();
        return nodes.isEmpty()?null:nodes.get(0).item;
    }
}
