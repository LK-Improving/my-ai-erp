package com.ainativeerp.controller.chat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.ainativeerp.config.AiProperties;
import com.ainativeerp.config.ChatSettings;
import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.service.chat.ChatIdentityResolver;
import com.ainativeerp.service.chat.ChatStreamCancelled;
import com.ainativeerp.service.chat.ChatStreamService;
import com.ainativeerp.service.chat.ResolvedChatIdentity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * POST /api/chat/stream。鉴权失败在写出事件之前返回，401 由安全链处理。
 * 事件顺序是 meta、content*、done；异常是 error。客户端断开不写半条 assistant。
 */
@Controller
@Profile("postgres & sales-pilot")
public class ChatStreamController {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamController.class);
    private static final byte[] DATA_PREFIX = "data: ".getBytes(StandardCharsets.UTF_8);
    private static final byte[] FRAME_END = "\n\n".getBytes(StandardCharsets.UTF_8);

    private final ChatStreamService chatStreamService;
    private final ChatIdentityResolver identityResolver;
    private final ChatSettings chatSettings;
    private final ObjectMapper objectMapper;
    private final AiProperties aiProperties;

    public ChatStreamController(
            ChatStreamService chatStreamService,
            ChatIdentityResolver identityResolver,
            ChatSettings chatSettings,
            ObjectMapper objectMapper) {
        this(chatStreamService, identityResolver, chatSettings, objectMapper, new AiProperties());
    }

    @Autowired
    public ChatStreamController(
            ChatStreamService chatStreamService,
            ChatIdentityResolver identityResolver,
            ChatSettings chatSettings,
            ObjectMapper objectMapper,
            AiProperties aiProperties) {
        this.chatStreamService = chatStreamService;
        this.identityResolver = identityResolver;
        this.chatSettings = chatSettings;
        this.objectMapper = objectMapper;
        this.aiProperties = aiProperties == null ? new AiProperties() : aiProperties;
    }

    @PostMapping(ChatPaths.STREAM)
    void stream(
            @RequestBody(required = false) JsonNode body,
            JwtAuthenticationToken authentication,
            HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        if (body != null && !body.isNull() && !body.isObject()) {
            SalesSnapshotController.writeJson(
                    response, 400, objectMapper.writeValueAsBytes(Map.of("success", false, "message", "请求体格式不正确")));
            return;
        }
        ResolvedChatIdentity identity = identityResolver.resolve(
                authentication, chatSettings.isAllowAnonymousDev())
                .withRequestId(bodyText(body, "requestId"));
        AsyncContext async = request.startAsync(request, response);
        async.setTimeout(asyncTimeoutMillis());
        AtomicBoolean clientGone = new AtomicBoolean(false);
        AtomicBoolean finished = new AtomicBoolean(false);
        async.addListener(new AsyncListener() {
            @Override
            public void onComplete(AsyncEvent event) {
                if (!finished.get()) {
                    clientGone.set(true);
                }
            }

            @Override
            public void onTimeout(AsyncEvent event) {
                clientGone.set(true);
            }

            @Override
            public void onError(AsyncEvent event) {
                clientGone.set(true);
            }

            @Override
            public void onStartAsync(AsyncEvent event) {
            }
        });
        prepare(response);
        try {
            chatStreamService.stream(
                    identity,
                    bodyText(body, "message"),
                    bodyText(body, "conversationId"),
                    clientGone::get,
                    new SseListener(response));
        } catch (ChatStreamCancelled ex) {
            log.info("[Chat] stream cancelled");
        } finally {
            finished.set(true);
            try {
                async.complete();
            } catch (IllegalStateException ignored) {
                // 客户端断开时容器可能已经结束这次异步请求。
            }
        }
    }

    private long asyncTimeoutMillis() {
        int seconds = aiProperties.getChat().getTimeoutSeconds();
        int roundSeconds = seconds <= 0 ? 60 : seconds;
        return Math.max(30_000L, roundSeconds * 4L * 1000L + 30_000L);
    }

    private void prepare(HttpServletResponse response) {
        response.setStatus(200);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("text/event-stream");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform");
        response.setHeader(HttpHeaders.CONNECTION, "keep-alive");
        response.setHeader("X-Accel-Buffering", "no");
        response.setBufferSize(1);
    }

    private void writeEvent(HttpServletResponse response, ObjectNode payload) {
        try {
            response.getOutputStream().write(DATA_PREFIX);
            response.getOutputStream().write(objectMapper.writeValueAsBytes(payload));
            response.getOutputStream().write(FRAME_END);
            response.flushBuffer();
        } catch (IOException ex) {
            throw new ChatStreamCancelled();
        }
    }

    private static String bodyText(JsonNode body, String field) {
        if (body == null || !body.isObject()) {
            return null;
        }
        JsonNode value = body.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private final class SseListener implements ChatStreamService.ChatStreamListener {

        private final HttpServletResponse response;

        private SseListener(HttpServletResponse response) {
            this.response = response;
        }

        @Override
        public void meta(String conversationId) {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("type", "meta");
            payload.put("conversationId", conversationId);
            writeEvent(response, payload);
        }

        @Override
        public void content(String token) {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("type", "content");
            payload.put("content", token);
            writeEvent(response, payload);
        }

        @Override
        public void done(String conversationId) {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("type", "done");
            payload.put("conversationId", conversationId);
            writeEvent(response, payload);
        }

        @Override
        public void error(String message) {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("type", "error");
            payload.put("message", message == null ? "" : message);
            writeEvent(response, payload);
        }
    }
}
