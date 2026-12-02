package com.ainativeerp.controller.dashboard;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.DashboardFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.dashboard.DashboardService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class DashboardController {

    private final DashboardService dashboards;
    private final ObjectMapper objectMapper;

    public DashboardController(DashboardService dashboards, ObjectMapper objectMapper) {
        this.dashboards = dashboards;
        this.objectMapper = objectMapper;
    }

    @GetMapping(DashboardPaths.OVERVIEW)
    void overview(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.overview(subject.username(), subject.tenantId()));
    }

    @GetMapping("/api/SalesDashboard/{date:\\d{4}-\\d{2}-\\d{2}.*}")
    void salesByDate(
            @PathVariable String date, JwtAuthenticationToken authentication, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.salesByDate(subject.username(), subject.tenantId(), requiredDay(date)));
    }

    @PostMapping("/api/SalesDashboard/refresh")
    void refreshSales(
            @RequestParam(required = false) String date,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.refreshSales(subject.username(), subject.tenantId(), optionalDay(date)));
    }

    @GetMapping("/api/InventoryDashboard/latest")
    void inventoryLatest(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.inventoryLatest(subject.username(), subject.tenantId()));
    }

    @GetMapping("/api/InventoryDashboard/{date:\\d{4}-\\d{2}-\\d{2}.*}")
    void inventoryByDate(
            @PathVariable String date, JwtAuthenticationToken authentication, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.inventoryByDate(subject.username(), subject.tenantId(), requiredDay(date)));
    }

    @PostMapping("/api/InventoryDashboard/refresh")
    void refreshInventory(
            @RequestParam(required = false) String date,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.refreshInventory(subject.username(), subject.tenantId(), optionalDay(date)));
    }

    @GetMapping("/api/ProductionDashboard/latest")
    void productionLatest(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.productionLatest(subject.username(), subject.tenantId()));
    }

    @GetMapping("/api/ProductionDashboard/{date:\\d{4}-\\d{2}-\\d{2}.*}")
    void productionByDate(
            @PathVariable String date, JwtAuthenticationToken authentication, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.productionByDate(subject.username(), subject.tenantId(), requiredDay(date)));
    }

    @PostMapping("/api/ProductionDashboard/refresh")
    void refreshProduction(
            @RequestParam(required = false) String date,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.refreshProduction(subject.username(), subject.tenantId(), optionalDay(date)));
    }

    @GetMapping("/api/FinanceDashboard/latest")
    void financeLatest(JwtAuthenticationToken authentication, HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.financeLatest(subject.username(), subject.tenantId()));
    }

    @GetMapping("/api/FinanceDashboard/{date:\\d{4}-\\d{2}-\\d{2}.*}")
    void financeByDate(
            @PathVariable String date, JwtAuthenticationToken authentication, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.financeByDate(subject.username(), subject.tenantId(), requiredDay(date)));
    }

    @PostMapping("/api/FinanceDashboard/refresh")
    void refreshFinance(
            @RequestParam(required = false) String date,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.refreshFinance(subject.username(), subject.tenantId(), optionalDay(date)));
    }

    @PostMapping(DashboardPaths.REFRESH_ALL)
    void refreshAll(
            @RequestParam(required = false) String date,
            JwtAuthenticationToken authentication,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = PilotSubject.from(authentication.getToken());
        write(response, dashboards.refreshAll(subject.username(), subject.tenantId(), optionalDay(date)));
    }

    private void write(HttpServletResponse response, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
    }

    private static LocalDateTime requiredDay(String raw) {
        try {
            return DashboardDates.day(raw);
        } catch (DateTimeParseException ex) {
            throw new DashboardFailures.BadDate("日期无法解析");
        }
    }

    private static LocalDateTime optionalDay(String raw) {
        if (raw == null || raw.isBlank()) {
            return DashboardDates.today();
        }
        return requiredDay(raw);
    }
}
