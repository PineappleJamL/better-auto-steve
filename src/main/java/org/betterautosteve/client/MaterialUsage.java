package org.betterautosteve.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 一棵书签树对当前材料只有一份链接设置，但可以有多处实际需求。 */
final class MaterialUsage {
    final ChainReport.Group group;
    final SupplyMaterial material;
    final List<SupplyMaterial> needs,inputs;
    final GameDisplayNames.Display product;
    final String title;
    final long missing;

    MaterialUsage(ChainReport.Group group,SupplyMaterial material,List<SupplyMaterial> needs,String title){
        this(group,material,needs,title,null);
    }
    MaterialUsage(ChainReport.Group group,SupplyMaterial material,List<SupplyMaterial> needs,String title,
            GameDisplayNames.Display product){
        this.group=group;this.material=material;this.title=title;this.product=product;
        inputs=group.byInput.getOrDefault(ChainReport.key(material),Collections.emptyList());
        this.needs=Collections.unmodifiableList(new ArrayList<>(needs));
        long total=0;
        for(SupplyMaterial need:needs){total=need.catalyst?Math.max(total,need.amount):Math.addExact(total,need.amount);}
        missing=total;
    }
    int count(){return Math.max(inputs.size(),needs.size());}
}
