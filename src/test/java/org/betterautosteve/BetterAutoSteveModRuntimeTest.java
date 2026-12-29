package org.betterautosteve;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class BetterAutoSteveModRuntimeTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Files.createDirectories(Paths.get("build")), "runtime-entry-");
        Path production = Files.createDirectory(root.resolve("GT New Horizons 2.9.1"));
        Path isolated = Files.createDirectory(root.resolve("test-instance-01234567"));
        String markerName = ".gtnhwalking-test-instance";
        Path marker = isolated.resolve(markerName);
        byte[] markerContents = "isolated-test-instance-v1\r\n".getBytes(StandardCharsets.UTF_8);

        checkBridge(production, true, false);
        Files.write(production.resolve(markerName), markerContents);
        checkBridge(production, true, false);
        checkBridge(isolated, true, false);
        Files.write(marker, "unexpected".getBytes(StandardCharsets.UTF_8));
        checkBridge(isolated, true, false);
        Files.write(marker, markerContents);
        checkBridge(isolated, false, false);
        checkBridge(isolated, true, true);
        System.out.println("BetterAutoSteveModRuntimeTest: 6 checks passed");
    }

    private static void checkBridge(Path instance, boolean requested, boolean expected) {
        if (BetterAutoSteveMod.developmentBridgeAllowed(instance, requested) != expected) {
            throw new AssertionError("测试桥许可不符：" + instance + "，显式开关=" + requested);
        }
    }
}
