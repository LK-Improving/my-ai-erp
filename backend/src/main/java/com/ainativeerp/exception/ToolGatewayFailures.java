package com.ainativeerp.exception;

/**
 * 工具网关的失败类型。允许名单拒绝走 403；工具执行错误由 ToolResult.errorCode 表达，不抛异常。
 */
public final class ToolGatewayFailures {

    private ToolGatewayFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权读取工具清单");
        }

        public AccessDenied(String message) {
            super(message);
        }
    }
}
