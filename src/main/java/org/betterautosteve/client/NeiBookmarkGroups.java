package org.betterautosteve.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 保存原生书签组的身份，不依赖可重用的页索引或组编号。由客户端线程调用。 */
final class NeiBookmarkGroups {
    // 只有旧 NEI.dat 的单个 NBT 字符串受 writeUTF 限制，存档内 JSON 没有该限制。
    private static final int NBT_UTF_BYTES = 65535;
    private static final String INDEX_KEY = "gtnhwalkingBookmarkGroups";
    private static final Gson JSON = new Gson();
    private final Map<Object, Entry> groups = new IdentityHashMap<>();
    private final Map<String, Entry> ungrouped = new LinkedHashMap<>();
    private final Map<Object, Group> original = new IdentityHashMap<>();
    private final Set<String> ambiguousShapes = new HashSet<>();
    private Object namespaces;
    private Object nativeConfig;
    private String book;
    private String savedIndex = "";
    private boolean preserveIndex;
    private boolean ambiguityChanged;
    private List<Group> liveGroups = Collections.emptyList();
    private final Map<String, String> encodedRows = new java.util.TreeMap<>();
    private String indexPrefix;
    private String indexSuffix;

    private SaveBookmarkIndex local;
    private java.util.concurrent.Executor files;

    void bind(SaveBookmarkIndex index,java.util.concurrent.Executor queue){
        if(local==index){return;}
        local=index;files=queue;namespaces=null;nativeConfig=null;book=null;
        groups.clear();ungrouped.clear();original.clear();liveGroups=Collections.emptyList();
        resetEncoding();
    }

    private void resetEncoding() {
        encodedRows.clear();
        indexPrefix = null;
        indexSuffix = null;
    }

    void refresh(Object pages, Object config, File file, List<Group> live) throws ReflectiveOperationException {
        if(local!=null){local.check();}
        String path = file.getAbsolutePath();
        if (namespaces != pages || nativeConfig != config || !path.equals(book)) {
            resetEncoding();
            String index=local!=null?local.initial(config,INDEX_KEY,files):
                    (String) ConfigurationClient.NativeUi.method(config.getClass(), new Class<?>[]{String.class},
                            "getString", "func_74779_i").invoke(config, INDEX_KEY);
            namespaces = pages;
            nativeConfig = config;
            book = path;
            groups.clear();
            ungrouped.clear();
            liveGroups = Collections.emptyList();
            original.clear();
            ambiguousShapes.clear();
            ambiguityChanged = false;
            savedIndex = index;
            preserveIndex = !restore(live, savedIndex);
            if (!preserveIndex) {
                for (Group group : live) { original.put(group.nativeGroup, group); }
            }
        } else if (indexPrefix != null && liveGroups.equals(live)) {
            // 仅复用原生行、可变栈与位置都已由调用方核对过的同一批 Group 对象。
            return;
        }

        Map<Object, Group> current = new IdentityHashMap<>();
        Set<String> seenShapes = new HashSet<>();
        for (Group group : live) {
            if (current.put(group.nativeGroup, group) != null) {
                throw new ReflectiveOperationException("NEI 书签组出现在多个位置");
            }
            if (!seenShapes.add(group.shape) && ambiguousShapes.add(group.shape)) { ambiguityChanged = true; }
        }
        followRegrouping(current, live);
        groups.entrySet().removeIf(entry -> !entry.getValue().continues(current.get(entry.getKey())));
        original.entrySet().removeIf(entry -> !entry.getValue().continues(current.get(entry.getKey())));
        for (Group group : live) {
            Entry entry = groups.get(group.nativeGroup);
            if (entry != null) { entry.update(group); }
        }
        liveGroups = new ArrayList<>(live);
        resetEncoding();
        try {
            saveIndex(null);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            resetEncoding();
            throw failure;
        }
    }

    /** NEI 框选重组会保留书签条目对象，却重新分配组对象和编号。 */
    private void followRegrouping(Map<Object, Group> current, List<Group> live) {
        if (groups.isEmpty() && ungrouped.isEmpty()) { return; }
        Map<Object, Group> after = new IdentityHashMap<>();
        Map<Object, Group> before = new IdentityHashMap<>();
        Map<Object, Group> previousGroups = new IdentityHashMap<>();
        for (Group group : liveGroups) {
            previousGroups.put(group.nativeGroup, group);
            for (Object result : group.results) { before.put(result, group); }
        }
        for (Group group : live) {
            for (Object result : group.results) {
                if (after.put(result, group) != null) { return; }
            }
        }
        List<Entry> candidates = new ArrayList<>(groups.values());
        candidates.addAll(ungrouped.values());
        Map<Object, Entry> originalOwners = new IdentityHashMap<>();
        for (Entry entry : candidates) {
            Iterable<?> results = entry.pendingGroup == null && entry.group.id != 0 ? entry.group.results : entry.anchors.keySet();
            for (Object result : results) {
                if (originalOwners.put(result, entry) != null) { return; }
            }
        }
        Map<Group, List<Entry>> destinations = new IdentityHashMap<>();
        for (Entry entry : candidates) {
            Group source = entry.group;
            if (entry.pendingGroup == null && current.containsKey(source.nativeGroup)) { continue; }
            Group target = regroupedDestination(entry.anchors, after);
            if (target == null) {
                ungrouped.remove(entry.scope);
                continue;
            }
            if (target.id == 0) {
                // 解散后先保留原结果对象，默认组不能借用原路线。
                entry.pendingGroup = target;
                entry.retainAnchors(target);
                ungrouped.put(entry.scope, entry);
                continue;
            }
            if (groups.containsKey(target.nativeGroup)) { continue; }
            Group previousTarget = previousGroups.get(target.nativeGroup);
            if (previousTarget != null && previousTarget.shape.equals(source.shape)) { continue; }
            destinations.computeIfAbsent(target, ignored -> new ArrayList<>()).add(entry);
        }
        for (Map.Entry<Group, List<Entry>> destination : destinations.entrySet()) {
            if (destination.getValue().size() != 1) { continue; }
            Group target = destination.getKey();
            Entry entry = destination.getValue().get(0);
            Group source = entry.group;
            // 新配方可来自独立书签组。已登记的其他路线仍保有自己的结果归属。
            Set<String> sourceKeys = new HashSet<>(entry.pendingGroup == null ? source.resultKeys.values() : entry.anchors.values());
            boolean foreign = target.results.stream().anyMatch(result -> {
                Entry originalOwner = originalOwners.get(result);
                if (originalOwner != null) { return originalOwner != entry; }
                Group previous = before.get(result);
                return sourceKeys.contains(target.resultKey(result))
                        || previous != null && previous != entry.pendingGroup && previous.shape.equals(source.shape);
            });
            if (foreign) { continue; }
            groups.remove(source.nativeGroup, entry);
            ungrouped.remove(entry.scope);
            entry.pendingGroup = null;
            entry.update(target);
            groups.put(target.nativeGroup, entry);
        }
    }

    private static Group regroupedDestination(Map<Object, String> anchors, Map<Object, Group> after) {
        Group target = null;
        int retained = 0;
        for (Object result : anchors.keySet()) {
            Group candidate = after.get(result);
            if (candidate == null) { continue; }
            if (target != null && target != candidate) { return null; }
            target = candidate;
            retained++;
        }
        // 允许重组同时删除少量配方，要求大部分原结果实际进入唯一的新组。
        return retained > anchors.size() / 2 ? target : null;
    }

    void checkStorage() throws ReflectiveOperationException {
        if(local!=null){local.check();}
    }

    boolean sameBook(Object pages, Object config, File file) {
        return namespaces == pages && nativeConfig == config && file.getAbsolutePath().equals(book);
    }

    String scope(Object nativeGroup) {
        Entry entry = groups.get(nativeGroup);
        return entry == null ? null : entry.scope;
    }

    /** 仅传递客户端刚核对过的组身份。已删除、待重新分组的书签不能授权取回旧件。 */
    Set<String> activeScopes() {
        Set<String> scopes = new HashSet<>();
        for (Entry entry : groups.values()) { scopes.add(entry.scope); }
        return Collections.unmodifiableSet(scopes);
    }

    String supplyScope(Object pages, File file, Object nativeGroup, List<?> results) {
        if (namespaces != pages || !file.getAbsolutePath().equals(book)) { return null; }
        Entry entry = groups.get(nativeGroup);
        if (entry == null || results.stream().noneMatch(entry.anchors::containsKey)) { return null; }
        return entry.scope;
    }

    boolean legacyEligible(Group group) {
        Group initial = original.get(group.nativeGroup);
        return initial != null && initial.shape.equals(group.shape) && !ambiguousShapes.contains(group.shape);
    }

    String enroll(Group group) throws ReflectiveOperationException {
        Entry current = groups.get(group.nativeGroup);
        if (current != null) { return current.scope; }
        if (group.id == 0 && ungrouped.values().stream().anyMatch(entry ->
                group.results.stream().anyMatch(entry.anchors::containsKey))) {
            throw new ReflectiveOperationException("默认组包含待重新分组的已配置条目");
        }
        Entry entry = new Entry("nei-group:" + UUID.randomUUID(), group);
        groups.put(group.nativeGroup, entry);
        try {
            saveIndex(entry);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            groups.remove(group.nativeGroup);
            encodedRows.remove(entry.scope);
            throw failure;
        }
        return entry.scope;
    }

    private boolean restore(List<Group> live, String index) {
        if (index.isEmpty()) { return true; }
        if (local == null && index.length() > NBT_UTF_BYTES) { return false; }
        try {
            JsonObject root = JsonParser.parseString(index).getAsJsonObject();
            // 存档本地索引可随完整副本迁移。逐组锚点仍必须唯一，不能重认已删除的组。
            if (local==null && !book.equals(root.get("book").getAsString())) { return false; }
            if (root.has("ambiguousShapes")) {
                for (JsonElement value : root.getAsJsonArray("ambiguousShapes")) { ambiguousShapes.add(value.getAsString()); }
            }
            JsonArray entries = root.getAsJsonArray("groups");
            // 存档内索引只负责已登记组。副本或切档后，NEI 允许新增无关组，不能因此让旧链接失联。
            // 旧全局索引仍须整本快照一致，避免把别的世界的同位置组误认成当前组。
            if (local==null && !bookDigest(live).equals(root.get("snapshot").getAsString())) { return false; }
            Map<String, Integer> occurrences = new LinkedHashMap<>();
            Map<String, Group> positions = new LinkedHashMap<>();
            Map<String, Integer> resultOccurrences = new LinkedHashMap<>();
            for (Group group : live) {
                if (positions.put(position(group), group) != null) { return false; }
                group.resultKeys.values().forEach(key -> resultOccurrences.merge(key, 1, Integer::sum));
            }
            Set<String> activePositions = new HashSet<>();
            for (JsonElement element : entries) {
                JsonObject row = element.getAsJsonObject();
                String scope = row.get("scope").getAsString();
                occurrences.merge(scope, 1, Integer::sum);
                if (!row.has("ungrouped") && !activePositions.add(position(row))) { return false; }
            }
            Map<Object, Entry> pendingOwners = new IdentityHashMap<>();
            for (JsonElement element : entries) {
                JsonObject row = element.getAsJsonObject();
                String scope = row.get("scope").getAsString();
                Group group = positions.get(position(row));
                if (group == null || occurrences.get(scope) != 1 || !validScope(scope)
                        || !group.digest.equals(row.get("digest").getAsString())) { continue; }
                boolean pending = row.has("ungrouped");
                if (pending && (group.id != 0 || !row.has("results"))) { continue; }
                Entry entry = restoreEntry(scope, group, row, pending);
                if (entry == null) { continue; }
                if (pending) {
                    if (entry.anchors.values().stream().anyMatch(key -> resultOccurrences.get(key) != 1)) { continue; }
                    for (Object result : entry.anchors.keySet()) {
                        if (pendingOwners.put(result, entry) != null) { throw new IllegalArgumentException("书签结果归属重复"); }
                    }
                    ungrouped.put(scope, entry);
                } else {
                    groups.put(group.nativeGroup, entry);
                }
            }
            for (Entry entry : groups.values()) {
                if (entry.anchors.keySet().stream().anyMatch(pendingOwners::containsKey)) {
                    throw new IllegalArgumentException("书签结果归属重复");
                }
            }
            return groups.size() + ungrouped.size() == entries.size();
        } catch (RuntimeException invalid) {
            groups.clear();
            ungrouped.clear();
            return false;
        }
    }

    private static Entry restoreEntry(String scope, Group group, JsonObject row, boolean pending) {
        Entry entry = new Entry(scope, group);
        if (row.has("results")) {
            Set<String> keys = new HashSet<>();
            for (JsonElement value : row.getAsJsonArray("results")) {
                if (!keys.add(value.getAsString())) { return null; }
            }
            entry.anchors.entrySet().removeIf(result -> !keys.contains(result.getValue()));
            if (entry.anchors.isEmpty() || entry.anchors.size() != keys.size()) { return null; }
        }
        if (pending) { entry.pendingGroup = group; }
        return entry;
    }

    private static String position(Group group) { return group.page + "/" + group.id; }

    private static String position(JsonObject row) {
        return row.get("page").getAsInt() + "/" + row.get("group").getAsInt();
    }

    private static String bookDigest(List<Group> live) {
        List<String> rows = new ArrayList<>();
        for (Group group : live) { rows.add(group.page + "/" + group.id + "/" + group.digest); }
        return digest(rows);
    }

    private static String encodeRow(Entry entry) {
        JsonObject row = new JsonObject();
        Group located = entry.pendingGroup != null ? entry.pendingGroup : entry.group;
        row.addProperty("page", located.page);
        row.addProperty("group", located.id);
        row.addProperty("scope", entry.scope);
        row.addProperty("digest", located.digest);
        if (entry.pendingGroup != null || entry.anchors.size() != located.results.size()) {
            List<String> keys = new ArrayList<>(entry.anchors.values());
            Collections.sort(keys);
            row.add("results", JSON.toJsonTree(keys));
            if (entry.pendingGroup != null) { row.addProperty("ungrouped", true); }
        }
        return JSON.toJson(row);
    }

    private void saveIndex(Entry added) throws ReflectiveOperationException {
        if (groups.isEmpty() && ungrouped.isEmpty() && !ambiguityChanged && (preserveIndex || savedIndex.isEmpty())) { return; }
        // 连续登记只编码新增行，保留旧格式按 scope 排序；原生组变化后重建全部归属。
        if (indexPrefix == null) {
            for (Entry entry : groups.values()) { encodedRows.put(entry.scope, encodeRow(entry)); }
            for (Entry entry : ungrouped.values()) { encodedRows.put(entry.scope, encodeRow(entry)); }
            indexPrefix = "{\"book\":" + JSON.toJson(book) + ",\"snapshot\":" + JSON.toJson(bookDigest(liveGroups)) + ",\"groups\":[";
            indexSuffix = "]}";
            if (!ambiguousShapes.isEmpty()) {
                List<String> sorted = new ArrayList<>(ambiguousShapes);
                Collections.sort(sorted);
                indexSuffix = "],\"ambiguousShapes\":" + JSON.toJson(sorted) + "}";
            }
        } else if (added != null) {
            encodedRows.put(added.scope, encodeRow(added));
        }
        String value = indexPrefix + String.join(",", encodedRows.values()) + indexSuffix;
        if (local == null && modifiedUtfLength(value) > NBT_UTF_BYTES) { throw new ReflectiveOperationException("NEI 书签身份记录过大"); }
        if (value.equals(savedIndex)) { return; }
        if(local!=null){
            if(preserveIndex){local.preserve(savedIndex,files);}
            local.save(value,files);
        }else{
            java.lang.reflect.Method setString = ConfigurationClient.NativeUi.method(nativeConfig.getClass(),
                    new Class<?>[]{String.class, String.class}, "setString", "func_74778_a");
            if (preserveIndex) {
                setString.invoke(nativeConfig, INDEX_KEY + "Previous", savedIndex);
            }
            setString.invoke(nativeConfig, INDEX_KEY, value);
        }
        preserveIndex = false;
        ambiguityChanged = false;
        savedIndex = value;
    }

    private static int modifiedUtfLength(String value) {
        int bytes = 0;
        for (int i = 0; i < value.length() && bytes <= NBT_UTF_BYTES; i++) {
            char character = value.charAt(i);
            bytes += character >= 1 && character <= 127 ? 1 : character <= 2047 ? 2 : 3;
        }
        return bytes;
    }

    private static boolean validScope(String value) {
        return value != null && value.matches("nei-group:[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    }

    static String digest(List<String> bookmarkRows) {
        List<String> sorted = new ArrayList<>(bookmarkRows);
        Collections.sort(sorted);
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(JSON.toJson(sorted).getBytes(StandardCharsets.UTF_8));
            return java.util.Base64.getEncoder().encodeToString(bytes);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    static final class Group {
        final Object nativeGroup;
        final int page, id;
        final String digest, shape;
        final List<?> results;
        final Map<Object, String> resultKeys = new IdentityHashMap<>();

        Group(Object nativeGroup, int page, int id, String digest, String shape, List<?> results) {
            this(nativeGroup, page, id, digest, shape, results, Collections.nCopies(results.size(), shape));
        }

        Group(Object nativeGroup, int page, int id, String digest, String shape, List<?> results, List<String> resultKeys) {
            this.nativeGroup = nativeGroup;
            this.page = page;
            this.id = id;
            this.digest = digest;
            this.shape = shape;
            this.results = results;
            for (int index = 0; index < results.size(); index++) {
                this.resultKeys.put(results.get(index), resultKeys.get(index));
            }
        }

        String resultKey(Object result) {
            return resultKeys.get(result);
        }

        boolean continues(Group group) {
            return group != null && (results.isEmpty() ? group.results.isEmpty() : hasResultIn(group.results));
        }

        boolean hasResultIn(List<?> currentResults) {
            return currentResults.stream().anyMatch(resultKeys::containsKey);
        }
    }

    private static final class Entry {
        final String scope;
        Group group;
        Group pendingGroup;
        final Map<Object, String> anchors = new IdentityHashMap<>();

        Entry(String scope, Group group) {
            this.scope = scope;
            this.group = group;
            anchors.putAll(group.resultKeys);
        }

        boolean continues(Group group) {
            // 分组会留下未登记的新条目。继续沿用身份时始终检查原有结果。
            return group != null && (anchors.isEmpty() ? group.results.isEmpty() : group.results.stream().anyMatch(anchors::containsKey));
        }

        void update(Group group) {
            this.group = group;
            retainAnchors(group);
        }

        void retainAnchors(Group current) {
            anchors.keySet().removeIf(anchor -> !current.resultKeys.containsKey(anchor));
        }
    }
}
