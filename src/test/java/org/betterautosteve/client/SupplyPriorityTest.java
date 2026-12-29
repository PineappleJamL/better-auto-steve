package org.betterautosteve.client;

import org.betterautosteve.task.SupplyLink;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 只在当前槽和玩家授权的任务间选择，不借用别的树、材料或预览。 */
public final class SupplyPriorityTest {
    private SupplyPriorityTest(){}
    private static SupplyLink link(int id,String material,String output){
        return new SupplyLink(false,material,output,"nei-group:00000000-0000-0000-0000-00000000000"+id,"recipe"+id);
    }
    public static void main(String[] args){
        SupplyLink first=link(1,"diamond","industrial"),second=link(2,"diamond","diamond");
        SupplyLink copper=link(3,"copper","copper"),other=link(4,"diamond","diamond");
        List<SupplyLink> links=Arrays.asList(first,copper,second);
        Set<SupplyLink> found=new HashSet<>(Arrays.asList(first,second,other,copper));
        SupplyMaterial exact=new SupplyMaterial("diamond",false,-1,2,Collections.singletonMap("diamond",2L),false);
        java.util.Map<String,Long> choices=new java.util.LinkedHashMap<>(exact.outputs);
        choices.put("industrial",3L);
        SupplyMaterial both=new SupplyMaterial("diamond",false,-1,2,choices,false);
        SupplyMaterial configured=new SupplyMaterial("diamond",false,7,2,choices,true);
        assert SupplyPriority.first(exact,links,found,Collections.emptySet())==second;
        assert SupplyPriority.first(both,links,found,Collections.emptySet())==first;
        assert SupplyPriority.first(both,links,found,Collections.singleton(first))==second;
        assert SupplyPriority.first(configured,links,found,Collections.emptySet())==null;
        found.remove(first);
        assert SupplyPriority.first(both,links,found,Collections.emptySet())==second;
        found.remove(second);
        assert SupplyPriority.first(both,links,found,Collections.emptySet())==null;
        assert SupplyPriority.linked(both,links);
        assert !SupplyPriority.linked(configured,links);
        assert !SupplyPriority.linked(exact,Collections.singletonList(first));
        SupplyMaterial metal=new SupplyMaterial("copper",false,-1,1,Collections.singletonMap("copper",1L),false);
        List<SupplyMaterial> rows=Arrays.asList(both,metal);
        List<SupplyLink> combined=Arrays.asList(first,copper);
        List<SupplyMaterial> changes=SupplyPriority.changed(rows,Collections.singletonList(first),combined);
        assert changes.equals(Collections.singletonList(metal));
        assert SupplyPriority.merge(changes,Collections.emptyList(),combined,found).equals(Collections.singletonList(copper));
        assert SupplyPriority.merge(changes,Collections.singletonList(first),combined,found).equals(combined);
        assert SupplyPriority.merge(Collections.singletonList(exact),links,Collections.singletonList(other),found)
                .equals(Arrays.asList(first,copper,other));
        assert SupplyPriority.merge(Collections.singletonList(exact),Collections.emptyList(),Arrays.asList(first,other),found)
                .equals(Collections.singletonList(other));
        try{
            SupplyPriority.merge(Collections.singletonList(exact),links,Collections.singletonList(link(5,"diamond","diamond")),found);
            throw new AssertionError("不得提交本次未发现的任务");
        }catch(IllegalArgumentException expected){ /* 拒绝伪造选择。 */ }
        assert SupplyPriority.canRetry(true,0,1,1,false);
        assert !SupplyPriority.canRetry(false,0,1,1,false);
        assert !SupplyPriority.canRetry(true,1,1,1,false);
        assert !SupplyPriority.canRetry(true,0,1,2,false);
        assert !SupplyPriority.canRetry(true,0,1,1,true);
        System.out.println("SupplyPriorityTest: 20 checks passed");
    }
}
