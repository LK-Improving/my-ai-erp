package com.ainativeerp.exception;

/**
 * AI 预警的失败。缺规则或记录按 .NET 抛普通异常，由通用处理器写成 500。
 */
public final class AiAlertFailures {

    private AiAlertFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权访问");
        }
    }
}
