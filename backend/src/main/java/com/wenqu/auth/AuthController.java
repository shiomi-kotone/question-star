package com.wenqu.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.auth.AuthService.Login;
import com.wenqu.auth.AuthService.Status;
import com.wenqu.auth.AuthService.UserView;
import com.wenqu.common.CurrentUser;
import com.wenqu.core.auth.PasswordPolicy;
import com.wenqu.survey.SurveyEntities.SurveyRow;
import com.wenqu.survey.SurveyMappers.SurveyMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录和账号（ACC-01、ACC-02、ACC-04）。/auth 下不要求登录；/account 和 /admin 经过 AuthInterceptor。
 */
@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthService auth;
    private final AuthWeb web;
    private final AuthWeb.LoginGuard guard;
    private final CurrentUser user;
    private final SurveyMapper surveys;

    public AuthController(AuthService auth, AuthWeb web, AuthWeb.LoginGuard guard, CurrentUser user, SurveyMapper surveys) {
        this.auth = auth;
        this.web = web;
        this.guard = guard;
        this.user = user;
        this.surveys = surveys;
    }

    @GetMapping("/auth/status")
    public Status status() {
        return auth.status();
    }

    /** 密码强度提示（ACC-01），前端输入时调用；不记录、不存储。 */
    @PostMapping("/auth/password-strength")
    public PasswordPolicy.Check strength(@RequestBody PasswordProbe probe) {
        return PasswordPolicy.check(probe.password(), probe.username());
    }

    @PostMapping("/auth/setup")
    public ResponseEntity<Principal> setup(@Valid @RequestBody Credentials request) {
        return withCookie(auth.setup(request.username(), request.displayName(), request.password()));
    }

    @PostMapping("/auth/register")
    public ResponseEntity<Principal> register(@Valid @RequestBody Credentials request) {
        return withCookie(auth.register(request.username(), request.displayName(), request.password()));
    }

    @PostMapping("/auth/login")
    public ResponseEntity<Principal> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return withCookie(guard.attempt(http.getRemoteAddr(), () -> auth.login(request.username(), request.password())));
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest http) {
        auth.logout(AuthWeb.token(http));
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, web.clearedCookie().toString()).build();
    }

    @GetMapping("/account")
    public Principal account() {
        return user.principal();
    }

    @PostMapping("/account/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody PasswordChange request, HttpServletRequest http) {
        auth.changePassword(user.id(), AuthWeb.token(http), request.oldPassword(), request.newPassword());
    }

    /** ACC-02：管理员看全部账号和各自的问卷数，不看别人的问卷内容和答卷。 */
    @GetMapping("/admin/users")
    public List<UserView> users() {
        user.requireAdmin();
        Map<Long, Long> counts = new HashMap<>();
        surveys.selectList(Wrappers.<SurveyRow>lambdaQuery().select(SurveyRow::getOwnerId).isNull(SurveyRow::getDeletedAt))
                .forEach(row -> counts.merge(row.getOwnerId(), 1L, Long::sum));
        return auth.users(counts);
    }

    @PatchMapping("/admin/users/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateUser(@PathVariable long id, @RequestBody UserUpdate request) {
        auth.updateUser(user.requireAdmin().id(), id, request.role(), request.disabled());
    }

    private ResponseEntity<Principal> withCookie(Login login) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, web.sessionCookie(login.token(), auth.sessionLife()).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(login.principal());
    }

    public record Credentials(@NotNull @Size(max = 64) String username, @Size(max = 64) String displayName, @NotNull @Size(max = 256) String password) {}

    public record LoginRequest(@NotNull @Size(max = 64) String username, @NotNull @Size(max = 256) String password) {}

    public record PasswordChange(@NotNull @Size(max = 256) String oldPassword, @NotNull @Size(max = 256) String newPassword) {}

    public record PasswordProbe(@Size(max = 256) String password, @Size(max = 64) String username) {}

    public record UserUpdate(String role, Boolean disabled) {}
}
