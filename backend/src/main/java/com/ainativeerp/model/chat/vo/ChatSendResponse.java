package com.ainativeerp.model.chat.vo;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * POST /api/chat/send 的响应，字段与 .NET ChatResponse 一致（camelCase）。
 * 失败时保留 success=false 与 errorMessage，不写历史。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatSendResponse(
        boolean success,
        String conversationId,
        String message,
        Instant timestamp,
        List<String> suggestions,
        String errorMessage) {
}
