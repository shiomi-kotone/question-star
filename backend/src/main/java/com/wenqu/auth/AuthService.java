package com.wenqu.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.wenqu.auth.AuthEntities.SessionMapper;
import com.wenqu.auth.AuthEntities.SessionRow;
import com.wenqu.auth.AuthEntities.UserMapper;
import com.wenqu.auth.AuthEntities.UserRow;
import com.wenqu.common.BusinessException;
import com.wenqu.core.auth.PasswordPolicy;
import com.wenqu.core.runtime.AccessPassword;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录、注册和会话（ACC-01、ACC-02）。
 *
 * <pre>
 * 初始化  V2 的本机用户（id 1）还没有密码时，第一个人给它设置用户名和密码，它成为管理员，登录前的问卷仍归它。
 *         没初始化之前不能注册，免得演示数据没有主人
 * 注册    默认开放（wenqu.auth.registration-open），注册的都是创建者
 * 密码    PasswordPolicy 至少“中”；存储用和访问密码同一套 PBKDF2（AccessPassword）
 * 会话    随机 32 字节令牌放在 HttpOnly、SameSite=Lax 的 Cookie 里，数据库只存 SHA-256；7 天后过期，
 *         退出、改密码（保留当前会话）、被停用时作废
 * 登录失败 用户名不存在和密码不对给同一句话，不暴露哪些用户名存在
 * </pre>
 */
@Service
public class AuthService {

    public static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_.-]{3,32}$");
    public static final int DISPLAY_NAME_MAX = 32;
    private static final long LOCAL_USER = 1L;
    private static final Duration SEEN_UPDATE = Duration.ofMinutes(5);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String DUMMY_HASH = AccessPassword.hash("not-a-real-password", RANDOM);

    private final UserMapper users;
    private final SessionMapper sessions;
    private final Duration sessionLife;
    private final boolean registrationOpen;
    private final Clock clock;

    @Autowired
    public AuthService(UserMapper users, SessionMapper sessions,
                       @Value("${wenqu.auth.session-days:7}") int sessionDays,
                       @Value("${wenqu.auth.registration-open:true}") boolean registrationOpen) {
        this(users, sessions, Duration.ofDays(sessionDays), registrationOpen, Clock.systemDefaultZone());
    }

    AuthService(UserMapper users, SessionMapper sessions, Duration sessionLife, boolean registrationOpen, Clock clock) {
        this.users = users;
        this.sessions = sessions;
        this.sessionLife = sessionLife;
        this.registrationOpen = registrationOpen;
        this.clock = clock;
    }

    public record Status(boolean setupRequired, boolean registrationOpen) {}

    /** 登录成功：给浏览器的令牌和用户信息。令牌只出现在这一次响应的 Cookie 里。 */
    public record Login(String token, Principal principal) {}

    public Duration sessionLife() {
        return sessionLife;
    }

    public Status status() {
        return new Status(setupRequired(), registrationOpen);
    }

    /** 还没有任何能登录的管理员：本机用户还没设置密码。 */
    public boolean setupRequired() {
        return !users.exists(Wrappers.<UserRow>lambdaQuery()
                .eq(UserRow::getRole, AuthEntities.ADMIN)
                .ne(UserRow::getPasswordHash, AuthEntities.NO_PASSWORD));
    }

    @Transactional
    public Login setup(String username, String displayName, String password) {
        UserRow local = users.selectOne(Wrappers.<UserRow>lambdaQuery().eq(UserRow::getId, LOCAL_USER).last("for update"));
        if (!setupRequired() || local == null || !AuthEntities.NO_PASSWORD.equals(local.getPasswordHash())) {
            throw new BusinessException(HttpStatus.CONFLICT, "SETUP_DONE", "已经初始化过了，请直接登录");
        }
        String name = requireUsername(username);
        requireStrong(password, name);
        try {
            users.update(Wrappers.<UserRow>lambdaUpdate()
                    .eq(UserRow::getId, LOCAL_USER)
                    .set(UserRow::getUsername, name)
                    .set(UserRow::getDisplayName, displayName(displayName, name))
                    .set(UserRow::getPasswordHash, AccessPassword.hash(password, RANDOM))
                    .set(UserRow::getRole, AuthEntities.ADMIN)
                    .set(UserRow::getDisabledAt, null));
        } catch (DuplicateKeyException e) {
            throw usernameTaken();
        }
        return startSession(users.selectById(LOCAL_USER));
    }

    @Transactional
    public Login register(String username, String displayName, String password) {
        if (setupRequired()) {
            throw new BusinessException(HttpStatus.CONFLICT, "SETUP_REQUIRED", "系统还没有初始化，请先设置管理员账号");
        }
        if (!registrationOpen) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "REGISTRATION_CLOSED", "暂不开放注册，请联系管理员");
        }
        String name = requireUsername(username);
        requireStrong(password, name);
        UserRow user = new UserRow();
        user.setUsername(name);
        user.setDisplayName(displayName(displayName, name));
        user.setPasswordHash(AccessPassword.hash(password, RANDOM));
        user.setRole(AuthEntities.CREATOR);
        try {
            users.insert(user);
        } catch (DuplicateKeyException e) {
            throw usernameTaken();
        }
        return startSession(users.selectById(user.getId()));
    }

    /** 失败时统一抛 LOGIN_FAILED（401），由 LoginGuard 计数。 */
    @Transactional
    public Login login(String username, String password) {
        UserRow user = username == null ? null : users.selectOne(Wrappers.<UserRow>lambdaQuery().eq(UserRow::getUsername, username.trim()));
        // 用户名不存在时也算一次哈希，响应时间不暴露哪些用户名存在。
        String stored = user == null ? DUMMY_HASH : user.getPasswordHash();
        boolean matched = AccessPassword.matches(password == null ? "" : password, stored);
        if (user == null || !matched) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "LOGIN_FAILED", "用户名或密码不对");
        }
        if (user.getDisabledAt() != null) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "这个账号已停用，请联系管理员");
        }
        return startSession(user);
    }

    public void logout(String token) {
        if (token != null && !token.isBlank()) {
            sessions.delete(Wrappers.<SessionRow>lambdaQuery().eq(SessionRow::getTokenHash, hash(token)));
        }
    }

    /** 拦截器调用：令牌有效、没过期、账号没停用时返回用户，否则 null。最近使用时间至多每 5 分钟写一次。 */
    public Principal resolve(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        SessionRow session = sessions.selectOne(Wrappers.<SessionRow>lambdaQuery().eq(SessionRow::getTokenHash, hash(token)));
        LocalDateTime now = LocalDateTime.now(clock);
        if (session == null || !session.getExpiresAt().isAfter(now)) {
            return null;
        }
        UserRow user = users.selectById(session.getUserId());
        if (user == null || user.getDisabledAt() != null) {
            return null;
        }
        if (session.getLastSeenAt() == null || session.getLastSeenAt().plus(SEEN_UPDATE).isBefore(now)) {
            sessions.update(Wrappers.<SessionRow>lambdaUpdate().eq(SessionRow::getId, session.getId()).set(SessionRow::getLastSeenAt, now));
        }
        return principal(user);
    }

    /** ACC-04：登录后改密码。原密码要对；改完后作废这个账号的其他会话，当前会话保留。 */
    @Transactional
    public void changePassword(long userId, String currentToken, String oldPassword, String newPassword) {
        UserRow user = users.selectById(userId);
        if (user == null || !AccessPassword.matches(oldPassword == null ? "" : oldPassword, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PASSWORD_WRONG", "原密码不对");
        }
        requireStrong(newPassword, user.getUsername());
        users.update(Wrappers.<UserRow>lambdaUpdate().eq(UserRow::getId, userId).set(UserRow::getPasswordHash, AccessPassword.hash(newPassword, RANDOM)));
        sessions.delete(Wrappers.<SessionRow>lambdaQuery()
                .eq(SessionRow::getUserId, userId)
                .ne(SessionRow::getTokenHash, hash(currentToken == null ? "" : currentToken)));
    }

    // ---------- 管理员（ACC-02） ----------

    public record UserView(long id, String username, String displayName, String role, boolean disabled, LocalDateTime createdAt, LocalDateTime lastLoginAt,
            long surveys) {}

    public List<UserView> users(Map<Long, Long> surveyCounts) {
        return users.selectList(Wrappers.<UserRow>lambdaQuery().orderByAsc(UserRow::getId)).stream()
                .map(user -> new UserView(user.getId(), user.getUsername(), user.getDisplayName(), user.getRole(), user.getDisabledAt() != null,
                        user.getCreatedAt(), user.getLastLoginAt(), surveyCounts.getOrDefault(user.getId(), 0L)))
                .toList();
    }

    /** 改角色或停用。不能改自己，免得最后一个管理员把自己锁在外面；停用时作废这个账号的全部会话。 */
    @Transactional
    public void updateUser(long actorId, long userId, String role, Boolean disabled) {
        if (actorId == userId) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "SELF_UPDATE", "不能修改自己的角色或停用自己");
        }
        UserRow user = users.selectById(userId);
        if (user == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "找不到这个账号");
        }
        if (role != null && !AuthEntities.ADMIN.equals(role) && !AuthEntities.CREATOR.equals(role)) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "ROLE_INVALID", "角色只能是 creator 或 admin");
        }
        // updateById 会跳过值为 null 的字段，恢复账号（停用时间清空）要显式写 set。
        users.update(Wrappers.<UserRow>lambdaUpdate()
                .eq(UserRow::getId, userId)
                .set(role != null, UserRow::getRole, role)
                .set(disabled != null, UserRow::getDisabledAt, Boolean.TRUE.equals(disabled) ? LocalDateTime.now(clock) : null));
        if (Boolean.TRUE.equals(disabled)) {
            sessions.delete(Wrappers.<SessionRow>lambdaQuery().eq(SessionRow::getUserId, userId));
        }
    }

    // ---------- 内部 ----------

    private Login startSession(UserRow user) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime now = LocalDateTime.now(clock);
        SessionRow session = new SessionRow();
        session.setUserId(user.getId());
        session.setTokenHash(hash(token));
        session.setLastSeenAt(now);
        session.setExpiresAt(now.plus(sessionLife));
        sessions.insert(session);
        users.update(Wrappers.<UserRow>lambdaUpdate().eq(UserRow::getId, user.getId()).set(UserRow::getLastLoginAt, now));
        // 顺手清掉过期的会话，表不会一直变大。
        sessions.delete(Wrappers.<SessionRow>lambdaQuery().lt(SessionRow::getExpiresAt, now));
        return new Login(token, principal(user));
    }

    private static Principal principal(UserRow user) {
        return new Principal(user.getId(), user.getUsername(), user.getDisplayName(), user.getRole());
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String requireUsername(String username) {
        String name = username == null ? "" : username.trim();
        if (!USERNAME.matcher(name).matches()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "USERNAME_INVALID", "用户名要 3～32 个字符，只能用英文字母、数字和 _ . -");
        }
        return name;
    }

    private static void requireStrong(String password, String username) {
        PasswordPolicy.Check check = PasswordPolicy.check(password, username);
        if (!check.acceptable()) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "PASSWORD_WEAK", "密码太弱：" + String.join("；", check.problems()), check.problems());
        }
    }

    private static String displayName(String displayName, String username) {
        String name = displayName == null ? "" : displayName.trim();
        if (name.isEmpty()) {
            return username;
        }
        return name.length() > DISPLAY_NAME_MAX ? name.substring(0, DISPLAY_NAME_MAX) : name;
    }

    private static BusinessException usernameTaken() {
        return new BusinessException(HttpStatus.CONFLICT, "USERNAME_TAKEN", "这个用户名已经有人用了");
    }
}
