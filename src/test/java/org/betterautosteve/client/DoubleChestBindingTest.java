package org.betterautosteve.client;

import org.betterautosteve.task.TaskConfiguration.Endpoint;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.betterautosteve.plan.ExecutionPlan;

public final class DoubleChestBindingTest {
    private DoubleChestBindingTest() { }
    public static void main(String[] args) throws Exception {
        for (int axis = 1; axis <= 2; axis++) {
            Endpoint anchor = Endpoint.doubleChest("world", 0, 3, 72, 5, axis, 0);
            Endpoint lower = anchor.inventorySlot(54, 53, -1);
            Endpoint half = Endpoint.inventory("world", 0, axis == 1 ? 4 : 3, 72, axis == 2 ? 6 : 5, 27, 26, -1);
            assert lower.physicalSlotId().equals(half.physicalSlotId());
            assert anchor.includesBlock(half.x, half.y, half.z);
            assert !anchor.includesBlock(half.x, half.y + 1, half.z);
            java.util.List<Endpoint> station=java.util.Collections.singletonList(anchor);
            // 双箱是一份库存，任一半在触及范围即可，实际访问仍核验两半权限。
            double outsideX=3.5-(axis==1?4:0),outsideZ=5.5-(axis==2?4:0);
            assert CommonWorkspace.withinReach(station,0,outsideX,72.5,outsideZ);
            int farX=3+(axis==1?6:0),farZ=5+(axis==2?6:0);
            assert CommonWorkspace.withinReach(station,0,farX+.5,71,farZ+.5);
            assert !CommonWorkspace.withinReach(Collections.singletonList(Endpoint.inventory("world",0,3,72,5,27,0,-1)),
                    0,farX+.5,71,farZ+.5);
            assert CommonWorkspace.candidates(station,0,farX+.5,71,farZ+.5).stream()
                    .anyMatch(p->p[0]==farX&&p[1]==71&&p[2]==farZ);
            assert CommonWorkspace.withinReach(station,0,3.5,72.5,5.5);
            assert lower.toData().equals(Endpoint.fromData(lower.toData()).toData());
            assert !half.toData().containsKey("doubleChestAxis");
            assert Endpoint.fromData(half.toData()).doubleChestAxis == 0;
            Map<String,Object> invalid = new LinkedHashMap<String,Object>(lower.toData());
            invalid.put("inventorySlots", 27);
            try { Endpoint.fromData(invalid); throw new AssertionError("伪造物理槽范围"); }
            catch (IllegalArgumentException expected) { }
            checkConfiguration(anchor,half);
        }
    }
    private static void checkConfiguration(Endpoint anchor,Endpoint last) throws Exception {
        String player="00000000-0000-0000-0000-000000000001";
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"a","output",1,1,Collections.singletonMap("input",1L),
                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList(),true);
        ExecutionPlan plan=ExecutionPlan.compile("snapshot",Collections.singletonList(node),Collections.singletonList(0));
        StationBindings old=StationBindings.empty(plan,"world","episode",player,0).putStorageContainer(last.inventorySlot(27,0,-1),27);
        Path dir=Files.createTempDirectory(Paths.get("build"),"double-chest-roundtrip");
        StationBindings legacy=StationBindings.read(StationBindings.write(dir,old),plan,"world","episode",player,0,Collections.emptyList());
        assert legacy.storageContainers.size()==1&&legacy.storageContainers.get(0).doubleChestAxis==0;
        List<Integer> slots=new ArrayList<>();
        List<Endpoint> endpoints=new ArrayList<>();
        for(int i=0;i<54;i++){slots.add(i);endpoints.add(anchor.inventorySlot(54,i,-1));}
        for(Endpoint clicked:new Endpoint[]{anchor,last}){
            ConfigurationRead.Request request=ConfigurationRead.Request.serialInventoryLayout("token","world","episode",player,"snapshot",0,clicked.x,clicked.y,clicked.z,legacy.revision,1);
            ConfigurationRead.Result layout=ConfigurationRead.Result.structure(request,endpoints,slots,Collections.singletonMap(-1,slots));
            assert SerialRouteGraph.itemSlot(layout,53,-1).physicalSlotId().equals(last.physicalSlotId());
        }
        StationBindings pair=legacy.putStorageContainer(anchor,54).withAutomaticAccess(-1,org.betterautosteve.task.TaskConfiguration.Role.SOURCE,anchor,Collections.singletonMap(-1,slots));
        StationBindings stored=StationBindings.read(StationBindings.write(dir,pair),plan,"world","episode",player,0,Collections.emptyList());
        assert stored.storageContainers.size()==1;
        assert stored.storageContainers.get(0).toData().equals(anchor.toData());
        assert stored.storageAccessibleSlots.get(anchor.physicalInventoryId()).size()==54;
    }
}
