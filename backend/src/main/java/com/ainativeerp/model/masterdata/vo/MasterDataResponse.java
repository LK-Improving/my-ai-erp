package com.ainativeerp.model.masterdata.vo;

/**
 * 与 .NET ApiResponse 相同的四字段包。失败时 data 为 null。
 */
public record MasterDataResponse<T>(boolean success, T data, String message, String errorCode) {

    public static <T> MasterDataResponse<T> ok(T data) {
        return ok(data, null);
    }

    public static <T> MasterDataResponse<T> ok(T data, String message) {
        return new MasterDataResponse<>(true, data, message, null);
    }

    public static MasterDataResponse<Object> fail(String message, String errorCode) {
        return new MasterDataResponse<>(false, null, message, errorCode);
    }
}
