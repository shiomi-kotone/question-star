package com.wenqu;

import com.wenqu.auth.AuthWeb;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * 集成测试共用的登录会话（ACC-01）。只在测试类路径上，组件扫描时装进每个测试上下文：
 * 启动后给本机用户（id 1）建一个固定令牌的会话，MockMvc 的每个请求默认带上它的 Cookie。
 * 所以登录拦截器在全部集成测试里都是开着的，测试照常以“本机用户已登录”的身份调用管理接口。
 * 要测未登录的情况时，测试自己用 WebApplicationContext 建一个不带默认 Cookie 的 MockMvc（见 AuthIntegrationTest）。
 */
@Configuration
public class TestSessionConfig {

    public static final String TOKEN = "integration-test-local-user-session";

    @Bean
    ApplicationRunner testSession(JdbcTemplate jdbc) {
        return args -> jdbc.update("""
                INSERT INTO user_session (user_id, token_hash, expires_at) VALUES (1, ?, '2099-01-01')
                ON DUPLICATE KEY UPDATE user_id = 1, expires_at = '2099-01-01'""", hash(TOKEN));
    }

    @Bean
    MockMvcBuilderCustomizer testSessionCookie() {
        return builder -> builder.defaultRequest(MockMvcRequestBuilders.get("/").cookie(new Cookie(AuthWeb.COOKIE, TOKEN)));
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
