package com.ainativeerp.service.tool;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 工具入参的严格解析。缺省值允许为空，但显式传入的非法类型或越界值必须报错，
 * 避免静默回退成无过滤的更宽查询。
 */
public final class ToolParameters {

    private ToolParameters() {
    }

    public static String text(Map<String, Object> parameters, String key) {
        Object value = parameters == null ? null : parameters.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> || value instanceof Collection<?>) {
            throw new IllegalArgumentException("参数 " + key + " 必须是字符串");
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    public static boolean bool(Map<String, Object> parameters, String key, boolean fallback) {
        Object value = parameters == null ? null : parameters.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof String text) {
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                return fallback;
            }
            if ("true".equalsIgnoreCase(trimmed)) {
                return true;
            }
            if ("false".equalsIgnoreCase(trimmed)) {
                return false;
            }
        }
        throw new IllegalArgumentException("参数 " + key + " 必须是布尔值");
    }

    public static int intValue(Map<String, Object> parameters, String key, int fallback, int max) {
        Object value = parameters == null ? null : parameters.get(key);
        if (value == null) {
            return fallback;
        }
        int parsed;
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            long longVal = ((Number) value).longValue();
            if (longVal < 1 || longVal > max) {
                throw new IllegalArgumentException("参数 " + key + " 必须在 1 到 " + max + " 之间");
            }
            parsed = (int) longVal;
        } else if (value instanceof Number number) {
            BigDecimal decimal = new BigDecimal(number.toString());
            if (decimal.stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException("参数 " + key + " 必须是正整数");
            }
            long longVal = decimal.longValue();
            if (longVal < 1 || longVal > max) {
                throw new IllegalArgumentException("参数 " + key + " 必须在 1 到 " + max + " 之间");
            }
            parsed = (int) longVal;
        } else if (value instanceof String text) {
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                return fallback;
            }
            try {
                long longVal = Long.parseLong(trimmed);
                if (longVal < 1 || longVal > max) {
                    throw new IllegalArgumentException("参数 " + key + " 必须在 1 到 " + max + " 之间");
                }
                parsed = (int) longVal;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("参数 " + key + " 必须是正整数");
            }
        } else {
            throw new IllegalArgumentException("参数 " + key + " 必须是正整数");
        }
        return parsed;
    }

    public static final String NIL_TENANT = "00000000-0000-0000-0000-000000000000";

    public static boolean isUuid(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            UUID.fromString(value.trim());
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /**
     * 解析查询用租户 UUID：有效 UUID 原样返回；匿名开发回退 demo-tenant 映射到空 UUID（仅访问共享演示数据，不越权真实租户）；其余返回 null。
     */
    public static String resolveTenantUuid(String rawTenantId) {
        if (rawTenantId == null || rawTenantId.isBlank()) {
            return null;
        }
        String trimmed = rawTenantId.trim();
        if (isUuid(trimmed)) {
            return trimmed;
        }
        if ("demo-tenant".equalsIgnoreCase(trimmed)) {
            return NIL_TENANT;
        }
        return null;
    }

    /** 空白表示不过滤。数字或 .NET 枚举名/中文名转成状态码；无法识别时抛 IllegalArgumentException。 */
    public static Integer salesStatus(String raw) {
        return statusCode(raw, SALES_STATUS);
    }

    public static Integer purchaseStatus(String raw) {
        return statusCode(raw, PURCHASE_STATUS);
    }

    /** 空白返回 null。只有日期时取当天 00:00；带时间则按本地时间解析。 */
    public static LocalDateTime rangeStart(String raw) {
        return parseDate(raw, false);
    }

    /** 空白返回 null。只有日期时取当天 23:59:59，避免按天过滤漏掉当天。 */
    public static LocalDateTime rangeEnd(String raw) {
        return parseDate(raw, true);
    }

    public static void validateDateRange(LocalDateTime startDate, LocalDateTime endDate) {
        if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("startDate 不能晚于 endDate");
        }
    }

    private static Integer statusCode(String raw, Map<String, Integer> names) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        if (text.matches("-?\\d+")) {
            Integer code = Integer.valueOf(text);
            if (!names.containsValue(code)) {
                throw new IllegalArgumentException("无法识别的状态: " + raw);
            }
            return code;
        }
        Integer code = names.get(text.toLowerCase(Locale.ROOT));
        if (code == null) {
            code = names.get(text);
        }
        if (code == null) {
            throw new IllegalArgumentException("无法识别的状态: " + raw);
        }
        return code;
    }

    private static LocalDateTime parseDate(String raw, boolean endOfDay) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String text = raw.trim();
        try {
            if (text.length() == 10) {
                LocalDate date = LocalDate.parse(text);
                return endOfDay ? date.atTime(23, 59, 59) : date.atStartOfDay();
            }
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("无法识别的日期: " + raw);
        }
    }

    private static final Map<String, Integer> SALES_STATUS = Map.ofEntries(
            Map.entry("draft", 0), Map.entry("草稿", 0),
            Map.entry("pendingapproval", 1), Map.entry("待审批", 1),
            Map.entry("approved", 2), Map.entry("已审批", 2),
            Map.entry("processing", 3), Map.entry("处理中", 3),
            Map.entry("shipped", 4), Map.entry("已发货", 4),
            Map.entry("delivered", 5), Map.entry("已送达", 5),
            Map.entry("completed", 6), Map.entry("已完成", 6),
            Map.entry("cancelled", 7), Map.entry("canceled", 7), Map.entry("已取消", 7),
            Map.entry("rejected", 8), Map.entry("已驳回", 8));

    private static final Map<String, Integer> PURCHASE_STATUS = Map.ofEntries(
            Map.entry("draft", 0), Map.entry("草稿", 0),
            Map.entry("pendingapproval", 1), Map.entry("待审批", 1),
            Map.entry("approved", 2), Map.entry("已审批", 2),
            Map.entry("partiallyreceived", 3), Map.entry("部分收货", 3),
            Map.entry("fullyreceived", 4), Map.entry("全部收货", 4),
            Map.entry("closed", 5), Map.entry("已关闭", 5),
            Map.entry("cancelled", 6), Map.entry("canceled", 6), Map.entry("已取消", 6));
}
