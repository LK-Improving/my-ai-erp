package com.ainativeerp.service.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.ainativeerp.model.masterdata.vo.CustomerView;
import com.ainativeerp.model.masterdata.vo.MasterDataPage;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;

class MasterDataQueryTest {

    @Test
    void blankKeywordIsNotAFilterAndLikeWildcardsAreEscaped() {
        assertThat(TextMatch.contains(null)).isNull();
        assertThat(TextMatch.contains("   ")).isNull();
        assertThat(TextMatch.contains(" ab ")).isEqualTo("% ab %");
        assertThat(TextMatch.contains("A_B%")).isEqualTo("%A\\_B\\%%");
        assertThat(TextMatch.contains("a[b")).isEqualTo("%a[b%");
        assertThat(TextMatch.contains("a\\b")).isEqualTo("%a\\\\b%");
    }

    @Test
    void pageBelowOneIsRejectedBeforeQuery() {
        assertThatThrownBy(() -> PageWindow.of(null, "0", 20))
                .isInstanceOf(MasterDataFailures.BadRequest.class)
                .hasMessage("pageSize 必须大于 0");
        assertThatThrownBy(() -> PageWindow.of("0", "20", 50))
                .isInstanceOf(MasterDataFailures.BadRequest.class)
                .hasMessage("pageIndex 必须大于 0");
        assertThatThrownBy(() -> PageWindow.of(null, "abc", 20))
                .isInstanceOf(MasterDataFailures.BadRequest.class)
                .hasMessage("pageSize 必须大于 0");

        PageWindow page = PageWindow.of("2", null, 50);
        assertThat(page.pageIndex()).isEqualTo(2);
        assertThat(page.pageSize()).isEqualTo(50);
        assertThat(page.offset()).isEqualTo(50L);
    }

    @Test
    void totalPagesRoundsUpAndCustomerEnumsUseNames() {
        assertThat(MasterDataPage.ok(List.of(), 0, 1, 20).totalPages()).isZero();
        assertThat(MasterDataPage.ok(List.of(), 20, 1, 20).totalPages()).isEqualTo(1);
        assertThat(MasterDataPage.ok(List.of(), 11, 2, 5).totalPages()).isEqualTo(3);

        assertThat(CustomerView.levelName(0)).isEqualTo("VIP");
        assertThat(CustomerView.levelName(1)).isEqualTo("Gold");
        assertThat(CustomerView.levelName(2)).isEqualTo("Silver");
        assertThat(CustomerView.levelName(3)).isEqualTo("Standard");
        assertThat(CustomerView.levelName(9)).isEqualTo("9");
        assertThat(CustomerView.levelName(null)).isNull();
        assertThat(CustomerView.statusName(0)).isEqualTo("Active");
        assertThat(CustomerView.statusName(1)).isEqualTo("Inactive");
        assertThat(CustomerView.statusName(2)).isEqualTo("Blacklisted");
        assertThat(CustomerView.statusName(-1)).isEqualTo("-1");
    }

    @Test
    void serviceConfigurationUsesMasterDataProfile() {
        assertThat(MasterDataConfiguration.class.getAnnotation(Profile.class).value())
                .containsExactly("postgres & sales-pilot & master-data-pilot");
    }
}
