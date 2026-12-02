package com.ainativeerp.mapper.approval;

import java.util.List;

import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot & master-data-pilot & sales-draft-pilot")
public interface SalesDraftMapper {
    record Row(String id, String requester, String payload, String status, String rawStatus, String orderId, String orderNumber) {}

    String COLUMNS = "\"Id\"::text AS \"id\", \"RequestedBy\" AS \"requester\", \"Payload\"::text AS \"payload\", "
            + "CASE WHEN \"ExpiresAt\" <= clock_timestamp() AND \"Status\" IN ('proposed', 'pending') "
            + "THEN 'expired' ELSE \"Status\" END AS \"status\", \"Status\" AS \"rawStatus\", "
            + "\"OrderId\"::text AS \"orderId\", \"OrderNumber\" AS \"orderNumber\"";
    String ONE = " FROM erp.\"SalesDraftProposals\" WHERE \"TenantId\" = CAST(#{tenant} AS uuid) AND \"Id\" = CAST(#{id} AS uuid)";

    @Select("SELECT " + COLUMNS + " FROM erp.\"SalesDraftProposals\" WHERE \"TenantId\" = CAST(#{tenant} AS uuid)"
            + " AND (\"RequestedBy\" = #{user} OR (#{approver} AND \"Status\" <> 'proposed'))"
            + " ORDER BY CASE WHEN \"Status\" IN ('proposed', 'pending') AND \"ExpiresAt\" > CURRENT_TIMESTAMP THEN 0 ELSE 1 END,"
            + " \"CreatedAt\" DESC, \"Id\" LIMIT 50")
    List<Row> list(@Param("tenant") String tenant, @Param("user") String user, @Param("approver") boolean approver);

    @Select("SELECT " + COLUMNS + ONE + " FOR UPDATE")
    Row lock(@Param("tenant") String tenant, @Param("id") String id);

    @Select("SELECT " + COLUMNS + ONE)
    Row read(@Param("tenant") String tenant, @Param("id") String id);

    @Select("""
            SELECT "Role" FROM erp."LoginAccounts"
            WHERE "Username" = #{user} AND "TenantId" = CAST(#{tenant} AS uuid) AND NOT "IsDeleted"
            FOR SHARE
            """)
    String accountRole(@Param("tenant") String tenant, @Param("user") String user);

    @Select("""
            SELECT "CustomerName" FROM erp."Customers"
            WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenant} AS uuid) AND NOT "IsDeleted"
            FOR SHARE
            """)
    String customer(@Param("tenant") String tenant, @Param("id") String id);

    record Product(String name, String unit) {}

    @Select("""
            SELECT "ProductName", "Unit" FROM erp."Products"
            WHERE "Id" = CAST(#{id} AS uuid) AND "TenantId" = CAST(#{tenant} AS uuid)
              AND NOT "IsDeleted" AND "IsActive"
            FOR SHARE
            """)
    Product product(@Param("tenant") String tenant, @Param("id") String id);

    @Select("""
            SELECT "Id"::text FROM erp."SalesDraftProposals"
            WHERE "TenantId" = CAST(#{tenant} AS uuid) AND "RequestedBy" = #{user}
              AND "ChatRequestId" = CAST(#{requestId} AS uuid)
            """)
    String findByChatRequest(@Param("tenant") String tenant, @Param("user") String user,
                             @Param("requestId") String requestId);

    @Select(value = """
            INSERT INTO erp."SalesDraftProposals" ("Id", "TenantId", "RequestedBy", "ChatRequestId", "Payload", "Status")
            VALUES (CAST(#{id} AS uuid), CAST(#{tenant} AS uuid), #{user}, CAST(#{requestId} AS uuid), CAST(#{payload} AS jsonb), 'proposed')
            ON CONFLICT ("TenantId", "RequestedBy", "ChatRequestId")
            DO UPDATE SET "ChatRequestId" = EXCLUDED."ChatRequestId"
            RETURNING "Id"::text
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    String insertOrReuse(@Param("tenant") String tenant, @Param("id") String id, @Param("user") String user,
                         @Param("requestId") String requestId, @Param("payload") String payload);

    @Update("""
            UPDATE erp."SalesDraftProposals" SET "Status" = 'pending', "ConfirmedAt" = clock_timestamp()
            WHERE "TenantId" = CAST(#{tenant} AS uuid) AND "Id" = CAST(#{id} AS uuid)
              AND "Status" = 'proposed' AND "ExpiresAt" > clock_timestamp()
            """)
    int confirm(@Param("tenant") String tenant, @Param("id") String id);

    @Update("""
            UPDATE erp."SalesDraftProposals" SET "Status" = #{status}, "DecidedAt" = clock_timestamp(),
                "DecidedBy" = #{user}, "OrderId" = CAST(#{orderId,jdbcType=VARCHAR} AS uuid), "OrderNumber" = #{orderNumber,jdbcType=VARCHAR}
            WHERE "TenantId" = CAST(#{tenant} AS uuid) AND "Id" = CAST(#{id} AS uuid)
              AND "Status" = 'pending' AND "ExpiresAt" > clock_timestamp()
            """)
    int decide(@Param("tenant") String tenant, @Param("id") String id, @Param("user") String user,
               @Param("status") String status, @Param("orderId") String orderId, @Param("orderNumber") String orderNumber);
}
