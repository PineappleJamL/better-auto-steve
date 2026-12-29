package org.betterautosteve.client;

import org.betterautosteve.plan.ExecutionPlan;
import org.betterautosteve.task.WorkbenchTransaction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class WorkbenchSelectionTest {
    private static int checks;
    private WorkbenchSelectionTest() {}
    public static void main(String[] arguments) throws Exception {
        Map<String, Long> quantities = new LinkedHashMap<String, Long>();
        quantities.put("slab", 8L); quantities.put("chest", 1L);
        ExecutionPlan.Node node = new ExecutionPlan.Node(0, "recipe", "drawer", 5, 1,
                quantities, Collections.<String, Long>emptyMap(), Collections.<Integer>emptyList(), true);
        List<String> original = Arrays.asList("s", "s", "s", "s", "c", "s", "s", "s", "s");
        List<WorkbenchSelection.Material> materials = new ArrayList<WorkbenchSelection.Material>();
        materials.add(new WorkbenchSelection.Material("slab", Arrays.asList("s", "selected-slab"), "selected-slab"));
        materials.add(new WorkbenchSelection.Material("chest", Collections.singletonList("c"), "c"));
        WorkbenchSelection selection = WorkbenchSelection.select(node, original, materials);
        check(selection.grid.get(4).equals("chest") && selection.grid.get(0).equals("slab"), "选定材料保留");
        check(selection.target == 5 && selection.outputPerRun == 1 && selection.inputsPerRun.equals(quantities), "数量路线保持");
        List<String> asymmetric = Arrays.asList("c", "s", "s", "s", "s", "s", "s", "s", "s");
        check(WorkbenchSelection.select(node, asymmetric, materials).grid.get(0).equals("chest"), "首格");
        asymmetric = Arrays.asList("s", "c", "s", "s", "s", "s", "s", "s", "s");
        check(WorkbenchSelection.select(node, asymmetric, materials).grid.get(3).equals("chest"), "NEI列优先转原生行优先");
        reject(node, original.subList(0, 8), materials);
        materials.add(new WorkbenchSelection.Material("chest", Arrays.asList("s", "c"), "c"));
        reject(node, original, materials); materials.remove(2);
        materials.set(0, new WorkbenchSelection.Material("slab", Collections.singletonList("s"), "missing"));
        reject(node, original, materials);
        materials.set(0, new WorkbenchSelection.Material("slab", Arrays.asList("s", "selected-slab"), "selected-slab"));
        reject(node, Arrays.asList("c", "c", "s", "s", "s", "s", "s", "s", "s"), materials);
        try { selection.grid.set(0, "changed"); throw new AssertionError("grid mutable"); }
        catch (UnsupportedOperationException expected) { checks++; }
        positionedToolCandidates();
        sharedRepresentative();
        System.out.println("WorkbenchSelectionTest: " + checks + " checks passed");
    }
    private static void sharedRepresentative() throws Exception {
        Map<String,Long> counts=new LinkedHashMap<>();
        counts.put("A",1L);counts.put("B",1L);
        ExecutionPlan.Node node=new ExecutionPlan.Node(0,"key","out",1,1,counts,Collections.emptyMap(),Collections.emptyList(),true);
        List<WorkbenchSelection.Material> materials=Arrays.asList(
                new WorkbenchSelection.Material("A",Arrays.asList("H","A"),"A"),
                new WorkbenchSelection.Material("B",Arrays.asList("H","B"),"B"));
        List<String> declared=Arrays.asList("H","H",null,null,null,null,null,null,null);
        List<Set<String>> slots=new ArrayList<>(Collections.nCopies(9,null));
        slots.set(0,new HashSet<>(Arrays.asList("H","A")));
        slots.set(1,new HashSet<>(Arrays.asList("H","B")));
        WorkbenchSelection result=WorkbenchSelection.select(node,declared,materials,slots);
        check("A".equals(result.grid.get(0))&&"B".equals(result.grid.get(3)),"共享代表按本格已选物品唯一定位");
        slots.get(0).add("B");
        try { WorkbenchSelection.select(node,declared,materials,slots); throw new AssertionError("格内多解"); }
        catch (ReflectiveOperationException expected) { check(expected.getMessage().contains("多个材料"),"格内歧义拒绝"); }
    }
    private static void positionedToolCandidates() throws Exception {
        String registry = "gregtech:gt.metatool.01";
        String prefix = registry.length()+":"+registry+":";
        String expectedTool=prefix+"12:compound{wear=i0;}";
        String excludedTool=prefix+"22:compound{wear=i0;}";
        String wornExpected=prefix+"12:compound{wear=i3;}";
        String wornExcluded=prefix+"22:compound{wear=i3;}";
        ExecutionPlan.Node node=new ExecutionPlan.Node(4,"tool-recipe","output",1,1,
                Collections.singletonMap(expectedTool,1L),Collections.emptyMap(),Collections.emptyList(),true);
        List<String> candidates=Arrays.asList(expectedTool,excludedTool);
        WorkbenchSelection.Material tool=new WorkbenchSelection.Material(expectedTool,candidates,expectedTool,new HashSet<String>(candidates),true);
        List<Set<String>> originalSlots=new ArrayList<Set<String>>(Collections.nCopies(9,null));
        originalSlots.set(0,Collections.singleton(expectedTool));
        WorkbenchSelection workbench=WorkbenchSelection.select(node,Arrays.asList("hidden",null,null,null,null,null,null,null,null),
                Collections.singletonList(tool),originalSlots);
        check(WorkbenchTransaction.matchesIngredient(workbench.candidates.get(0),wornExpected),"保留正规该格同工具耐久匹配");
        check(!WorkbenchTransaction.matchesIngredient(workbench.candidates.get(0),wornExcluded),"不得通过耐久键重新放行不属于该格的工具");
        String disposable="17:ggfab:gt.ggfab.d1:7:null";
        ExecutionPlan.Node mixed=new ExecutionPlan.Node(4,"mixed","output",1,1,
                Collections.singletonMap(disposable,1L),Collections.emptyMap(),Collections.emptyList(),true);
        List<String> declared=new ArrayList<>(Collections.nCopies(9,null));
        declared.set(0,disposable);
        originalSlots.set(0,new HashSet<>(Arrays.asList(disposable,expectedTool)));
        WorkbenchSelection.Material representative=new WorkbenchSelection.Material(disposable,
                Collections.singletonList(disposable),disposable);
        WorkbenchSelection mixedSelection=WorkbenchSelection.select(mixed,declared,
                Collections.singletonList(representative),originalSlots);
        check(mixedSelection.reuses(0,wornExpected)&&!mixedSelection.reuses(0,disposable),
                "即使书签仅保存一次性工具，原生同格的耐久工具也可复用");
        WorkbenchSelection.Material fixedReturn=new WorkbenchSelection.Material(disposable,
                Collections.singletonList(disposable),disposable,Collections.singleton(disposable),false,true);
        WorkbenchSelection fixed=WorkbenchSelection.select(mixed,declared,Collections.singletonList(fixedReturn),originalSlots);
        check(!WorkbenchTransaction.matchesIngredient(fixed.candidates.get(0),wornExpected),"固定返还格保持原材料");
        WorkbenchSelection.Material durableOnly=new WorkbenchSelection.Material(expectedTool,
                Collections.singletonList(expectedTool),expectedTool,Collections.singleton(expectedTool),true);
        declared.set(0,expectedTool);
        WorkbenchSelection reverse=WorkbenchSelection.select(node,declared,Collections.singletonList(durableOnly),originalSlots);
        check(WorkbenchTransaction.matchesIngredient(reverse.candidates.get(0),disposable)&&!reverse.reuses(0,disposable),
                "书签仅保留耐久锯时，原生同格的一次性候选仍可消耗");
    }
    private static void reject(ExecutionPlan.Node node, List<String> original, List<WorkbenchSelection.Material> materials) throws Exception {
        try { WorkbenchSelection.select(node, original, materials); throw new AssertionError("应拒绝未证明布局"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean value, String reason) { if (!value) { throw new AssertionError(reason); } checks++; }
}
