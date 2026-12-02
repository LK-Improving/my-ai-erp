package com.ainativeerp.exception;

import java.util.UUID;

public final class SalesOrderFailures {

    private SalesOrderFailures() {
    }

    public static final class AccessDenied extends RuntimeException {
        public AccessDenied() {
            super("无权读取销售订单");
        }
    }

    public static final class NotFound extends RuntimeException {
        public NotFound() {
            super("订单不存在");
        }
    }

    /** 履约查询未命中当前租户的未删除订单。说明只带回请求里的订单标识，不带单号。 */
    public static final class Unavailable extends RuntimeException {
        public Unavailable(UUID orderId) {
            super("订单不存在: " + orderId);
        }
    }

    public static final class BadDate extends RuntimeException {
        public BadDate() {
            super("日期格式或区间无效");
        }
    }

    public static final class BadRequest extends RuntimeException {
        public BadRequest(String message) {
            super(message);
        }
    }

    public static final class Conflict extends RuntimeException {
        public Conflict(String message) {
            super(message);
        }
    }
}
