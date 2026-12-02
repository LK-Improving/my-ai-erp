package com.ainativeerp.exception;

/**
 * 工具审批待办、详情、通过和驳回的失败。控制器按 .NET 返回 ApiResponse，不走 ProblemDetails。
 */
public final class ApprovalFailures {

    private ApprovalFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权访问");
        }
    }

    public static final class NotFound extends RuntimeException {

        public NotFound(String message) {
            super(message);
        }
    }

    public static final class Invalid extends RuntimeException {

        public Invalid(String message) {
            super(message);
        }
    }
}
