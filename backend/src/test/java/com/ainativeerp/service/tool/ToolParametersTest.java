package com.ainativeerp.service.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ToolParametersTest {

    @Test
    void salesStatusAcceptsCodeEnglishAndChinese() {
        assertThat(ToolParameters.salesStatus(null)).isNull();
        assertThat(ToolParameters.salesStatus("  ")).isNull();
        assertThat(ToolParameters.salesStatus("2")).isEqualTo(2);
        assertThat(ToolParameters.salesStatus("Approved")).isEqualTo(2);
        assertThat(ToolParameters.salesStatus("已审批")).isEqualTo(2);
        assertThatThrownBy(() -> ToolParameters.salesStatus("已完成一半"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无法识别的状态");
        assertThatThrownBy(() -> ToolParameters.salesStatus("999"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无法识别的状态");
    }

    @Test
    void purchaseStatusDoesNotShareSalesCompletedCode() {
        assertThat(ToolParameters.purchaseStatus("全部收货")).isEqualTo(4);
        assertThat(ToolParameters.purchaseStatus("Closed")).isEqualTo(5);
        assertThatThrownBy(() -> ToolParameters.purchaseStatus("已完成"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolParameters.purchaseStatus("-1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void dateOnlyRangeIncludesTheWholeEndDay() {
        assertThat(ToolParameters.rangeStart("2026-11-01")).isEqualTo(LocalDateTime.of(2026, 11, 1, 0, 0));
        assertThat(ToolParameters.rangeEnd("2026-11-01")).isEqualTo(LocalDateTime.of(2026, 11, 1, 23, 59, 59));
        assertThat(ToolParameters.rangeStart("2026-11-01T08:30:00"))
                .isEqualTo(LocalDateTime.of(2026, 11, 1, 8, 30));
        assertThatThrownBy(() -> ToolParameters.rangeStart("昨天"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("无法识别的日期");
        assertThatThrownBy(() -> ToolParameters.validateDateRange(
                LocalDateTime.of(2026, 11, 10, 0, 0),
                LocalDateTime.of(2026, 11, 1, 23, 59, 59)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("startDate");
    }

    @Test
    void rejectsInvalidBoolIntAndNonScalarTextInsteadOfWideningQuery() {
        assertThat(ToolParameters.bool(Map.of("lowStockOnly", true), "lowStockOnly", false)).isTrue();
        assertThat(ToolParameters.bool(Map.of("lowStockOnly", "FALSE"), "lowStockOnly", true)).isFalse();
        assertThatThrownBy(() -> ToolParameters.bool(Map.of("lowStockOnly", "maybe"), "lowStockOnly", false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolParameters.bool(Map.of("lowStockOnly", 1), "lowStockOnly", false))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(ToolParameters.intValue(Map.of("limit", 10), "limit", 20, 100)).isEqualTo(10);
        assertThat(ToolParameters.intValue(Map.of("limit", "5"), "limit", 20, 100)).isEqualTo(5);
        assertThatThrownBy(() -> ToolParameters.intValue(Map.of("limit", 0), "limit", 20, 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolParameters.intValue(Map.of("limit", -5), "limit", 20, 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolParameters.intValue(Map.of("limit", 101), "limit", 20, 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolParameters.intValue(Map.of("limit", 1.5), "limit", 20, 100))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolParameters.intValue(Map.of("limit", "abc"), "limit", 20, 100))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> ToolParameters.text(Map.of("filter", List.of("a")), "filter"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ToolParameters.text(Map.of("filter", Map.of("k", "v")), "filter"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
