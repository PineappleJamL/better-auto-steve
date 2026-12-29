package org.betterautosteve.dev;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ArrayBlockingQueue;

/** 仅供隔离验收实例使用；所有文件操作在专用线程执行，不接触游戏对象。 */
public final class DevFileBridge implements AutoCloseable {
    private static final int REQUEST_BYTES = 16 * 1024;
    private static final int RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final Set<String> ACTIONS = new HashSet<String>(Arrays.asList(
        "status", "list_groups", "open_tree", "capture_tree", "open_world", "close_screen", "peaceful", "hud_scale_small", "hud_scale_normal", "hud_scale_large", "nei_search", "nei_open_furnace_recipe", "aim_furnace_chain_chest", "aim_furnace_chain_furnace", "aim_gt_steam_chest", "aim_gt_steam_furnace", "rotate_configuration_camera",
        "scan_inventory", "preview_plan", "preview_furnace_plan", "save_furnace_recipe_tree", "save_furnace_chain_recipe_1", "save_furnace_chain_recipe_2", "merge_furnace_chain_groups", "aim_furnace_configuration_chest", "aim_furnace_configuration_furnace", "scan_open_container", "prepare_chest_fixture", "open_chest_fixture", "transfer_chest_fixture_roundtrip",
        "runtime_start", "runtime_transfer", "runtime_craft", "runtime_finish", "runtime_auto_complete", "runtime_auto_workbench", "runtime_pause", "runtime_resume", "runtime_restore", "runtime_status", "prepare_runtime_material_fixture",
        "create_workbench_world", "create_furnace_world", "create_gt_steam_world", "prepare_gt_steam_fixture", "create_generic_storage_world", "prepare_generic_storage_fixture", "save_generic_storage_recipe_tree", "save_gt_steam_recipe_tree", "aim_generic_storage_source", "aim_generic_storage_deposit", "aim_generic_storage_furnace", "prepare_furnace_chain_fixture", "prepare_furnace_material_fixture", "observe_furnace_material_fixture", "prepare_empty_furnace_fixture", "observe_empty_furnace_fixture", "prepare_workbench_fixture", "prepare_separated_workbench_fixture", "prepare_walking_fixture", "prepare_takeover_walking_fixture", "prepare_serial_workbench_fixture", "save_current_recipe_tree", "nei_open_gt_recipe", "save_fluid_recipe_tree", "select_fluid_tree_flour", "prepare_fluid_logistics_fixture", "aim_fluid_logistics_source", "aim_fluid_logistics_deposit", "aim_fluid_logistics_station", "aim_fluid_logistics_tank"));
    private static final Gson JSON = new GsonBuilder().serializeNulls().create();
    private final Path directory;
    private final AtomicReference<Request> active = new AtomicReference<Request>();
    private final AtomicReference<Request> pending = new AtomicReference<Request>();
    private final ArrayBlockingQueue<Map<String, Object>> completed = new ArrayBlockingQueue<Map<String, Object>>(1);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Thread transport;

    public DevFileBridge(Path directory) throws IOException {
        if (directory == null) { throw new IllegalArgumentException("directory"); }
        this.directory = directory.toAbsolutePath().normalize();
        transport = new Thread(new Runnable() {
            @Override public void run() { transportLoop(); }
        }, "betterautosteve-dev-file-bridge");
        transport.setDaemon(true);
        transport.start();
    }

    /** 单槽转交给客户端；不会访问文件，也不会等待工作线程。 */
    public Request poll() { return closed.get() ? null : pending.getAndSet(null); }

    /** 调用方仅转交纯数据Map，提交后不再修改；校验与序列化留在后台。 */
    public void complete(Request request, Map<String, Object> result) {
        if (!owns(request)) { return; }
        Map<String, Object> response = envelope(request.id, true);
        response.put("result", result);
        finish(request, response);
    }

    public void fail(Request request, String code, String message) {
        if (!owns(request)) { return; }
        finish(request, failure(request.id, code, message));
    }

    private boolean owns(Request request) {
        return request != null && !closed.get() && active.get() == request && !request.finished.get();
    }

    private void finish(Request request, Map<String, Object> response) {
        if (owns(request) && request.finished.compareAndSet(false, true)) { completed.offer(response); }
    }

    private void transportLoop() {
        while (!closed.get()) {
            try {
                Files.createDirectories(directory);
                Map<String, Object> response = completed.peek();
                if (response != null) {
                    publish(response);
                    Files.deleteIfExists(directory.resolve("processing.json"));
                    completed.poll();
                    active.set(null);
                }
                if (active.get() == null && completed.isEmpty()) {
                    Path processing = directory.resolve("processing.json");
                    if (Files.isRegularFile(processing)) { recoverInterrupted(processing); }
                    else if (Files.isRegularFile(directory.resolve("request.json"))) { receive(); }
                }
            } catch (IOException | RuntimeException ignored) {
                // 文件暂时不可用时保持当前结果，下次轮询重试；不逐次刷日志。
            }
            try { Thread.sleep(100); }
            catch (InterruptedException ignored) { if (closed.get()) { return; } }
        }
    }

    private void recoverInterrupted(Path processing) throws IOException {
        String id = null;
        try {
            JsonObject document = parseDocument(readRequestBytes(processing));
            JsonElement value = document.get("id");
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                String candidate = value.getAsString();
                if (candidate.matches("[a-zA-Z0-9_-]{1,64}")) { id = candidate; }
            }
        } catch (ProtocolException | IOException | RuntimeException ignored) {
            // 重启前的请求可能只写了一部分；不尝试再次执行，也不推测请求内容。
        }
        writeResponse(failure(id, "INTERRUPTED", "请求执行期间桥接器已重启；请重扫状态后再提交"));
        Files.deleteIfExists(processing);
    }

    private void receive() throws IOException {
        Path processing = directory.resolve("processing.json");
        Path requestFile = directory.resolve("request.json");
        if (Files.isSymbolicLink(requestFile)) {
            Files.deleteIfExists(requestFile);
            completed.offer(failure(null, "INVALID_REQUEST", "不接受符号链接请求文件"));
            return;
        }
        move(requestFile, processing);
        String id = null;
        try {
            JsonObject document = parseDocument(readRequestBytes(processing));
            if (document.has("id") && document.get("id").isJsonPrimitive()
                    && document.getAsJsonPrimitive("id").isString()) { id = document.get("id").getAsString(); }
            if (id == null || !id.matches("[a-zA-Z0-9_-]{1,64}")) {
                throw new ProtocolException("INVALID_ID", "id必须为1至64位字母、数字、下划线或连字符");
            }
            for (String key : document.keySet()) {
                if (!"id".equals(key) && !"action".equals(key) && !"args".equals(key)) {
                    throw new ProtocolException("UNKNOWN_FIELD", "请求包含未知字段");
                }
            }
            JsonElement actionValue = document.get("action");
            if (actionValue == null || !actionValue.isJsonPrimitive()
                    || !actionValue.getAsJsonPrimitive().isString() || !ACTIONS.contains(actionValue.getAsString())) {
                throw new ProtocolException("UNKNOWN_ACTION", "动作不在隔离验收白名单中");
            }
            JsonElement args = document.get("args");
            if (args != null && !args.isJsonObject()) {
                throw new ProtocolException("INVALID_REQUEST", "args必须是对象");
            }
            if ("prepare_furnace_material_fixture".equals(actionValue.getAsString())
                    || "observe_furnace_material_fixture".equals(actionValue.getAsString())) {
                if (args != null && args.getAsJsonObject().size() != 0) { throw new ProtocolException("INVALID_REQUEST", "熔炉设施材料辅助不接受参数"); }
                try {
                    if ("prepare_furnace_material_fixture".equals(actionValue.getAsString())) { DevFurnaceMaterialBoundary.claim(directory.getParent()); }
                    else { DevFurnaceMaterialBoundary.validateObservation(directory.getParent()); }
                } catch (IOException rejected) {
                    String reason = String.valueOf(rejected.getMessage());
                    throw new ProtocolException("FURNACE_MATERIAL_REJECTED", reason.substring(0, Math.min(300, reason.length())));
                }
            }
            if("prepare_gt_steam_fixture".equals(actionValue.getAsString())||"create_gt_steam_world".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","GT新场景初始化不接受参数");}
                try{
                    if("prepare_gt_steam_fixture".equals(actionValue.getAsString())){DevGtSteamFixtureBoundary.claim(directory.getParent());}
                    else{DevGtSteamFixtureBoundary.claimWorldCreation(directory.getParent());}
                }catch(IOException rejected){throw new ProtocolException("GT_STEAM_FIXTURE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("prepare_generic_storage_fixture".equals(actionValue.getAsString())||"create_generic_storage_world".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","新通用仓储场景不接受参数");}
                try{
                    if("prepare_generic_storage_fixture".equals(actionValue.getAsString())){DevGenericStorageFixtureBoundary.claim(directory.getParent());}
                    else{DevGenericStorageFixtureBoundary.claimWorldCreation(directory.getParent());}
                }catch(IOException rejected){throw new ProtocolException("GENERIC_STORAGE_FIXTURE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("save_fluid_recipe_tree".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","流体树保存不接受参数");}
                try{DevFluidLogisticsFixtureBoundary.claimTreeSelection(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("FLUID_TREE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("select_fluid_tree_flour".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","固定面粉候选切换不接受参数");}
                try{DevFluidLogisticsFixtureBoundary.validateTreeChoice(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("FLUID_TREE_CHOICE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("prepare_fluid_logistics_fixture".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","流体初始设施不接受参数");}
                try{DevFluidLogisticsFixtureBoundary.claim(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("FLUID_FIXTURE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("nei_open_gt_recipe".equals(actionValue.getAsString())){
                if(args==null||!args.isJsonObject()||args.getAsJsonObject().size()!=3||!args.getAsJsonObject().has("registryName")
                        ||!args.getAsJsonObject().has("damage")||!args.getAsJsonObject().has("handlerName")){
                    throw new ProtocolException("INVALID_REQUEST","GT原生路线须精确registry/metadata/handlerName");
                }
            }
            if(actionValue.getAsString().startsWith("aim_fluid_logistics_")){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","流体固定点选不接受参数");}
                try{DevFluidLogisticsFixtureBoundary.validateAim(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("FLUID_AIM_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("prepare_furnace_chain_fixture".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","新链初始预置不接受参数");}
                try{DevFurnaceChainFixtureBoundary.claim(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("FURNACE_CHAIN_FIXTURE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if ("aim_furnace_configuration_chest".equals(actionValue.getAsString())
                    || "aim_furnace_configuration_furnace".equals(actionValue.getAsString())) {
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","固定点选不接受参数");}
                try{
                    if(!"test-instance-4580fd3b".equals(directory.getParent().getFileName().toString())){throw new IOException("固定点选只允许既有炉检查点");}
                    // 只验证已有材料尝试，绝不claim、写标记或再次准备设施。
                    DevFurnaceMaterialBoundary.validateObservation(directory.getParent());
                }catch(IOException rejected){throw new ProtocolException("FURNACE_CONFIGURATION_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if ("prepare_empty_furnace_fixture".equals(actionValue.getAsString())
                    || "observe_empty_furnace_fixture".equals(actionValue.getAsString())) {
                if (args != null && args.getAsJsonObject().size() != 0) { throw new ProtocolException("INVALID_REQUEST", "空炉验收不接受参数"); }
                // 先在文件线程持久claim，再交给游戏线程；观察只验证，不重复取得准备许可。
                try {
                    if ("prepare_empty_furnace_fixture".equals(actionValue.getAsString())) { DevFurnaceBoundary.claim(directory.getParent()); }
                    else { DevFurnaceBoundary.validateObservation(directory.getParent()); }
                } catch (IOException rejected) {
                    String reason = String.valueOf(rejected.getMessage());
                    throw new ProtocolException("EMPTY_FURNACE_REJECTED", reason.substring(0, Math.min(300, reason.length())));
                }
            }
            if ("prepare_serial_workbench_fixture".equals(actionValue.getAsString())) {
                if (args != null && args.getAsJsonObject().size() != 0) { throw new ProtocolException("INVALID_REQUEST", "串行夹具不接受参数"); }
                // 此处仍在纯文件线程；claim失败不交给游戏，claim成功后的任何失败不撤销标记。
                try { DevSerialWorkbenchBoundary.claim(directory.getParent()); }
                catch (IOException rejected) {
                    String reason = String.valueOf(rejected.getMessage());
                    throw new ProtocolException("SERIAL_FIXTURE_REJECTED", reason.substring(0, Math.min(300, reason.length())));
                }
            }
            if ("preview_furnace_plan".equals(actionValue.getAsString())
                    && args != null && args.getAsJsonObject().size() != 0) {
                throw new ProtocolException("INVALID_REQUEST", "熔炼预览不接受参数");
            }
            if ("save_furnace_recipe_tree".equals(actionValue.getAsString())) {
                if (args != null && args.getAsJsonObject().size() != 0) { throw new ProtocolException("INVALID_REQUEST", "熔炼选树不接受参数"); }
                try { DevFurnaceTreeBoundary.claim(directory.getParent()); }
                catch (IOException rejected) {
                    String reason = String.valueOf(rejected.getMessage());
                    throw new ProtocolException("FURNACE_TREE_REJECTED", reason.substring(0, Math.min(300, reason.length())));
                }
            }
            if ("save_furnace_chain_recipe_1".equals(actionValue.getAsString())
                    || "save_furnace_chain_recipe_2".equals(actionValue.getAsString())) {
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","双目标选树不接受参数");}
                try{DevFurnaceChainBoundary.claim(directory.getParent(),"save_furnace_chain_recipe_1".equals(actionValue.getAsString())?1:2);}
                catch(IOException rejected){throw new ProtocolException("FURNACE_CHAIN_TREE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if ("merge_furnace_chain_groups".equals(actionValue.getAsString())) {
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","原生合组不接受参数");}
                try{DevFurnaceChainBoundary.claimMerge(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("FURNACE_CHAIN_MERGE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("save_gt_steam_recipe_tree".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","新GT原生选树不接受参数");}
                try{DevGtSteamFixtureBoundary.validateTreeSelection(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("GT_STEAM_TREE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if("save_generic_storage_recipe_tree".equals(actionValue.getAsString())){
                if(args!=null&&args.getAsJsonObject().size()!=0){throw new ProtocolException("INVALID_REQUEST","新通用仓储原生选树不接受参数");}
                try{DevGenericStorageFixtureBoundary.claimTreeSelection(directory.getParent());}
                catch(IOException rejected){throw new ProtocolException("GENERIC_STORAGE_TREE_REJECTED",String.valueOf(rejected.getMessage()));}
            }
            if ("save_current_recipe_tree".equals(actionValue.getAsString())) {
                if (args != null && args.getAsJsonObject().size() != 0) { throw new ProtocolException("INVALID_REQUEST", "原生选树不接受参数"); }
                try { DevSerialWorkbenchBoundary.validateTreeSelection(directory.getParent()); }
                catch (IOException rejected) {
                    String reason = String.valueOf(rejected.getMessage());
                    throw new ProtocolException("NATIVE_TREE_REJECTED", reason.substring(0, Math.min(300, reason.length())));
                }
            }
            Request request = new Request(id, actionValue.getAsString(), args == null ? new JsonObject() : args.getAsJsonObject());
            active.set(request);
            pending.set(request);
        } catch (ProtocolException error) {
            completed.offer(failure(id, error.code, error.getMessage()));
        } catch (IOException | RuntimeException error) {
            completed.offer(failure(id, "INVALID_REQUEST", "请求无法读取或不是有效JSON"));
        }
    }

    private static byte[] readRequestBytes(Path file) throws IOException, ProtocolException {
        if (Files.isSymbolicLink(file)) { throw new ProtocolException("INVALID_REQUEST", "不接受符号链接请求文件"); }
        try (InputStream input = Files.newInputStream(file)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (bytes.size() + read > REQUEST_BYTES) {
                    throw new ProtocolException("REQUEST_TOO_LARGE", "请求超过16KiB上限");
                }
                bytes.write(buffer, 0, read);
            }
            return bytes.toByteArray();
        }
    }

    private static JsonObject parseDocument(byte[] data) throws IOException, ProtocolException {
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException error) {
            throw new ProtocolException("INVALID_REQUEST", "请求必须是有效的UTF-8 JSON");
        }
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.setLenient(false);
            JsonElement parsed = readJson(reader, 0);
            if (!parsed.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new ProtocolException("INVALID_REQUEST", "请求必须是单个JSON对象");
            }
            return parsed.getAsJsonObject();
        }
    }

    private static JsonElement readJson(JsonReader reader, int depth) throws IOException, ProtocolException {
        if (depth > 8) { throw new ProtocolException("INVALID_REQUEST", "JSON嵌套深度超过8层"); }
        JsonToken token = reader.peek();
        if (token == JsonToken.BEGIN_OBJECT) {
            JsonObject object = new JsonObject();
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                if (object.has(key)) { throw new ProtocolException("INVALID_REQUEST", "JSON含有重复字段"); }
                object.add(key, readJson(reader, depth + 1));
            }
            reader.endObject();
            return object;
        }
        if (token == JsonToken.BEGIN_ARRAY) {
            com.google.gson.JsonArray array = new com.google.gson.JsonArray();
            reader.beginArray();
            while (reader.hasNext()) { array.add(readJson(reader, depth + 1)); }
            reader.endArray();
            return array;
        }
        if (token == JsonToken.STRING) { return new JsonPrimitive(reader.nextString()); }
        if (token == JsonToken.NUMBER) { return new JsonPrimitive(new BigDecimal(reader.nextString())); }
        if (token == JsonToken.BOOLEAN) { return new JsonPrimitive(reader.nextBoolean()); }
        if (token == JsonToken.NULL) { reader.nextNull(); return JsonNull.INSTANCE; }
        throw new ProtocolException("INVALID_REQUEST", "JSON值无效");
    }

    private void publish(Map<String, Object> response) throws IOException {
        Map<String, Object> pureResponse;
        try {
            pureResponse = castMap(copyPure(response, new IdentityHashMap<Object, Boolean>(), 0, new int[1]));
        } catch (IllegalArgumentException error) {
            pureResponse = failure((String) response.get("id"), "INVALID_RESULT", error.getMessage());
        }
        try { writeResponse(pureResponse); }
        catch (ResponseTooLargeException error) {
            writeResponse(failure((String) pureResponse.get("id"), "RESPONSE_TOO_LARGE", "响应超过4MiB上限"));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) { return (Map<String, Object>) value; }

    private void writeResponse(Map<String, Object> response) throws IOException {
        Path temporary = Files.createTempFile(directory, ".response-", ".tmp");
        try {
            try (Writer writer = new OutputStreamWriter(new LimitedOutputStream(
                    Files.newOutputStream(temporary)), StandardCharsets.UTF_8)) {
                try { JSON.toJson(response, writer); }
                catch (com.google.gson.JsonIOException error) {
                    if (error.getCause() instanceof ResponseTooLargeException) {
                        throw (ResponseTooLargeException) error.getCause();
                    }
                    throw new IOException("响应写入失败", error);
                }
            }
            move(temporary, directory.resolve("response.json"));
        } finally { Files.deleteIfExists(temporary); }
    }

    private static void move(Path source, Path target) throws IOException {
        try { Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Map<String, Object> envelope(String id, boolean ok) {
        Map<String, Object> response = new LinkedHashMap<String, Object>();
        response.put("id", id);
        response.put("ok", ok);
        return response;
    }

    private static Map<String, Object> failure(String id, String code, String message) {
        Map<String, Object> response = envelope(id, false);
        Map<String, Object> error = new LinkedHashMap<String, Object>();
        error.put("code", code == null ? "FAILED" : code.substring(0, Math.min(code.length(), 64)));
        error.put("message", message == null ? "请求失败" : message.substring(0, Math.min(message.length(), 1024)));
        response.put("error", error);
        return response;
    }

    private static Object copyPure(Object value, IdentityHashMap<Object, Boolean> parents, int depth, int[] count) {
        if (depth > 48 || ++count[0] > 200000) { throw new IllegalArgumentException("结果结构过大"); }
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Byte
                || value instanceof Short || value instanceof Integer || value instanceof Long) { return value; }
        if (value instanceof Double || value instanceof Float) {
            double number = ((Number) value).doubleValue();
            if (!Double.isNaN(number) && !Double.isInfinite(number)) { return value; }
        }
        if (!(value instanceof Map<?, ?>) && !(value instanceof List<?>)) {
            throw new IllegalArgumentException("结果只能包含纯Map/List及JSON基本类型");
        }
        if (parents.put(value, Boolean.TRUE) != null) { throw new IllegalArgumentException("结果存在循环引用"); }
        try {
            if (value instanceof Map<?, ?>) {
                Map<String, Object> copy = new LinkedHashMap<String, Object>();
                for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                    if (!(entry.getKey() instanceof String)) { throw new IllegalArgumentException("结果键必须为字符串"); }
                    copy.put((String) entry.getKey(), copyPure(entry.getValue(), parents, depth + 1, count));
                }
                return copy;
            }
            List<Object> copy = new ArrayList<Object>();
            for (Object item : (List<?>) value) { copy.add(copyPure(item, parents, depth + 1, count)); }
            return copy;
        } finally { parents.remove(value); }
    }

    @Override public void close() {
        closed.set(true);
        pending.set(null);
        transport.interrupt();
        try { transport.join(2000); }
        catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    public static final class Request {
        public final String id;
        public final String action;
        public final JsonObject args;
        private final AtomicBoolean finished = new AtomicBoolean();

        private Request(String id, String action, JsonObject args) {
            this.id = id;
            this.action = action;
            this.args = args;
        }
    }

    private static final class ProtocolException extends Exception {
        private static final long serialVersionUID = 1L;
        private final String code;
        ProtocolException(String code, String message) { super(message); this.code = code; }
    }

    private static final class ResponseTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;
        ResponseTooLargeException() { super("响应超过4MiB上限"); }
    }

    private static final class LimitedOutputStream extends FilterOutputStream {
        private long written;
        LimitedOutputStream(OutputStream output) { super(output); }
        @Override public void write(int value) throws IOException {
            requireSpace(1); out.write(value); written++;
        }
        @Override public void write(byte[] data, int offset, int length) throws IOException {
            requireSpace(length); out.write(data, offset, length); written += length;
        }
        private void requireSpace(int length) throws ResponseTooLargeException {
            if (written + length > RESPONSE_BYTES) { throw new ResponseTooLargeException(); }
        }
    }
}
