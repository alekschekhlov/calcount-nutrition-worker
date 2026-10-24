package org.calcount.worker.claude;

import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/**
 * One product or dish from the message. Claude gives either grams or pieces (pieces only for a
 * food that has a serving size), and either a foodId from a tool result or an estimate.
 */
public record ParsedItem(
        String rawText,            // "banana 150 grams"
        String displayName,        // "Banana", in the user's language
        String canonicalName,      // "banana", used for the alias
        @Nullable BigDecimal grams,
        @Nullable BigDecimal pieces,
        boolean assumedGrams,
        @Nullable Long foodId,     // only an id a tool returned
        @Nullable Per100g estimate, // only when foodId is null
        @Nullable String unresolvedReason) {}
