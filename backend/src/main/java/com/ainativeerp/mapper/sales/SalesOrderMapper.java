package com.ainativeerp.mapper.sales;

import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.model.sales.entity.SalesOrderRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SalesOrderMapper {

    @Results(id = "salesOrderLine", value = {
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "orderNumber", property = "orderNumber"),
            @Result(column = "customerId", property = "customerId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "customerName", property = "customerName"),
            @Result(column = "orderDate", property = "orderDate"),
            @Result(column = "deliveryDate", property = "deliveryDate"),
            @Result(column = "status", property = "status"),
            @Result(column = "totalAmount", property = "totalAmount"),
            @Result(column = "discountAmount", property = "discountAmount"),
            @Result(column = "taxAmount", property = "taxAmount"),
            @Result(column = "netAmount", property = "netAmount"),
            @Result(column = "grossMargin", property = "grossMargin"),
            @Result(column = "salesPerson", property = "salesPerson"),
            @Result(column = "notes", property = "notes"),
            @Result(column = "tenantId", property = "tenantId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "productId", property = "productId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "quantity", property = "quantity"),
            @Result(column = "unitPrice", property = "unitPrice"),
            @Result(column = "discount", property = "discount"),
            @Result(column = "lineTotal", property = "lineTotal")
    })
    @Select("""
            SELECT
                o.Id AS id,
                o.OrderNumber AS orderNumber,
                o.CustomerId AS customerId,
                c.CustomerName AS customerName,
                o.OrderDate AS orderDate,
                o.DeliveryDate AS deliveryDate,
                o.Status AS status,
                o.TotalAmount AS totalAmount,
                o.DiscountAmount AS discountAmount,
                o.TaxAmount AS taxAmount,
                o.NetAmount AS netAmount,
                o.GrossMargin AS grossMargin,
                o.SalesPerson AS salesPerson,
                o.Notes AS notes,
                o.TenantId AS tenantId,
                i.ProductId AS productId,
                i.Quantity AS quantity,
                i.UnitPrice AS unitPrice,
                i.Discount AS discount,
                i.LineTotal AS lineTotal
            FROM SalesOrders o
            LEFT JOIN Customers c
                ON c.Id = o.CustomerId
               AND c.TenantId = o.TenantId
               AND c.IsDeleted = 0
            LEFT JOIN SalesOrderItems i
                ON i.SalesOrderId = o.Id
               AND i.TenantId = o.TenantId
               AND i.IsDeleted = 0
            WHERE o.TenantId = CAST(#{tenantId} AS uniqueidentifier)
              AND o.IsDeleted = 0
              AND (#{startDate,jdbcType=TIMESTAMP} IS NULL OR o.OrderDate >= #{startDate,jdbcType=TIMESTAMP})
              AND (#{endDate,jdbcType=TIMESTAMP} IS NULL OR o.OrderDate <= #{endDate,jdbcType=TIMESTAMP})
            ORDER BY o.OrderDate DESC, o.Id, i.Id
            """)
    List<SalesOrderRow> selectLines(
            @Param("tenantId") String tenantId,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);

    @Results(value = {
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "orderNumber", property = "orderNumber"),
            @Result(column = "status", property = "status"),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "updatedAt", property = "updatedAt"),
            @Result(column = "tenantId", property = "tenantId", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class)
    })
    @Select("""
            SELECT
                o.Id AS id,
                o.OrderNumber AS orderNumber,
                o.Status AS status,
                o.CreatedAt AS createdAt,
                o.UpdatedAt AS updatedAt,
                o.TenantId AS tenantId
            FROM SalesOrders o
            WHERE o.Id = CAST(#{orderId} AS uniqueidentifier)
              AND o.TenantId = CAST(#{tenantId} AS uniqueidentifier)
              AND o.IsDeleted = 0
            """)
    SalesOrderRow selectFulfillment(@Param("tenantId") String tenantId, @Param("orderId") String orderId);
}
