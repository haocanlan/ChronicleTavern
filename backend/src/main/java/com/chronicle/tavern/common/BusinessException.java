package com.chronicle.tavern.common;

import org.springframework.http.HttpStatus;

public class BusinessException extends RuntimeException {

    public static final String ERROR_CODE_MODEL_NOT_CONFIGURED = "MODEL_NOT_CONFIGURED";

    private final HttpStatus status;
    private final String errorCode;

    public BusinessException(HttpStatus status, String message) {
        this(status, null, message);
    }

    public BusinessException(HttpStatus status, String errorCode, String message) {
        super(message);
        this.status = status;
        this.errorCode = errorCode;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public static BusinessException badRequest(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, message);
    }

    public static BusinessException modelNotConfigured(String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, ERROR_CODE_MODEL_NOT_CONFIGURED, message);
    }

    public static BusinessException unauthorized(String message) {
        return new BusinessException(HttpStatus.UNAUTHORIZED, message);
    }

    public static BusinessException forbidden(String message) {
        return new BusinessException(HttpStatus.FORBIDDEN, message);
    }

    public static BusinessException notFound(String message) {
        return new BusinessException(HttpStatus.NOT_FOUND, message);
    }

    public static BusinessException conflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT, message);
    }
}
