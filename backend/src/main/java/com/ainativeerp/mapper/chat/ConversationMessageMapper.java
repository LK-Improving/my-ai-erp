package com.ainativeerp.mapper.chat;

import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.model.chat.entity.ConversationMessageRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

/**
 * erp."ConversationMessages" 读写。历史按 ConversationId + UserId + TenantId 读取和清空，跨租户不可见。
 */
@Mapper
@Profile("postgres & sales-pilot")
public interface ConversationMessageMapper {

    @Results({
            @Result(column = "id", property = "id"),
            @Result(column = "conversationId", property = "conversationId"),
            @Result(column = "role", property = "role"),
            @Result(column = "content", property = "content"),
            @Result(column = "userId", property = "userId"),
            @Result(column = "tenantId", property = "tenantId"),
            @Result(column = "createdAt", property = "createdAt")
    })
    @Select("""
            SELECT
                recent."Id" AS id,
                recent."ConversationId" AS conversationId,
                recent."Role" AS role,
                recent."Content" AS content,
                recent."UserId" AS userId,
                recent."TenantId" AS tenantId,
                recent."CreatedAt" AS createdAt
            FROM (
                SELECT *
                FROM erp."ConversationMessages"
                WHERE "ConversationId" = #{conversationId}
                  AND "UserId" = #{userId}
                  AND "TenantId" = #{tenantId}
                ORDER BY "CreatedAt" DESC, "Id" DESC
                LIMIT #{limit}
            ) recent
            ORDER BY recent."CreatedAt" ASC, recent."Id" ASC
            """)
    List<ConversationMessageRow> recent(
            @Param("conversationId") String conversationId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("limit") int limit);

    @Insert("""
            INSERT INTO erp."ConversationMessages" (
                "ConversationId", "Role", "Content", "UserId", "TenantId", "CreatedAt")
            VALUES (
                #{conversationId}, #{role}, #{content}, #{userId}, #{tenantId},
                #{createdAt,jdbcType=TIMESTAMP})
            """)
    int insert(
            @Param("conversationId") String conversationId,
            @Param("role") String role,
            @Param("content") String content,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("createdAt") LocalDateTime createdAt);

    @Delete("""
            DELETE FROM erp."ConversationMessages"
            WHERE "ConversationId" = #{conversationId}
              AND "UserId" = #{userId}
              AND "TenantId" = #{tenantId}
            """)
    int deleteByConversation(
            @Param("conversationId") String conversationId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId);
}
