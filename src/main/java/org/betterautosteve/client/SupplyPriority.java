package org.betterautosteve.client;

import org.betterautosteve.task.SupplyLink;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 优先级来自玩家保存的顺序。发现同产物的新树不构成运行授权。 */
final class SupplyPriority {
    private SupplyPriority(){}

    private static boolean matches(SupplyMaterial row,SupplyLink link){
        return !row.configured&&row.fluid==link.fluid&&row.identity.equals(link.material)&&row.outputs.containsKey(link.output);
    }

    static boolean linked(SupplyMaterial row,List<SupplyLink> selected){
        for(SupplyLink link:selected){if(matches(row,link)){return true;}}
        return false;
    }

    static SupplyLink first(SupplyMaterial row,List<SupplyLink> selected,Set<SupplyLink> valid,Set<SupplyLink> tried){
        for(SupplyLink link:selected){
            if(matches(row,link)&&valid.contains(link)&&!tried.contains(link)){return link;}
        }
        return null;
    }

    static String key(boolean fluid,String material){return (fluid?"f:":"i:")+material;}

    static Map<String,List<SupplyLink>> byMaterial(List<SupplyLink> links){
        Map<String,List<SupplyLink>> rows=new HashMap<>();
        for(SupplyLink link:links){
            rows.computeIfAbsent(key(link.fluid,link.material),ignored->new ArrayList<>()).add(link);
        }
        return rows;
    }

    static List<SupplyMaterial> changed(List<SupplyMaterial> rows,List<SupplyLink> before,List<SupplyLink> after){
        Map<String,List<SupplyLink>> from=byMaterial(before),to=byMaterial(after);
        List<SupplyMaterial> changed=new ArrayList<>();
        for(SupplyMaterial row:rows){
            String key=key(row.fluid,row.identity);
            if(!row.configured&&!Objects.equals(from.get(key),to.get(key))){changed.add(row);}
        }
        return changed;
    }

    /** 只修改本次缺料清单中的材料。保存其它材料时不能顺便持久化上次的临时选择。 */
    static List<SupplyLink> merge(List<SupplyMaterial> rows,List<SupplyLink> original,List<SupplyLink> selected,
            Set<SupplyLink> available){
        Map<String,SupplyMaterial> items=new HashMap<>(),fluids=new HashMap<>();
        for(SupplyMaterial row:rows){if(!row.configured){(row.fluid?fluids:items).put(row.identity,row);}}
        List<SupplyLink> result=new ArrayList<>();
        Set<SupplyLink> prior=new HashSet<>(original);
        for(SupplyLink link:original){
            SupplyMaterial row=(link.fluid?fluids:items).get(link.material);
            if(row==null||!matches(row,link)){result.add(link);}
        }
        for(SupplyLink link:selected){
            SupplyMaterial row=(link.fluid?fluids:items).get(link.material);
            if(row==null||!matches(row,link)){continue;}
            if(!prior.contains(link)&&!available.contains(link)){throw new IllegalArgumentException("所选链接不属于当前可用任务");}
            result.add(link);
        }
        return result;
    }

    static boolean canRetry(boolean preflight,long rounds,long before,long now,boolean started){
        return preflight&&rounds==0&&before==now&&!started;
    }
}
