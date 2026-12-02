package com.ainativeerp.exception;

/**
 * 审计日志查询和统计的失败。缺记录由控制器按 .NET 返回普通 JSON，不走 ProblemDetails。
 */
public final class AuditFailures {

    private AuditFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权读取审计");
        }
    }

    public static final class BadRequest extends RuntimeException {

        public BadRequest(String message) {
            super(message);
        }
    }
}
