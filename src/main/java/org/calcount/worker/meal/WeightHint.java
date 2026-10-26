package org.calcount.worker.meal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the weight a user wrote next to a barcode ("150 g"). It is only a suggestion for a button, so
 * anything that is not clearly a weight in grams is ignored instead of guessed.
 */
final class WeightHint {

    private static final Pattern GRAMS = Pattern.compile(
            "^(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(?:g|gr|gram|grams|gramo|gramos|г|гр|грамм\\p{L}*)?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final BigDecimal MAX_GRAMS = new BigDecimal("5000");

    private WeightHint() {}


    /**
     * Accepts a number with an optional gram unit in several languages, comma or dot decimals, and
     * stray punctuation around it; rejects other units, extra words and anything above 5000 g.
     *
     * @param text the part of the message next to the barcode; may be null
     * @return grams rounded to 0.1, or null when the text is not a plain weight of 0 to 5000 g
     */
    static BigDecimal parse(String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim().replaceAll("^[\\s,;:.–—-]+|[\\s,;:.–—-]+$", "");
        Matcher matcher = GRAMS.matcher(trimmed);
        if (!matcher.matches()) {
            return null;
        }
        BigDecimal grams = new BigDecimal(matcher.group(1).replace(',', '.')).setScale(1, RoundingMode.HALF_UP);
        return grams.signum() > 0 && grams.compareTo(MAX_GRAMS) <= 0 ? grams : null;
    }
}
