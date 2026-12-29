package org.betterautosteve.task;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class StableWorldIdentityTest {
    private StableWorldIdentityTest() {}
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(java.nio.file.Paths.get("build"), "walking-world-test");
        Path first = Files.createDirectory(root.resolve("first"));
        String identity = StableWorldIdentity.loadOrCreate(first);
        if (!identity.equals(StableWorldIdentity.loadOrCreate(first))) { throw new AssertionError("世界身份必须稳定"); }
        Path second = Files.createDirectory(root.resolve("second"));
        Path copied = second.resolve("data/gtnhwalking/world-identity.json");
        Files.createDirectories(copied.getParent());
        Files.copy(first.resolve("data/gtnhwalking/world-identity.json"), copied, StandardCopyOption.REPLACE_EXISTING);
        try { StableWorldIdentity.loadOrCreate(second); throw new AssertionError("复制存档不得静默授予原世界身份"); }
        catch (java.io.IOException expected) { }
        Path separate = Files.createDirectory(root.resolve("separate"));
        if (identity.equals(StableWorldIdentity.loadOrCreate(separate))) { throw new AssertionError("不同存档不得共享身份"); }
        Files.write(copied, "{}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try { StableWorldIdentity.loadOrCreate(second); throw new AssertionError("损坏身份不得被重建"); }
        catch (java.io.IOException expected) { }
        if (!"{}".equals(new String(Files.readAllBytes(copied), java.nio.charset.StandardCharsets.UTF_8))) { throw new AssertionError("损坏原文必须保留"); }
        Files.write(copied, new byte[4097]);
        try { StableWorldIdentity.loadOrCreate(second); throw new AssertionError("身份文件有界读取"); }
        catch (java.io.IOException expected) { }
        System.out.println("StableWorldIdentityTest: 6 checks passed");
    }
}
