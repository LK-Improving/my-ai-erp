package com.ainativeerp.model.chat.vo;

/** 只带 success/message 的响应，用于删除会话和清空历史。 */
public record MessageResponse(boolean success, String message) {
}
