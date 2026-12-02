package com.ainativeerp.service.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

import com.ainativeerp.mapper.domain.DomainReadMapper;
import com.ainativeerp.model.masterdata.vo.MasterDataPage;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.masterdata.MasterDataFailures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class DomainReadConfiguration {

    @Bean
    DomainReadService domainReadService(SalesPilotAllowList allowList, DomainReadMapper mapper, ObjectMapper objectMapper) {
        return new DomainReadService(allowList, mapper, objectMapper);
    }
}

public class DomainReadService {

    private final SalesPilotAllowList allowList;
    private final DomainReadMapper mapper;
    private final ObjectMapper objectMapper;

    public DomainReadService(SalesPilotAllowList allowList, DomainReadMapper mapper, ObjectMapper objectMapper) {
        this.allowList = allowList;
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> inventoryTransactions(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countInventoryTransactions, mapper::selectInventoryTransactions);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> employees(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countEmployees, mapper::selectEmployees);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> attendances(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countAttendances, mapper::selectAttendances);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> purchaseOrders(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countPurchaseOrders, mapper::selectPurchaseOrders);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> productionOrders(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countProductionOrders, mapper::selectProductionOrders);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> boms(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countBoms, mapper::selectBoms);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> invoices(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countInvoices, mapper::selectInvoices);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> expenses(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countExpenses, mapper::selectExpenses);
    }

    @Transactional(readOnly = true)
    public MasterDataPage<JsonNode> payments(String username, String tenantId, String pageIndex, String pageSize) {
        return page(username, tenantId, pageIndex, pageSize, mapper::countPayments, mapper::selectPayments);
    }

    private MasterDataPage<JsonNode> page(
            String username,
            String tenantId,
            String pageIndex,
            String pageSize,
            LongSupplier total,
            PageQuery query) {
        authorize(username, tenantId);
        Window window = Window.of(pageIndex, pageSize);
        return MasterDataPage.ok(
                readArray(query.select(window.offset(), window.pageSize())),
                total.getAsLong(),
                window.pageIndex(),
                window.pageSize());
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new MasterDataFailures.Forbidden();
        }
    }

    private List<JsonNode> readArray(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            if (!node.isArray()) {
                return List.of();
            }
            List<JsonNode> items = new ArrayList<>(node.size());
            node.forEach(items::add);
            return items;
        } catch (Exception ex) {
            throw new IllegalStateException("domain read payload is not a JSON array", ex);
        }
    }

    @FunctionalInterface
    interface PageQuery {

        String select(long offset, int limit);
    }

    record Window(int pageIndex, int pageSize, long offset) {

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
                throw new MasterDataFailures.BadRequest(name + " 必须大于 0");
            }
            if (parsed < 1 || parsed > Integer.MAX_VALUE) {
                throw new MasterDataFailures.BadRequest(name + " 必须大于 0");
            }
            return (int) parsed;
        }
    }
}
