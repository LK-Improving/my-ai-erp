package com.ainativeerp.mapper.aialert;

import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.aialert.AlertRuleRow;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.context.annotation.Profile;

/**
 * AlertRules 没有全局软删除过滤，AlertRecords 也没有。Products 和销售、采购订单有，
 * 所以低库存连接产品时过滤已删除，销售和采购计数也过滤已删除。
 */
@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface AiAlertMapper {

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "tenantId", property = "tenantId"),
            @Result(column = "ruleName", property = "ruleName"),
            @Result(column = "ruleType", property = "ruleType"),
            @Result(column = "alertLevel", property = "alertLevel")
    })
    @Select("""
            SELECT "Id" AS "id", "TenantId"::text AS "tenantId", "RuleName" AS "ruleName",
                "RuleType" AS "ruleType", "AlertLevel" AS "alertLevel"
            FROM "AlertRules"
            WHERE "IsEnabled" = TRUE
              AND (
                    CAST(NULLIF(#{tenantId,jdbcType=VARCHAR}, '') AS uuid) IS NULL
                    OR "TenantId" = CAST(NULLIF(#{tenantId,jdbcType=VARCHAR}, '') AS uuid)
                  )
            """)
    List<AlertRuleRow> enabledRules(@Param("tenantId") String tenantId);

    @Select("""
            SELECT "Id" AS "id", "TenantId"::text AS "tenantId", "RuleName" AS "ruleName",
                "RuleType" AS "ruleType", "AlertLevel" AS "alertLevel"
            FROM "AlertRules"
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "tenantId", property = "tenantId"),
            @Result(column = "ruleName", property = "ruleName"),
            @Result(column = "ruleType", property = "ruleType"),
            @Result(column = "alertLevel", property = "alertLevel")
    })
    AlertRuleRow rule(@Param("id") String id);

    @Update("""
            UPDATE "AlertRules"
            SET "LastCheckedAt" = #{now,jdbcType=TIMESTAMP},
                "TriggerCount" = "TriggerCount" + #{increment}
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    int markChecked(
            @Param("id") String id,
            @Param("now") LocalDateTime now,
            @Param("increment") int increment);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT p."Id" AS "productId", p."ProductName" AS "productName",
                    (b."QuantityOnHand" - b."QuantityReserved") AS "currentStock",
                    p."SafetyStockLevel" AS "safetyStock"
                FROM "InventoryBalances" b
                JOIN "Products" p ON p."Id" = b."ProductId"
                WHERE p."IsDeleted" = FALSE
                  AND (b."QuantityOnHand" - b."QuantityReserved") < p."SafetyStockLevel"
                ORDER BY p."ProductName"
            ) row_data
            """)
    List<String> lowStock();

    @Select("""
            SELECT COUNT(*) FROM "SalesOrders"
            WHERE "IsDeleted" = FALSE AND "Status" = 0 AND "CreatedAt" < #{cutoff,jdbcType=TIMESTAMP}
            """)
    long staleDraftSalesOrders(@Param("cutoff") LocalDateTime cutoff);

    @Select("""
            SELECT COUNT(*) FROM "PurchaseOrders"
            WHERE "IsDeleted" = FALSE AND "Status" = 2 AND "OrderDate" < #{cutoff,jdbcType=TIMESTAMP}
            """)
    long overduePurchaseOrders(@Param("cutoff") LocalDateTime cutoff);

    @Insert("""
            INSERT INTO "AlertRecords" (
                "Id", "AlertRuleId", "AlertRuleName", "AlertType", "AlertLevel", "Title", "Content",
                "AlertData", "Status", "TenantId", "CreatedAt", "IsDeleted")
            VALUES (
                CAST(#{id} AS uuid), CAST(#{ruleId} AS uuid), #{ruleName}, #{alertType}, #{level}, #{title},
                #{content}, #{alertData,jdbcType=VARCHAR}, 'New', CAST(#{tenantId} AS uuid),
                #{createdAt,jdbcType=TIMESTAMP}, FALSE)
            """)
    int insertRecord(
            @Param("id") String id,
            @Param("ruleId") String ruleId,
            @Param("ruleName") String ruleName,
            @Param("alertType") String alertType,
            @Param("level") String level,
            @Param("title") String title,
            @Param("content") String content,
            @Param("alertData") String alertData,
            @Param("tenantId") String tenantId,
            @Param("createdAt") LocalDateTime createdAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "AlertRuleName" AS "alertRuleName", "AlertType" AS "alertType",
                    "AlertLevel" AS "alertLevel", "Title" AS "title", "Content" AS "content", "Status" AS "status",
                    "CreatedAt" AS "createdAt", "AcknowledgedAt" AS "acknowledgedAt", "ResolvedAt" AS "resolvedAt"
                FROM "AlertRecords"
                WHERE (CAST(NULLIF(#{tenantId,jdbcType=VARCHAR}, '') AS uuid) IS NULL
                       OR "TenantId" = CAST(NULLIF(#{tenantId,jdbcType=VARCHAR}, '') AS uuid))
                  AND (CAST(NULLIF(#{alertType,jdbcType=VARCHAR}, '') AS text) IS NULL
                       OR "AlertType" = #{alertType,jdbcType=VARCHAR})
                  AND (CAST(NULLIF(#{alertLevel,jdbcType=VARCHAR}, '') AS text) IS NULL
                       OR "AlertLevel" = #{alertLevel,jdbcType=VARCHAR})
                  AND (CAST(NULLIF(#{status,jdbcType=VARCHAR}, '') AS text) IS NULL
                       OR "Status" = #{status,jdbcType=VARCHAR})
                ORDER BY "CreatedAt" DESC
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) row_data
            """)
    List<String> selectRecords(
            @Param("tenantId") String tenantId,
            @Param("alertType") String alertType,
            @Param("alertLevel") String alertLevel,
            @Param("status") String status,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Select("""
            SELECT COUNT(*) FROM "AlertRecords"
            WHERE (CAST(NULLIF(#{tenantId,jdbcType=VARCHAR}, '') AS uuid) IS NULL
                   OR "TenantId" = CAST(NULLIF(#{tenantId,jdbcType=VARCHAR}, '') AS uuid))
              AND (CAST(NULLIF(#{alertType,jdbcType=VARCHAR}, '') AS text) IS NULL
                   OR "AlertType" = #{alertType,jdbcType=VARCHAR})
              AND (CAST(NULLIF(#{alertLevel,jdbcType=VARCHAR}, '') AS text) IS NULL
                   OR "AlertLevel" = #{alertLevel,jdbcType=VARCHAR})
              AND (CAST(NULLIF(#{status,jdbcType=VARCHAR}, '') AS text) IS NULL
                   OR "Status" = #{status,jdbcType=VARCHAR})
            """)
    long countRecords(
            @Param("tenantId") String tenantId,
            @Param("alertType") String alertType,
            @Param("alertLevel") String alertLevel,
            @Param("status") String status);

    @Update("""
            UPDATE "AlertRecords"
            SET "Status" = 'Acknowledged', "AcknowledgedAt" = #{now,jdbcType=TIMESTAMP},
                "AcknowledgedBy" = #{userId}
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    int acknowledge(@Param("id") String id, @Param("userId") String userId, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE "AlertRecords"
            SET "Status" = 'Resolved', "ResolvedAt" = #{now,jdbcType=TIMESTAMP},
                "ResolvedBy" = #{userId}, "ResolutionNotes" = #{notes,jdbcType=VARCHAR}
            WHERE "Id" = CAST(#{id} AS uuid)
            """)
    int resolve(
            @Param("id") String id,
            @Param("userId") String userId,
            @Param("notes") String notes,
            @Param("now") LocalDateTime now);
}
