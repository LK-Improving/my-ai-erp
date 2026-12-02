package com.ainativeerp.exception;

/**
 * 聊天失败类型。AccessDenied 用于允许名单之外的身份；ModelUnavailable 表示模型配置缺失或调用不可用。
 */
public final class ChatFailures {

    private ChatFailures() {
    }

    public static final class AccessDenied extends RuntimeException {

        public AccessDenied() {
            super("无权读取模型配置");
        }
    }

    public static final class ChatAccessDenied extends RuntimeException {

        public ChatAccessDenied() {
            super("无权访问聊天");
        }
    }

    public static final class ModelUnavailable extends RuntimeException {

        public ModelUnavailable(String message) {
            super(message);
        }

        public ModelUnavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
