package com.ainativeerp.controller.approval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;

import com.ainativeerp.exception.ApprovalFailures;
import com.ainativeerp.security.PilotSubject;
import com.ainativeerp.security.SalesPilotAllowList;
import com.ainativeerp.service.approval.ApprovalService;
import com.ainativeerp.service.auth.LoginService;
import com.ainativeerp.service.chat.ChatIdentityResolver;
import com.ainativeerp.service.tool.ToolPermissionGuard;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class ApprovalControllerTest {
    private static final String TENANT = "tenant-a";
    private ApprovalService service;
    private ApprovalController controller;

    @BeforeEach
    void setUp() {
        service = mock(ApprovalService.class);
        when(service.pending(anyString(), anyString(), nullable(String.class), anyBoolean()))
                .thenReturn(new ApprovalService.PendingApprovals(0, List.of()));
        controller = new ApprovalController(service, new ObjectMapper(),
                new ChatIdentityResolver(SalesPilotAllowList.parse("admin@" + TENANT + ",alice@" + TENANT)),
                new ToolPermissionGuard());
    }

    private JwtAuthenticationToken token(String user, String tenant, String role, List<String> permissions) {
        var builder = Jwt.withTokenValue("test").header("alg", "none")
                .claim(PilotSubject.NAMESPACED_NAME, user).claim("TenantId", tenant)
                .claim("unique_name", "admin");
        if (role != null) builder.claim(LoginService.ROLE_CLAIM, role);
        if (permissions != null) builder.claim("permission", permissions);
        return new JwtAuthenticationToken(builder.build());
    }

    @Test
    void readsUseJwtIdentityAndExistingExplicitPermissionRules() throws Exception {
        var response = new MockHttpServletResponse();
        controller.pending(token("admin", TENANT, null, null), "alice", response);
        assertThat(response.getStatus()).isEqualTo(200);
        verify(service).pending("admin", TENANT, "alice", false); // username is not a role
        controller.pending(token("alice", TENANT, "sales", null), null, new MockHttpServletResponse());
        controller.pending(token("alice", TENANT, "warehouse", List.of("workflow.approve")), null,
                new MockHttpServletResponse());
        controller.pending(token("alice", TENANT, "admin", null), null, new MockHttpServletResponse());
        controller.pending(token("alice", TENANT, "warehouse", null), null, new MockHttpServletResponse());
        verify(service, times(3)).pending("alice", TENANT, null, true);
        verify(service).pending("alice", TENANT, null, false);
    }

    @Test
    void deniedAndInvisibleReadsReturnExpectedStatus() throws Exception {
        var denied = new MockHttpServletResponse();
        controller.pending(token("alice", "tenant-b", "admin", null), null, denied);
        assertThat(denied.getStatus()).isEqualTo(403);
        var anonymous = new MockHttpServletResponse();
        controller.pending(null, null, anonymous);
        assertThat(anonymous.getStatus()).isEqualTo(403);
        verifyNoInteractions(service);
        when(service.get("alice", TENANT, "id", false)).thenThrow(new ApprovalFailures.NotFound("不存在"));
        var notFound = new MockHttpServletResponse();
        controller.find(token("alice", TENANT, null, null), "id", notFound);
        assertThat(notFound.getStatus()).isEqualTo(404);
    }
}
