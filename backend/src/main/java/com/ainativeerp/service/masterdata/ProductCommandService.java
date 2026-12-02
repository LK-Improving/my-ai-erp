package com.ainativeerp.service.masterdata;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import com.ainativeerp.mapper.masterdata.ProductMapper;
import com.ainativeerp.model.masterdata.entity.ProductRow;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.model.masterdata.vo.ProductView;
import com.ainativeerp.security.SalesPilotAllowList;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.transaction.annotation.Transactional;

/**
 * 产品新增。.NET 的产品控制器只有列表 GET，这里按实体默认值补上。
 * 列表不按租户过滤，TenantId 用空 UUID。编码在租户内唯一，没传或空白时生成，避免空编码只能插入一次。
 */
public class ProductCommandService {

    static final String NIL_TENANT = "00000000-0000-0000-0000-000000000000";

    private static final DateTimeFormatter CODE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final ProductMapper products;
    private final SalesPilotAllowList allowList;
    private final Clock clock;
    private final ZoneId zone;

    public ProductCommandService(ProductMapper products, SalesPilotAllowList allowList, Clock clock, ZoneId zone) {
        this.products = products;
        this.allowList = allowList;
        this.clock = clock;
        this.zone = zone;
    }

    public static String productCode(LocalDateTime when) {
        return "P" + CODE_TIME.format(when);
    }

    @Transactional
    public MasterDataResponse<ProductView> create(String username, String tenantId, JsonNode body) {
        if (!allowList.permits(username, tenantId)) {
            throw new MasterDataFailures.Forbidden();
        }
        String code = text(body, "productCode");
        if (code == null || code.isBlank()) {
            code = productCode(LocalDateTime.ofInstant(clock.instant(), zone));
        }
        if (products.countByCode(NIL_TENANT, code) > 0) {
            throw new MasterDataFailures.BadRequest("产品编码已存在");
        }
        String name = text(body, "productName");
        if (name == null) {
            name = "";
        }
        String unit = text(body, "unit");
        if (unit == null) {
            unit = "个";
        }
        boolean active = flag(body, "isActive", true);
        BigDecimal standardPrice = money(body, "standardPrice");
        BigDecimal costPrice = money(body, "costPrice");
        String category = text(body, "category");
        String id = UUID.randomUUID().toString();
        products.insertProduct(
                id,
                text(body, "brand"),
                category,
                costPrice,
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC),
                text(body, "description"),
                active,
                integerOrZero(body, "leadTimeDays"),
                money(body, "minPrice"),
                code,
                name,
                integerOrZero(body, "safetyStockLevel"),
                text(body, "specifications"),
                standardPrice,
                NIL_TENANT,
                unit,
                money(body, "weight"));
        ProductRow row = new ProductRow();
        row.setId(UUID.fromString(id));
        row.setProductCode(code);
        row.setProductName(name);
        row.setCategory(category);
        row.setUnit(unit);
        row.setStandardPrice(standardPrice);
        row.setCostPrice(costPrice);
        row.setIsActive(active);
        return MasterDataResponse.ok(ProductView.from(row), "产品已创建");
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

    private static int integerOrZero(JsonNode body, String field) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return 0;
        }
        try {
            return Integer.parseInt(node.asText());
        } catch (NumberFormatException ex) {
            throw new MasterDataFailures.BadRequest(field + " 不是有效数字");
        }
    }

    private static boolean flag(JsonNode body, String field, boolean defaultValue) {
        JsonNode node = body == null ? null : body.get(field);
        if (node == null || node.isNull()) {
            return defaultValue;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        String text = node.asText();
        if ("true".equalsIgnoreCase(text)) {
            return true;
        }
        if ("false".equalsIgnoreCase(text)) {
            return false;
        }
        throw new MasterDataFailures.BadRequest(field + " 不是有效布尔值");
    }
}
