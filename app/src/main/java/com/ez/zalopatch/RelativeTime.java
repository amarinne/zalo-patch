package com.ez.zalopatch;

import android.content.Context;
import android.content.res.Resources;
import android.icu.text.RelativeDateTimeFormatter;
import android.icu.text.RelativeDateTimeFormatter.AbsoluteUnit;
import android.icu.text.RelativeDateTimeFormatter.Direction;
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * "5 minutes ago" and absolute dates in the language of the given resources. Android's default
 * formatters follow the phone's locale, which can differ from the language chosen for this app.
 */
public final class RelativeTime {
    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;
    private static final long DAY = 24 * HOUR;

    private RelativeTime() {
    }

    public static Locale locale(Resources resources) {
        return resources.getConfiguration().getLocales().get(0);
    }

    public static String dateTime(Resources resources, long timeMs, int dateStyle, int timeStyle) {
        return DateFormat.getDateTimeInstance(dateStyle, timeStyle, locale(resources))
                .format(new Date(timeMs));
    }

    public static String mediumDateAndTime(Context context, long timeMs) {
        Locale locale = locale(context.getResources());
        String date = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(new Date(timeMs));
        String pattern = android.text.format.DateFormat.getBestDateTimePattern(
                locale, android.text.format.DateFormat.is24HourFormat(context) ? "Hm" : "hm");
        String time = new SimpleDateFormat(pattern, locale).format(new Date(timeMs));
        return date + " " + time;
    }

    public static String ago(Resources resources, long timeMs) {
        return ago(resources, timeMs, System.currentTimeMillis());
    }

    static String ago(Resources resources, long timeMs, long nowMs) {
        if (timeMs <= 0L) return resources.getString(R.string.zp_never);
        long distance = Math.abs(nowMs - timeMs);
        if (distance < MINUTE) return resources.getString(R.string.zp_freshness_just_now);
        Locale locale = locale(resources);
        if (distance >= 7 * DAY) {
            return DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(timeMs);
        }
        RelativeDateTimeFormatter formatter = RelativeDateTimeFormatter.getInstance(locale);
        Direction direction = nowMs >= timeMs ? Direction.LAST : Direction.NEXT;
        if (distance < HOUR) return formatter.format(distance / MINUTE, direction, RelativeUnit.MINUTES);
        if (distance < DAY) return formatter.format(distance / HOUR, direction, RelativeUnit.HOURS);
        return distance < 2 * DAY ? formatter.format(direction, AbsoluteUnit.DAY)
                : formatter.format(distance / DAY, direction, RelativeUnit.DAYS);
    }
}
