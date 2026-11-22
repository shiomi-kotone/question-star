package com.wenqu.core.runtime;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 访问密码通过后的短期通行令牌（DST-07）。格式：{@code 过期秒数.签名}，
 * 签名是 HMAC-SHA256(密钥, scope + 过期秒数)。
 *
 * <p>scope 由调用方给出，应包含投放的 code 和当前密码哈希：令牌只对这个链接有效，作者改了密码或清除密码后旧令牌自动失效。
 * 服务端不保存令牌，密钥只在内存里，重启后所有令牌失效，填写者重新输一次密码即可。
 */
public final class PassToken {

    private static final String ALGORITHM = "HmacSHA256";
    private final byte[] key;

    public PassToken(byte[] key) {
        if (key == null || key.length < 16) {
            throw new IllegalArgumentException("签名密钥至少 16 字节");
        }
        this.key = key.clone();
    }

    public String issue(String scope, Instant expiresAt) {
        long seconds = expiresAt.getEpochSecond();
        return seconds + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(mac(scope, seconds));
    }

    /** 格式不对、签名不符、已经过期，一律不通过。 */
    public boolean valid(String token, String scope, Instant now) {
        if (token == null || scope == null) {
            return false;
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return false;
        }
        long seconds;
        byte[] given;
        try {
            seconds = Long.parseLong(token.substring(0, dot));
            given = Base64.getUrlDecoder().decode(token.substring(dot + 1));
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (now.getEpochSecond() >= seconds) {
            return false;
        }
        return MessageDigest.isEqual(given, mac(scope, seconds));
    }

    private byte[] mac(String scope, long seconds) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal((scope + "\n" + seconds).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("JDK 缺少 HmacSHA256", e);
        }
    }
}
