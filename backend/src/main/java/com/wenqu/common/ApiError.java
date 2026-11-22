package com.wenqu.common;

import java.util.List;
import java.util.UUID;

/** 统一错误格式，字段含义见 docs/接口约定.md。 */
public record ApiError(String code, String message, List<?> details, String traceId) {

    public static ApiError of(String code, String message, List<?> details) {
        return new ApiError(code, message, details == null ? List.of() : details, UUID.randomUUID().toString());
    }
}
