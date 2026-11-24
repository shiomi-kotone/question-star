package com.wenqu.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

/**
 * 登录和角色（ACC-01、ACC-02、ACC-04）。需要真实 MySQL。这里自己建一个不带默认会话 Cookie 的 MockMvc，
 * 每个用例前把本机用户（id 1）恢复成“未初始化”，再初始化成管理员；测试建的账号都以 it_ 开头，用例后删掉。
 * 测试用的密码是随手编的，只在测试库里用。
 * <p>覆盖功能：NFR-03 数据安全。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "WENQU_IT", matches = "1")
class AuthIntegrationTest {

    private static final String API = "/api/v1";
    private static final String ADMIN_PASSWORD = "It-Admin-Pass-2026";
    private static final String ALICE_PASSWORD = "Alice-Test-Pass-7";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JsonMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private Cookie admin;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        reset();
        admin = cookie(send(post(API + "/auth/setup"), Map.of("username", "it_admin", "displayName", "测试管理员", "password", ADMIN_PASSWORD), null)
                .andExpect(status().isOk()));
    }

    @AfterEach
    void tearDown() {
        reset();
    }

    /**
     * 本机用户恢复成 V5 迁移后的样子。测试账号建过问卷，有外键引用，不删：作废它们的会话，
     * 改名腾出用户名，去掉密码和管理员身份，免得影响下一次的“是否已初始化”。
     */
    private void reset() {
        jdbc.update("DELETE FROM user_session WHERE user_id IN (SELECT id FROM user_account WHERE username LIKE 'it\\_%' AND id <> 1)");
        jdbc.update("UPDATE user_account SET username = CONCAT('itx_', id), password_hash = '!', role = 'creator', disabled_at = CURRENT_TIMESTAMP(3) "
                + "WHERE username LIKE 'it\\_%' AND id <> 1");
        jdbc.update("UPDATE user_account SET username = 'local', display_name = '本机用户', password_hash = '!', role = 'admin', disabled_at = NULL WHERE id = 1");
    }

    @Test
    void firstRunSetupClaimsTheLocalUser() throws Exception {
        reset();
        send(get(API + "/auth/status"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.setupRequired").value(true))
                .andExpect(jsonPath("$.registrationOpen").value(true));
        send(post(API + "/auth/register"), Map.of("username", "it_early", "password", ALICE_PASSWORD), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETUP_REQUIRED"));
        send(post(API + "/auth/setup"), Map.of("username", "it_admin", "password", "abc12345"), null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));

        MockHttpServletResponse response = send(post(API + "/auth/setup"), Map.of("username", "it_admin", "displayName", "测试管理员", "password", ADMIN_PASSWORD), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.username").value("it_admin"))
                .andExpect(jsonPath("$.role").value("admin"))
                .andReturn().getResponse();
        String setCookie = response.getHeader("Set-Cookie");
        assertThat(setCookie).startsWith(AuthWeb.COOKIE + "=").contains("HttpOnly", "SameSite=Lax", "Path=/api", "Max-Age=604800");
        assertThat(response.getContentAsString()).doesNotContain("password");

        send(get(API + "/auth/status"), null, null).andExpect(jsonPath("$.setupRequired").value(false));
        send(post(API + "/auth/setup"), Map.of("username", "it_other", "password", ADMIN_PASSWORD), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETUP_DONE"));
        assertThat(jdbc.queryForObject("SELECT password_hash FROM user_account WHERE id = 1", String.class)).startsWith("pbkdf2").doesNotContain(ADMIN_PASSWORD);
    }

    @Test
    void managementApisNeedASessionButPublicOnesDoNot() throws Exception {
        send(get(API + "/surveys"), null, null).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        send(get(API + "/account"), null, new Cookie(AuthWeb.COOKIE, "forged")).andExpect(status().isUnauthorized());
        send(get(API + "/public/f/no-such-code"), null, null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("FORM_NOT_FOUND"));
        send(get(API + "/health"), null, null).andExpect(status().isOk());
        send(get(API + "/account"), null, admin).andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("测试管理员"));
    }

    @Test
    void creatorsOnlySeeTheirOwnSurveysAndAdminsDoNotSeeThemEither() throws Exception {
        Cookie alice = register("it_alice");
        send(get(API + "/account"), null, alice).andExpect(jsonPath("$.role").value("creator"));
        String created = text(send(post(API + "/surveys"), Map.of("title", "爱丽丝的问卷", "kind", "survey"), alice).andExpect(status().isCreated()));
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        send(get(API + "/surveys/" + id), null, alice).andExpect(status().isOk());
        send(get(API + "/surveys/" + id), null, admin).andExpect(status().isNotFound());
        send(get(API + "/surveys"), null, admin).andExpect(jsonPath("$.items[?(@.id == " + id + ")]").isEmpty());

        send(post(API + "/auth/register"), Map.of("username", "it_alice", "password", ALICE_PASSWORD), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));
        send(post(API + "/auth/register"), Map.of("username", "it bob!", "password", ALICE_PASSWORD), null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("USERNAME_INVALID"));
        send(post(API + "/auth/register"), Map.of("username", "it_carol", "password", "x-it_carol-2026"), null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));
    }

    @Test
    void loginFailuresDoNotRevealWhichUsernamesExistAndLogoutEndsTheSession() throws Exception {
        register("it_alice");
        String wrong = text(send(post(API + "/auth/login"), Map.of("username", "it_alice", "password", "Wrong-Pass-123"), null)
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED")));
        String unknown = text(send(post(API + "/auth/login"), Map.of("username", "it_nobody", "password", "Wrong-Pass-123"), null)
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("LOGIN_FAILED")));
        assertThat((String) JsonPath.read(unknown, "$.message")).isEqualTo(JsonPath.read(wrong, "$.message"));

        Cookie session = cookie(send(post(API + "/auth/login"), Map.of("username", "it_alice", "password", ALICE_PASSWORD), null).andExpect(status().isOk()));
        send(get(API + "/account"), null, session).andExpect(status().isOk());
        String cleared = send(post(API + "/auth/logout"), null, session).andExpect(status().isNoContent()).andReturn().getResponse().getHeader("Set-Cookie");
        assertThat(cleared).contains("Max-Age=0");
        send(get(API + "/account"), null, session).andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordEndsTheOtherSessions() throws Exception {
        Cookie first = register("it_alice");
        Cookie second = cookie(send(post(API + "/auth/login"), Map.of("username", "it_alice", "password", ALICE_PASSWORD), null).andExpect(status().isOk()));

        send(post(API + "/account/password"), Map.of("oldPassword", "Not-The-Old-1", "newPassword", "Brand-New-Pass-9"), first)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PASSWORD_WRONG"));
        send(post(API + "/account/password"), Map.of("oldPassword", ALICE_PASSWORD, "newPassword", "short"), first)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("PASSWORD_WEAK"));
        send(post(API + "/account/password"), Map.of("oldPassword", ALICE_PASSWORD, "newPassword", "Brand-New-Pass-9"), first)
                .andExpect(status().isNoContent());

        send(get(API + "/account"), null, first).andExpect(status().isOk());
        send(get(API + "/account"), null, second).andExpect(status().isUnauthorized());
        send(post(API + "/auth/login"), Map.of("username", "it_alice", "password", "Brand-New-Pass-9"), null).andExpect(status().isOk());
    }

    @Test
    void adminsManageAccountsButNotThemselves() throws Exception {
        Cookie alice = register("it_alice");
        long aliceId = ((Number) JsonPath.read(text(send(get(API + "/account"), null, alice)), "$.id")).longValue();

        send(get(API + "/admin/users"), null, alice).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        send(post(API + "/scales/import"), Map.of(), alice).andExpect(status().isForbidden());
        send(get(API + "/admin/users"), null, admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].username").value(hasItem("it_alice")))
                .andExpect(jsonPath("$[?(@.username == 'it_alice')].role").value(hasItem("creator")))
                .andExpect(jsonPath("$[0].passwordHash").doesNotExist());

        send(patch(API + "/admin/users/1"), Map.of("disabled", true), admin)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("SELF_UPDATE"));
        send(patch(API + "/admin/users/" + aliceId), Map.of("role", "owner"), admin)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("ROLE_INVALID"));

        send(patch(API + "/admin/users/" + aliceId), Map.of("disabled", true), admin).andExpect(status().isNoContent());
        send(get(API + "/account"), null, alice).andExpect(status().isUnauthorized());
        send(post(API + "/auth/login"), Map.of("username", "it_alice", "password", ALICE_PASSWORD), null)
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        send(patch(API + "/admin/users/" + aliceId), Map.of("disabled", false, "role", "admin"), admin).andExpect(status().isNoContent());
        Cookie again = cookie(send(post(API + "/auth/login"), Map.of("username", "it_alice", "password", ALICE_PASSWORD), null).andExpect(status().isOk()));
        send(get(API + "/admin/users"), null, again).andExpect(status().isOk());
    }

    private Cookie register(String username) throws Exception {
        return cookie(send(post(API + "/auth/register"), Map.of("username", username, "displayName", "爱丽丝", "password", ALICE_PASSWORD), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("creator")));
    }

    private static Cookie cookie(ResultActions result) {
        Cookie cookie = result.andReturn().getResponse().getCookie(AuthWeb.COOKIE);
        assertThat(cookie).isNotNull();
        return new Cookie(AuthWeb.COOKIE, cookie.getValue());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body, Cookie cookie) throws Exception {
        if (cookie != null) {
            request.cookie(cookie);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private static String text(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
