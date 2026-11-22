package com.wenqu.auth;

/** 一次请求的登录用户。拦截器从会话 Cookie 解析出来，放在请求属性里。 */
public record Principal(long id, String username, String displayName, String role) {

    public static final String ATTRIBUTE = "wenqu.principal";

    public boolean admin() {
        return AuthEntities.ADMIN.equals(role);
    }
}
