package com.ainativeerp.service.chat;

/** 对话历史的一条消息，角色为 user / assistant / system。 */
public record ChatTurn(String role, String content) {
}
