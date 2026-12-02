package com.ainativeerp.exception;

/**
 * Agent 事件与追踪接口的业务异常。
 */
public final class AgentFailures {

    private AgentFailures() {
    }

    public static final class AccessDenied extends RuntimeException {
        public AccessDenied() {
            super("无权访问 Agent 观测接口");
        }
    }
}
