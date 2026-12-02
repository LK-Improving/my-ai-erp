package com.ainativeerp.controller.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;

import com.ainativeerp.mapper.audit.AuditMapper;
import com.ainativeerp.security.AuditSecurityConfiguration;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.audit.AuditService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class AuditSqlTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    @Test
    void onlyQueryDetailAndStatisticsAreRegistered() {
        assertThat(AuditPaths.matches("POST", "/api/AuditLog/query")).isTrue();
        assertThat(AuditPaths.matches("GET", "/api/AuditLog/statistics")).isTrue();
        assertThat(AuditPaths.matches("GET", "/api/AuditLog/" + ID)).isTrue();
        assertThat(AuditPaths.matches("GET", "/api/AuditLog")).isFalse();
        assertThat(AuditPaths.matches("POST", "/api/AuditLog")).isFalse();
        assertThat(AuditPaths.matches("GET", "/api/AuditLog/statistics/extra")).isFalse();
        assertThat(AuditController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(AuditSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }

    @Test
    void queriesAlwaysConstrainTenantWithoutChangingSoftDeleteBehavior() throws Exception {
        for (Method method : AuditMapper.class.getDeclaredMethods()) {
            String sql = sql(method).toLowerCase();
            if (sql.isBlank()) {
                continue;
            }
            assertThat(sql).doesNotContain("public.");
            assertThat(sql).doesNotContain("drop ");
            assertThat(sql).contains("auditlogs");
            assertThat(sql).contains("\"tenantid\" = cast(#{tenantid} as uuid)");
            assertThat(sql).doesNotContain("test=\"tenantid != null\"");
            assertThat(sql).doesNotContain("\"isdeleted\" = false");
            assertThat(sql).doesNotContain("isdeleted = false");
        }
    }

    @Test
    void detailReturnsExisting404ForAnotherTenantsRecord() throws Exception {
        String tenant = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
        AuditMapper mapper = mock(AuditMapper.class);
        when(mapper.findById(ID, tenant)).thenReturn(null);
        ObjectMapper json = new ObjectMapper();
        AuditController controller = new AuditController(
                new AuditService(mapper, SalesPilotAllowList.parse("admin@" + tenant), json), json);
        Jwt jwt = Jwt.withTokenValue("test").header("alg", "none")
                .claim(PilotSubject.NAMESPACED_NAME, "admin").claim("TenantId", tenant).build();
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.find(new JwtAuthenticationToken(jwt), ID, response);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(json.readTree(response.getContentAsByteArray()).path("message").asText()).isEqualTo("审计日志不存在");
    }

    private static String sql(Method method) {
        Select select = method.getAnnotation(Select.class);
        if (select == null) {
            return "";
        }
        return String.join("\n", select.value());
    }
}
