package com.ainativeerp.exception;

/**
 * 导入导出的失败。空文件由控制器按 .NET 返回普通 JSON。
 */
public final class ExchangeFailures {

    private ExchangeFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权读取导入导出");
        }
    }

    public static final class BadRequest extends RuntimeException {

        public BadRequest(String message) {
            super(message);
        }
    }
}
