package com.ainativeerp.controller.exchange;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.ExchangeFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.exchange.ExchangeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

/**
 * 导入、导出和模板。导出是空工作簿，导入不写库，与当前 .NET 动作一致。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class ExchangeController {

    private final ExchangeService exchange;
    private final ObjectMapper objectMapper;

    public ExchangeController(ExchangeService exchange, ObjectMapper objectMapper) {
        this.exchange = exchange;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/DataImportExport/export")
    void export(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        JsonNode body = body(request);
        file(response, exchange.export(subject.username(), subject.tenantId(), body), exchange.exportFileName(body));
    }

    @PostMapping("/api/DataImportExport/import")
    void importFile(
            JwtAuthenticationToken authentication, @RequestParam(value = "file", required = false) MultipartFile file,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        ExchangeService.ImportResult result = exchange.importFile(
                subject.username(), subject.tenantId(), file != null, file == null ? 0 : file.getSize());
        ObjectNode body = objectMapper.createObjectNode();
        body.put("success", result.accepted());
        body.put("message", result.message());
        if (result.accepted()) {
            body.putObject("data").put("rowCount", 0);
        }
        SalesSnapshotController.writeJson(response, result.status(), objectMapper.writeValueAsBytes(body));
    }

    @GetMapping("/api/DataImportExport/template/{dataType}")
    void template(
            JwtAuthenticationToken authentication, @PathVariable String dataType, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        file(response, exchange.template(subject.username(), subject.tenantId(), dataType),
                ExchangeService.templateFileName(dataType));
    }

    private JsonNode body(HttpServletRequest request) throws IOException {
        byte[] raw = request.getInputStream().readAllBytes();
        if (raw.length == 0) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || node.isNull()) {
                return objectMapper.createObjectNode();
            }
            if (!node.isObject()) {
                throw new ExchangeFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (ExchangeFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ExchangeFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private static void file(HttpServletResponse response, byte[] body, String fileName) throws IOException {
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        response.setStatus(200);
        response.setHeader(HttpHeaders.CONTENT_TYPE, ExchangeService.XLSX);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"export.xlsx\"; filename*=UTF-8''" + encoded);
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
        response.flushBuffer();
    }
}
