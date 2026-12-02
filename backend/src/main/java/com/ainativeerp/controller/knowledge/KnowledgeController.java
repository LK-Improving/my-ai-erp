package com.ainativeerp.controller.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.chat.ChatIdentityResolver;
import com.ainativeerp.service.knowledge.KnowledgeService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 知识库状态与批量导入控制器，对齐 .NET KnowledgeImportController：
 * - GET /api/knowledge/status
 * - POST /api/knowledge/import?clearFirst=false
 * 强制 JWT + 允许名单 + 显式权限（Knowledge.Read / Knowledge.Write）。
 */
@RestController
@Profile("postgres & sales-pilot")
public class KnowledgeController {

    private final ChatIdentityResolver identityResolver;
    private final KnowledgeService knowledgeService;

    public KnowledgeController(ChatIdentityResolver identityResolver, KnowledgeService knowledgeService) {
        this.identityResolver = identityResolver;
        this.knowledgeService = knowledgeService;
    }

    @GetMapping(KnowledgePaths.STATUS)
    public KnowledgeService.StatusResult status(JwtAuthenticationToken authentication) {
        return knowledgeService.status(resolveIdentity(authentication));
    }

    @PostMapping(KnowledgePaths.IMPORT)
    public KnowledgeService.ImportResult importKnowledge(
            @RequestParam(name = "clearFirst", defaultValue = "false") boolean clearFirst,
            @RequestBody(required = false) JsonNode body,
            JwtAuthenticationToken authentication) {
        List<KnowledgeService.ArticleInput> documents = parseDocuments(body);
        return knowledgeService.importArticles(resolveIdentity(authentication), clearFirst, documents);
    }

    private ToolIdentity resolveIdentity(JwtAuthenticationToken authentication) {
        try {
            return identityResolver.resolve(authentication, false).toolIdentity();
        } catch (ChatFailures.ChatAccessDenied ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权访问知识库接口");
        }
    }

    private static List<KnowledgeService.ArticleInput> parseDocuments(JsonNode body) {
        if (body == null || body.isNull()) {
            return List.of();
        }
        JsonNode array;
        if (body.isArray()) {
            array = body;
        } else if (body.isObject()) {
            JsonNode docs = body.get("documents");
            if (docs == null || docs.isNull()) {
                return List.of();
            }
            if (!docs.isArray()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "documents 必须是 JSON 数组");
            }
            array = docs;
        } else {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请求体格式不正确");
        }
        List<KnowledgeService.ArticleInput> list = new ArrayList<>(array.size());
        for (JsonNode item : array) {
            if (!item.isObject()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文档项必须是 JSON 对象");
            }
            String title = item.hasNonNull("title") ? item.get("title").asText() : null;
            String content = item.hasNonNull("content") ? item.get("content").asText() : null;
            list.add(new KnowledgeService.ArticleInput(title, content));
        }
        return list;
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, Object>> handleStatus(ResponseStatusException ex) {
        String message = ex.getReason() == null ? "知识库请求失败" : ex.getReason();
        return ResponseEntity.status(ex.getStatusCode()).body(Map.of("success", false, "message", message));
    }
}
