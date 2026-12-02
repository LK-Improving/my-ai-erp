package com.ainativeerp.mapper.production;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ProductionMapper {

    @Insert("""
            INSERT INTO "BillOfMaterials" (
                "Id", "BomCode", "BomName", "CreatedAt", "EffectiveDate", "ExpiryDate", "IsActive",
                "IsDeleted", "ParentProductId", "Remark", "Version")
            VALUES (
                CAST(#{id} AS uuid), #{bomCode}, #{bomName}, #{createdAt,jdbcType=TIMESTAMP},
                #{effectiveDate,jdbcType=TIMESTAMP}, #{expiryDate,jdbcType=TIMESTAMP}, #{active},
                FALSE, CAST(#{parentProductId} AS uuid), COALESCE(#{remark}, ''), #{version})
            """)
    int insertBom(
            @Param("id") String id,
            @Param("bomCode") String bomCode,
            @Param("bomName") String bomName,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("effectiveDate") LocalDateTime effectiveDate,
            @Param("expiryDate") LocalDateTime expiryDate,
            @Param("active") boolean active,
            @Param("parentProductId") String parentProductId,
            @Param("remark") String remark,
            @Param("version") String version);

    @Update("""
            UPDATE "BillOfMaterials"
            SET "BomName" = COALESCE(#{bomName}, "BomName"),
                "Version" = COALESCE(#{version}, "Version"),
                "EffectiveDate" = COALESCE(#{effectiveDate,jdbcType=TIMESTAMP}, "EffectiveDate"),
                "ExpiryDate" = #{expiryDate,jdbcType=TIMESTAMP},
                "IsActive" = #{active},
                "Remark" = COALESCE(#{remark}, "Remark"),
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    int updateBom(
            @Param("id") String id,
            @Param("bomName") String bomName,
            @Param("version") String version,
            @Param("effectiveDate") LocalDateTime effectiveDate,
            @Param("expiryDate") LocalDateTime expiryDate,
            @Param("active") boolean active,
            @Param("remark") String remark,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "BomItems"
            SET "IsDeleted" = TRUE, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "BomId" = CAST(#{bomId} AS uuid) AND "IsDeleted" = FALSE
            """)
    int retireBomItems(@Param("bomId") String bomId, @Param("updatedAt") LocalDateTime updatedAt);

    @Insert("""
            INSERT INTO "BomItems" (
                "Id", "BomId", "ComponentProductId", "CreatedAt", "IsDeleted", "Quantity", "Remark",
                "ScrapRate", "Sequence")
            VALUES (
                CAST(#{id} AS uuid), CAST(#{bomId} AS uuid), CAST(#{componentProductId} AS uuid),
                #{createdAt,jdbcType=TIMESTAMP}, FALSE, #{quantity,jdbcType=NUMERIC}, COALESCE(#{remark}, ''),
                #{scrapRate,jdbcType=NUMERIC}, #{sequence})
            """)
    int insertBomItem(
            @Param("id") String id,
            @Param("bomId") String bomId,
            @Param("componentProductId") String componentProductId,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("quantity") BigDecimal quantity,
            @Param("remark") String remark,
            @Param("scrapRate") BigDecimal scrapRate,
            @Param("sequence") int sequence);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT b."Id" AS "id", b."BomCode" AS "bomCode", b."BomName" AS "bomName",
                    b."ParentProductId" AS "parentProductId", p."ProductName" AS "parentProductName",
                    b."Version" AS "version",
                    to_char(b."EffectiveDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "effectiveDate",
                    to_char(b."ExpiryDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "expiryDate",
                    b."IsActive" AS "isActive", b."Remark" AS "remark"
                FROM "BillOfMaterials" b
                LEFT JOIN "Products" p ON p."Id" = b."ParentProductId"
                WHERE b."Id" = CAST(#{id} AS uuid) AND b."IsDeleted" = FALSE
            ) row_data
            """)
    String findBom(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data) ORDER BY row_data."sequence"), '[]'::jsonb)::text
            FROM (
                SELECT i."Id" AS "id", i."ComponentProductId" AS "componentProductId",
                    p."ProductName" AS "componentProductName", i."Quantity" AS "quantity",
                    i."ScrapRate" AS "scrapRate", i."Sequence" AS "sequence", i."Remark" AS "remark"
                FROM "BomItems" i
                LEFT JOIN "Products" p ON p."Id" = i."ComponentProductId"
                WHERE i."BomId" = CAST(#{bomId} AS uuid) AND i."IsDeleted" = FALSE
            ) row_data
            """)
    String findBomItems(@Param("bomId") String bomId);

    @Insert("""
            INSERT INTO "ProductionOrders" (
                "Id", "BomId", "CompletedQuantity", "CreatedAt", "EndDate", "IsDeleted", "OrderNo",
                "PlannedQuantity", "ProductId", "Remark", "RoutingId", "SalesOrderId", "StartDate",
                "Status", "WorkCenter")
            VALUES (
                CAST(#{id} AS uuid), CAST(NULLIF(#{bomId,jdbcType=VARCHAR}, '') AS uuid), 0,
                #{createdAt,jdbcType=TIMESTAMP}, #{endDate,jdbcType=TIMESTAMP}, FALSE, #{orderNo},
                #{plannedQuantity,jdbcType=NUMERIC}, CAST(#{productId} AS uuid), COALESCE(#{remark}, ''),
                CAST(NULLIF(#{routingId,jdbcType=VARCHAR}, '') AS uuid),
                CAST(NULLIF(#{salesOrderId,jdbcType=VARCHAR}, '') AS uuid),
                #{startDate,jdbcType=TIMESTAMP}, 0, COALESCE(#{workCenter}, ''))
            """)
    int insertProductionOrder(
            @Param("id") String id,
            @Param("bomId") String bomId,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("endDate") LocalDateTime endDate,
            @Param("orderNo") String orderNo,
            @Param("plannedQuantity") BigDecimal plannedQuantity,
            @Param("productId") String productId,
            @Param("remark") String remark,
            @Param("routingId") String routingId,
            @Param("salesOrderId") String salesOrderId,
            @Param("startDate") LocalDateTime startDate,
            @Param("workCenter") String workCenter);

    @Select("""
            SELECT "Status" FROM "ProductionOrders"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer productionOrderStatus(@Param("id") String id);

    @Update("""
            UPDATE "ProductionOrders"
            SET "Status" = 1, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 0
            """)
    int releaseProductionOrder(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "ProductionOrders"
            SET "Status" = 3, "EndDate" = #{updatedAt,jdbcType=TIMESTAMP}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 2
            """)
    int completeProductionOrder(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "ProductionOrders"
            SET "Status" = 5, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
              AND "Status" = #{expected} AND "Status" NOT IN (3, 4)
            """)
    int cancelProductionOrder(
            @Param("id") String id, @Param("expected") int expected, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT o."Id" AS "id", o."OrderNo" AS "orderNo", o."ProductId" AS "productId",
                    p."ProductName" AS "productName", o."PlannedQuantity" AS "plannedQuantity",
                    o."CompletedQuantity" AS "completedQuantity",
                    to_char(o."StartDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "startDate",
                    to_char(o."EndDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "endDate",
                    o."Status" AS "status", o."WorkCenter" AS "workCenter",
                    o."SalesOrderId" AS "salesOrderId", o."BomId" AS "bomId",
                    o."RoutingId" AS "routingId", o."Remark" AS "remark"
                FROM "ProductionOrders" o
                LEFT JOIN "Products" p ON p."Id" = o."ProductId"
                WHERE o."Id" = CAST(#{id} AS uuid) AND o."IsDeleted" = FALSE
            ) row_data
            """)
    String findProductionOrder(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id" AS "id", "ProductId" AS "productId", "RequiredQuantity" AS "requiredQuantity",
                    "IssuedQuantity" AS "issuedQuantity", "ReturnedQuantity" AS "returnedQuantity",
                    "Remark" AS "remark"
                FROM "ProductionOrderItems"
                WHERE "ProductionOrderId" = CAST(#{orderId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findProductionOrderItems(@Param("orderId") String orderId);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT "Id" AS "id", "WorkOrderNo" AS "workOrderNo", "OperationName" AS "operationName",
                    "Status" AS "status", "PlannedQuantity" AS "plannedQuantity",
                    "CompletedQuantity" AS "completedQuantity"
                FROM "WorkOrders"
                WHERE "ProductionOrderId" = CAST(#{orderId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findOrderWorkOrders(@Param("orderId") String orderId);

    @Insert("""
            INSERT INTO "WorkOrders" (
                "Id", "AssignedTo", "CompletedQuantity", "CreatedAt", "DefectiveQuantity", "EndDate",
                "IsDeleted", "OperationName", "PlannedQuantity", "ProductionOrderId", "QualifiedQuantity",
                "Remark", "RoutingOperationId", "StartDate", "Status", "WorkCenter", "WorkOrderNo")
            VALUES (
                CAST(#{id} AS uuid), COALESCE(#{assignedTo}, ''), 0, #{createdAt,jdbcType=TIMESTAMP}, 0,
                #{endDate,jdbcType=TIMESTAMP}, FALSE, COALESCE(#{operationName}, ''),
                #{plannedQuantity,jdbcType=NUMERIC}, CAST(#{productionOrderId} AS uuid), 0,
                COALESCE(#{remark}, ''), CAST(NULLIF(#{routingOperationId,jdbcType=VARCHAR}, '') AS uuid),
                #{startDate,jdbcType=TIMESTAMP}, 0, COALESCE(#{workCenter}, ''), #{workOrderNo})
            """)
    int insertWorkOrder(
            @Param("id") String id,
            @Param("assignedTo") String assignedTo,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("endDate") LocalDateTime endDate,
            @Param("operationName") String operationName,
            @Param("plannedQuantity") BigDecimal plannedQuantity,
            @Param("productionOrderId") String productionOrderId,
            @Param("remark") String remark,
            @Param("routingOperationId") String routingOperationId,
            @Param("startDate") LocalDateTime startDate,
            @Param("workCenter") String workCenter,
            @Param("workOrderNo") String workOrderNo);

    @Select("""
            SELECT "Status" FROM "WorkOrders" WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer workOrderStatus(@Param("id") String id);

    @Update("""
            UPDATE "WorkOrders"
            SET "Status" = 1, "StartDate" = #{updatedAt,jdbcType=TIMESTAMP}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 0
            """)
    int startWorkOrder(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "WorkOrders"
            SET "CompletedQuantity" = "CompletedQuantity" + #{reportQuantity,jdbcType=NUMERIC},
                "QualifiedQuantity" = "QualifiedQuantity" + #{qualifiedQuantity,jdbcType=NUMERIC},
                "DefectiveQuantity" = "DefectiveQuantity" + #{defectiveQuantity,jdbcType=NUMERIC},
                "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 1
            """)
    int applyWorkReport(
            @Param("id") String id,
            @Param("reportQuantity") BigDecimal reportQuantity,
            @Param("qualifiedQuantity") BigDecimal qualifiedQuantity,
            @Param("defectiveQuantity") BigDecimal defectiveQuantity,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Insert("""
            INSERT INTO "WorkOrderReports" (
                "Id", "CreatedAt", "DefectiveQuantity", "IsDeleted", "QualifiedQuantity", "Remark",
                "ReportQuantity", "ReportTime", "ReportedBy", "WorkOrderId")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, #{defectiveQuantity,jdbcType=NUMERIC},
                FALSE, #{qualifiedQuantity,jdbcType=NUMERIC}, COALESCE(#{remark}, ''),
                #{reportQuantity,jdbcType=NUMERIC}, #{reportTime,jdbcType=TIMESTAMP},
                COALESCE(#{reportedBy}, ''), CAST(#{workOrderId} AS uuid))
            """)
    int insertWorkReport(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("defectiveQuantity") BigDecimal defectiveQuantity,
            @Param("qualifiedQuantity") BigDecimal qualifiedQuantity,
            @Param("remark") String remark,
            @Param("reportQuantity") BigDecimal reportQuantity,
            @Param("reportTime") LocalDateTime reportTime,
            @Param("reportedBy") String reportedBy,
            @Param("workOrderId") String workOrderId);

    @Update("""
            UPDATE "WorkOrders"
            SET "Status" = 2, "EndDate" = #{updatedAt,jdbcType=TIMESTAMP}, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 1
            """)
    int completeWorkOrder(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "WorkOrders"
            SET "Status" = 4, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected} AND "Status" <> 2
            """)
    int cancelWorkOrder(
            @Param("id") String id, @Param("expected") int expected, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT "Id" AS "id", "WorkOrderNo" AS "workOrderNo",
                    "ProductionOrderId" AS "productionOrderId", "RoutingOperationId" AS "routingOperationId",
                    "OperationName" AS "operationName", "WorkCenter" AS "workCenter",
                    "PlannedQuantity" AS "plannedQuantity", "CompletedQuantity" AS "completedQuantity",
                    "QualifiedQuantity" AS "qualifiedQuantity", "DefectiveQuantity" AS "defectiveQuantity",
                    to_char("StartDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "startDate",
                    to_char("EndDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "endDate",
                    "Status" AS "status", "AssignedTo" AS "assignedTo", "Remark" AS "remark"
                FROM "WorkOrders"
                WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findWorkOrder(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data) ORDER BY row_data."reportTime" DESC), '[]'::jsonb)::text
            FROM (
                SELECT "Id" AS "id", "ReportQuantity" AS "reportQuantity",
                    "QualifiedQuantity" AS "qualifiedQuantity", "DefectiveQuantity" AS "defectiveQuantity",
                    to_char("ReportTime", 'YYYY-MM-DD"T"HH24:MI:SS') AS "reportTime",
                    "ReportedBy" AS "reportedBy", "Remark" AS "remark"
                FROM "WorkOrderReports"
                WHERE "WorkOrderId" = CAST(#{workOrderId} AS uuid) AND "IsDeleted" = FALSE
            ) row_data
            """)
    String findWorkReports(@Param("workOrderId") String workOrderId);

    @Select("""
            SELECT COUNT(1) FROM "WorkOrders" w
            WHERE w."IsDeleted" = FALSE
              AND (CAST(#{productionOrderId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR w."ProductionOrderId" = CAST(#{productionOrderId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR w."Status" = #{status,jdbcType=INTEGER})
              AND (CAST(#{assignedTo,jdbcType=VARCHAR} AS varchar) IS NULL OR w."AssignedTo" = #{assignedTo,jdbcType=VARCHAR})
            """)
    long countWorkOrders(
            @Param("productionOrderId") String productionOrderId,
            @Param("status") Integer status,
            @Param("assignedTo") String assignedTo);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."createdAt" DESC), '[]'::jsonb)::text
            FROM (
                SELECT w."Id" AS "id", w."WorkOrderNo" AS "workOrderNo",
                    w."ProductionOrderId" AS "productionOrderId", w."OperationName" AS "operationName",
                    w."PlannedQuantity" AS "plannedQuantity", w."CompletedQuantity" AS "completedQuantity",
                    w."Status" AS "status", w."AssignedTo" AS "assignedTo",
                    to_char(w."CreatedAt", 'YYYY-MM-DD"T"HH24:MI:SS') AS "createdAt"
                FROM "WorkOrders" w
                WHERE w."IsDeleted" = FALSE
                  AND (CAST(#{productionOrderId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR w."ProductionOrderId" = CAST(#{productionOrderId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR w."Status" = #{status,jdbcType=INTEGER})
                  AND (CAST(#{assignedTo,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR w."AssignedTo" = #{assignedTo,jdbcType=VARCHAR})
                ORDER BY w."CreatedAt" DESC, w."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectWorkOrders(
            @Param("productionOrderId") String productionOrderId,
            @Param("status") Integer status,
            @Param("assignedTo") String assignedTo,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Insert("""
            INSERT INTO "MaterialIssues" (
                "Id", "CreatedAt", "IsDeleted", "IssueDate", "IssueNo", "IssuedBy", "ProductionOrderId",
                "Remark", "Status")
            VALUES (
                CAST(#{id} AS uuid), #{createdAt,jdbcType=TIMESTAMP}, FALSE, #{issueDate,jdbcType=TIMESTAMP},
                #{issueNo}, COALESCE(#{issuedBy}, ''), CAST(#{productionOrderId} AS uuid),
                COALESCE(#{remark}, ''), 0)
            """)
    int insertMaterialIssue(
            @Param("id") String id,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("issueDate") LocalDateTime issueDate,
            @Param("issueNo") String issueNo,
            @Param("issuedBy") String issuedBy,
            @Param("productionOrderId") String productionOrderId,
            @Param("remark") String remark);

    @Insert("""
            INSERT INTO "MaterialIssueItems" (
                "Id", "BatchNo", "CreatedAt", "IsDeleted", "IssuedQuantity", "MaterialIssueId", "ProductId",
                "Remark", "RequiredQuantity")
            VALUES (
                CAST(#{id} AS uuid), COALESCE(#{batchNo}, ''), #{createdAt,jdbcType=TIMESTAMP}, FALSE,
                #{issuedQuantity,jdbcType=NUMERIC}, CAST(#{materialIssueId} AS uuid), CAST(#{productId} AS uuid),
                COALESCE(#{remark}, ''), #{requiredQuantity,jdbcType=NUMERIC})
            """)
    int insertMaterialIssueItem(
            @Param("id") String id,
            @Param("batchNo") String batchNo,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("issuedQuantity") BigDecimal issuedQuantity,
            @Param("materialIssueId") String materialIssueId,
            @Param("productId") String productId,
            @Param("remark") String remark,
            @Param("requiredQuantity") BigDecimal requiredQuantity);

    @Select("""
            SELECT "Status" FROM "MaterialIssues"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE
            """)
    Integer materialIssueStatus(@Param("id") String id);

    @Update("""
            UPDATE "MaterialIssues"
            SET "Status" = 2, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = 0
            """)
    int completeMaterialIssue(@Param("id") String id, @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE "MaterialIssues"
            SET "Status" = 3, "UpdatedAt" = #{updatedAt,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "Status" = #{expected} AND "Status" <> 2
            """)
    int cancelMaterialIssue(
            @Param("id") String id, @Param("expected") int expected, @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            SELECT to_jsonb(row_data)::text FROM (
                SELECT m."Id" AS "id", m."IssueNo" AS "issueNo", m."ProductionOrderId" AS "productionOrderId",
                    o."OrderNo" AS "productionOrderNo",
                    to_char(m."IssueDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "issueDate",
                    m."Status" AS "status", m."IssuedBy" AS "issuedBy", m."Remark" AS "remark"
                FROM "MaterialIssues" m
                LEFT JOIN "ProductionOrders" o ON o."Id" = m."ProductionOrderId"
                WHERE m."Id" = CAST(#{id} AS uuid) AND m."IsDeleted" = FALSE
            ) row_data
            """)
    String findMaterialIssue(@Param("id") String id);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(row_data)), '[]'::jsonb)::text FROM (
                SELECT i."Id" AS "id", i."ProductId" AS "productId", p."ProductName" AS "productName",
                    i."RequiredQuantity" AS "requiredQuantity", i."IssuedQuantity" AS "issuedQuantity",
                    i."BatchNo" AS "batchNo", i."Remark" AS "remark"
                FROM "MaterialIssueItems" i
                LEFT JOIN "Products" p ON p."Id" = i."ProductId"
                WHERE i."MaterialIssueId" = CAST(#{issueId} AS uuid) AND i."IsDeleted" = FALSE
            ) row_data
            """)
    String findMaterialIssueItems(@Param("issueId") String issueId);

    @Select("""
            SELECT COUNT(1) FROM "MaterialIssues" m
            WHERE m."IsDeleted" = FALSE
              AND (CAST(#{productionOrderId,jdbcType=VARCHAR} AS varchar) IS NULL
                   OR m."ProductionOrderId" = CAST(#{productionOrderId,jdbcType=VARCHAR} AS uuid))
              AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR m."Status" = #{status,jdbcType=INTEGER})
            """)
    long countMaterialIssues(@Param("productionOrderId") String productionOrderId, @Param("status") Integer status);

    @Select("""
            SELECT COALESCE(jsonb_agg(to_jsonb(page_row) ORDER BY page_row."issueDate" DESC), '[]'::jsonb)::text
            FROM (
                SELECT m."Id" AS "id", m."IssueNo" AS "issueNo", m."ProductionOrderId" AS "productionOrderId",
                    to_char(m."IssueDate", 'YYYY-MM-DD"T"HH24:MI:SS') AS "issueDate",
                    m."Status" AS "status", m."IssuedBy" AS "issuedBy"
                FROM "MaterialIssues" m
                WHERE m."IsDeleted" = FALSE
                  AND (CAST(#{productionOrderId,jdbcType=VARCHAR} AS varchar) IS NULL
                       OR m."ProductionOrderId" = CAST(#{productionOrderId,jdbcType=VARCHAR} AS uuid))
                  AND (CAST(#{status,jdbcType=INTEGER} AS integer) IS NULL OR m."Status" = #{status,jdbcType=INTEGER})
                ORDER BY m."IssueDate" DESC, m."Id"
                OFFSET #{offset} ROWS FETCH NEXT #{limit} ROWS ONLY
            ) page_row
            """)
    String selectMaterialIssues(
            @Param("productionOrderId") String productionOrderId,
            @Param("status") Integer status,
            @Param("offset") long offset,
            @Param("limit") int limit);
}
