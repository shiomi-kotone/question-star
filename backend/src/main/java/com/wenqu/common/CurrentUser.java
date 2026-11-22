package com.wenqu.common;

import com.wenqu.auth.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * 当前登录用户（ACC-01）。管理接口都经过 AuthInterceptor，它把会话解析成 {@link Principal} 放进请求属性，这里只读取。
 * 拿不到时说明请求没经过拦截器（比如公开接口误调了它），按未登录处理。
 */
@Component
public class CurrentUser {

    public long id() {
        return principal().id();
    }

    public Principal principal() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        Object principal = attributes == null ? null : attributes.getAttribute(Principal.ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (principal instanceof Principal found) {
            return found;
        }
        throw new BusinessException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录");
    }

    /** ACC-02：只有管理员能做的事，比如导入量表、管理账号。 */
    public Principal requireAdmin() {
        Principal principal = principal();
        if (!principal.admin()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "只有管理员可以这样做");
        }
        return principal;
    }
}
