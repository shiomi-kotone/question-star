package com.wenqu.share;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 只读分享链接（RPT-05）：管理接口要登录；/public/shares/{token} 不用登录。 */
@RestController
@RequestMapping("/api/v1")
public class ShareController {

    private final ShareService shares;

    public ShareController(ShareService shares) {
        this.shares = shares;
    }

    public record CreateRequest(Boolean excludeFlagged) {}

    @PostMapping("/surveys/{id}/shares")
    @ResponseStatus(HttpStatus.CREATED)
    public ShareService.Created create(@PathVariable Long id, @RequestBody(required = false) CreateRequest request) {
        return shares.create(id, request != null && Boolean.TRUE.equals(request.excludeFlagged()));
    }

    @GetMapping("/surveys/{id}/shares")
    public List<ShareService.Share> list(@PathVariable Long id) {
        return shares.list(id);
    }

    @DeleteMapping("/surveys/{id}/shares/{shareId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable Long id, @PathVariable long shareId) {
        shares.revoke(id, shareId);
    }

    @GetMapping("/public/shares/{token}")
    public Map<String, Object> view(@PathVariable String token) {
        return shares.view(token);
    }
}
