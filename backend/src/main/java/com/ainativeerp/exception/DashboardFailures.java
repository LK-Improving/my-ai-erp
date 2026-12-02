package com.ainativeerp.exception;

public final class DashboardFailures {

    private DashboardFailures() {
    }

    public static final class AccessDenied extends RuntimeException {
        public AccessDenied() {
            super("无权读取工作台");
        }
    }

    public static final class NotFound extends RuntimeException {
        public NotFound() {
            super("暂无工作台数据");
        }
    }

    public static final class Missing extends RuntimeException {
        public Missing(String message) {
            super(message);
        }
    }

    public static final class BadDate extends RuntimeException {
        public BadDate(String message) {
            super(message);
        }
    }
}
