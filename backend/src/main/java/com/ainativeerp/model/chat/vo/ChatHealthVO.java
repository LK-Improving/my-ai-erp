package com.ainativeerp.model.chat.vo;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * GET /api/chat/health 的响应。只暴露 provider/model/endpoint 与配置是否可用，不含任何密钥。
 * 成功时 reason 为 null 并被忽略；缺 key 时返回 503 并带上可读原因。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChatHealthVO(
        String provider,
        String model,
        String endpoint,
        boolean configOk,
        String reason) {
}
