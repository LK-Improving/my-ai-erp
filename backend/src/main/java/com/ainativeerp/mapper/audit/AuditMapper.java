package com.ainativeerp.mapper.audit;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AuditMapper {

    String COLUMNS = """
            "Id"::text AS "id", "TenantId"::text AS "tenantId", "UserId" AS "userId",
            "UserName" AS "userName", "Action" AS "action", "EntityType" AS "entityType",
            "EntityId" AS "entityId", "Description" AS "description", "OldValues" AS "oldValues",
            "NewValues" AS "newValues", "IpAddress" AS "ipAddress", "UserAgent" AS "userAgent",
            "RequestUrl" AS "requestUrl", "HttpMethod" AS "httpMethod", "StatusCode" AS "statusCode",
            "ExecutionTimeMs" AS "executionTimeMs",
            to_char("CreatedAt", 'YYYY-MM-DD"T"HH24:MI:SS') AS "createdAt",
            to_char("UpdatedAt", 'YYYY-MM-DD"T"HH24:MI:SS') AS "updatedAt",
            "CreatedBy" AS "createdBy", "UpdatedBy" AS "updatedBy", "IsDeleted" AS "isDeleted",
            "AdditionalData" AS "additionalData", "CreatedAt" AS "sortAt"
            """;

    String FILTERS = """
            AND "TenantId" = CAST(#{tenantId} AS uuid)
            <if test="userId != null">
                AND "UserId" = #{userId}
            </if>
            <if test="action != null">
                AND "Action" = #{action}
            </if>
            <if test="entityType != null">
                AND "EntityType" = #{entityType}
            </if>
            <if test="startDate != null">
                AND "CreatedAt" &gt;= #{startDate,jdbcType=TIMESTAMP}
            </if>
            <if test="endDate != null">
                AND "CreatedAt" &lt;= #{endDate,jdbcType=TIMESTAMP}
            </if>
            """;

    @Select("<script>\nSELECT COUNT(1) FROM \"AuditLogs\" WHERE 1 = 1\n" + FILTERS + "</script>")
    long count(
            @Param("tenantId") String tenantId,
            @Param("userId") String userId,
            @Param("action") String action,
            @Param("entityType") String entityType,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate);

    @Select("<script>\nSELECT COALESCE(jsonb_agg((to_jsonb(row_data) - 'sortAt') ORDER BY row_data.\"sortAt\" DESC), "
            + "'[]'::jsonb)::text FROM (\nSELECT " + COLUMNS + "\nFROM \"AuditLogs\" WHERE 1 = 1\n" + FILTERS
            + "ORDER BY \"CreatedAt\" DESC\nOFFSET #{offset} LIMIT #{limit}\n) row_data\n</script>")
    String query(
            @Param("tenantId") String tenantId,
            @Param("userId") String userId,
            @Param("action") String action,
            @Param("entityType") String entityType,
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("offset") long offset,
            @Param("limit") int limit);

    @Select("SELECT (to_jsonb(row_data) - 'sortAt')::text FROM (\nSELECT " + COLUMNS
            + "\nFROM \"AuditLogs\" WHERE \"Id\" = CAST(#{id} AS uuid)"
            + " AND \"TenantId\" = CAST(#{tenantId} AS uuid)\n) row_data")
    String findById(@Param("id") String id, @Param("tenantId") String tenantId);
}
