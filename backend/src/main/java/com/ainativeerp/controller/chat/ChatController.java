package com.ainativeerp.controller.chat;

import java.io.IOException;

import com.ainativeerp.config.ChatSettings;
import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.model.chat.vo.ChatSendResponse;
import com.ainativeerp.model.chat.vo.ConversationListResponse;
import com.ainativeerp.model.chat.vo.ConversationSessionVO;
import com.ainativeerp.model.chat.vo.HistoryResponse;
import com.ainativeerp.model.chat.vo.MessageResponse;
import com.ainativeerp.model.chat.vo.SessionResponse;
import com.ainativeerp.service.chat.ChatIdentityResolver;
import com.ainativeerp.service.chat.ChatService;
import com.ainativeerp.service.chat.ResolvedChatIdentity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 非流式聊天与会话管理。身份以 JWT 为准；错误体保持 .NET 的 {success,message} 形状。
 * SSE 在 ChatStreamController。
 */
@Controller
@Profile("postgres & sales-pilot")
public class ChatController {

    private final ChatService chatService;
    private final ChatIdentityResolver identityResolver;
    private final ChatSettings chatSettings;
    private final ObjectMapper objectMapper;

    public ChatController(
            ChatService chatService,
            ChatIdentityResolver identityResolver,
            ChatSettings chatSettings,
            ObjectMapper objectMapper) {
        this.chatService = chatService;
        this.identityResolver = identityResolver;
        this.chatSettings = chatSettings;
        this.objectMapper = objectMapper;
    }

    @PostMapping(ChatPaths.SEND)
    void send(
            @RequestBody(required = false) JsonNode body,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        if (!validBody(body, response)) {
            return;
        }
        ResolvedChatIdentity identity = identity(authentication);
        ChatSendResponse result = chatService.send(
                identity.withRequestId(bodyText(body, "requestId")), bodyText(body, "message"), bodyText(body, "conversationId"));
        write(response, 200, result);
    }

    @GetMapping(ChatPaths.HISTORY_PREFIX + "{conversationId}")
    void history(
            @PathVariable String conversationId,
            @RequestParam(required = false, defaultValue = "20") int maxMessages,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        ResolvedChatIdentity identity = identity(authentication);
        var messages = chatService.history(identity, conversationId, maxMessages);
        write(response, 200, new HistoryResponse(true, conversationId, messages));
    }

    @DeleteMapping(ChatPaths.HISTORY_PREFIX + "{conversationId}")
    void clearHistory(
            @PathVariable String conversationId,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        ResolvedChatIdentity identity = identity(authentication);
        chatService.clearHistory(identity, conversationId);
        write(response, 200, new MessageResponse(true, "对话 " + conversationId + " 历史已清空"));
    }

    @GetMapping(ChatPaths.CONVERSATIONS)
    void listConversations(
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String tenantId,
            @RequestParam(required = false, defaultValue = "assistant") String source,
            @RequestParam(required = false, defaultValue = "50") int limit,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        if (authentication == null && (blank(userId) || blank(tenantId))) {
            badRequest(response, "userId 与 tenantId 不能为空");
            return;
        }
        ResolvedChatIdentity identity = identity(authentication);
        write(response, 200, new ConversationListResponse(true, chatService.listSessions(identity, source, limit)));
    }

    @PostMapping(ChatPaths.CONVERSATIONS)
    void createConversation(
            @RequestBody(required = false) JsonNode body,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        if (!validBody(body, response)) {
            return;
        }
        String userId = bodyText(body, "userId");
        String tenantId = bodyText(body, "tenantId");
        if (authentication == null && (blank(userId) || blank(tenantId))) {
            badRequest(response, "userId 与 tenantId 不能为空");
            return;
        }
        ResolvedChatIdentity identity = identity(authentication);
        String source = bodyText(body, "source");
        ConversationSessionVO session = chatService.createSession(
                identity,
                bodyText(body, "title"),
                source == null ? "assistant" : source,
                bodyText(body, "conversationId"));
        write(response, 200, new SessionResponse(true, session));
    }

    @GetMapping(ChatPaths.CONVERSATIONS_PREFIX + "{conversationId}")
    void getConversation(
            @PathVariable String conversationId,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        ConversationSessionVO session = chatService.getSession(identity(authentication), conversationId);
        if (session == null) {
            notFound(response, "会话不存在");
            return;
        }
        write(response, 200, new SessionResponse(true, session));
    }

    @PutMapping(ChatPaths.CONVERSATIONS_PREFIX + "{conversationId}")
    void updateConversation(
            @PathVariable String conversationId,
            @RequestBody(required = false) JsonNode body,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        if (!validBody(body, response)) {
            return;
        }
        String title = bodyText(body, "title");
        if (blank(title)) {
            badRequest(response, "标题不能为空");
            return;
        }
        ConversationSessionVO session = chatService.updateTitle(
                identity(authentication), conversationId, title);
        if (session == null) {
            notFound(response, "会话不存在或无权修改");
            return;
        }
        write(response, 200, new SessionResponse(true, session));
    }

    @DeleteMapping(ChatPaths.CONVERSATIONS_PREFIX + "{conversationId}")
    void deleteConversation(
            @PathVariable String conversationId,
            @RequestParam(required = false) String userId,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        if (authentication == null && blank(userId)) {
            badRequest(response, "userId 不能为空");
            return;
        }
        boolean deleted = chatService.deleteSession(identity(authentication), conversationId);
        if (!deleted) {
            notFound(response, "会话不存在或无权删除");
            return;
        }
        write(response, 200, new MessageResponse(true, "会话已删除"));
    }

    private ResolvedChatIdentity identity(JwtAuthenticationToken authentication) {
        return identityResolver.resolve(authentication, chatSettings.isAllowAnonymousDev());
    }

    private boolean validBody(JsonNode body, HttpServletResponse response) throws IOException {
        if (body != null && !body.isNull() && !body.isObject()) {
            badRequest(response, "请求体格式不正确");
            return false;
        }
        return true;
    }

    private void badRequest(HttpServletResponse response, String message) throws IOException {
        write(response, 400, new ErrorBody(false, message));
    }

    private void notFound(HttpServletResponse response, String message) throws IOException {
        write(response, 404, new ErrorBody(false, message));
    }

    private void write(HttpServletResponse response, int status, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, status, objectMapper.writeValueAsBytes(body));
    }

    private static String bodyText(JsonNode body, String field) {
        if (body == null || !body.isObject()) {
            return null;
        }
        JsonNode value = body.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private record ErrorBody(boolean success, String message) {
    }
}
