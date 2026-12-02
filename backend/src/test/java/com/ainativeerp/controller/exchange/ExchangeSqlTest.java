package com.ainativeerp.controller.exchange;

import static org.assertj.core.api.Assertions.assertThat;

import com.ainativeerp.security.ExchangeSecurityConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class ExchangeSqlTest {

    @Test
    void importExportAndTemplateStayOnThesePaths() {
        assertThat(ExchangePaths.matches("POST", "/api/DataImportExport/export")).isTrue();
        assertThat(ExchangePaths.matches("POST", "/api/DataImportExport/import")).isTrue();
        assertThat(ExchangePaths.matches("GET", "/api/DataImportExport/template/product")).isTrue();
        assertThat(ExchangePaths.matches("GET", "/api/DataImportExport/template/a/b")).isFalse();
        assertThat(ExchangePaths.matches("POST", "/api/Product")).isFalse();
        assertThat(ExchangeController.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
        assertThat(ExchangeSecurityConfiguration.class.getAnnotation(Profile.class).value()[0])
                .isEqualTo("postgres & sales-pilot & master-data-pilot");
    }
}
