package com.ainativeerp.controller.sales;

import java.io.IOException;

import com.ainativeerp.exception.SalesOrderFailures;
import com.ainativeerp.model.sales.vo.SalesOrderVO;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.sales.SalesOrderService;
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
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@Profile("postgres & sales-pilot")
public class SalesOrderController {

    public static final String LIST_PATH = "/api/SalesOrder";

    private static final String FULFILLMENT_SUFFIX = "/fulfillment";

    private final SalesOrderService service;
    private final ObjectMapper objectMapper;

    public SalesOrderController(SalesOrderService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    public static boolean isFulfillmentPath(String uri) {
        String prefix = LIST_PATH + "/";
        if (uri == null || !uri.startsWith(prefix) || !uri.endsWith(FULFILLMENT_SUFFIX)) {
            return false;
        }
        String id = uri.substring(prefix.length(), uri.length() - FULFILLMENT_SUFFIX.length());
        return !id.isEmpty() && id.indexOf('/') < 0;
    }

    @GetMapping(LIST_PATH)
    void list(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        byte[] body = objectMapper.writeValueAsBytes(
                service.list(subject.username(), subject.tenantId(), startDate, endDate));
        SalesSnapshotController.writeJson(response, 200, body);
    }

    @GetMapping(LIST_PATH + "/{id}/fulfillment")
    void fulfillment(
            JwtAuthenticationToken authentication,
            @PathVariable("id") String id,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        byte[] body = objectMapper.writeValueAsBytes(SalesOrderVO.FulfillmentEnvelope.ok(
                service.fulfillment(subject.username(), subject.tenantId(), id)));
        SalesSnapshotController.writeJson(response, 200, body);
    }

    @PostMapping(LIST_PATH)
    void create(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        byte[] body = objectMapper.writeValueAsBytes(
                service.create(subject.username(), subject.tenantId(), jsonBody(request)));
        SalesSnapshotController.writeJson(response, 200, body);
    }

    @PostMapping(LIST_PATH + "/{id}/submit")
    void submit(JwtAuthenticationToken authentication, @PathVariable("id") String id, HttpServletResponse response)
            throws IOException {
        act(authentication, id, "submit", response);
    }

    @PostMapping(LIST_PATH + "/{id}/approve")
    void approve(JwtAuthenticationToken authentication, @PathVariable("id") String id, HttpServletResponse response)
            throws IOException {
        act(authentication, id, "approve", response);
    }

    @PostMapping(LIST_PATH + "/{id}/reject")
    void reject(JwtAuthenticationToken authentication, @PathVariable("id") String id, HttpServletResponse response)
            throws IOException {
        act(authentication, id, "reject", response);
    }

    @PostMapping(LIST_PATH + "/{id}/cancel")
    void cancel(JwtAuthenticationToken authentication, @PathVariable("id") String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        byte[] body = objectMapper.writeValueAsBytes(service.cancel(subject.username(), subject.tenantId(), id));
        SalesSnapshotController.writeJson(response, 200, body);
    }

    private void act(JwtAuthenticationToken authentication, String id, String action, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        byte[] body = objectMapper.writeValueAsBytes(
                service.workflow(subject.username(), subject.tenantId(), id, action));
        SalesSnapshotController.writeJson(response, 200, body);
    }

    private JsonNode jsonBody(HttpServletRequest request) throws IOException {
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
                throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
            }
            return node;
        } catch (SalesOrderFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new SalesOrderFailures.BadRequest("Invalid sales order payload");
        }
    }
}
