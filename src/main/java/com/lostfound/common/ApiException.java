package com.lostfound.common;

/**
 * 业务异常：携带 HTTP 状态码，由全局异常处理器统一输出。
 */
public class ApiException extends RuntimeException {

    private final int status;

    public ApiException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
