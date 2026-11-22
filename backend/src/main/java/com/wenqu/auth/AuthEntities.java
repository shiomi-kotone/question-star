package com.wenqu.auth;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import lombok.Data;
import org.apache.ibatis.annotations.Mapper;

/** 账号和登录会话（ACC-01、ACC-02）。 */
public final class AuthEntities {

    private AuthEntities() {}

    public static final String CREATOR = "creator";
    public static final String ADMIN = "admin";
    /** V2 的本机用户没有密码时存的值，任何密码都对不上。 */
    public static final String NO_PASSWORD = "!";

    @Data
    @TableName("user_account")
    public static class UserRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private String username;
        private String passwordHash;
        private String displayName;
        private String role;
        private LocalDateTime disabledAt;
        private LocalDateTime lastLoginAt;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;
    }

    @Data
    @TableName("user_session")
    public static class SessionRow {
        @TableId(type = IdType.AUTO)
        private Long id;

        private Long userId;
        private String tokenHash;
        private LocalDateTime createdAt;
        private LocalDateTime lastSeenAt;
        private LocalDateTime expiresAt;
    }

    @Mapper
    public interface UserMapper extends BaseMapper<UserRow> {}

    @Mapper
    public interface SessionMapper extends BaseMapper<SessionRow> {}
}
