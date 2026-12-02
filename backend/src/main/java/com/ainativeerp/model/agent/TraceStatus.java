package com.ainativeerp.model.agent;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Agent 追踪状态，与 .NET TraceStatus 枚举数值一致（0=InProgress, 1=Completed, 2=Failed）。
 */
public enum TraceStatus {

    IN_PROGRESS(0, "InProgress"),
    COMPLETED(1, "Completed"),
    FAILED(2, "Failed");

    private final int code;
    private final String displayName;

    TraceStatus(int code, String displayName) {
        this.code = code;
        this.displayName = displayName;
    }

    @JsonValue
    public int code() {
        return code;
    }

    public String displayName() {
        return displayName;
    }
}
