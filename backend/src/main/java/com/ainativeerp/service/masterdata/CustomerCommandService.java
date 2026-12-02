package com.ainativeerp.service.masterdata;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import com.ainativeerp.mapper.masterdata.CustomerMapper;
import com.ainativeerp.model.masterdata.entity.CustomerRow;
import com.ainativeerp.model.masterdata.vo.CustomerView;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.transaction.annotation.Transactional;

/**
 * 客户新增。.NET 不写 TenantId，实体默认是空 GUID。客户列表也不按租户过滤，所以这里同样用空 UUID。
 * 等级、状态和国家用实体初始值，创建请求里没有这三列。
 */
public class CustomerCommandService {

    static final String NIL_TENANT = "00000000-0000-0000-0000-000000000000";

    private static final DateTimeFormatter CODE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final CustomerMapper customers;
    private final SalesPilotAllowList allowList;
    private final Clock clock;
    private final ZoneId zone;

    public CustomerCommandService(CustomerMapper customers, SalesPilotAllowList allowList, Clock clock, ZoneId zone) {
        this.customers = customers;
        this.allowList = allowList;
        this.clock = clock;
        this.zone = zone;
    }

    public static String customerCode(LocalDateTime when) {
        return "C" + CODE_TIME.format(when);
    }

    @Transactional
    public MasterDataResponse<CustomerView> create(String username, String tenantId, JsonNode body) {
        if (!allowList.permits(username, tenantId)) {
            throw new MasterDataFailures.Forbidden();
        }
        LocalDateTime createdAt = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        String code = customerCode(LocalDateTime.ofInstant(clock.instant(), zone));
        String name = text(body, "customerName");
        if (name == null) {
            name = "";
        }
        String id = UUID.randomUUID().toString();
        BigDecimal creditLimit = money(body, "creditLimit");
        String contactPerson = text(body, "contactPerson");
        String contactPhone = text(body, "contactPhone");
        String contactEmail = text(body, "contactEmail");
        customers.insertCustomer(
                id,
                text(body, "address"),
                text(body, "city"),
                contactEmail,
                contactPerson,
                contactPhone,
                createdAt,
                creditLimit,
                code,
                name,
                text(body, "industry"),
                text(body, "province"),
                NIL_TENANT);
        CustomerRow row = new CustomerRow();
        row.setId(UUID.fromString(id));
        row.setCustomerCode(code);
        row.setCustomerName(name);
        row.setContactPerson(contactPerson);
        row.setContactPhone(contactPhone);
        row.setContactEmail(contactEmail);
        row.setLevel(3);
        row.setStatus(0);
        return MasterDataResponse.ok(CustomerView.from(row), "客户已创建");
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

    private static BigDecimal money(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return new BigDecimal("0.00");
        }
        try {
            return new BigDecimal(node.asText()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            throw new MasterDataFailures.BadRequest(field + " 不是有效金额");
        }
    }
}
