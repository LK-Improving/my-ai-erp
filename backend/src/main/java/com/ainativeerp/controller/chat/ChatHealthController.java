package com.ainativeerp.controller.chat;

import java.io.IOException;

import com.ainativeerp.config.AiProperties;
import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.chat.vo.ChatHealthVO;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 模型配置健康检查。需要试点 JWT 与允许名单；不调用模型、不连 Qdrant。
 * 配置可用返回 200，缺密钥返回 503 与可读原因，任何响应都不含密钥。
 */
@Controller
@Profile("postgres & sales-pilot")
public class ChatHealthController {

    private static final String MISSING_KEY_REASON = "缺少对话模型 API 密钥（DEEPSEEK_API_KEY）";

    private final AiProperties aiProperties;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public ChatHealthController(AiProperties aiProperties, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.aiProperties = aiProperties;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    @GetMapping(ChatPaths.HEALTH)
    void health(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        if (authentication == null || authentication.getToken() == null) {
            response.setStatus(401);
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            response.setContentLength(0);
            return;
        }
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        if (!allowList.permits(subject.username(), subject.tenantId())) {
            throw new ChatFailures.AccessDenied();
        }

        AiProperties.Chat chat = aiProperties.getChat();
        boolean configOk = chat.isConfigOk();
        ChatHealthVO body = new ChatHealthVO(
                chat.getProvider(),
                chat.getModel(),
                chat.getEndpoint(),
                configOk,
                configOk ? null : MISSING_KEY_REASON);
        SalesSnapshotController.writeJson(
                response, configOk ? 200 : 503, objectMapper.writeValueAsBytes(body));
    }
}
