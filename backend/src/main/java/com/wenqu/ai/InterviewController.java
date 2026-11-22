package com.wenqu.ai;

import com.wenqu.ai.InterviewService.Conversation;
import com.wenqu.ai.InterviewService.Reply;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 访谈题的追问（AI-11）。填写端的接口不需要登录，凭会话编号调用，和自动暂存一样；按 IP 限流见 PublicWebConfig。
 * 预览接口读草稿，权限同其他 AI 接口。
 */
@RestController
@RequestMapping("/api/v1")
public class InterviewController {

    private final InterviewService interviews;

    public InterviewController(InterviewService interviews) {
        this.interviews = interviews;
    }

    @PostMapping("/public/sessions/{sessionId}/interview")
    public Reply ask(@PathVariable String sessionId, @Valid @RequestBody InterviewRequest request) {
        return interviews.ask(sessionId, request.conversation());
    }

    @PostMapping("/ai/surveys/{id}/interview-preview")
    public Reply preview(@PathVariable Long id, @Valid @RequestBody InterviewRequest request) {
        return interviews.preview(id, request.conversation());
    }

    /** 长度的细则（按字数）由 core.ai.InterviewAnswer 校验，这里只挡异常大的请求。 */
    public record InterviewRequest(@NotBlank @Size(max = 64) String itemId, @Size(max = 4000) String text,
            @Size(max = 3) List<Map<String, Object>> turns) {
        Conversation conversation() {
            return new Conversation(itemId, text, turns);
        }
    }
}
