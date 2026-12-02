package com.ainativeerp.mapper.approval;

import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.approval.ApprovalRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot & master-data-pilot")
public interface ApprovalMapper {

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "toolName", property = "toolName"),
            @Result(column = "parameters", property = "parameters"),
            @Result(column = "status", property = "status"),
            @Result(column = "requestedBy", property = "requestedBy"),
            @Result(column = "approvedBy", property = "approvedBy"),
            @Result(column = "comment", property = "comment"),
            @Result(column = "conversationId", property = "conversationId"),
            @Result(column = "tenantKey", property = "tenantKey"),
            @Result(column = "resolvedAt", property = "resolvedAt"),
            @Result(column = "expiresAt", property = "expiresAt"),
            @Result(column = "executionResult", property = "executionResult"),
            @Result(column = "createdAt", property = "createdAt")
    })
    @Select("""
            SELECT
                "Id" AS "id", "ToolName" AS "toolName", "Parameters" AS "parameters", "Status" AS "status",
                "RequestedBy" AS "requestedBy", "ApprovedBy" AS "approvedBy", "Comment" AS "comment",
                "ConversationId" AS "conversationId", "TenantKey" AS "tenantKey", "ResolvedAt" AS "resolvedAt",
                "ExpiresAt" AS "expiresAt", "ExecutionResult" AS "executionResult", "CreatedAt" AS "createdAt"
            FROM "ToolApprovalRequests"
            WHERE "Status" = 0 AND "IsDeleted" = FALSE AND "TenantKey" = #{tenantId}
              AND (
                    CAST(NULLIF(#{userId,jdbcType=VARCHAR}, '') AS text) IS NULL
                    OR "RequestedBy" = #{userId,jdbcType=VARCHAR}
                  )
            ORDER BY "CreatedAt" DESC
            """)
    List<ApprovalRow> selectPending(@Param("tenantId") String tenantId, @Param("userId") String userId);

    @Results({
            @Result(column = "id", property = "id", typeHandler = SalesSnapshotMapper.UuidStringTypeHandler.class),
            @Result(column = "toolName", property = "toolName"),
            @Result(column = "parameters", property = "parameters"),
            @Result(column = "status", property = "status"),
            @Result(column = "requestedBy", property = "requestedBy"),
            @Result(column = "approvedBy", property = "approvedBy"),
            @Result(column = "comment", property = "comment"),
            @Result(column = "conversationId", property = "conversationId"),
            @Result(column = "tenantKey", property = "tenantKey"),
            @Result(column = "resolvedAt", property = "resolvedAt"),
            @Result(column = "expiresAt", property = "expiresAt"),
            @Result(column = "executionResult", property = "executionResult"),
            @Result(column = "createdAt", property = "createdAt")
    })
    @Select("""
            SELECT
                "Id" AS "id", "ToolName" AS "toolName", "Parameters" AS "parameters", "Status" AS "status",
                "RequestedBy" AS "requestedBy", "ApprovedBy" AS "approvedBy", "Comment" AS "comment",
                "ConversationId" AS "conversationId", "TenantKey" AS "tenantKey", "ResolvedAt" AS "resolvedAt",
                "ExpiresAt" AS "expiresAt", "ExecutionResult" AS "executionResult", "CreatedAt" AS "createdAt"
            FROM "ToolApprovalRequests"
            WHERE "Id" = CAST(#{id} AS uuid) AND "IsDeleted" = FALSE AND "TenantKey" = #{tenantId}
            """)
    ApprovalRow selectById(@Param("tenantId") String tenantId, @Param("id") String id);

    @Update("""
            UPDATE "ToolApprovalRequests"
            SET "Status" = 3, "UpdatedAt" = #{now,jdbcType=TIMESTAMP}
            WHERE "Status" = 0 AND "IsDeleted" = FALSE AND "TenantKey" = #{tenantId}
              AND "ExpiresAt" IS NOT NULL AND "ExpiresAt" <= #{now,jdbcType=TIMESTAMP}
            """)
    int expireOverdue(@Param("tenantId") String tenantId, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE "ToolApprovalRequests"
            SET "Status" = 3, "UpdatedAt" = #{now,jdbcType=TIMESTAMP}
            WHERE "Id" = CAST(#{id} AS uuid) AND "Status" = 0 AND "IsDeleted" = FALSE AND "TenantKey" = #{tenantId}
            """)
    int expireOne(@Param("tenantId") String tenantId, @Param("id") String id, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE "ToolApprovalRequests"
            SET "Status" = 1, "ApprovedBy" = #{approver}, "Comment" = #{comment},
                "ResolvedAt" = #{now,jdbcType=TIMESTAMP}, "UpdatedAt" = #{now,jdbcType=TIMESTAMP},
                "UpdatedBy" = #{approver}
            WHERE "Id" = CAST(#{id} AS uuid) AND "Status" = 0 AND "IsDeleted" = FALSE AND "TenantKey" = #{tenantId}
              AND ("ExpiresAt" IS NULL OR "ExpiresAt" > (clock_timestamp() AT TIME ZONE 'UTC'))
            """)
    int approve(
            @Param("tenantId") String tenantId, @Param("id") String id,
            @Param("approver") String approver,
            @Param("comment") String comment,
            @Param("now") LocalDateTime now);

    @Update("""
            UPDATE "ToolApprovalRequests"
            SET "Status" = 2, "ApprovedBy" = #{approver}, "Comment" = #{comment},
                "ResolvedAt" = #{now,jdbcType=TIMESTAMP}, "UpdatedAt" = #{now,jdbcType=TIMESTAMP},
                "UpdatedBy" = #{approver}
            WHERE "Id" = CAST(#{id} AS uuid) AND "Status" = 0 AND "IsDeleted" = FALSE AND "TenantKey" = #{tenantId}
              AND ("ExpiresAt" IS NULL OR "ExpiresAt" > (clock_timestamp() AT TIME ZONE 'UTC'))
            """)
    int reject(
            @Param("tenantId") String tenantId, @Param("id") String id,
            @Param("approver") String approver,
            @Param("comment") String comment,
            @Param("now") LocalDateTime now);
}
