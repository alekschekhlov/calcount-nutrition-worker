package org.calcount.worker.food;

import java.math.BigDecimal;

/**
 * One entry of {@code POST /entries}. Nutrients are the totals for the eaten amount, computed in code,
 * not per 100 g.
 *
 * @param itemIndex position in the parsed meal (stable across replays; part of the dedupe key)
 * @param foodId the food, or null for a Claude estimate
 * @param rawText the user's words for this item
 * @param displayName name to show
 * @param grams eaten weight, g
 * @param pieces count when the user gave pieces, else null
 * @param source wire value of the food's source (e.g. llm_estimate)
 * @param kcal energy, kcal
 * @param protein grams
 * @param fat grams
 * @param carbs grams
 */
public record EntryItemRequest(
        int itemIndex, Long foodId, String rawText, String displayName, BigDecimal grams, BigDecimal pieces,
        String source, BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs) {}
