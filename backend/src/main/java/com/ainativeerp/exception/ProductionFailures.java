package com.ainativeerp.exception;

/**
 * 生产写入和详情的业务失败。状态冲突对应 .NET 的 InvalidOperationException（409）。
 */
public final class ProductionFailures {

    private ProductionFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权读取生产");
        }
    }

    public static final class NotFound extends RuntimeException {

        public NotFound(String message) {
            super(message);
        }
    }

    public static final class Conflict extends RuntimeException {

        public Conflict(String message) {
            super(message);
        }
    }

    public static final class BadRequest extends RuntimeException {

        public BadRequest(String message) {
            super(message);
        }
    }
}
