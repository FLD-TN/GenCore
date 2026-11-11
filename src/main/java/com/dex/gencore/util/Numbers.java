package com.dex.gencore.util;

/**
 * Money and counts as the server writes them: dot thousands ({@code 1.250}), and from {@link #shortFrom} up a
 * short form with a comma decimal ({@code 2,5M}, {@code 80,3B}, {@code 10T}).
 */
public final class Numbers {

    private static volatile double shortFrom = 1_000_000;

    private static final String[] UNITS = {"k", "M", "B", "T", "Q"};

    private Numbers() {
    }

    /** {@code number-format.short-from} in config.yml; {@code 0} or less = never shorten. */
    public static void shortFrom(double value) {
        shortFrom = value;
    }

    /** {@code 1250} -> {@code 1.250}; decimals are cut (money is shown in whole dollars). */
    public static String grouped(long value) {
        String digits = Long.toString(Math.abs(value));
        StringBuilder sb = new StringBuilder();
        int lead = digits.length() % 3;
        if (lead > 0) sb.append(digits, 0, lead);
        for (int i = lead; i < digits.length(); i += 3) {
            if (sb.length() > 0) sb.append('.');
            sb.append(digits, i, i + 3);
        }
        return (value < 0 ? "-" : "") + sb;
    }

    /** Money / large counts: grouped below {@link #shortFrom}, short above ({@code 80,3B}). */
    public static String format(double value) {
        double abs = Math.abs(value);
        if (shortFrom <= 0 || abs < shortFrom) {
            // small values with cents (a drop worth 3,75$) keep up to 2 decimals
            if (abs < 1000 && value != Math.floor(value)) return decimal(value, 2);
            return grouped((long) Math.floor(value));
        }
        int unit = -1;
        double scaled = abs;
        while (scaled >= 1000 && unit + 1 < UNITS.length) {
            scaled /= 1000;
            unit++;
        }
        String number = decimal(scaled, scaled >= 100 ? 0 : 1);
        return (value < 0 ? "-" : "") + number + (unit >= 0 ? UNITS[unit] : "");
    }

    /** {@code 2.5} -> {@code 2,5}; trailing zeros dropped ({@code 3,0} -> {@code 3}). */
    static String decimal(double value, int places) {
        double factor = Math.pow(10, places);
        double rounded = Math.floor(Math.abs(value) * factor + 1e-9) / factor;
        long whole = (long) rounded;
        long frac = Math.round((rounded - whole) * factor);
        String out = grouped(whole);
        if (frac > 0) {
            String f = String.format("%0" + places + "d", frac).replaceAll("0+$", "");
            out += "," + f;
        }
        return (value < 0 ? "-" : "") + out;
    }

    /** Money with the dollar sign after the value ({@code 1.250$}). */
    public static String money(double value) {
        return format(value) + "$";
    }
}
