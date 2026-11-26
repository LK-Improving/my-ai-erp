package com.ainativeerp.exception;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final ObjectMapper objectMapper;

    public ApiExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @ExceptionHandler(SalesSnapshotFailures.AccessDenied.class)
    void forbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取全局销售快照", request, response, traceId(request));
    }

    @ExceptionHandler(SalesSnapshotFailures.NotFound.class)
    void notFound(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(404, "资源不存在", "暂无销售看板数据", request, response, traceId(request));
    }

    @ExceptionHandler(SalesOrderFailures.AccessDenied.class)
    void orderForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取销售订单", request, response, traceId(request));
    }

    @ExceptionHandler(SalesOrderFailures.NotFound.class)
    void orderNotFound(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(404, "资源不存在", "订单不存在", request, response, traceId(request));
    }

    @ExceptionHandler(SalesOrderFailures.Unavailable.class)
    void orderUnavailable(
            SalesOrderFailures.Unavailable exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String traceId = traceId(request);
        log.error("Sales order fulfillment unavailable. traceId={}", traceId, exception);
        problem(500, "服务器内部错误", exception.getMessage(), request, response, traceId);
    }

    @ExceptionHandler(SalesOrderFailures.BadDate.class)
    void orderBadDate(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(
                400,
                "One or more validation errors occurred.",
                "日期格式或区间无效",
                request,
                response,
                traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(Exception.class)
    void failure(Exception exception, HttpServletRequest request, HttpServletResponse response) throws IOException {
        String traceId = traceId(request);
        log.error("Request failed. traceId={}", traceId, exception);
        problem(500, "服务器内部错误", "服务器内部错误", request, response, traceId);
    }

    private void problem(
            int status, String title, String detail, HttpServletRequest request, HttpServletResponse response, String traceId)
            throws IOException {
        problem(status, title, detail, request, response, traceId, SalesSnapshotController.JSON_UTF8);
    }

    private void problem(
            int status,
            String title,
            String detail,
            HttpServletRequest request,
            HttpServletResponse response,
            String traceId,
            String contentType)
            throws IOException {
        byte[] body = objectMapper.writeValueAsBytes(new ProblemBody(
                status,
                title,
                detail,
                request.getRequestURI(),
                traceId,
                Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()));
        SalesSnapshotController.writeJson(response, status, body, contentType);
    }

    private static String traceId(HttpServletRequest request) {
        String requestId = request.getRequestId();
        if (requestId == null || requestId.isBlank()) {
            return java.util.UUID.randomUUID().toString();
        }
        return requestId;
    }

    private record ProblemBody(
            int status,
            String title,
            String detail,
            String instance,
            String traceId,
            String timestamp) {
    }
}
