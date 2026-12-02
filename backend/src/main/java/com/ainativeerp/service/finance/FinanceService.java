package com.ainativeerp.service.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.ainativeerp.exception.FinanceFailures;
import com.ainativeerp.mapper.finance.FinanceMapper;
import com.ainativeerp.model.masterdata.vo.MasterDataPage;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class FinanceConfiguration {

    @Bean
    FinanceService financeService(FinanceMapper finance, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        return new FinanceService(finance, allowList, objectMapper);
    }
}

public class FinanceService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.BASIC_ISO_DATE;

    private final FinanceMapper finance;
    private final SalesPilotAllowList allowList;
    private final ObjectMapper objectMapper;

    public FinanceService(FinanceMapper finance, SalesPilotAllowList allowList, ObjectMapper objectMapper) {
        this.finance = finance;
        this.allowList = allowList;
        this.objectMapper = objectMapper;
    }

    public static String documentNo(String prefix, LocalDateTime when, int suffix) {
        if (suffix < 1000 || suffix > 9998) {
            throw new IllegalArgumentException("suffix");
        }
        return prefix + DAY.format(when) + suffix;
    }

    @Transactional
    public MasterDataResponse<JsonNode> createInvoice(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        String id = UUID.randomUUID().toString();
        finance.insertInvoice(
                id,
                now,
                requiredUuid(body, "customerId"),
                dateOr(body, "dueDate", now.plusDays(30)),
                dateOr(body, "invoiceDate", now),
                documentNo("INV", now, suffix()),
                text(body, "remark"),
                optionalUuid(body, "salesOrderId"),
                money(body, "taxAmount"),
                money(body, "totalAmount"),
                enumValue(body, "type"));
        return MasterDataResponse.ok(invoiceView(id), "发票创建成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> issueInvoice(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String invoiceId = pathUuid(id);
        requireInvoiceStatus(invoiceId, 0, "只有草稿状态的发票才能开具");
        changed(finance.updateInvoiceStatus(invoiceId, 0, 1, utcNow()), "只有草稿状态的发票才能开具");
        return MasterDataResponse.ok(invoiceView(invoiceId), "发票已开具");
    }

    @Transactional
    public MasterDataResponse<JsonNode> cancelInvoice(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String invoiceId = pathUuid(id);
        Integer status = finance.invoiceStatus(invoiceId);
        if (status == null) {
            throw missing(invoiceId);
        }
        if (status == 3) {
            throw new FinanceFailures.Conflict("已全额付款的发票不能取消");
        }
        changed(finance.updateInvoiceStatus(invoiceId, status, 5, utcNow()), "已全额付款的发票不能取消");
        return MasterDataResponse.ok(invoiceView(invoiceId), "发票已作废");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> invoice(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(invoiceView(pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createPayment(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        String invoiceId = requiredUuid(body, "invoiceId");
        if (finance.invoiceStatus(invoiceId) == null) {
            throw new FinanceFailures.NotFound("发票不存在：" + invoiceId);
        }
        BigDecimal amount = positiveAmount(money(body, "amount"));
        LocalDateTime now = utcNow();
        String id = UUID.randomUUID().toString();
        changed(finance.applyInvoicePayment(invoiceId, amount, now), "发票已作废、已结清或付款金额超过未结余额");
        finance.insertPayment(
                id,
                amount,
                now,
                invoiceId,
                enumValue(body, "method"),
                dateOr(body, "paymentDate", now),
                documentNo("PAY", now, suffix()),
                text(body, "referenceNo"),
                text(body, "remark"),
                enumValue(body, "type"));
        return MasterDataResponse.ok(readObject(finance.findPayment(id), id), "付款创建成功");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> payment(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(readObject(finance.findPayment(pathUuid(id)), pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createExpense(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        String id = UUID.randomUUID().toString();
        finance.insertExpense(
                id,
                money(body, "amount"),
                enumValue(body, "category"),
                now,
                text(body, "description"),
                dateOr(body, "expenseDate", now),
                documentNo("EXP", now, suffix()));
        insertAttachments(id, body.get("attachments"), now);
        return MasterDataResponse.ok(expenseView(id), "费用创建成功");
    }

    @Transactional
    public MasterDataResponse<JsonNode> submitExpense(String username, String tenantId, String id) {
        return moveExpense(username, tenantId, id, 0, 1, "只有草稿状态的费用单才能提交审批", "已提交审批");
    }

    @Transactional
    public MasterDataResponse<JsonNode> approveExpense(String username, String tenantId, String id) {
        return moveExpense(username, tenantId, id, 1, 2, "只有待审批状态的费用单才能审批", "审批通过");
    }

    @Transactional
    public MasterDataResponse<JsonNode> rejectExpense(String username, String tenantId, String id) {
        return moveExpense(username, tenantId, id, 1, 3, "只有待审批状态的费用单才能拒绝", "已驳回");
    }

    @Transactional
    public MasterDataResponse<JsonNode> markExpensePaid(String username, String tenantId, String id) {
        return moveExpense(username, tenantId, id, 2, 4, "只有已审批的费用单才能标记为已付款", "已标记付款");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> expense(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(expenseView(pathUuid(id)));
    }

    @Transactional
    public MasterDataResponse<JsonNode> createReceivable(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        String id = UUID.randomUUID().toString();
        finance.insertReceivable(
                id,
                money(body, "receivableAmount"),
                now,
                requiredUuid(body, "customerId"),
                dateOr(body, "dueDate", now.plusDays(30)),
                optionalUuid(body, "invoiceId"),
                documentNo("AR", now, suffix()),
                text(body, "remark"));
        return MasterDataResponse.ok(readObject(finance.findReceivable(id), id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> receive(String username, String tenantId, String id, BigDecimal amount) {
        authorize(username, tenantId);
        BigDecimal payment = positiveAmount(amount);
        String receivableId = pathUuid(id);
        Integer status = finance.receivableStatus(receivableId);
        if (status == null) {
            throw missing(receivableId);
        }
        if (status == 2) {
            throw new FinanceFailures.Conflict("已全额收款的应收账款不能再次收款");
        }
        changed(
                finance.applyReceivablePayment(receivableId, payment, utcNow()),
                "应收账款已结清或收款金额超过未结余额");
        return MasterDataResponse.ok(readObject(finance.findReceivable(receivableId), receivableId), "收款记录成功");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> receivable(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(readObject(finance.findReceivable(pathUuid(id)), pathUuid(id)));
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> receivables(
            String username,
            String tenantId,
            String customerId,
            String status,
            String startDate,
            String endDate,
            String pageIndex,
            String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String customer = blankToNullUuid(customerId, "customerId");
        Integer parsedStatus = parseStatus(status);
        LocalDateTime start = parseTimestamp(startDate, "startDate");
        LocalDateTime end = parseTimestamp(endDate, "endDate");
        return MasterDataPage.ok(
                readList(finance.selectReceivables(customer, parsedStatus, start, end, window.offset(), window.pageSize())),
                finance.countReceivables(customer, parsedStatus, start, end),
                window.pageIndex(),
                window.pageSize());
    }

    @Transactional
    public MasterDataResponse<JsonNode> createPayable(String username, String tenantId, JsonNode body) {
        authorize(username, tenantId);
        LocalDateTime now = utcNow();
        String id = UUID.randomUUID().toString();
        finance.insertPayable(
                id,
                money(body, "payableAmount"),
                now,
                dateOr(body, "dueDate", now.plusDays(30)),
                documentNo("AP", now, suffix()),
                optionalUuid(body, "purchaseInvoiceId"),
                text(body, "remark"),
                requiredUuid(body, "supplierId"));
        return MasterDataResponse.ok(readObject(finance.findPayable(id), id));
    }

    @Transactional
    public MasterDataResponse<JsonNode> pay(String username, String tenantId, String id, BigDecimal amount) {
        authorize(username, tenantId);
        BigDecimal payment = positiveAmount(amount);
        String payableId = pathUuid(id);
        Integer status = finance.payableStatus(payableId);
        if (status == null) {
            throw missing(payableId);
        }
        if (status == 2) {
            throw new FinanceFailures.Conflict("已全额付款的应付账款不能再次付款");
        }
        changed(
                finance.applyPayablePayment(payableId, payment, utcNow()),
                "应付账款已结清或付款金额超过未结余额");
        return MasterDataResponse.ok(readObject(finance.findPayable(payableId), payableId), "付款记录成功");
    }

    @Transactional(readOnly = true)
    public MasterDataResponse<JsonNode> payable(String username, String tenantId, String id) {
        authorize(username, tenantId);
        return MasterDataResponse.ok(readObject(finance.findPayable(pathUuid(id)), pathUuid(id)));
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> payables(
            String username,
            String tenantId,
            String supplierId,
            String status,
            String startDate,
            String endDate,
            String pageIndex,
            String pageSize) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        String supplier = blankToNullUuid(supplierId, "supplierId");
        Integer parsedStatus = parseStatus(status);
        LocalDateTime start = parseTimestamp(startDate, "startDate");
        LocalDateTime end = parseTimestamp(endDate, "endDate");
        return MasterDataPage.ok(
                readList(finance.selectPayables(supplier, parsedStatus, start, end, window.offset(), window.pageSize())),
                finance.countPayables(supplier, parsedStatus, start, end),
                window.pageIndex(),
                window.pageSize());
    }

    public static BigDecimal scale(BigDecimal amount) {
        if (amount == null) {
            throw new FinanceFailures.BadRequest("amount 不能为空");
        }
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal positiveAmount(BigDecimal amount) {
        BigDecimal scaled = scale(amount);
        if (scaled.signum() <= 0) {
            throw new FinanceFailures.BadRequest("amount 必须大于 0");
        }
        return scaled;
    }

    private MasterDataResponse<JsonNode> moveExpense(
            String username, String tenantId, String id, int expected, int next, String conflict, String message) {
        authorize(username, tenantId);
        String expenseId = pathUuid(id);
        Integer status = finance.expenseStatus(expenseId);
        if (status == null) {
            throw missing(expenseId);
        }
        if (status != expected) {
            throw new FinanceFailures.Conflict(conflict);
        }
        changed(finance.updateExpenseStatus(expenseId, expected, next, utcNow()), conflict);
        return MasterDataResponse.ok(expenseView(expenseId), message);
    }

    private void insertAttachments(String expenseId, JsonNode attachments, LocalDateTime now) {
        if (attachments == null || attachments.isNull()) {
            return;
        }
        if (!attachments.isArray()) {
            throw new FinanceFailures.BadRequest("attachments 必须是数组");
        }
        for (JsonNode attachment : attachments) {
            finance.insertAttachment(
                    UUID.randomUUID().toString(),
                    now,
                    expenseId,
                    blank(text(attachment, "fileName")),
                    blank(text(attachment, "filePath")),
                    fileSize(attachment),
                    blank(text(attachment, "fileType")));
        }
    }

    private JsonNode invoiceView(String id) {
        ObjectNode row = (ObjectNode) readObject(finance.findInvoice(id), id);
        row.set("payments", readArray(finance.findPayments(id)));
        return row;
    }

    private JsonNode expenseView(String id) {
        ObjectNode row = (ObjectNode) readObject(finance.findExpense(id), id);
        row.set("attachments", readArray(finance.findAttachments(id)));
        return row;
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new FinanceFailures.AccessDenied();
        }
    }

    private void requireInvoiceStatus(String id, int expected, String conflict) {
        Integer status = finance.invoiceStatus(id);
        if (status == null) {
            throw missing(id);
        }
        if (status != expected) {
            throw new FinanceFailures.Conflict(conflict);
        }
    }

    private static void changed(int updated, String conflict) {
        if (updated != 1) {
            throw new FinanceFailures.Conflict(conflict);
        }
    }

    private static FinanceFailures.NotFound missing(String id) {
        return new FinanceFailures.NotFound("找不到记录：" + id);
    }

    private JsonNode readObject(String json, String id) {
        if (json == null || json.isBlank()) {
            throw missing(id);
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isObject()) {
                throw new IllegalStateException("finance row is not an object");
            }
            return node;
        } catch (FinanceFailures.NotFound ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("finance row is not json", ex);
        }
    }

    private ArrayNode readArray(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createArrayNode();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node instanceof ArrayNode array) {
                return array;
            }
            return objectMapper.createArrayNode();
        } catch (Exception ex) {
            throw new IllegalStateException("finance list is not json", ex);
        }
    }

    private List<JsonNode> readList(String json) {
        List<JsonNode> items = new ArrayList<>();
        readArray(json).forEach(items::add);
        return items;
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static int suffix() {
        return ThreadLocalRandom.current().nextInt(1000, 9999);
    }

    private static String requiredUuid(JsonNode body, String field) {
        String value = text(body, field);
        if (value == null || value.isBlank()) {
            throw new FinanceFailures.BadRequest(field + " 不能为空");
        }
        return uuid(value, field);
    }

    private static String optionalUuid(JsonNode body, String field) {
        String value = text(body, field);
        if (value == null || value.isBlank()) {
            return "";
        }
        return uuid(value, field);
    }

    private static String blankToNullUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return uuid(raw, field);
    }

    private static String pathUuid(String raw) {
        return uuid(raw, "id");
    }

    private static String uuid(String raw, String field) {
        try {
            return UUID.fromString(raw.trim()).toString();
        } catch (RuntimeException ex) {
            throw new FinanceFailures.BadRequest(field + " 不是有效标识");
        }
    }

    private static String text(JsonNode body, String field) {
        if (body == null || body.isNull()) {
            return null;
        }
        JsonNode node = body.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.asText();
    }

    private static String blank(String value) {
        return value == null ? "" : value;
    }

    private static long fileSize(JsonNode attachment) {
        JsonNode node = attachment == null ? null : attachment.get("fileSize");
        if (node == null || node.isNull()) {
            return 0L;
        }
        try {
            return Long.parseLong(node.asText());
        } catch (NumberFormatException ex) {
            throw new FinanceFailures.BadRequest("fileSize 不是有效数字");
        }
    }

    private static BigDecimal money(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return new BigDecimal("0.00");
        }
        try {
            return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new FinanceFailures.BadRequest(field + " 不是有效金额");
        }
    }

    private static int enumValue(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return 0;
        }
        try {
            return Integer.parseInt(node.asText());
        } catch (NumberFormatException ex) {
            throw new FinanceFailures.BadRequest(field + " 不是有效枚举");
        }
    }

    private static LocalDateTime dateOr(JsonNode body, String field, LocalDateTime fallback) {
        LocalDateTime parsed = parseTimestamp(text(body, field), field);
        return parsed == null ? fallback : parsed;
    }

    private static LocalDateTime parseTimestamp(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException ignored) {
            // 继续尝试带时区或纯日期。
        }
        try {
            return OffsetDateTime.parse(text).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // 继续尝试纯日期。
        }
        try {
            return LocalDate.parse(text).atStartOfDay();
        } catch (DateTimeParseException ex) {
            throw new FinanceFailures.BadRequest(name + " 不是有效日期");
        }
    }

    private static Integer parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (NumberFormatException ex) {
            throw new FinanceFailures.BadRequest("status 不是有效状态");
        }
    }

    private record Window(int pageIndex, int pageSize, long offset) {

        static Window of(String pageIndexRaw, String pageSizeRaw) {
            int index = positive(pageIndexRaw, 1, "pageIndex");
            int size = positive(pageSizeRaw, 20, "pageSize");
            return new Window(index, size, (long) (index - 1) * size);
        }

        private static int positive(String raw, int defaultValue, String name) {
            if (raw == null || raw.isBlank()) {
                return defaultValue;
            }
            final long parsed;
            try {
                parsed = Long.parseLong(raw.trim());
            } catch (NumberFormatException ex) {
                throw new FinanceFailures.BadRequest(name + " 必须大于 0");
            }
            if (parsed < 1 || parsed > Integer.MAX_VALUE) {
                throw new FinanceFailures.BadRequest(name + " 必须大于 0");
            }
            return (int) parsed;
        }
    }
}
