package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** 槽位范围的显式编辑模式，FIXED仅保留历史局部授权。 */
public final class SlotSelectionRange {
    public enum Mode { ALL, SPECIFIED, FIXED }
    public final Mode mode;
    public final List<Integer> selected;
    private SlotSelectionRange(Mode mode,List<Integer> selected){
        if(mode==null||selected==null||selected.size()>4096){throw new IllegalArgumentException("槽位模式或选择无效");}
        Set<Integer> unique=new TreeSet<Integer>();
        for(Integer slot:selected){if(slot==null||slot<0||slot>=4096||!unique.add(slot)){throw new IllegalArgumentException("槽位越界或重复");}}
        if(mode==Mode.ALL&&!selected.isEmpty()||mode==Mode.FIXED&&selected.isEmpty()){
            throw new IllegalArgumentException("全部模式不能夹带选槽，历史固定模式不能为空");
        }
        this.mode=mode;this.selected=Collections.unmodifiableList(new ArrayList<Integer>(unique));
    }
    public static SlotSelectionRange of(Mode mode,List<Integer> selected){return new SlotSelectionRange(mode,selected);}
    public static SlotSelectionRange all(){return of(Mode.ALL,Collections.<Integer>emptyList());}
    public static SlotSelectionRange specified(){return of(Mode.SPECIFIED,Collections.<Integer>emptyList());}
    /** 切全部即丢选槽；再次切指定从空选择开始。 */
    public SlotSelectionRange toggleMode(){
        return mode==Mode.ALL?specified():all();
    }
    public SlotSelectionRange select(int slot){
        if(mode==Mode.ALL){throw new IllegalStateException("全部模式不能单独选槽");}
        List<Integer> changed=new ArrayList<Integer>(selected);
        if(changed.contains(slot)){changed.remove(Integer.valueOf(slot));}else{changed.add(slot);}
        return of(Mode.SPECIFIED,changed);
    }
    public List<Integer> effective(List<Integer> accessible,int slotCount){
        if(slotCount<1||slotCount>4096||accessible==null||accessible.size()>slotCount){throw new IllegalArgumentException("容器布局无效");}
        Set<Integer> allowed=new TreeSet<Integer>();
        for(Integer slot:accessible){if(slot==null||slot<0||slot>=slotCount||!allowed.add(slot)){throw new IllegalArgumentException("可访问槽越界或重复");}}
        if(!allowed.containsAll(selected)){throw new IllegalArgumentException("所选槽不属于当前可访问范围");}
        return mode==Mode.ALL||mode==Mode.SPECIFIED&&selected.isEmpty()
                ?Collections.unmodifiableList(new ArrayList<Integer>(allowed)):selected;
    }
}
