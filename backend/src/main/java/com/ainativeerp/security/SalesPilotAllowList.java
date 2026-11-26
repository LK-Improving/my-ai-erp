package com.ainativeerp.security;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 显式身份清单。每一项都是完整的 username@TenantId，只做精确匹配。
 */
public record SalesPilotAllowList(Set<String> identities) {

    public boolean permits(String username, String tenantId) {
        if (username == null || tenantId == null || username.isBlank() || tenantId.isBlank()) {
            return false;
        }
        return identities.contains(username + "@" + tenantId);
    }

    public static SalesPilotAllowList parse(String csv) {
        if (csv == null || csv.isBlank()) {
            throw new IllegalStateException(
                    "erp.sales-pilot.allowed-identities requires one or more username@TenantId entries");
        }
        Set<String> identities = new LinkedHashSet<>();
        for (String part : csv.split(",", -1)) {
            String item = part.trim();
            if (item.isEmpty()) {
                throw new IllegalStateException(
                        "erp.sales-pilot.allowed-identities entries must be username@TenantId");
            }
            if (item.indexOf('*') >= 0 || item.indexOf('?') >= 0) {
                throw new IllegalStateException("erp.sales-pilot.allowed-identities does not accept wildcards");
            }
            if (!item.matches("[^\\s@]+@[^\\s@]+")) {
                throw new IllegalStateException(
                        "erp.sales-pilot.allowed-identities entries must be username@TenantId");
            }
            identities.add(item);
        }
        if (identities.isEmpty()) {
            throw new IllegalStateException(
                    "erp.sales-pilot.allowed-identities requires one or more username@TenantId entries");
        }
        return new SalesPilotAllowList(Set.copyOf(identities));
    }
}
