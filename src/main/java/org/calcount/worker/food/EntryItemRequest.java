package org.calcount.worker.food;

import java.math.BigDecimal;

public record EntryItemRequest(
        int itemIndex, Long foodId, String rawText, String displayName, BigDecimal grams, BigDecimal pieces,
        String source, BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs) {}
