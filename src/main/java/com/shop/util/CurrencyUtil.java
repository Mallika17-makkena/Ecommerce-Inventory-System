package com.shop.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Locale;

/**
 * Formats monetary BigDecimal amounts consistently in Indian Rupees (₹).
 */
public final class CurrencyUtil {

    private static final Locale IN_LOCALE = new Locale("en", "IN");

    private CurrencyUtil() {
    }

    public static BigDecimal scale(BigDecimal amount) {
        if (amount == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    public static String format(BigDecimal amount) {
        BigDecimal scaled = scale(amount);
        NumberFormat nf = NumberFormat.getNumberInstance(IN_LOCALE);
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        return "₹" + nf.format(scaled);
    }
}
