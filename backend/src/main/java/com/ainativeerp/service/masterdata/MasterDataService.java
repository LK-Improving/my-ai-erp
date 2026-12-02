package com.ainativeerp.service.masterdata;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import com.ainativeerp.mapper.masterdata.CustomerMapper;
import com.ainativeerp.mapper.masterdata.DepartmentMapper;
import com.ainativeerp.mapper.masterdata.ProductMapper;
import com.ainativeerp.mapper.masterdata.SupplierMapper;
import com.ainativeerp.mapper.masterdata.WarehouseMapper;
import com.ainativeerp.model.masterdata.entity.CustomerRow;
import com.ainativeerp.model.masterdata.entity.DepartmentRow;
import com.ainativeerp.model.masterdata.entity.ProductRow;
import com.ainativeerp.model.masterdata.entity.SupplierRow;
import com.ainativeerp.model.masterdata.entity.WarehouseRow;
import com.ainativeerp.model.masterdata.vo.CustomerView;
import com.ainativeerp.model.masterdata.vo.DepartmentDetailView;
import com.ainativeerp.model.masterdata.vo.DepartmentView;
import com.ainativeerp.model.masterdata.vo.MasterDataPage;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.model.masterdata.vo.ProductView;
import com.ainativeerp.model.masterdata.vo.SupplierView;
import com.ainativeerp.model.masterdata.vo.WarehouseView;
import com.ainativeerp.security.SalesPilotAllowList;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("postgres & sales-pilot & master-data-pilot")
class MasterDataConfiguration {

    @Bean
    MasterDataReader masterDataReader(
            CustomerMapper customers,
            ProductMapper products,
            SupplierMapper suppliers,
            WarehouseMapper warehouses,
            DepartmentMapper departments) {
        return new MasterDataReader(customers, products, suppliers, warehouses, departments);
    }

    @Bean
    MasterDataService masterDataService(SalesPilotAllowList allowList, MasterDataReader reader) {
        return new MasterDataService(allowList, reader);
    }

    @Bean
    CustomerCommandService customerCommandService(CustomerMapper customers, SalesPilotAllowList allowList) {
        return new CustomerCommandService(customers, allowList, Clock.systemUTC(), ZoneId.systemDefault());
    }

    @Bean
    ProductCommandService productCommandService(ProductMapper products, SalesPilotAllowList allowList) {
        return new ProductCommandService(products, allowList, Clock.systemUTC(), ZoneId.systemDefault());
    }
}

public class MasterDataService {

    private static final int CUSTOMER_PAGE_SIZE = 50;
    private static final int DEFAULT_PAGE_SIZE = 20;

    private final SalesPilotAllowList allowList;
    private final MasterDataReader reader;

    public MasterDataService(SalesPilotAllowList allowList, MasterDataReader reader) {
        this.allowList = allowList;
        this.reader = reader;
    }

    public List<CustomerView> customers(String username, String tenantId, String keyword, String pageIndex, String pageSize) {
        authorize(username, tenantId);
        PageWindow page = PageWindow.of(pageIndex, pageSize, CUSTOMER_PAGE_SIZE);
        return CustomerView.from(reader.customers(TextMatch.contains(keyword), page.offset(), page.pageSize()));
    }

    public List<ProductView> products(String username, String tenantId, String keyword) {
        authorize(username, tenantId);
        return ProductView.from(reader.products(TextMatch.contains(keyword)));
    }

    public MasterDataPage<SupplierView> suppliers(
            String username,
            String tenantId,
            String keyword,
            String level,
            String status,
            String pageIndex,
            String pageSize) {
        authorize(username, tenantId);
        PageWindow page = PageWindow.of(pageIndex, pageSize, DEFAULT_PAGE_SIZE);
        Integer levelValue = QueryValues.optionalInt(level, "level");
        Integer statusValue = QueryValues.optionalInt(status, "status");
        Counted<SupplierRow> counted = reader.suppliers(
                TextMatch.contains(keyword), levelValue, statusValue, page.offset(), page.pageSize());
        return MasterDataPage.ok(SupplierView.from(counted.items()), counted.total(), page.pageIndex(), page.pageSize());
    }

    public MasterDataResponse<SupplierView> supplier(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String parsed = QueryValues.requiredUuid(id);
        if (parsed == null) {
            throw new MasterDataFailures.NotFound("供应商 " + id + " 不存在");
        }
        SupplierRow row = reader.supplier(parsed);
        if (row == null) {
            throw new MasterDataFailures.NotFound("供应商 " + id + " 不存在");
        }
        return MasterDataResponse.ok(SupplierView.from(row));
    }

    public MasterDataResponse<SupplierView> supplierByCode(String username, String tenantId, String code) {
        authorize(username, tenantId);
        SupplierRow row = reader.supplierByCode(code);
        if (row == null) {
            throw new MasterDataFailures.NotFound("供应商 " + code + " 不存在");
        }
        return MasterDataResponse.ok(SupplierView.from(row));
    }

    public MasterDataPage<WarehouseView> warehouses(
            String username,
            String tenantId,
            String keyword,
            String type,
            String isActive,
            String pageIndex,
            String pageSize) {
        authorize(username, tenantId);
        PageWindow page = PageWindow.of(pageIndex, pageSize, DEFAULT_PAGE_SIZE);
        Integer typeValue = QueryValues.optionalInt(type, "type");
        Boolean active = QueryValues.optionalBoolean(isActive, "isActive");
        Counted<WarehouseRow> counted = reader.warehouses(
                TextMatch.contains(keyword), typeValue, active, page.offset(), page.pageSize());
        return MasterDataPage.ok(WarehouseView.from(counted.items()), counted.total(), page.pageIndex(), page.pageSize());
    }

    public MasterDataResponse<WarehouseView> warehouse(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String parsed = QueryValues.requiredUuid(id);
        if (parsed == null) {
            throw new MasterDataFailures.NotFound("仓库 " + id + " 不存在");
        }
        WarehouseRow row = reader.warehouse(parsed);
        if (row == null) {
            throw new MasterDataFailures.NotFound("仓库 " + id + " 不存在");
        }
        return MasterDataResponse.ok(WarehouseView.from(row));
    }

    public MasterDataPage<DepartmentView> departments(
            String username,
            String tenantId,
            String parentDepartmentId,
            String isActive,
            String pageIndex,
            String pageSize) {
        authorize(username, tenantId);
        PageWindow page = PageWindow.of(pageIndex, pageSize, DEFAULT_PAGE_SIZE);
        String parent = QueryValues.optionalUuid(parentDepartmentId, "parentDepartmentId");
        Boolean active = QueryValues.optionalBoolean(isActive, "isActive");
        Counted<DepartmentRow> counted = reader.departments(parent, active, page.offset(), page.pageSize());
        return MasterDataPage.ok(DepartmentView.from(counted.items()), counted.total(), page.pageIndex(), page.pageSize());
    }

    public MasterDataResponse<DepartmentDetailView> department(String username, String tenantId, String id) {
        authorize(username, tenantId);
        String parsed = QueryValues.requiredUuid(id);
        if (parsed == null) {
            throw new MasterDataFailures.NotFound("部门 " + id + " 不存在");
        }
        DepartmentDetailView detail = reader.department(parsed);
        if (detail == null) {
            throw new MasterDataFailures.NotFound("部门 " + id + " 不存在");
        }
        return MasterDataResponse.ok(detail);
    }

    private void authorize(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new MasterDataFailures.Forbidden();
        }
    }
}

class MasterDataReader {

    private final CustomerMapper customers;
    private final ProductMapper products;
    private final SupplierMapper suppliers;
    private final WarehouseMapper warehouses;
    private final DepartmentMapper departments;

    MasterDataReader(
            CustomerMapper customers,
            ProductMapper products,
            SupplierMapper suppliers,
            WarehouseMapper warehouses,
            DepartmentMapper departments) {
        this.customers = customers;
        this.products = products;
        this.suppliers = suppliers;
        this.warehouses = warehouses;
        this.departments = departments;
    }

    @Transactional(readOnly = true)
    public List<CustomerRow> customers(String keyword, long offset, int limit) {
        return list(customers.selectPage(keyword, offset, limit));
    }

    @Transactional(readOnly = true)
    public List<ProductRow> products(String keyword) {
        return list(products.selectList(keyword));
    }

    @Transactional(readOnly = true)
    public Counted<SupplierRow> suppliers(String keyword, Integer level, Integer status, long offset, int limit) {
        return new Counted<>(suppliers.count(keyword, level, status), list(suppliers.selectPage(keyword, level, status, offset, limit)));
    }

    @Transactional(readOnly = true)
    public SupplierRow supplier(String id) {
        return suppliers.selectById(id);
    }

    @Transactional(readOnly = true)
    public SupplierRow supplierByCode(String code) {
        return suppliers.selectByCode(code);
    }

    @Transactional(readOnly = true)
    public Counted<WarehouseRow> warehouses(String keyword, Integer type, Boolean isActive, long offset, int limit) {
        return new Counted<>(warehouses.count(keyword, type, isActive), list(warehouses.selectPage(keyword, type, isActive, offset, limit)));
    }

    @Transactional(readOnly = true)
    public WarehouseRow warehouse(String id) {
        return warehouses.selectById(id);
    }

    @Transactional(readOnly = true)
    public Counted<DepartmentRow> departments(String parentDepartmentId, Boolean isActive, long offset, int limit) {
        return new Counted<>(
                departments.count(parentDepartmentId, isActive),
                list(departments.selectPage(parentDepartmentId, isActive, offset, limit)));
    }

    @Transactional(readOnly = true)
    public DepartmentDetailView department(String id) {
        DepartmentRow row = departments.selectById(id);
        if (row == null) {
            return null;
        }
        DepartmentRow parent = null;
        if (row.getParentDepartmentId() != null) {
            parent = departments.selectById(row.getParentDepartmentId().toString());
        }
        return DepartmentDetailView.from(row, parent, departments.selectChildren(id), departments.selectEmployees(id));
    }

    private static <T> List<T> list(List<T> rows) {
        return rows == null ? List.of() : rows;
    }
}

record Counted<T>(long total, List<T> items) {
}

record PageWindow(int pageIndex, int pageSize, long offset) {

    static PageWindow of(String pageIndexRaw, String pageSizeRaw, int defaultPageSize) {
        int index = positive(pageIndexRaw, 1, "pageIndex");
        int size = positive(pageSizeRaw, defaultPageSize, "pageSize");
        return new PageWindow(index, size, (long) (index - 1) * size);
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

final class TextMatch {

    private TextMatch() {
    }

    static String contains(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String escaped = keyword.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}

final class QueryValues {

    private QueryValues() {
    }

    static Integer optionalInt(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        final long parsed;
        try {
            parsed = Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new MasterDataFailures.BadRequest(name + " 无效");
        }
        if (parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            throw new MasterDataFailures.BadRequest(name + " 无效");
        }
        return (int) parsed;
    }

    static Boolean optionalBoolean(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        if ("true".equalsIgnoreCase(text)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(text)) {
            return Boolean.FALSE;
        }
        throw new MasterDataFailures.BadRequest(name + " 无效");
    }

    static String optionalUuid(String raw, String name) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String parsed = requiredUuid(raw.trim());
        if (parsed == null) {
            throw new MasterDataFailures.BadRequest(name + " 无效");
        }
        return parsed;
    }

    static String requiredUuid(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw).toString();
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
