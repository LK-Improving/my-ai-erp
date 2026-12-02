package com.ainativeerp.model.masterdata.vo;

import java.util.List;

/**
 * 顶层分页包。不带 message，避免把空导航或额外字段写出去。
 */
public record MasterDataPage<T>(
        boolean success,
        List<T> items,
        long total,
        int pageIndex,
        int pageSize,
        int totalPages) {

    public static <T> MasterDataPage<T> ok(List<T> items, long total, int pageIndex, int pageSize) {
        List<T> pageItems = items == null ? List.of() : items;
        int pages = total <= 0 ? 0 : (int) ((total + pageSize - 1) / pageSize);
        return new MasterDataPage<>(true, pageItems, total, pageIndex, pageSize, pages);
    }
}
