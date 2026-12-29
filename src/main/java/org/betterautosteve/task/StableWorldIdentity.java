package org.betterautosteve.task;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.LinkOption;
import java.util.List;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 仅接可信服务端存档目录；复制到另一规范路径必须显式处理，不能继承执行权限。 */
public final class StableWorldIdentity {
    private StableWorldIdentity() {}
    private static final TaskSessionStore.Validator VALIDATOR = new TaskSessionStore.Validator() {
        @Override public void validate(Map<String, Object> data) {
            boolean legacy = data.size() == 3 && Long.valueOf(1).equals(data.get("schemaVersion"));
            boolean local = data.size() == 4 && Long.valueOf(2).equals(data.get("schemaVersion"))
                    && data.get("forked") instanceof Boolean;
            if ((!legacy && !local)
                    || !(data.get("uuid") instanceof String) || !(data.get("pathHash") instanceof String)) {
                throw new IllegalArgumentException("世界身份结构无效");
            }
            String id = (String) data.get("uuid");
            if (!UUID.fromString(id).toString().equals(id) || !((String) data.get("pathHash")).matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("世界身份内容无效");
            }
        }
    };

    public static synchronized String loadOrCreate(Path trustedSaveDirectory) throws IOException {
        return open(trustedSaveDirectory, null).worldKey;
    }

    public interface ConfigurationImport {
        void prepare(Path source, Path destination, String sourceKey, String worldKey) throws IOException;
    }

    public static final class World {
        public final String worldKey;
        public final Path directory;

        private World(String key, Path root) {
            worldKey = key;
            // 配置、运行记录和身份必须都落在当前存档自己的 data/gtnhwalking。
            directory = root;
        }
    }

    /** 书签组旧索引只有摘要，副本只能沿用其计算依据。文件身份、端点和运行记录仍按新世界校验。 */
    public static String routeIndexWorld(Path directory, String currentWorld) throws IOException {
        Path marker = directory.resolve(".route-origin");
        if (Files.notExists(marker, LinkOption.NOFOLLOW_LINKS)) { return currentWorld; }
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) || Files.size(marker) > 256) {
            throw new IOException("存档路线索引来源无效");
        }
        List<String> lines = Files.readAllLines(marker, StandardCharsets.UTF_8);
        if (lines.size() != 2 || !currentWorld.equals(lines.get(0))
                || !lines.get(1).matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}:[0-9a-f]{64}")) {
            throw new IOException("存档路线索引来源不匹配");
        }
        return lines.get(1);
    }

    /** 先发布完整配置，再原子切换副本身份。失败或中断时可按同一个目标身份重试。 */
    public static synchronized World open(Path trustedSaveDirectory, ConfigurationImport importer) throws IOException {
        Path save = trustedSaveDirectory.toRealPath();
        if (!Files.isDirectory(save)) { throw new IOException("存档路径不是目录"); }
        String hash = hash(save.toString());
        Path target = save.resolve("data/gtnhwalking/world-identity.json");
        if (Files.isSymbolicLink(save.resolve("data")) || Files.isSymbolicLink(target.getParent())) {
            throw new IOException("存档数据目录不能是符号链接");
        }
        Path existing = target.getParent();
        while (!Files.exists(existing)) { existing = existing.getParent(); }
        if (!existing.toRealPath().equals(existing)) { throw new IOException("世界身份目录越出实际存档"); }
        boolean fresh = Files.notExists(target, LinkOption.NOFOLLOW_LINKS);
        Path pending = target.resolveSibling(".copy-" + hash + ".json");
        Path pendingSource = target.resolveSibling(".copy-" + hash + ".source");
        if (fresh) {
            Files.createDirectories(target.getParent());
            if (!target.getParent().toRealPath().equals(target.getParent())) { throw new IOException("世界身份目录已改变"); }
            Map<String, Object> data = new LinkedHashMap<String, Object>();
            data.put("schemaVersion", importer==null?1L:2L); data.put("uuid", UUID.randomUUID().toString()); data.put("pathHash", hash);
            if (importer!=null) {
                // 先准备空目录再发布新身份。中断后只接受空目录，绝不把残留配置授予新档。
                Path stations=target.resolveSibling("stations");
                if (Files.notExists(stations,LinkOption.NOFOLLOW_LINKS)) { Files.createDirectory(stations); }
                if (!stations.toRealPath().equals(stations)) { throw new IOException("新档配置目录无效"); }
                try (java.nio.file.DirectoryStream<Path> contents=Files.newDirectoryStream(stations)) {
                    if (contents.iterator().hasNext()) { throw new IOException("存档已有配置但缺少世界身份，未覆盖"); }
                }
                data.put("forked",false);
            }
            Path temporary = Files.createTempFile(target.getParent(), ".world-identity-", ".tmp");
            try {
                TaskSessionStore.writeValidated(temporary, data, 4096, VALIDATOR);
                // 硬链接以原子且不覆盖的方式发布；不支持时拒绝身份，不降级覆盖其他创建者。
                try { Files.createLink(target, temporary); }
                catch (java.nio.file.FileAlreadyExistsException raced) { /* 下方严格读取胜出的身份。 */ }
            } finally { Files.deleteIfExists(temporary); }
        }
        if (Files.isSymbolicLink(target) || Files.size(target) > 4096) { throw new IOException("世界身份文件无效"); }
        Map<String, Object> data = TaskSessionStore.readValidated(target, VALIDATOR);
        boolean copied = !hash.equals(data.get("pathHash"));
        boolean local = Long.valueOf(2).equals(data.get("schemaVersion"));
        boolean forked = Boolean.TRUE.equals(data.get("forked"));
        World previous = new World(data.get("uuid") + ":" + data.get("pathHash"), target.getParent());
        if (importer == null) {
            if (copied) { throw new IOException("存档规范路径已改变，不能静默继承原世界任务"); }
            return previous;
        }
        Path prior = previous.directory.resolve("stations");
        if (local) {
            if ((!Files.isDirectory(prior, LinkOption.NOFOLLOW_LINKS) || !prior.toRealPath().equals(prior))
                    && (!copied || Files.notExists(pending, LinkOption.NOFOLLOW_LINKS))) {
                throw new IOException("存档内配置目录缺失或被替换，不能从全局备份覆盖");
            }
            // 配置已发布但身份尚未切换时，站点里的 .route-origin 已经属于目标身份。
            // 先让导入器校验并完成恢复，再写入新身份。没有 pending 时仍严格校验归属。
            if (!copied || Files.notExists(pending, LinkOption.NOFOLLOW_LINKS)) {
                String origin = routeIndexWorld(prior, previous.worldKey);
                boolean inherited = !origin.equals(previous.worldKey);
                if (forked != inherited) { throw new IOException("存档配置来源已改变"); }
            }
            if (!copied) { return previous; }
        }
        Map<String, Object> updated = new LinkedHashMap<>();
        updated.put("schemaVersion", 2L);
        updated.put("uuid", copied ? UUID.randomUUID().toString() : data.get("uuid"));
        updated.put("pathHash", hash);
        updated.put("forked", copied);
        if (copied) {
            // 在首次发布前固定本次副本身份。中断重试仍指向同一隔离目录。
            if (Files.notExists(pending, LinkOption.NOFOLLOW_LINKS)) {
                // 来源标记不覆盖已有文件，避免符号链接和跨次迁移来源混淆。
                if (Files.notExists(pendingSource, LinkOption.NOFOLLOW_LINKS)) {
                    Files.write(pendingSource, java.util.Collections.singletonList(previous.worldKey), StandardCharsets.UTF_8,
                            java.nio.file.StandardOpenOption.CREATE_NEW);
                } else if (!Files.isRegularFile(pendingSource, LinkOption.NOFOLLOW_LINKS)
                        || Files.size(pendingSource) > 256
                        || !Files.readAllLines(pendingSource, StandardCharsets.UTF_8)
                                .equals(java.util.Collections.singletonList(previous.worldKey))) {
                    throw new IOException("副本迁移来源不匹配");
                }
                TaskSessionStore.writeValidated(pending, updated, 4096, VALIDATOR);
            } else {
                if (!Files.isRegularFile(pending, LinkOption.NOFOLLOW_LINKS) || Files.size(pending)>4096) {
                    throw new IOException("副本迁移记录无效");
                }
                updated = TaskSessionStore.readValidated(pending, VALIDATOR);
                if (!hash.equals(updated.get("pathHash")) || !Boolean.TRUE.equals(updated.get("forked"))) {
                    throw new IOException("副本迁移记录不匹配");
                }
                if (!Files.isRegularFile(pendingSource, LinkOption.NOFOLLOW_LINKS)
                        || Files.size(pendingSource)>256
                        || !Files.readAllLines(pendingSource, StandardCharsets.UTF_8)
                                .equals(java.util.Collections.singletonList(previous.worldKey))) {
                    throw new IOException("副本迁移来源不匹配");
                }
            }
        }
        World next = new World(updated.get("uuid") + ":" + hash, target.getParent());
        if (!Files.isDirectory(next.directory, LinkOption.NOFOLLOW_LINKS)
                || !next.directory.toRealPath().equals(next.directory)) {
            throw new IOException("存档配置路径无效");
        }
        // 只有旧格式存档可从实例目录按原世界身份迁移。
        importer.prepare(local ? prior : null,
                next.directory.resolve("stations"), previous.worldKey, next.worldKey);
        if (copied) { archiveCopiedRuntime(next.directory, (String) updated.get("uuid")); }
        TaskSessionStore.writeValidated(target, updated, 4096, VALIDATOR);
        if (copied) {
            Files.deleteIfExists(pending);
            Files.deleteIfExists(pendingSource);
        }
        return next;
    }

    /** 保留副本携带的旧运行记录原字节，只将其隔离到副本身份专属目录。 */
    private static void archiveCopiedRuntime(Path directory, String worldId) throws IOException {
        Path archive = directory.resolve("runtime-backup-" + worldId);
        try (java.nio.file.DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path file : entries) {
                String name = file.getFileName().toString();
                boolean history = "history".equals(name);
                if (!history && !"task-runtime.json".equals(name)
                        && !(name.endsWith(".json") && (name.startsWith("serial-route-") || name.startsWith("catalyst-run-")))) {
                    continue;
                }
                if (history ? !Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS) || !file.toRealPath().equals(file)
                        : !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("副本运行历史路径无效");
                }
                if (Files.notExists(archive, LinkOption.NOFOLLOW_LINKS)) { Files.createDirectory(archive); }
                Path destination = archive.resolve(name);
                if (!Files.isDirectory(archive, LinkOption.NOFOLLOW_LINKS) || !archive.toRealPath().equals(archive)
                        || !Files.notExists(destination, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("副本运行历史归档无效或已存在，未覆盖");
                }
                Files.move(file, destination, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            }
        }
    }

    public static boolean matchesSavePath(Path path,String worldKey) {
        return worldKey.endsWith(":" + hash(path.toString()));
    }

    private static String hash(String path) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(path.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte value : digest) { result.append(String.format(java.util.Locale.ROOT, "%02x", value & 255)); }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
