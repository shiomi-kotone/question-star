package com.wenqu.common;

import java.util.List;
import org.springframework.http.HttpStatus;

/** 可以直接告诉调用方的业务错误。 */
public class BusinessException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final transient List<?> details;

    public BusinessException(HttpStatus status, String code, String message) {
        this(status, code, message, List.of());
    }

    public BusinessException(HttpStatus status, String code, String message, List<?> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.details = details;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public List<?> details() {
        return details;
    }
}
