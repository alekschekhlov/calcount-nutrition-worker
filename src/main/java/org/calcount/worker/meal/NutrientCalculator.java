package org.calcount.worker.meal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.calcount.messages.Nutrients;
import org.calcount.worker.claude.Per100g;

/** Nutrients are computed in code, never by Claude: per100 x grams / 100, rounded to 0.1. */
final class NutrientCalculator {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private NutrientCalculator() {}

    /**
     * @param grams the eaten weight
     * @return each value per 100 g times grams / 100, rounded half-up to 0.1
     */
    static Nutrients scale(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs, BigDecimal grams) {
        return new Nutrients(of(kcal, grams), of(protein, grams), of(fat, grams), of(carbs, grams));
    }

    /** Same as above for Claude's estimate. */
    static Nutrients scale(Per100g per100g, BigDecimal grams) {
        return scale(per100g.kcal(), per100g.protein(), per100g.fat(), per100g.carbs(), grams);
    }

    /** Pieces times the serving size of one piece, rounded half-up to 0.1 g. */
    static BigDecimal gramsOf(BigDecimal pieces, BigDecimal servingG) {
        return pieces.multiply(servingG).setScale(1, RoundingMode.HALF_UP);
    }

    private static BigDecimal of(BigDecimal per100, BigDecimal grams) {
        return per100.multiply(grams).divide(HUNDRED, 1, RoundingMode.HALF_UP);
    }
}
