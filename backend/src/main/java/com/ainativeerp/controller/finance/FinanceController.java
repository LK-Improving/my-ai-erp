package com.ainativeerp.controller.finance;

import java.io.IOException;
import java.math.BigDecimal;

import com.ainativeerp.controller.sales.SalesSnapshotController;
import com.ainativeerp.exception.FinanceFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.service.finance.FinanceService;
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

/**
 * 发票、付款、费用的详情和状态命令，以及应收、应付。
 * 三个列表 GET 仍由 domain 承接，这里不注册。
 */
@Controller
@Profile("postgres & sales-pilot & master-data-pilot")
public class FinanceController {

    private final FinanceService finance;
    private final ObjectMapper objectMapper;

    public FinanceController(FinanceService finance, ObjectMapper objectMapper) {
        this.finance = finance;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/Invoice")
    void createInvoice(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.createInvoice(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/Invoice/{id}")
    void invoice(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.invoice(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Invoice/{id}/issue")
    void issueInvoice(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.issueInvoice(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Invoice/{id}/cancel")
    void cancelInvoice(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.cancelInvoice(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Payment")
    void createPayment(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.createPayment(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/Payment/{id}")
    void payment(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.payment(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Expense")
    void createExpense(JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.createExpense(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/Expense/{id}")
    void expense(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.expense(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Expense/{id}/submit")
    void submitExpense(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.submitExpense(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Expense/{id}/approve")
    void approveExpense(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.approveExpense(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Expense/{id}/reject")
    void rejectExpense(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.rejectExpense(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/Expense/{id}/mark-paid")
    void markExpensePaid(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.markExpensePaid(subject.username(), subject.tenantId(), id));
    }

    @GetMapping("/api/AccountReceivable")
    void receivables(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.receivables(
                subject.username(), subject.tenantId(), customerId, status, startDate, endDate, pageIndex, pageSize));
    }

    @PostMapping("/api/AccountReceivable")
    void createReceivable(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.createReceivable(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/AccountReceivable/{id}")
    void receivable(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.receivable(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/AccountReceivable/{id}/payment")
    void receive(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.receive(subject.username(), subject.tenantId(), id, amount(request)));
    }

    @GetMapping("/api/AccountPayable")
    void payables(
            JwtAuthenticationToken authentication,
            @RequestParam(required = false) String supplierId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String pageIndex,
            @RequestParam(required = false) String pageSize,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.payables(
                subject.username(), subject.tenantId(), supplierId, status, startDate, endDate, pageIndex, pageSize));
    }

    @PostMapping("/api/AccountPayable")
    void createPayable(
            JwtAuthenticationToken authentication, HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.createPayable(subject.username(), subject.tenantId(), body(request)));
    }

    @GetMapping("/api/AccountPayable/{id}")
    void payable(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletResponse response)
            throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.payable(subject.username(), subject.tenantId(), id));
    }

    @PostMapping("/api/AccountPayable/{id}/payment")
    void pay(JwtAuthenticationToken authentication, @PathVariable String id, HttpServletRequest request,
            HttpServletResponse response) throws IOException {
        PilotSubject subject = subject(authentication);
        write(response, finance.pay(subject.username(), subject.tenantId(), id, amount(request)));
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
                throw new FinanceFailures.BadRequest("请求体必须是 JSON 对象");
            }
            return node;
        } catch (FinanceFailures.BadRequest ex) {
            throw ex;
        } catch (Exception ex) {
            throw new FinanceFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private BigDecimal amount(HttpServletRequest request) throws IOException {
        byte[] raw = request.getInputStream().readAllBytes();
        if (raw.length == 0) {
            throw new FinanceFailures.BadRequest("amount 不能为空");
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node == null || node.isNull() || (!node.isNumber() && !node.isTextual())) {
                throw new FinanceFailures.BadRequest("amount 不是有效金额");
            }
            return FinanceService.scale(new BigDecimal(node.asText()));
        } catch (FinanceFailures.BadRequest ex) {
            throw ex;
        } catch (NumberFormatException ex) {
            throw new FinanceFailures.BadRequest("amount 不是有效金额");
        } catch (Exception ex) {
            throw new FinanceFailures.BadRequest("请求体不是有效的 JSON");
        }
    }

    private void write(HttpServletResponse response, Object body) throws IOException {
        SalesSnapshotController.writeJson(response, 200, objectMapper.writeValueAsBytes(body));
    }
}
