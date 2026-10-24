package org.calcount.worker.meal;

import java.math.BigDecimal;
import java.util.Map;
import org.calcount.worker.claude.Per100g;
import org.calcount.worker.claude.ParsedItem;
import org.calcount.worker.food.FoodCandidate;
import org.calcount.worker.food.NutrientValues;

final class Samples {

    static final FoodCandidate BANANA = candidate(42, "Banana", 89, 1.1, 0.3, 22.8, null, "fts");
    static final FoodCandidate YOGURT = candidate(77, "Yogurt", 61, 3.5, 3.3, 4.7, "125", "barcode");

    private Samples() {}

    static FoodCandidate candidate(long id, String name, double kcal, double p, double f, double c, String serving,
            String matchType) {
        return new FoodCandidate(id, name, null,
                new NutrientValues(BigDecimal.valueOf(kcal), BigDecimal.valueOf(p), BigDecimal.valueOf(f),
                        BigDecimal.valueOf(c)),
                serving == null ? null : new BigDecimal(serving), "product", null, "verified", "reference",
                matchType, 0.5);
    }

    static Map<Long, FoodCandidate> seen(FoodCandidate... candidates) {
        Map<Long, FoodCandidate> seen = new java.util.HashMap<>();
        for (FoodCandidate candidate : candidates) {
            seen.put(candidate.id(), candidate);
        }
        return seen;
    }

    static ParsedItem byFood(long foodId, String grams) {
        return new ParsedItem("raw", "Name", "name", new BigDecimal(grams), null, false, foodId, null, null);
    }

    static ParsedItem byPieces(long foodId, String pieces) {
        return new ParsedItem("raw", "Name", "name", null, new BigDecimal(pieces), false, foodId, null, null);
    }

    static ParsedItem estimate(String grams, double kcal, double p, double f, double c) {
        return new ParsedItem("raw", "Coffee with milk", "coffee with milk", new BigDecimal(grams), null, true, null,
                new Per100g(BigDecimal.valueOf(kcal), BigDecimal.valueOf(p), BigDecimal.valueOf(f),
                        BigDecimal.valueOf(c)), null);
    }

    static ParsedItem unresolved(String reason) {
        return new ParsedItem("raw", "Mystery", "mystery", null, null, false, null, null, reason);
    }
}
