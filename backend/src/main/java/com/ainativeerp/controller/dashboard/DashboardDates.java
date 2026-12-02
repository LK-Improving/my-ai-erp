package com.ainativeerp.controller.dashboard;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

/** 看板日期只取日历日，和 .NET `date.Date` 一样落到当天零点。 */
public final class DashboardDates {

    private DashboardDates() {
    }

    public static LocalDateTime day(String raw) {
        if (raw == null) {
            throw new DateTimeParseException("日期无法解析", "", 0);
        }
        String text = raw.trim();
        if (text.length() < 10) {
            throw new DateTimeParseException("日期无法解析", text, 0);
        }
        try {
            return LocalDate.parse(text.substring(0, 10)).atStartOfDay();
        } catch (DateTimeException ex) {
            throw new DateTimeParseException("日期无法解析", text, 0, ex);
        }
    }

    public static LocalDateTime today() {
        return LocalDate.now().atStartOfDay();
    }
}
