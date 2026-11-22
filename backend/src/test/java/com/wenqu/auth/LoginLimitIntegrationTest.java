package com.wenqu.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/** 登录失败限流：按 IP 只数失败次数，超限后连正确的密码也拒绝，否则猜中的那一次仍会成功。用小阈值单独建上下文。 */
@SpringBootTest(properties = "wenqu.auth.login-failures.max-attempts=3")
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class LoginLimitIntegrationTest {

    private static final String PASSWORD = "Limit-Test-Pass-5";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        reset();
        login("/auth/setup", Map.of("username", "it_limit", "password", PASSWORD)).andExpect(status().isOk());
    }

    @AfterEach
    void tearDown() {
        reset();
    }

    private void reset() {
        jdbc.update("UPDATE user_account SET username = 'local', display_name = '本机用户', password_hash = '!', role = 'admin', disabled_at = NULL WHERE id = 1");
    }

    @Test
    void tooManyFailuresBlockEvenTheRightPassword() throws Exception {
        login("/auth/login", Map.of("username", "it_limit", "password", PASSWORD)).andExpect(status().isOk());
        for (int i = 0; i < 3; i++) {
            login("/auth/login", Map.of("username", "it_limit", "password", "Wrong-Pass-" + i)).andExpect(status().isUnauthorized());
        }
        login("/auth/login", Map.of("username", "it_limit", "password", PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.message").value("登录失败次数太多，请稍后再试"));
    }

    private ResultActions login(String path, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/v1" + path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
