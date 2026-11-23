package com.wenqu.core.runtime;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 人机验证（SEC-02）：工作量证明。不用图片验证码、不依赖外部服务（答辩断网也能用），也不收集指纹。
 *
 * <pre>
 * 题目   v1.过期时间.难度.随机盐.签名；签名是 HMAC-SHA256(密钥, "过期时间.难度.随机盐.会话")，题目绑定填写会话，换一个会话就用不了
 * 解答   找一个 nonce，使 SHA-256(题目 + ":" + nonce) 的前“难度”个二进制位都是 0；难度 18 平均要算约 26 万次
 * 校验   签名对、没过期、哈希满足难度。同一会话只能提交一次，所以不用另外记录用过的题目
 * </pre>
 * 填写端在作答的同时在后台算，正常人感觉不到；批量刷答卷的程序每一份都要付出计算成本。
 */
public final class ProofOfWork {

    public static final int DEFAULT_DIFFICULTY = 18;
    public static final long LIFETIME_SECONDS = 2 * 60 * 60;

    private ProofOfWork() {
    }

    public enum Verdict { OK, MALFORMED, BAD_SIGNATURE, EXPIRED, UNSOLVED }

    public static String issue(byte[] key, String session, Instant now, int difficulty, SecureRandom random) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        String body = (now.getEpochSecond() + LIFETIME_SECONDS) + "." + difficulty + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(salt);
        return "v1." + body + "." + sign(key, body + "." + session);
    }

    public static Verdict verify(byte[] key, String session, String challenge, String nonce, Instant now) {
        if (challenge == null || nonce == null || nonce.length() > 32 || challenge.length() > 200) {
            return Verdict.MALFORMED;
        }
        String[] parts = challenge.split("\\.");
        if (parts.length != 5 || !"v1".equals(parts[0])) {
            return Verdict.MALFORMED;
        }
        long expires;
        int difficulty;
        try {
            expires = Long.parseLong(parts[1]);
            difficulty = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            return Verdict.MALFORMED;
        }
        String body = parts[1] + "." + parts[2] + "." + parts[3];
        if (!MessageDigest.isEqual(sign(key, body + "." + session).getBytes(StandardCharsets.US_ASCII), parts[4].getBytes(StandardCharsets.US_ASCII))) {
            return Verdict.BAD_SIGNATURE;
        }
        if (now.getEpochSecond() > expires) {
            return Verdict.EXPIRED;
        }
        return solved(challenge, nonce, difficulty) ? Verdict.OK : Verdict.UNSOLVED;
    }

    /** SHA-256(题目 + ":" + nonce) 的前 difficulty 位是否都是 0。 */
    public static boolean solved(String challenge, String nonce, int difficulty) {
        byte[] hash = sha256(challenge + ":" + nonce);
        int full = difficulty / 8;
        int rest = difficulty % 8;
        for (int i = 0; i < full; i++) {
            if (hash[i] != 0) {
                return false;
            }
        }
        return rest == 0 || (hash[full] & 0xFF) >> (8 - rest) == 0;
    }

    private static String sign(byte[] key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
