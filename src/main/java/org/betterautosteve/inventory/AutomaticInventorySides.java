package org.betterautosteve.inventory;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.HashSet;

/** 只按正规接口的已读槽表选择面；槽表不等于实际物品的插取权限。 */
public final class AutomaticInventorySides {
    private AutomaticInventorySides() { }
    public static int choose(Map<Integer,List<Integer>> sides,Collection<Integer> required,int preferred) {
        if(sides==null||sides.isEmpty()||sides.size()>7||required==null){throw new IllegalArgumentException("缺少正规库存访问面");}
        for(Map.Entry<Integer,List<Integer>> entry:sides.entrySet()){
            if(entry.getKey()==null||entry.getKey()< -1||entry.getKey()>5||entry.getValue()==null||entry.getValue().size()>4096
                    ||new HashSet<Integer>(entry.getValue()).size()!=entry.getValue().size()) {throw new IllegalArgumentException("访问面槽表无效");}
            for(Integer slot:entry.getValue()){if(slot==null||slot<0||slot>=4096){throw new IllegalArgumentException("访问面槽位越界");}}
        }
        List<Integer> saved=sides.get(preferred);
        if(saved!=null&&!saved.isEmpty()&&saved.containsAll(required)){return preferred;}
        int best=-2,size=-1;
        for(Map.Entry<Integer,List<Integer>> entry:sides.entrySet()){
            List<Integer> slots=entry.getValue();if(slots.isEmpty()||!slots.containsAll(required)){continue;}
            if(slots.size()>size||slots.size()==size&&entry.getKey()<best){best=entry.getKey();size=slots.size();}
        }
        if(best== -2){throw new IllegalArgumentException(required.isEmpty()?"此对象没有可访问物品槽":"没有一个正规访问面覆盖全部已选槽位");}
        return best;
    }
    public static int choose(Map<Integer,List<Integer>> sides){return choose(sides,Collections.<Integer>emptyList(),-2);}
}
