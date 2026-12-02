package com.ainativeerp.mapper.chat;

import java.time.LocalDateTime;
import java.util.List;

import com.ainativeerp.model.chat.entity.ConversationSessionRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.springframework.context.annotation.Profile;

/**
 * erp."ConversationSessions" 读写。所有读取和修改都带 UserId + TenantId，聊天会话按 JWT 用户与租户隔离。
 */
@Mapper
@Profile("postgres & sales-pilot")
public interface ConversationSessionMapper {

    @Results({
            @Result(column = "conversationId", property = "conversationId"),
            @Result(column = "title", property = "title"),
            @Result(column = "userId", property = "userId"),
            @Result(column = "tenantId", property = "tenantId"),
            @Result(column = "source", property = "source"),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "updatedAt", property = "updatedAt")
    })
    @Select("""
            SELECT
                "ConversationId" AS conversationId,
                "Title" AS title,
                "UserId" AS userId,
                "TenantId" AS tenantId,
                "Source" AS source,
                "CreatedAt" AS createdAt,
                "UpdatedAt" AS updatedAt
            FROM erp."ConversationSessions"
            WHERE "UserId" = #{userId}
              AND "TenantId" = #{tenantId}
              AND (#{source,jdbcType=VARCHAR} IS NULL OR "Source" = #{source,jdbcType=VARCHAR})
            ORDER BY "UpdatedAt" DESC
            LIMIT #{limit}
            """)
    List<ConversationSessionRow> list(
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("source") String source,
            @Param("limit") int limit);

    @Results({
            @Result(column = "conversationId", property = "conversationId"),
            @Result(column = "title", property = "title"),
            @Result(column = "userId", property = "userId"),
            @Result(column = "tenantId", property = "tenantId"),
            @Result(column = "source", property = "source"),
            @Result(column = "createdAt", property = "createdAt"),
            @Result(column = "updatedAt", property = "updatedAt")
    })
    @Select("""
            SELECT
                "ConversationId" AS conversationId,
                "Title" AS title,
                "UserId" AS userId,
                "TenantId" AS tenantId,
                "Source" AS source,
                "CreatedAt" AS createdAt,
                "UpdatedAt" AS updatedAt
            FROM erp."ConversationSessions"
            WHERE "ConversationId" = #{conversationId}
              AND "UserId" = #{userId}
              AND "TenantId" = #{tenantId}
            """)
    ConversationSessionRow findOwned(
            @Param("conversationId") String conversationId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId);

    @Insert("""
            INSERT INTO erp."ConversationSessions" (
                "ConversationId", "Title", "UserId", "TenantId", "Source", "CreatedAt", "UpdatedAt")
            VALUES (
                #{conversationId}, #{title}, #{userId}, #{tenantId}, #{source},
                #{createdAt,jdbcType=TIMESTAMP}, #{updatedAt,jdbcType=TIMESTAMP})
            ON CONFLICT ("ConversationId") DO NOTHING
            """)
    int insert(
            @Param("conversationId") String conversationId,
            @Param("title") String title,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("source") String source,
            @Param("createdAt") LocalDateTime createdAt,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE erp."ConversationSessions"
            SET "Title" = #{title, jdbcType=VARCHAR},
                "UpdatedAt" = #{updatedAt, jdbcType=TIMESTAMP}
            WHERE "ConversationId" = #{conversationId}
              AND "UserId" = #{userId}
              AND "TenantId" = #{tenantId}
            """)
    int updateTitle(
            @Param("conversationId") String conversationId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("title") String title,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Update("""
            UPDATE erp."ConversationSessions"
            SET "UpdatedAt" = #{updatedAt, jdbcType=TIMESTAMP}
            WHERE "ConversationId" = #{conversationId}
              AND "UserId" = #{userId}
              AND "TenantId" = #{tenantId}
            """)
    int touch(
            @Param("conversationId") String conversationId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId,
            @Param("updatedAt") LocalDateTime updatedAt);

    @Delete("""
            DELETE FROM erp."ConversationSessions"
            WHERE "ConversationId" = #{conversationId}
              AND "UserId" = #{userId}
              AND "TenantId" = #{tenantId}
            """)
    int delete(
            @Param("conversationId") String conversationId,
            @Param("userId") String userId,
            @Param("tenantId") String tenantId);
}
