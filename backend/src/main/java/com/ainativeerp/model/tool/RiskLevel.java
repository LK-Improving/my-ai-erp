package com.ainativeerp.model.tool;

/**
 * 工具风险等级，与 .NET RiskLevel 枚举一致。
 * 对外展示名沿用 .NET 的 ToString() 结果（Low/Medium/High/Critical）。
 */
public enum RiskLevel {

    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High"),
    CRITICAL("Critical");

    private final String displayName;

    RiskLevel(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
