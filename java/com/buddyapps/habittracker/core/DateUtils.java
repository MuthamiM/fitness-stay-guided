package com.buddyapps.habittracker.core;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Date helpers for yyyy-MM-dd day keys (local time). */
public final class DateUtils {
    private static final String PATTERN = "yyyy-MM-dd";

    private DateUtils() {}

    private static SimpleDateFormat fmt() {
        SimpleDateFormat f = new SimpleDateFormat(PATTERN, Locale.US);
        f.setLenient(false);
        return f;
    }

    public static String today() {
        return fmt().format(new Date());
    }

    public static String prevDay(String yyyyMMdd) {
        return addDays(yyyyMMdd, -1);
    }

    public static String addDays(String yyyyMMdd, int deltaDays) {
        try {
            SimpleDateFormat f = fmt();
            Date d = f.parse(yyyyMMdd);
            if (d == null) return yyyyMMdd;
            Calendar cal = Calendar.getInstance();
            cal.setTime(d);
            cal.add(Calendar.DAY_OF_YEAR, deltaDays);
            return f.format(cal.getTime());
        } catch (ParseException e) {
            return yyyyMMdd;
        }
    }

    public static boolean isValidDay(String value) {
        if (value == null || !value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return false;
        }
        try {
            SimpleDateFormat f = fmt();
            Date d = f.parse(value);
            if (d == null) return false;
            // Round-trip to reject impossible dates like 2026-02-31
            return value.equals(f.format(d));
        } catch (ParseException e) {
            return false;
        }
    }
}
