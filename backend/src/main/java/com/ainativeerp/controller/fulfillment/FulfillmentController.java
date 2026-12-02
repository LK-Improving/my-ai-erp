package com.ainativeerp.controller.fulfillment;

import java.io.IOException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.fulfillment.FulfillmentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 履约确认和 OrderFulfillment 状态。
 * GET /api/SalesOrder/{id}/fulfillment 仍由销售只读接口承接。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class FulfillmentController {

    private final FulfillmentService fulfillment;
    private final ObjectMapper objectMapper;

    public FulfillmentController(FulfillmentService fulfillment, ObjectMapper objectMapper) {
        this.fulfillment = fulfillment;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/OrderFulfillment/{orderId}/confirm")
    void confirmOrder(JwtAuthenticationToken authentication, @PathVariable String orderId, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        FulfillmentService.Result result = fulfillment.confirm(subject.username(), subject.tenantId(), orderId);
        write(response, result.success() ? 200 : 400, fulfillment.orderResponse(result));
    }

    @GetMapping("/api/OrderFulfillment/{orderId}/status")
    void status(JwtAuthenticationToken authentication, @PathVariable String orderId, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, 200, fulfillment.status(subject.username(), subject.tenantId(), orderId));
    }

    @PostMapping("/api/SalesOrder/{id}/confirm-fulfillment")
    void confirmSales(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        FulfillmentService.Result result = fulfillment.confirm(subject.username(), subject.tenantId(), id);
        write(response, 200, fulfillment.salesResponse(result));
    }

    private void write(HttpServletResponse response, int status, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, status, objectMapper.writeValueAsBytes(body));
    }
}
