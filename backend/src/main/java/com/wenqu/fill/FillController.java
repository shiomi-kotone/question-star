package com.wenqu.fill;

import com.wenqu.fill.FillService.PublicForm;
import com.wenqu.fill.FillService.SessionView;
import com.wenqu.fill.FillService.SubmitResult;
import com.wenqu.fill.FillService.Verified;
import com.wenqu.fill.ReceiptService.Issued;
import com.wenqu.fill.ReceiptService.Lookup;
import com.wenqu.fill.ReceiptService.Resume;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 这组接口不需要登录，只用于填写端。回执码一律放在请求体里，不进 URL，避免留在访问日志和浏览器历史里。
 * 访问密码通过后的通行令牌（DST-07）放在请求头 X-Pass-Token 里，同样不进 URL。
 * <p>对应功能：ACC-03 匿名填写。
 */
@RestController
@RequestMapping("/api/v1/public")
public class FillController {

    public static final String PASS_HEADER = "X-Pass-Token";
    private static final String UUID_PATTERN = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";

    private final FillService service;
    private final ReceiptService receipts;
    private final VerifyGuard verifyGuard;

    public FillController(FillService service, ReceiptService receipts, VerifyGuard verifyGuard) {
        this.service = service;
        this.receipts = receipts;
        this.verifyGuard = verifyGuard;
    }

    @GetMapping("/f/{code}")
    public PublicForm form(@PathVariable String code, @RequestHeader(value = PASS_HEADER, required = false) String pass,
                           @RequestParam(value = "invite", required = false) String invite,
                           @RequestParam(value = "session", required = false) String session) {
        return service.form(code, pass, invite, session);
    }

    /** DST-07：校验访问密码，返回短期通行令牌。按 IP 数失败次数限流，只信 getRemoteAddr。 */
    @PostMapping("/f/{code}/verify")
    public Verified verify(@PathVariable String code, @RequestBody VerifyRequest request, HttpServletRequest http) {
        return verifyGuard.attempt(http.getRemoteAddr(), () -> service.verify(code, request.password()));
    }

    @PostMapping("/f/{code}/sessions")
    public SessionView start(@PathVariable String code, @Valid @RequestBody StartRequest request,
                             @RequestHeader(value = PASS_HEADER, required = false) String pass) {
        return service.start(code, request.clientToken(), request.hidden(), request.deviceId(), pass, request.invite());
    }

    @GetMapping("/sessions/{sessionId}")
    public SessionView session(@PathVariable String sessionId) {
        return service.session(sessionId);
    }

    @PutMapping("/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void autosave(@PathVariable String sessionId, @Valid @RequestBody AutosaveRequest request) {
        service.autosave(sessionId, request.answers());
    }

    /** LOG-15：走到随机分组时分配，返回这份答卷的全部分配结果。 */
    @PostMapping("/sessions/{sessionId}/assign")
    public Map<String, Object> assign(@PathVariable String sessionId, @Valid @RequestBody AutosaveRequest request) {
        return Map.of("assignments", service.assign(sessionId, request.answers()));
    }

    @PostMapping("/sessions/{sessionId}/submit")
    public SubmitResult submit(@PathVariable String sessionId, @Valid @RequestBody SubmitRequest request) {
        HumanCheck check = request.humanCheck();
        return service.submit(sessionId, request.answers(), request.path(), request.durationMs(), check == null ? null : check.challenge(),
                check == null ? null : check.nonce());
    }

    /** SEC-02：领一道人机验证题（工作量证明），问卷没开时 required 为 false。 */
    /** 配额（DST-10）：翻过有配额题的页之前问一次，名额满了就结束作答。 */
    @PostMapping("/sessions/{sessionId}/quota")
    public FillService.QuotaResult quota(@PathVariable String sessionId, @Valid @RequestBody AutosaveRequest request) {
        return service.checkQuota(sessionId, request.answers());
    }

    @GetMapping("/sessions/{sessionId}/challenge")
    public FillService.HumanChallenge challenge(@PathVariable String sessionId) {
        return service.challenge(sessionId);
    }

    /** FIL-14：作答中换设备，发一个新码，旧码失效。 */
    @PostMapping("/sessions/{sessionId}/receipt")
    public Issued issueReceipt(@PathVariable String sessionId) {
        return receipts.issueForSession(sessionId);
    }

    @PostMapping("/sessions/resume")
    public Resume resume(@RequestBody ReceiptRequest request) {
        return receipts.resume(request.code());
    }

    @PostMapping("/receipts/lookup")
    public Lookup lookup(@RequestBody ReceiptRequest request) {
        return receipts.lookup(request.code());
    }

    /** FIL-15 */
    @PostMapping("/receipts/withdraw")
    public Lookup withdraw(@RequestBody ReceiptRequest request) {
        return receipts.withdraw(request.code());
    }

    /** 不在这里校验格式：格式不对和找不到返回同样的 404。 */
    public record ReceiptRequest(String code) {}

    /** 不在这里校验长度：太短、为空和不对返回同样的 401。 */
    public record VerifyRequest(String password) {}

    /** invite 是名单链接的个人码（DST-12），公开链接不传。 */
    public record StartRequest(@NotNull @Pattern(regexp = UUID_PATTERN) String clientToken, Map<String, Object> hidden, @Size(max = 128) String deviceId,
                               @Size(max = 32) String invite) {}

    public record AutosaveRequest(@NotNull Map<String, Object> answers) {}

    public record SubmitRequest(@NotNull Map<String, Object> answers, List<String> path, @PositiveOrZero Long durationMs, HumanCheck humanCheck) {}

    public record HumanCheck(String challenge, String nonce) {}
}
