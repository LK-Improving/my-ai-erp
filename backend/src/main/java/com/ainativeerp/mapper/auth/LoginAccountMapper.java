package com.ainativeerp.mapper.auth;

import com.ainativeerp.model.auth.LoginAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("postgres & sales-pilot")
public interface LoginAccountMapper {

    @Select("""
            SELECT
                "Username" AS username,
                "PasswordHash" AS passwordHash,
                "DisplayName" AS displayName,
                "Role" AS role,
                "TenantId"::text AS tenantId
            FROM "LoginAccounts"
            WHERE "Username" = #{username} AND "IsDeleted" = FALSE
            """)
    LoginAccount findByUsername(@Param("username") String username);
}
