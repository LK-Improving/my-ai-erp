package com.ainativeerp.service.masterdata;

/**
 * 主数据只读的业务失败。由控制器写成 ApiResponse，不落到销售试点的 problem 体。
 */
public final class MasterDataFailures {

    private MasterDataFailures() {
    }

    public static final class Forbidden extends RuntimeException {

        public Forbidden() {
            super("无权访问");
        }
    }

    public static final class NotFound extends RuntimeException {

        public NotFound(String message) {
            super(message);
        }
    }

    public static final class BadRequest extends RuntimeException {

        public BadRequest(String message) {
            super(message);
        }
    }
}
