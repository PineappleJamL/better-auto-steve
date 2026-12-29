package org.betterautosteve.client;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;

/** 同一树的后台捕获会自动重试，失败明细只写有界摘要。 */
final class TreeCaptureDiagnostics {
    private static final long INTERVAL = TimeUnit.SECONDS.toNanos(10);
    private final LastReport automatic = new LastReport();
    private final LastReport manual = new LastReport();

    private static final class LastReport {
        String key;
        long time;
    }

    private static final class Rejection extends ReflectiveOperationException {
        private static final long serialVersionUID = 1L;
        final String detail;

        Rejection(String message, String detail) {
            super(message);
            this.detail = detail;
        }
    }

    static ReflectiveOperationException rejection(String message, String detail) {
        return new Rejection(message, detail);
    }

    static ReflectiveOperationException rejection(String message, String detail, ReflectiveOperationException cause) {
        String nested=detail(cause);
        ReflectiveOperationException rejection=rejection(message,
                nested==null?detail:detail+" nested="+nested);
        rejection.initCause(cause);
        return rejection;
    }

    static boolean hasDetail(ReflectiveOperationException error) {
        return error instanceof Rejection;
    }

    static String detail(ReflectiveOperationException error) {
        return error instanceof Rejection ? ((Rejection) error).detail : null;
    }

    String report(String entry, boolean requested, int group, String capture, ReflectiveOperationException error, long now) {
        if (!(error instanceof Rejection)) { return null; }
        Rejection rejection = (Rejection) error;
        String detail = rejection.detail.replace('\r', ' ').replace('\n', ' ');
        if (detail.length() > 1_800) { detail = detail.substring(0, 1_800) + "…"; }
        String key = group + " " + rejection.getMessage() + " " + detail;
        LastReport previous = requested ? manual : automatic;
        if (key.equals(previous.key) && now - previous.time < INTERVAL) { return null; }
        previous.key = key;
        previous.time = now;
        String captureKey = capture == null ? "none" : capture.matches("[a-zA-Z0-9_-]{1,80}") ? capture : fingerprint(capture);
        return "nei_tree_capture_rejected entry=" + entry + " group=" + group + " capture=" + captureKey
                + " " + detail + " reason=" + rejection.getMessage();
    }

    /** 完整物品身份有长度前缀，注册名本身可以包含冒号。 */
    static String identity(String identity) {
        if (identity == null) { return "none"; }
        int separator = identity.indexOf(':');
        if (separator > 0 && separator <= 4) {
            try {
                int nameEnd = separator + 1 + Integer.parseInt(identity.substring(0, separator));
                int damageEnd = identity.indexOf(':', nameEnd + 1);
                if (nameEnd > separator + 1 && nameEnd < identity.length() && identity.charAt(nameEnd) == ':' && damageEnd > nameEnd) {
                    String name = identity.substring(separator + 1, nameEnd);
                    String damage = identity.substring(nameEnd + 1, damageEnd);
                    if (name.matches("[a-zA-Z0-9_./|:-]{1,120}") && damage.matches("-?[0-9]{1,10}")) {
                        String tag = identity.substring(damageEnd + 1);
                        return name + "@" + damage + ("null".equals(tag) ? "" : "#nbt-" + fingerprint(tag));
                    }
                }
            } catch (NumberFormatException ignored) { /* 非物品身份仍保留摘要供比对。 */ }
        }
        return "identity-" + fingerprint(identity);
    }

    /** 仅附已读取的现场信息。物品标签仍按摘要输出。 */
    static String slotEvidence(boolean catalyst,int slot,String item,int count) {
        String location = "；" + (catalyst ? "催化剂槽 " : "输入槽 ") + slot;
        return location + (item == null ? " 已空" : " 现有 " + identity(item) + (count > 0 ? " ×" + count : ""));
    }

    static String fingerprint(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder output = new StringBuilder(16);
            for (int index = 0; index < 8; index++) {
                output.append(Character.forDigit((bytes[index] & 0xf0) >>> 4, 16));
                output.append(Character.forDigit(bytes[index] & 0x0f, 16));
            }
            return output.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
