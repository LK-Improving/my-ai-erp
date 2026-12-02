package com.ainativeerp.exception;

/**
 * 订单履约确认和状态的失败。确认失败由控制器按对应的 .NET 动作返回，不走 ProblemDetails。
 */
public final class FulfillmentFailures {

    private FulfillmentFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权读取履约");
        }
    }

    public static final class Missing extends RuntimeException {

        public Missing(String message) {
            super(message);
        }
    }
}
