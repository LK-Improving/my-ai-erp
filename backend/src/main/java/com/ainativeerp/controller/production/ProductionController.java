package com.ainativeerp.controller.production;

import java.io.IOException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.ProductionFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.production.ProductionService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * BOM 和生产订单的详情与状态命令，以及工单、领料。
 * BOM 和生产订单的列表 GET 仍由 domain 承接。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class ProductionController {

    private final ProductionService production;
    private final ObjectMapper objectMapper;

    public ProductionController(ProductionService production, ObjectMapper objectMapper) {
        this.production = production;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/Bom")
    void createBom(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.createBom(subject.username(), subject.tenantId(), body(request)));
    }

    @PutMapping("/api/Bom/{id}")
    void updateBom(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.updateBom(subject.username(), subject.tenantId(), id, body(request)));
    }

    @GetMapping("/api/Bom/{id}")
    void bom(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.bom(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/ProductionOrder")
    void createProductionOrder(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.createProductionOrder(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/ProductionOrder/{id}")
    void productionOrder(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.productionOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/ProductionOrder/{id}/release")
    void releaseProductionOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.releaseProductionOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/ProductionOrder/{id}/complete")
    void completeProductionOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.completeProductionOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/ProductionOrder/{id}/cancel")
    void cancelProductionOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.cancelProductionOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/WorkOrder")
    void createWorkOrder(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.createWorkOrder(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/WorkOrder")
    void workOrders(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String productionOrderId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String assignedTo,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.workOrders(
                subject.username(), subject.tenantId(), productionOrderId, status, assignedTo, pageIndex, pageSize));
    }

    @GetMapping("/api/WorkOrder/{id}")
    void workOrder(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.workOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/WorkOrder/{id}/start")
    void startWorkOrder(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.startWorkOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/WorkOrder/{id}/report")
    void reportWorkOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.reportWorkOrder(subject.username(), subject.tenantId(), id, body(request)));
    }

    @PostMapping("/api/WorkOrder/{id}/complete")
    void completeWorkOrder(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.completeWorkOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/WorkOrder/{id}/cancel")
    void cancelWorkOrder(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.cancelWorkOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/MaterialIssue")
    void createMaterialIssue(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.createMaterialIssue(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/MaterialIssue")
    void materialIssues(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String productionOrderId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.materialIssues(
                subject.username(), subject.tenantId(), productionOrderId, status, pageIndex, pageSize));
    }

    @GetMapping("/api/MaterialIssue/{id}")
    void materialIssue(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.materialIssue(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/MaterialIssue/{id}/complete")
    void completeMaterialIssue(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.completeMaterialIssue(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/MaterialIssue/{id}/cancel")
    void cancelMaterialIssue(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, production.cancelMaterialIssue(subject.username(), subject.tenantId(), id));
    }

    private static PilotSubject subject(JwtAuthenticationToken authentication) {
        return PilotSubject.from(authentication.getToken());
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
                throw new ProductionFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (ProductionFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ProductionFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private void write(HttpServletResponse response, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
    }
}
