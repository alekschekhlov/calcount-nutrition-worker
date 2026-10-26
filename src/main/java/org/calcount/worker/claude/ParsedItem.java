package org.calcount.worker.claude;

import java.math.BigDecimal;
import org.jspecify.annotations.Nullable;

/**
 * One product or dish from the message. Claude gives either grams or pieces (pieces only for a
 * food that has a serving size), and either a foodId from a tool result or an estimate. This is also
 * the schema Claude fills in, so field names and order matter to the model.
 *
 * @param rawText the part of the message this item comes from
 * @param displayName name to show the user
 * @param canonicalName normalised name, saved as an alias when the food was found by text search
 * @param grams weight in grams; exclusive with pieces
 * @param pieces count of servings; needs a food with a serving size
 * @param assumedGrams true when the user gave no weight and Claude guessed a portion
 * @param foodId id of a food a tool returned in this request; exclusive with estimate
 * @param estimate Claude's own per-100 g numbers when no tool found the food
 * @param unresolvedReason why the item cannot be logged (set instead of foodId and estimate), else null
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
