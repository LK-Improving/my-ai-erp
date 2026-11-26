package com.ainativeerp.exception;

public final class SalesSnapshotFailures {

    private SalesSnapshotFailures() {
    }

    public static final class AccessDenied extends RuntimeException {
        public AccessDenied() {
            super("无权读取全局销售快照");
        }
    }

    public static final class NotFound extends RuntimeException {
        public NotFound() {
            super("暂无销售看板数据");
        }
    }
}
