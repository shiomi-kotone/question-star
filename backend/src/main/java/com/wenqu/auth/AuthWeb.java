package com.wenqu.auth;

import com.wenqu.core.runtime.RateLimiter;
import com.wenqu.fill.RateLimitedException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 管理接口的登录检查（ACC-01）：/api/v1 下除了公开的填写接口、登录接口和健康检查，都要带有效的会话 Cookie。
 * 权限（只能看自己的问卷、管理员才能做的事）由 SurveyAccess 和 CurrentUser.requireAdmin 判断。
 */
@Configuration
public class AuthWeb implements WebMvcConfigurer {

    public static final String COOKIE = "wenqu_session";
    /** Cookie 只发给接口，页面和静态资源的请求不带。 */
    public static final String COOKIE_PATH = "/api";
    private static final String API = "/api/v1";

    private final AuthService auth;
    private final boolean secureCookie;
    private final int loginFailures;
    private final Duration loginWindow;

    public AuthWeb(AuthService auth,
                   @Value("${wenqu.auth.secure-cookie:false}") boolean secureCookie,
                   @Value("${wenqu.auth.login-failures.max-attempts:20}") int loginFailures,
                   @Value("${wenqu.auth.login-failures.window:10m}") Duration loginWindow) {
        this.auth = auth;
        this.secureCookie = secureCookie;
        this.loginFailures = loginFailures;
        this.loginWindow = loginWindow;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new Interceptor(auth))
                .addPathPatterns(API + "/**")
                .excludePathPatterns(API + "/public/**", API + "/auth/**", API + "/health", API + "/health/**");
    }

    /** 登录失败按来源 IP 计数，和访问密码（DST-07）的 VerifyGuard 同一个思路：只数失败，成功的不占名额。 */
    @Bean
    public LoginGuard loginGuard() {
        return new LoginGuard(new RateLimiter(loginFailures, loginWindow, 10_000, Clock.systemUTC()));
    }

    /** 令牌放进 HttpOnly Cookie：页面脚本读不到；SameSite=Lax 让别的网站发起的 POST 不带它。 */
    public ResponseCookie sessionCookie(String token, Duration life) {
        return ResponseCookie.from(COOKIE, token).httpOnly(true).secure(secureCookie).sameSite("Lax").path(COOKIE_PATH).maxAge(life).build();
    }

    public ResponseCookie clearedCookie() {
        return ResponseCookie.from(COOKIE, "").httpOnly(true).secure(secureCookie).sameSite("Lax").path(COOKIE_PATH).maxAge(0).build();
    }

    public static String token(HttpServletRequest request) {
        if (request.getCookies() == null) {
            return null;
        }
        for (Cookie cookie : request.getCookies()) {
            if (COOKIE.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    static final class Interceptor implements HandlerInterceptor {
        private final AuthService auth;

        Interceptor(AuthService auth) {
            this.auth = auth;
        }

        @Override
        public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
            if ("OPTIONS".equals(request.getMethod())) {
                return true;
            }
            Principal principal = auth.resolve(token(request));
            if (principal == null) {
                throw new com.wenqu.common.BusinessException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录");
            }
            request.setAttribute(Principal.ATTRIBUTE, principal);
            return true;
        }
    }

    public static final class LoginGuard {
        private final RateLimiter failures;

        LoginGuard(RateLimiter failures) {
            this.failures = failures;
        }

        public <T> T attempt(String address, Supplier<T> login) {
            RateLimiter.Decision decision = failures.peek(address);
            if (!decision.allowed()) {
                throw new RateLimitedException(decision.retryAfterSeconds(), "登录失败次数太多，请稍后再试");
            }
            try {
                return login.get();
            } catch (com.wenqu.common.BusinessException e) {
                if ("LOGIN_FAILED".equals(e.code())) {
                    failures.tryAcquire(address);
                }
                throw e;
            }
        }
    }

}
