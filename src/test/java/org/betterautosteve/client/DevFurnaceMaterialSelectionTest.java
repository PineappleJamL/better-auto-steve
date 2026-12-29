package org.betterautosteve.client;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** 固定设施备料只能承接当前原生、精确单份树。 */
public final class DevFurnaceMaterialSelectionTest {
    private static int checks;
    private DevFurnaceMaterialSelectionTest() {}
    public static void main(String[] args) throws Exception {
        Fake fake = new Fake();
        DevFurnaceMaterialSelection selected = DevFurnaceMaterialSelection.capture(fake);
        check(selected.preview == fake.preview, "保留原生不可变预览，不重建Plan或Recipe");
        for (String key : new String[]{"kind", "adapted", "executable", "roots", "steps"}) {
            fake = new Fake(); fake.preview.remove(key); reject(fake);
        }
        for (String key : new String[]{"node", "output", "target", "outputPerRun", "runs", "surplus", "dependencies", "inputsPerRun", "returnsPerRun"}) {
            fake = new Fake(); fake.row.remove(key); reject(fake);
        }
        fake = new Fake(); fake.preview.put("executable", true); reject(fake);
        fake = new Fake(); fake.row.put("target", 2L); reject(fake);
        fake = new Fake(); fake.row.put("target", 1.0); reject(fake);
        fake = new Fake(); fake.row.put("inputsPerRun", Collections.singletonMap("14:minecraft:beef:0:null", 2L)); reject(fake);
        fake = new Fake(); fake.row.put("inputsPerRun", Collections.singletonMap("14:minecraft:coal:0:null", 1L)); reject(fake);
        fake = new Fake(); fake.row.put("returnsPerRun", Collections.singletonMap("bucket", 1L)); reject(fake);
        fake = new Fake(); fake.row.put("dependencies", Collections.singletonList(2)); reject(fake);
        fake = new Fake(); fake.changed = true; reject(fake);
        fake = new Fake(); fake.screen = null; reject(fake);
        for (String field : new String[]{"world", "player", "server", "epoch"}) {
            fake = new Fake(); fake.late = field; reject(fake);
        }
        System.out.println("DevFurnaceMaterialSelectionTest: " + checks + " checks passed");
    }
    private static void reject(Fake fake) throws Exception {
        try { DevFurnaceMaterialSelection.capture(fake); throw new AssertionError("无效原生树应拒绝"); }
        catch (ReflectiveOperationException expected) { checks++; }
    }
    private static void check(boolean valid, String reason) { if (!valid) { throw new AssertionError(reason); } checks++; }
    private static final class Fake implements DevFurnaceMaterialSelection.Access {
        Object screen = new Object(); boolean changed; int reads;
        Object world = new Object(), player = new Object(), server = new Object(); long epoch; String late;
        final Map<String, Object> preview = new LinkedHashMap<String, Object>();
        final Map<String, Object> row = new LinkedHashMap<String, Object>();
        Fake() {
            preview.put("kind", "selected-furnace-tree-quantity-preview"); preview.put("adapted", true); preview.put("executable", false);
            preview.put("roots", Collections.singletonList(0)); preview.put("steps", Collections.singletonList(row));
            row.put("node", 0); row.put("output", "21:minecraft:cooked_beef:0:null");
            row.put("target", 1L); row.put("outputPerRun", 1L); row.put("runs", 1L); row.put("surplus", 0L);
            row.put("dependencies", Collections.emptyList()); row.put("inputsPerRun", Collections.singletonMap("14:minecraft:beef:0:null", 1L));
            row.put("returnsPerRun", Collections.emptyMap());
        }
        @Override public Object currentScreen() { return changed && ++reads > 1 ? new Object() : screen; }
        @Override public Object world() { return world; }
        @Override public Object player() { return player; }
        @Override public Object server() { return server; }
        @Override public long epoch() { return epoch; }
        @Override public Map<String, Object> capture(Object ignored) {
            if ("world".equals(late)) { world = new Object(); }
            if ("player".equals(late)) { player = new Object(); }
            if ("server".equals(late)) { server = new Object(); }
            if ("epoch".equals(late)) { epoch++; }
            return preview;
        }
    }
}
