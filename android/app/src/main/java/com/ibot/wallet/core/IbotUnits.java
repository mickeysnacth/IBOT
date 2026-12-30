package com.ibot.wallet.core;

import java.math.BigInteger;
import java.util.Locale;
import java.util.regex.Pattern;

/** Exact integer IBT amounts. Mirrors backend/ibot/money.py (8 decimals, 21M cap). */
public final class IbotUnits {

    public static final int DECIMALS = 8;
    public static final long UNITS_PER_IBT = 100_000_000L;
    public static final long MAX_SUPPLY_IBT = 21_000_000L;
    public static final long MAX_SUPPLY_UNITS = MAX_SUPPLY_IBT * UNITS_PER_IBT;

    private static final Pattern AMOUNT = Pattern.compile("^(?:0|[1-9]\\d{0,14})(?:\\.\\d{1,8})?$");

    private IbotUnits() {
    }

    public static long parseIbt(String text) {
        if (text == null) {
            throw new IllegalArgumentException("Enter an IBT amount");
        }
        if (!AMOUNT.matcher(text).matches()) {
            throw new IllegalArgumentException("Enter a plain amount with up to 8 decimal places, e.g. 12.5");
        }
        String[] parts = text.split("\\.", -1);
        String whole = parts[0];
        String frac = parts.length > 1 ? parts[1] : "";
        StringBuilder padded = new StringBuilder(frac);
        while (padded.length() < DECIMALS) {
            padded.append('0');
        }
        BigInteger units = new BigInteger(whole).multiply(BigInteger.valueOf(UNITS_PER_IBT))
                .add(new BigInteger(padded.toString()));
        if (units.compareTo(BigInteger.valueOf(MAX_SUPPLY_UNITS)) > 0) {
            throw new IllegalArgumentException("Amount exceeds the 21,000,000 IBT maximum supply");
        }
        return units.longValueExact();
    }

    public static String formatIbt(long units) {
        return formatIbt(units, false);
    }

    public static String formatIbt(long units, boolean trim) {
        boolean negative = units < 0;
        long abs = Math.abs(units);
        long whole = abs / UNITS_PER_IBT;
        long frac = abs % UNITS_PER_IBT;
        String fracText = String.format(Locale.US, "%08d", frac);
        if (trim) {
            int end = fracText.length();
            while (end > 0 && fracText.charAt(end - 1) == '0') {
                end--;
            }
            fracText = fracText.substring(0, end);
        }
        String prefix = negative ? "-" : "";
        if (fracText.isEmpty()) {
            return prefix + whole;
        }
        return prefix + whole + "." + fracText;
    }

    public static String shortAddress(String address, int head, int tail) {
        if (address == null) {
            return "";
        }
        if (address.length() <= head + tail + 1) {
            return address;
        }
        return address.substring(0, head) + "…" + address.substring(address.length() - tail);
    }
}
