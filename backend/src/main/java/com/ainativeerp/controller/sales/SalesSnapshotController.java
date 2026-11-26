package com.ainativeerp.controller.sales;

import java.io.IOException;

import com.ainativeerp.model.sales.vo.SalesSnapshotVO;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.sales.SalesSnapshotService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@Profile("sqlserver & sales-pilot")
public class SalesSnapshotController {

    public static final String LATEST_PATH = "/api/SalesDashboard/latest";

    public static final String JSON_UTF8 = "application/json; charset=utf-8";

    public static final String PROBLEM_JSON_UTF8 = "application/problem+json; charset=utf-8";

    private final SalesSnapshotService service;
    private final ObjectMapper objectMapper;

    public SalesSnapshotController(SalesSnapshotService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @GetMapping(LATEST_PATH)
    void latest(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        byte[] body = objectMapper.writeValueAsBytes(
                SalesSnapshotVO.from(service.readLatest(subject.username(), subject.tenantId())));
        writeJson(response, 200, body);
    }

    public static void writeJson(HttpServletResponse response, int status, byte[] body) throws IOException {
        writeJson(response, status, body, JSON_UTF8);
    }

    public static void writeJson(HttpServletResponse response, int status, byte[] body, String contentType) throws IOException {
        response.setStatus(status);
        response.setHeader(HttpHeaders.CONTENT_TYPE, contentType);
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
        response.flushBuffer();
    }
}
