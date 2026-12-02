package com.ainativeerp.mapper.agent;

import java.time.OffsetDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot")
public interface AgentTelemetryMapper {

    record EventRow(
            String eventName,
            String source,
            String dataJson,
            OffsetDateTime occurredAt,
            String correlationId) {
    }

    record TraceRow(
            String traceId,
            String conversationId,
            String userInput,
            String userId,
            String tenantId,
            String status,
            OffsetDateTime startTime,
            OffsetDateTime endTime,
            String finalResponse,
            String agentStepsJson,
            String toolStepsJson,
            long seq) {
    }

    @Insert("""
            INSERT INTO erp."AgentEvents"
                ("TenantId", "EventName", "Source", "DataJson", "CorrelationId", "OccurredAt")
            VALUES (#{tenantId}, #{eventName}, #{source}, CAST(#{dataJson} AS jsonb), #{correlationId}, #{occurredAt})
            """)
    int insertEvent(
            @Param("tenantId") String tenantId,
            @Param("eventName") String eventName,
            @Param("source") String source,
            @Param("dataJson") String dataJson,
            @Param("correlationId") String correlationId,
            @Param("occurredAt") OffsetDateTime occurredAt);

    @Select("""
            SELECT "EventName" AS "eventName",
                   "Source" AS "source",
                   "DataJson"::text AS "dataJson",
                   "OccurredAt" AS "occurredAt",
                   "CorrelationId" AS "correlationId"
            FROM erp."AgentEvents"
            WHERE (#{tenantId}::varchar IS NULL OR "TenantId" = #{tenantId})
            ORDER BY "OccurredAt" DESC, "Id" DESC
            LIMIT #{limit}
            """)
    List<EventRow> listRecentEvents(@Param("tenantId") String tenantId, @Param("limit") int limit);

    @Insert("""
            INSERT INTO erp."AgentTraces"
                ("TraceId", "ConversationId", "UserInput", "UserId", "TenantId",
                 "Status", "StartTime", "EndTime", "FinalResponse", "AgentStepsJson", "ToolStepsJson", "Seq")
            VALUES (#{traceId}, #{conversationId}, #{userInput}, #{userId}, #{tenantId},
                    #{status}, #{startTime}, #{endTime}, #{finalResponse},
                    CAST(#{agentStepsJson} AS jsonb), CAST(#{toolStepsJson} AS jsonb), #{seq})
            ON CONFLICT ("TraceId") DO UPDATE SET
                "Status" = EXCLUDED."Status",
                "EndTime" = EXCLUDED."EndTime",
                "FinalResponse" = EXCLUDED."FinalResponse",
                "AgentStepsJson" = EXCLUDED."AgentStepsJson",
                "ToolStepsJson" = EXCLUDED."ToolStepsJson"
            """)
    int upsertTrace(
            @Param("traceId") String traceId,
            @Param("conversationId") String conversationId,
            @Param("userInput") String userInput,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("status") String status,
            @Param("startTime") OffsetDateTime startTime,
            @Param("endTime") OffsetDateTime endTime,
            @Param("finalResponse") String finalResponse,
            @Param("agentStepsJson") String agentStepsJson,
            @Param("toolStepsJson") String toolStepsJson,
            @Param("seq") long seq);

    @Select("""
            SELECT "TraceId" AS "traceId",
                   "ConversationId" AS "conversationId",
                   "UserInput" AS "userInput",
                   "UserId" AS "userId",
                   "TenantId" AS "tenantId",
                   "Status" AS "status",
                   "StartTime" AS "startTime",
                   "EndTime" AS "endTime",
                   "FinalResponse" AS "finalResponse",
                   "AgentStepsJson"::text AS "agentStepsJson",
                   "ToolStepsJson"::text AS "toolStepsJson",
                   "Seq" AS "seq"
            FROM erp."AgentTraces"
            WHERE (#{tenantId}::varchar IS NULL OR ("TenantId" = #{tenantId} AND "UserId" = #{userId}))
              AND (#{conversationId}::varchar IS NULL OR "ConversationId" = #{conversationId})
            ORDER BY "StartTime" DESC, "Seq" DESC
            LIMIT #{limit}
            """)
    List<TraceRow> listRecentTraces(
            @Param("conversationId") String conversationId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("limit") int limit);

    @Select("""
            SELECT "TraceId" AS "traceId",
                   "ConversationId" AS "conversationId",
                   "UserInput" AS "userInput",
                   "UserId" AS "userId",
                   "TenantId" AS "tenantId",
                   "Status" AS "status",
                   "StartTime" AS "startTime",
                   "EndTime" AS "endTime",
                   "FinalResponse" AS "finalResponse",
                   "AgentStepsJson"::text AS "agentStepsJson",
                   "ToolStepsJson"::text AS "toolStepsJson",
                   "Seq" AS "seq"
            FROM erp."AgentTraces"
            WHERE "TraceId" = #{traceId}
              AND (#{tenantId}::varchar IS NULL OR ("TenantId" = #{tenantId} AND "UserId" = #{userId}))
            """)
    TraceRow findTrace(
            @Param("traceId") String traceId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId);
}
