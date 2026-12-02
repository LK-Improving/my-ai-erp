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
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@ControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private final ObjectMapper objectMapper;

    public ApiExceptionHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @ExceptionHandler(FinanceFailures.AccessDenied.class)
    void financeForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取财务", request, response, traceId(request));
    }

    @ExceptionHandler(FinanceFailures.NotFound.class)
    void financeMissing(FinanceFailures.NotFound exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(
                404,
                "资源不存在",
                exception.getMessage(),
                request,
                response,
                traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(FinanceFailures.Conflict.class)
    void financeConflict(FinanceFailures.Conflict exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(
                409,
                "操作冲突",
                exception.getMessage(),
                request,
                response,
                traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(FinanceFailures.BadRequest.class)
    void financeBadRequest(FinanceFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(
                400,
                "请求参数错误",
                exception.getMessage(),
                request,
                response,
                traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(HrFailures.AccessDenied.class)
    void hrForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取人力", request, response, traceId(request));
    }

    @ExceptionHandler(HrFailures.NotFound.class)
    void hrMissing(HrFailures.NotFound exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(404, "资源不存在", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(HrFailures.Conflict.class)
    void hrConflict(HrFailures.Conflict exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(409, "操作冲突", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(HrFailures.BadRequest.class)
    void hrBadRequest(HrFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(ProductionFailures.AccessDenied.class)
    void productionForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取生产", request, response, traceId(request));
    }

    @ExceptionHandler(ProductionFailures.NotFound.class)
    void productionMissing(ProductionFailures.NotFound exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(404, "资源不存在", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(ProductionFailures.Conflict.class)
    void productionConflict(ProductionFailures.Conflict exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(409, "操作冲突", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(ProductionFailures.BadRequest.class)
    void productionBadRequest(
            ProductionFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(PurchaseFailures.AccessDenied.class)
    void purchaseForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取采购", request, response, traceId(request));
    }

    @ExceptionHandler(PurchaseFailures.NotFound.class)
    void purchaseMissing(PurchaseFailures.NotFound exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(404, "资源不存在", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(PurchaseFailures.Conflict.class)
    void purchaseConflict(PurchaseFailures.Conflict exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(409, "操作冲突", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(PurchaseFailures.BadRequest.class)
    void purchaseBadRequest(
            PurchaseFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(InventoryFailures.AccessDenied.class)
    void inventoryForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取库存", request, response, traceId(request));
    }

    @ExceptionHandler(InventoryFailures.NotFound.class)
    void inventoryMissing(InventoryFailures.NotFound exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(404, "资源不存在", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(InventoryFailures.Conflict.class)
    void inventoryConflict(InventoryFailures.Conflict exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(409, "操作冲突", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(InventoryFailures.BadRequest.class)
    void inventoryBadRequest(
            InventoryFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(AuditFailures.AccessDenied.class)
    void auditForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取审计", request, response, traceId(request));
    }

    @ExceptionHandler(AuditFailures.BadRequest.class)
    void auditBadRequest(AuditFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(ExchangeFailures.AccessDenied.class)
    void exchangeForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取导入导出", request, response, traceId(request));
    }

    @ExceptionHandler(ExchangeFailures.BadRequest.class)
    void exchangeBadRequest(
            ExchangeFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(FulfillmentFailures.AccessDenied.class)
    void fulfillmentForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取履约", request, response, traceId(request));
    }

    @ExceptionHandler(FulfillmentFailures.Missing.class)
    void fulfillmentMissing(
            FulfillmentFailures.Missing exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String traceId = traceId(request);
        log.error("Order fulfillment status missing. traceId={}", traceId, exception);
        problem(500, "服务器内部错误", exception.getMessage(), request, response, traceId);
    }

    @ExceptionHandler(DashboardFailures.AccessDenied.class)
    void dashboardForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取工作台", request, response, traceId(request));
    }

    @ExceptionHandler(DashboardFailures.NotFound.class)
    void dashboardNotFound(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(404, "资源不存在", "暂无工作台数据", request, response, traceId(request));
    }

    @ExceptionHandler(DashboardFailures.Missing.class)
    void dashboardMissing(
            DashboardFailures.Missing exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(404, "资源不存在", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(DashboardFailures.BadDate.class)
    void dashboardBadDate(
            DashboardFailures.BadDate exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(ChatFailures.AccessDenied.class)
    void chatForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权读取模型配置", request, response, traceId(request));
    }

    @ExceptionHandler(ChatFailures.ChatAccessDenied.class)
    void chatAccessForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权访问聊天", request, response, traceId(request));
    }

    @ExceptionHandler(ToolGatewayFailures.AccessDenied.class)
    void toolGatewayForbidden(
            ToolGatewayFailures.AccessDenied exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(403, "无权访问", exception.getMessage(), request, response, traceId(request));
    }

    @ExceptionHandler(AgentFailures.AccessDenied.class)
    void agentForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(403, "无权访问", "无权访问 Agent 观测接口", request, response, traceId(request));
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

    @ExceptionHandler(SalesOrderFailures.BadRequest.class)
    void orderBadRequest(
            SalesOrderFailures.BadRequest exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(400, "请求参数错误", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
    }

    @ExceptionHandler(SalesOrderFailures.Conflict.class)
    void orderConflict(
            SalesOrderFailures.Conflict exception, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        problem(409, "操作冲突", exception.getMessage(), request, response, traceId(request),
                SalesSnapshotController.PROBLEM_JSON_UTF8);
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

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    void unreadable(HttpServletRequest request, HttpServletResponse response) throws IOException {
        problem(400, "请求参数错误", "请求参数或请求体格式不正确", request, response, traceId(request));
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
