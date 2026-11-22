package com.wenqu.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 访谈追问签名密钥的来源（AI-12）。优先级：配置项 {@code wenqu.public.interview-key} → 密钥文件 → 只在内存里的随机密钥。
 *
 * <p>密钥文件默认是 {@code config/interview.key}（被 Git 排除）。第一次启动时生成，之后重启沿用，
 * 作答到一半时重启后端，已发出的追问签名仍然有效。文件读写失败时退回内存密钥，追问照常可用，只是重启后要重答那道题。
 */
final class InterviewKey {

    static final int MIN_BYTES = 16;
    private static final int GENERATED_BYTES = 32;
    private static final Logger log = LoggerFactory.getLogger(InterviewKey.class);

    private InterviewKey() {
    }

    static byte[] resolve(String configured, String file) {
        if (configured != null && !configured.isBlank()) {
            byte[] key = decode(configured);
            if (key != null) {
                return key;
            }
            log.warn("wenqu.public.interview-key 不是至少 {} 字节的 base64，改用密钥文件", MIN_BYTES);
        }
        if (file != null && !file.isBlank()) {
            byte[] key = fromFile(Path.of(file.trim()));
            if (key != null) {
                return key;
            }
        }
        log.warn("访谈追问使用内存里的随机密钥，重启后作答中的追问会对不上");
        return random();
    }

    /** 文件存在就读，不存在就生成；内容不合格时不覆盖，交给使用者处理。 */
    static byte[] fromFile(Path path) {
        try {
            if (!Files.exists(path)) {
                byte[] key = random();
                Path parent = path.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                try {
                    Files.writeString(path, Base64.getEncoder().encodeToString(key) + "\n", StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW);
                    log.info("已生成访谈追问签名密钥文件 {}", path);
                    return key;
                } catch (FileAlreadyExistsException raced) {
                    // 另一个进程刚写好，读它的。
                }
            }
            byte[] key = decode(Files.readString(path, StandardCharsets.US_ASCII));
            if (key == null) {
                log.warn("密钥文件 {} 不是至少 {} 字节的 base64，没有使用", path, MIN_BYTES);
            }
            return key;
        } catch (IOException | RuntimeException e) {
            log.warn("读写密钥文件 {} 失败：{}", path, e.toString());
            return null;
        }
    }

    private static byte[] decode(String text) {
        try {
            byte[] key = Base64.getDecoder().decode(text.trim());
            return key.length >= MIN_BYTES ? key : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static byte[] random() {
        byte[] key = new byte[GENERATED_BYTES];
        new SecureRandom().nextBytes(key);
        return key;
    }
}
