package vn.order.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

public final class MoneyUtil {

    private static final String[] SUFFIXES = {"", "K", "M", "B", "T", "Q"};

    private MoneyUtil() {
    }

    public static String format(double value) {
        return format(BigDecimal.valueOf(value));
    }

    public static String format(long value) {
        return format(BigDecimal.valueOf(value));
    }

    public static String format(BigDecimal value) {
        BigDecimal thousand = BigDecimal.valueOf(1000);
        BigDecimal abs = value.abs();
        int index = 0;
        while (abs.compareTo(thousand) >= 0 && index < SUFFIXES.length - 1) {
            value = value.divide(thousand, 8, RoundingMode.DOWN);
            abs = abs.divide(thousand, 8, RoundingMode.DOWN);
            index++;
        }
        int scale = abs.compareTo(BigDecimal.TEN) < 0 ? 2 : (abs.compareTo(BigDecimal.valueOf(100)) < 0 ? 1 : 0);
        return value.setScale(scale, RoundingMode.DOWN).stripTrailingZeros().toPlainString() + SUFFIXES[index];
    }

    public static double parse(String input) {
        return parseBigDecimal(input).doubleValue();
    }

    public static long parseLong(String input) {
        return parseBigDecimal(input).longValueExact();
    }

    public static double total(double unit,long count){
        if(!Double.isFinite(unit)||unit<0 || count<0)throw new IllegalArgumentException();
        var value=BigDecimal.valueOf(unit).setScale(2,RoundingMode.UNNECESSARY).multiply(BigDecimal.valueOf(count));
        if(value.compareTo(BigDecimal.valueOf(40000000000000L))>0)throw new IllegalArgumentException();
        return value.doubleValue();
    }

    public static BigDecimal parseBigDecimal(String input) {
        if (input == null || input.isBlank()) {
            return BigDecimal.ZERO;
        }
        String clean = input.trim().toUpperCase(Locale.ROOT);
        if(!clean.matches("[0-9]{1,14}(\\.[0-9]{1,2})?[KMBTQ]?"))throw new NumberFormatException();
        BigDecimal multiplier = BigDecimal.ONE;
        if (clean.endsWith("K")) {
            multiplier = BigDecimal.valueOf(1_000L);
            clean = clean.substring(0, clean.length() - 1);
        } else if (clean.endsWith("M")) {
            multiplier = BigDecimal.valueOf(1_000_000L);
            clean = clean.substring(0, clean.length() - 1);
        } else if (clean.endsWith("B")) {
            multiplier = BigDecimal.valueOf(1_000_000_000L);
            clean = clean.substring(0, clean.length() - 1);
        } else if (clean.endsWith("T")) {
            multiplier = BigDecimal.valueOf(1_000_000_000_000L);
            clean = clean.substring(0, clean.length() - 1);
        } else if (clean.endsWith("Q")) {
            multiplier = BigDecimal.valueOf(1_000_000_000_000_000L);
            clean = clean.substring(0, clean.length() - 1);
        }
        return new BigDecimal(clean).multiply(multiplier);
    }
}
