package com.ainativeerp.controller.chat;

import java.time.Instant;

import com.ainativeerp.model.chat.vo.DashboardAnalysisRequest;
import com.ainativeerp.model.chat.vo.MessageResponse;
import com.ainativeerp.service.chat.ChatIdentityResolver;
import com.ainativeerp.service.chat.SpringAiChatAssistant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("postgres & sales-pilot")
public class DashboardAnalysisController {
    private static final Logger log = LoggerFactory.getLogger(DashboardAnalysisController.class);
    private static final int MAX_SUMMARY_LENGTH = 4000;

    private final ChatIdentityResolver identityResolver;
    private final SpringAiChatAssistant assistant;

    public DashboardAnalysisController(ChatIdentityResolver identityResolver, SpringAiChatAssistant assistant) {
        this.identityResolver = identityResolver;
        this.assistant = assistant;
    }

    @PostMapping(ChatPaths.ANALYZE_DASHBOARD)
    ResponseEntity<?> analyze(@RequestBody DashboardAnalysisRequest input, JwtAuthenticationToken authentication) {
        identityResolver.resolve(authentication, false);
        if (input.recentOrders() != null && input.recentOrders().length() > MAX_SUMMARY_LENGTH) {
            return ResponseEntity.badRequest().body(new MessageResponse(false, "看板摘要最多 4000 字符"));
        }
        try {
            input.orders();
            input.alerts();
            input.customers();
        } catch (ArithmeticException ex) {
            return ResponseEntity.badRequest().body(new MessageResponse(false, "看板计数必须是 32 位整数"));
        }
        try {
            String analysis = assistant.analyzeDashboard(input);
            return ResponseEntity.ok(new AnalysisResponse(true, analysis, Instant.now()));
        } catch (RuntimeException ex) {
            // 模型错误可能含上游响应或请求内容，不记录或透传原文。
            log.warn("看板分析未完成：{}", ex.getClass().getSimpleName());
            return ResponseEntity.ok(new AnalysisResponse(false, "暂时无法完成看板分析，请稍后重试。", Instant.now()));
        }
    }

    record AnalysisResponse(boolean success, String analysis, Instant timestamp) {
    }
}
