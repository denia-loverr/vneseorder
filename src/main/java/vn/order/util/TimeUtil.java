package vn.order.util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public final class TimeUtil {

    private TimeUtil() {
    }

    public static String formatRemaining(long futureMillis) {
        long diff = Math.max(0L, futureMillis - System.currentTimeMillis());
        long days = TimeUnit.MILLISECONDS.toDays(diff);
        diff -= TimeUnit.DAYS.toMillis(days);
        long hours = TimeUnit.MILLISECONDS.toHours(diff);
        diff -= TimeUnit.HOURS.toMillis(hours);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(diff);
        List<String> parts = new ArrayList<>();
        if (days > 0L) parts.add(days + "d");
        if (hours > 0L) parts.add(hours + "h");
        if (minutes > 0L || parts.isEmpty()) parts.add(minutes + "m");
        return String.join(" ", parts);
    }
}
