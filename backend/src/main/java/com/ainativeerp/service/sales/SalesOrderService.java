package com.ainativeerp.service.sales;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.exception.SalesOrderFailures;
import com.ainativeerp.mapper.sales.SalesOrderMapper;
import com.ainativeerp.model.sales.entity.SalesOrderRow;
import com.ainativeerp.model.sales.vo.SalesOrderVO;
import com.ainativeerp.security.SalesPilotAllowList;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("sqlserver & sales-pilot")
class SalesOrderConfiguration {

    @Bean
    SalesOrderReader salesOrderReader(SalesOrderMapper mapper) {
        return new SalesOrderReader(mapper);
    }

    @Bean
    SalesOrderService salesOrderService(SalesPilotAllowList allowList, SalesOrderReader reader) {
        return new SalesOrderService(allowList, reader);
    }
}

public class SalesOrderService {

    private final SalesPilotAllowList allowList;
    private final SalesOrderReader reader;

    public SalesOrderService(SalesPilotAllowList allowList, SalesOrderReader reader) {
        this.allowList = allowList;
        this.reader = reader;
    }

    public List<SalesOrderVO> list(String username, String tenantId, String startDate, String endDate) {
        UUID tenant = authorize(username, tenantId);
        DateRange range = dates(startDate, endDate);
        return SalesOrderVO.from(reader.list(tenant.toString(), range.start(), range.end()), tenant);
    }

    public SalesOrderVO.Fulfillment fulfillment(String username, String tenantId, String orderId) {
        UUID tenant = authorize(username, tenantId);
        UUID id = orderId(orderId);
        SalesOrderRow row = reader.fulfillment(tenant.toString(), id.toString());
        SalesOrderVO.Fulfillment status = SalesOrderVO.Fulfillment.from(row, tenant);
        if (status == null) {
            throw new SalesOrderFailures.Unavailable(id);
        }
        return status;
    }

    /**
     * 批准清单是本试点对 Sales.Order.Read 的已确认等价点。
     * 角色、permission 和 unique_name 不能放行。TenantId 必须能绑定订单表的 uniqueidentifier，否则在打开事务前拒绝。
     */
    private UUID authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new SalesOrderFailures.AccessDenied();
        }
        try {
            return UUID.fromString(tenantId);
        } catch (RuntimeException ex) {
            throw new SalesOrderFailures.AccessDenied();
        }
    }

    private static UUID orderId(String orderId) {
        try {
            return UUID.fromString(orderId);
        } catch (RuntimeException ex) {
            throw new SalesOrderFailures.NotFound();
        }
    }

    private static DateRange dates(String startDate, String endDate) {
        return new DateRange(parseDate(startDate), parseDate(endDate));
    }

    private static LocalDateTime parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        try {
            return LocalDateTime.parse(text, DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        } catch (DateTimeParseException ignored) {
            // 继续尝试日期或带偏移的形式。
        }
        try {
            return LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE).atStartOfDay();
        } catch (DateTimeParseException ignored) {
            // 继续尝试带偏移的形式。
        }
        try {
            return OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            throw new SalesOrderFailures.BadDate();
        }
    }

    private record DateRange(LocalDateTime start, LocalDateTime end) {
    }
}

class SalesOrderReader {

    private final SalesOrderMapper mapper;

    SalesOrderReader(SalesOrderMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<SalesOrderRow> list(String tenantId, LocalDateTime startDate, LocalDateTime endDate) {
        return mapper.selectLines(tenantId, startDate, endDate);
    }

    @Transactional(readOnly = true)
    public SalesOrderRow fulfillment(String tenantId, String orderId) {
        return mapper.selectFulfillment(tenantId, orderId);
    }
}
