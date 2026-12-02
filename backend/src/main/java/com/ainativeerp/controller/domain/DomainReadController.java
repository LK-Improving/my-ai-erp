package com.ainativeerp.controller.domain;

import java.io.IOException;

import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.domain.DomainReadService;
import com.ainativeerp.service.masterdata.MasterDataFailures;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class DomainReadController {

    private static final String JSON_UTF8 = "application/json; charset=utf-8";

    private final DomainReadService service;
    private final ObjectMapper objectMapper;

    public DomainReadController(DomainReadService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @GetMapping(DomainReadPaths.INVENTORY_TRANSACTION)
    void inventoryTransactions(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.inventoryTransactions(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.EMPLOYEE)
    void employees(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.employees(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.ATTENDANCE)
    void attendances(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.attendances(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.PURCHASE_ORDER)
    void purchaseOrders(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.purchaseOrders(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.PRODUCTION_ORDER)
    void productionOrders(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.productionOrders(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.BOM)
    void boms(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.boms(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.INVOICE)
    void invoices(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.invoices(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.EXPENSE)
    void expenses(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.expenses(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    @GetMapping(DomainReadPaths.PAYMENT)
    void payments(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        respond(authentication, response, subject -> service.payments(
                subject.username(), subject.tenantId(), pageIndex, pageSize));
    }

    private void respond(
            JwtAuthenticationToken authentication,
            HttpServletResponse response,
            java.util.function.Function<PilotSubject, Object> body) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        try {
            write(response, 200, objectMapper.writeValueAsBytes(body.apply(subject)));
        } catch (MasterDataFailures.Forbidden ex) {
            write(response, 403, objectMapper.writeValueAsBytes(MasterDataResponse.fail("无权访问", "FORBIDDEN")));
        } catch (MasterDataFailures.BadRequest ex) {
            write(response, 400, objectMapper.writeValueAsBytes(MasterDataResponse.fail(ex.getMessage(), "BAD_REQUEST")));
        }
    }

    private static void write(HttpServletResponse response, int status, byte[] body) throws IOException {
        response.setStatus(status);
        response.setHeader(HttpHeaders.CONTENT_TYPE, JSON_UTF8);
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
        response.flushBuffer();
    }
}
