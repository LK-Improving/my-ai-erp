package com.ainativeerp.controller.purchase;

import java.io.IOException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.PurchaseFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.purchase.PurchaseService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * 供应商新增、修改和删除，采购订单的详情与状态命令，以及采购入库。
 * 供应商 GET 和采购订单列表 GET 仍由原来的只读接口承接。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class PurchaseController {

    private final PurchaseService purchase;
    private final ObjectMapper objectMapper;

    public PurchaseController(PurchaseService purchase, ObjectMapper objectMapper) {
        this.purchase = purchase;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/Supplier")
    void createSupplier(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.createSupplier(subject.username(), subject.tenantId(), body(request)));
    }

    @PutMapping("/api/Supplier/{id}")
    void updateSupplier(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.updateSupplier(subject.username(), subject.tenantId(), id, body(request)));
    }

    @DeleteMapping("/api/Supplier/{id}")
    void deleteSupplier(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.deleteSupplier(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/PurchaseOrder")
    void createPurchaseOrder(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.createPurchaseOrder(subject.username(), subject.tenantId(), body(request)));
    }

    @PutMapping("/api/PurchaseOrder/{id}")
    void updatePurchaseOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.updatePurchaseOrder(subject.username(), subject.tenantId(), id, body(request)));
    }

    @GetMapping("/api/PurchaseOrder/{id}")
    void purchaseOrder(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.purchaseOrder(subject.username(), subject.tenantId(), id));
    }

    @GetMapping("/api/PurchaseOrder/orderno/{orderNo}")
    void purchaseOrderByNo(
            JwtAuthenticationToken authentication, @PathVariable String orderNo, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.purchaseOrderByNo(subject.username(), subject.tenantId(), orderNo));
    }

    @PostMapping("/api/PurchaseOrder/{id}/submit")
    void submitPurchaseOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.submitPurchaseOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/PurchaseOrder/{id}/approve")
    void approvePurchaseOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.approvePurchaseOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/PurchaseOrder/{id}/cancel")
    void cancelPurchaseOrder(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.cancelPurchaseOrder(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/PurchaseReceipt")
    void createPurchaseReceipt(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.createPurchaseReceipt(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/PurchaseReceipt")
    void purchaseReceipts(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String purchaseOrderId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.purchaseReceipts(
                subject.username(), subject.tenantId(), purchaseOrderId, status, pageIndex, pageSize));
    }

    @GetMapping("/api/PurchaseReceipt/{id}")
    void purchaseReceipt(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.purchaseReceipt(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/PurchaseReceipt/{id}/complete")
    void completePurchaseReceipt(
            JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, purchase.completePurchaseReceipt(subject.username(), subject.tenantId(), id));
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
                throw new PurchaseFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (PurchaseFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PurchaseFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private void write(HttpServletResponse response, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
    }
}
