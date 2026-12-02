package com.ainativeerp.model.agent.vo;

import java.time.Duration;
import java.util.Locale;

/**
 * Duration 与 .NET TimeSpan / TotalMilliseconds 表示的转换工具。
 */
final class AgentDurations {

    private AgentDurations() {
    }

    static Double toMilliseconds(Duration duration) {
        if (duration == null) {
            return null;
        }
        return duration.toNanos() / 1_000_000.0;
    }

    /**
     * 按 .NET TimeSpan 默认格式输出：HH:mm:ss.fffffff（跨天时前缀 d.）。
     */
    static String toTimeSpan(Duration duration) {
        if (duration == null) {
            return null;
        }
        boolean negative = duration.isNegative();
        Duration abs = negative ? duration.negated() : duration;
        long days = abs.toDays();
        int hours = abs.toHoursPart();
        int minutes = abs.toMinutesPart();
        int seconds = abs.toSecondsPart();
        long ticks100ns = abs.toNanosPart() / 100L;
        String sign = negative ? "-" : "";
        String time = ticks100ns == 0
                ? String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
                : String.format(Locale.ROOT, "%02d:%02d:%02d.%07d", hours, minutes, seconds, ticks100ns);
        return days > 0 ? sign + days + "." + time : sign + time;
    }
}
