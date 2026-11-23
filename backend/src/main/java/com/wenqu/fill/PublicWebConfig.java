package com.wenqu.fill;

import com.wenqu.core.runtime.RateLimiter;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 填写端公开接口的限流（SEC-01），阈值见 application.yml 的 wenqu.public.rate-limit。
 * 开始作答、自动暂存、分组、配额检查、提交、AI 访谈追问走拦截器；访问密码只数失败次数，在 VerifyGuard 里做。
 *
 * <p>阈值按“一个教室共用一个出口 IP”来定：几十个学生同时扫码填写不能被误拦，脚本刷答卷（每分钟成百上千次）才拦。
 */
@Configuration
public class PublicWebConfig implements WebMvcConfigurer {

    private static final String PUBLIC = "/api/v1/public";

    private final RateLimiter start;
    private final RateLimiter autosave;
    private final RateLimiter submit;
    private final RateLimiter verifyFailures;
    private final RateLimiter interview;

    public PublicWebConfig(@Value("${wenqu.public.rate-limit.start.max-attempts:100}") int startMax,
                           @Value("${wenqu.public.rate-limit.start.window:10m}") Duration startWindow,
                           @Value("${wenqu.public.rate-limit.autosave.max-attempts:600}") int autosaveMax,
                           @Value("${wenqu.public.rate-limit.autosave.window:1m}") Duration autosaveWindow,
                           @Value("${wenqu.public.rate-limit.submit.max-attempts:100}") int submitMax,
                           @Value("${wenqu.public.rate-limit.submit.window:10m}") Duration submitWindow,
                           @Value("${wenqu.public.rate-limit.verify-failures.max-attempts:10}") int verifyMax,
                           @Value("${wenqu.public.rate-limit.verify-failures.window:10m}") Duration verifyWindow,
                           @Value("${wenqu.public.rate-limit.interview.max-attempts:300}") int interviewMax,
                           @Value("${wenqu.public.rate-limit.interview.window:10m}") Duration interviewWindow,
                           @Value("${wenqu.public.rate-limit.max-keys:10000}") int maxKeys) {
        Clock clock = Clock.systemUTC();
        this.start = new RateLimiter(startMax, startWindow, maxKeys, clock);
        this.autosave = new RateLimiter(autosaveMax, autosaveWindow, maxKeys, clock);
        this.submit = new RateLimiter(submitMax, submitWindow, maxKeys, clock);
        this.verifyFailures = new RateLimiter(verifyMax, verifyWindow, maxKeys, clock);
        this.interview = new RateLimiter(interviewMax, interviewWindow, maxKeys, clock);
    }

    @Bean
    VerifyGuard verifyGuard() {
        return new VerifyGuard(verifyFailures);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        String busy = "操作太频繁了，请稍后再试";
        registry.addInterceptor(new PublicRateLimitInterceptor("POST", start, busy))
                .addPathPatterns(PUBLIC + "/f/*/sessions");
        registry.addInterceptor(new PublicRateLimitInterceptor("PUT", autosave, "自动保存太频繁了，答案还在这台设备上，稍后会再保存"))
                .addPathPatterns(PUBLIC + "/sessions/*");
        registry.addInterceptor(new PublicRateLimitInterceptor("POST", submit, busy))
                .addPathPatterns(PUBLIC + "/sessions/*/submit");
        // 走到随机分组时分配（LOG-15）：每人每个随机分组一次，和自动保存共用额度。
        registry.addInterceptor(new PublicRateLimitInterceptor("POST", autosave, busy))
                .addPathPatterns(PUBLIC + "/sessions/*/assign");
        // 配额检查（DST-10）：翻过有配额题的页时一次，和自动保存共用额度。
        registry.addInterceptor(new PublicRateLimitInterceptor("POST", autosave, busy))
                .addPathPatterns(PUBLIC + "/sessions/*/quota");
        // AI 访谈追问（AI-11）：每次都要调模型，单独计数。
        registry.addInterceptor(new PublicRateLimitInterceptor("POST", interview, "追问太频繁了，可以直接继续作答"))
                .addPathPatterns(PUBLIC + "/sessions/*/interview");
    }
}
