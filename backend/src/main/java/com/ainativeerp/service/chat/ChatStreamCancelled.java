package com.ainativeerp.service.chat;

/**
 * 客户端断开或主动取消流式生成。调用方不得把已生成的半段写成 assistant 消息。
 */
public class ChatStreamCancelled extends RuntimeException {

    public ChatStreamCancelled() {
        super("客户端已取消");
    }
}
