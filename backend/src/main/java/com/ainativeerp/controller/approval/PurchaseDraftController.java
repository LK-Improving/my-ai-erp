package com.ainativeerp.controller.approval;

import java.util.UUID;

import com.ainativeerp.exception.ChatFailures;
import com.ainativeerp.model.masterdata.vo.MasterDataResponse;
import com.ainativeerp.model.tool.ToolIdentity;
import com.ainativeerp.service.approval.PurchaseDraftService;
import com.ainativeerp.service.chat.ChatIdentityResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/approval/purchase-drafts")
@Profile("postgres & sales-pilot & master-data-pilot")
public class PurchaseDraftController {
    private final ObjectProvider<PurchaseDraftService> drafts;
    private final ChatIdentityResolver identities;

    public PurchaseDraftController(ObjectProvider<PurchaseDraftService> drafts, ChatIdentityResolver identities) {
        this.drafts = drafts;
        this.identities = identities;
    }

    @GetMapping
    Object list(JwtAuthenticationToken jwt) {
        return MasterDataResponse.ok(active().list(identity(jwt)));
    }

    @PostMapping("/{id}/confirm")
    Object confirm(JwtAuthenticationToken jwt, @PathVariable UUID id) {
        return MasterDataResponse.ok(active().confirm(identity(jwt), id.toString()));
    }

    @PostMapping("/{id}/approve")
    Object approve(JwtAuthenticationToken jwt, @PathVariable UUID id) {
        return MasterDataResponse.ok(active().decide(identity(jwt), id.toString(), true));
    }

    @PostMapping("/{id}/reject")
    Object reject(JwtAuthenticationToken jwt, @PathVariable UUID id) {
        return MasterDataResponse.ok(active().decide(identity(jwt), id.toString(), false));
    }

    private PurchaseDraftService active() {
        var service = drafts.getIfAvailable();
        if (service == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "采购草稿试点未启用");
        return service;
    }

    private ToolIdentity identity(JwtAuthenticationToken jwt) {
        try { return identities.resolve(jwt, false).toolIdentity(); }
        catch (ChatFailures.ChatAccessDenied ex) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权访问采购草稿试点");
        }
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> failure(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(MasterDataResponse.fail(ex.getReason(), "PURCHASE_DRAFT_OPERATION_FAILED"));
    }
}
