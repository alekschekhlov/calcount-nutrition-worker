package org.calcount.worker.meal;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.calcount.worker.claude.ParsedItem;
import org.calcount.worker.claude.ParsedMeal;
import org.calcount.worker.claude.Per100g;
import org.calcount.worker.food.FoodCandidate;

/**
 * Business rules for Claude's answer (spec: Business validation). The model does the parsing, the
 * code checks it: ids must come from a tool, weights must be plausible, estimates must obey physics.
 */
final class MealValidator {

    static final BigDecimal MAX_GRAMS = new BigDecimal("5000");
    private static final BigDecimal MAX_KCAL_PER_100G = new BigDecimal("900");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TOLERANCE = new BigDecimal("0.2");
    private static final BigDecimal KCAL_PER_G_PROTEIN_CARBS = new BigDecimal("4");
    private static final BigDecimal KCAL_PER_G_FAT = new BigDecimal("9");

    /** STRUCTURAL: the answer cannot be used. ESTIMATE: only this item's own numbers are implausible. */
    enum Kind { STRUCTURAL, ESTIMATE }

    /** One problem with the item at {@code index} (0-based). */
    record Problem(int index, Kind kind, String message) {}

    private MealValidator() {}

    /**
     * @param seen the foods tools returned during the call
     * @return the problems per item index (0-based), empty when the answer is fine. Items Claude marked
     *         unresolved are skipped; an item has at most one problem
     */
    static List<Problem> validate(ParsedMeal meal, Map<Long, FoodCandidate> seen) {
        List<Problem> problems = new ArrayList<>();
        List<ParsedItem> items = meal.items();
        for (int i = 0; i < items.size(); i++) {
            ParsedItem item = items.get(i);
            if (item.unresolvedReason() != null && !item.unresolvedReason().isBlank()) {
                continue;
            }
            List<String> structural = structural(item, seen);
            if (!structural.isEmpty()) {
                problems.add(new Problem(i, Kind.STRUCTURAL, String.join("; ", structural)));
            } else if (item.estimate() != null) {
                String estimate = estimate(item.estimate());
                if (estimate != null) {
                    problems.add(new Problem(i, Kind.ESTIMATE, estimate));
                }
            }
        }
        return problems;
    }

    /** The problems as text for the one corrective call to Claude; items are numbered from 1 for the model. */
    static String describe(List<Problem> problems) {
        StringBuilder text = new StringBuilder();
        for (Problem problem : problems) {
            text.append("- item ").append(problem.index() + 1).append(": ").append(problem.message()).append('\n');
        }
        return text.toString();
    }

    /** Exactly one of foodId and estimate, the id came from a tool, and the weight is usable. */
    private static List<String> structural(ParsedItem item, Map<Long, FoodCandidate> seen) {
        List<String> problems = new ArrayList<>();
        boolean hasFood = item.foodId() != null;
        if (hasFood == (item.estimate() != null)) {
            problems.add("give exactly one of foodId and estimate");
        }
        FoodCandidate food = hasFood ? seen.get(item.foodId()) : null;
        if (hasFood && food == null) {
            problems.add("foodId " + item.foodId() + " was not returned by any tool");
        }
        weight(item, food, problems);
        return problems;
    }

    /** Grams xor pieces; pieces are converted through the serving size before the 0 to 5000 g check. */
    private static void weight(ParsedItem item, FoodCandidate food, List<String> problems) {
        BigDecimal grams = item.grams();
        BigDecimal pieces = item.pieces();
        if (grams == null && pieces == null) {
            problems.add("give the weight as grams or as pieces");
            return;
        }
        if (grams != null && pieces != null) {
            problems.add("give either grams or pieces, not both");
            return;
        }
        if (pieces != null) {
            if (food == null || food.servingG() == null || food.servingG().signum() <= 0) {
                problems.add("pieces are only allowed for a food with a serving size; give grams instead");
                return;
            }
            grams = NutrientCalculator.gramsOf(pieces, food.servingG());
        }
        if (grams.signum() <= 0 || grams.compareTo(MAX_GRAMS) > 0) {
            problems.add("the weight must be more than 0 and at most 5000 g (it is " + grams + " g)");
        }
    }

    /** Null when plausible, else the reasons in one text. */
    private static String estimate(Per100g e) {
        if (e.kcal() == null || e.protein() == null || e.fat() == null || e.carbs() == null) {
            return "the estimate must give kcal, protein, fat and carbs per 100 g";
        }
        List<String> reasons = new ArrayList<>();
        if (e.kcal().signum() < 0 || e.protein().signum() < 0 || e.fat().signum() < 0 || e.carbs().signum() < 0) {
            reasons.add("values must not be negative");
        }
        if (e.protein().add(e.fat()).add(e.carbs()).compareTo(HUNDRED) > 0) {
            reasons.add("protein + fat + carbs is more than 100 g per 100 g");
        }
        if (e.kcal().compareTo(MAX_KCAL_PER_100G) > 0) {
            reasons.add("kcal is more than 900 per 100 g");
        }
        BigDecimal atwater = KCAL_PER_G_PROTEIN_CARBS.multiply(e.protein())
                .add(KCAL_PER_G_FAT.multiply(e.fat())).add(KCAL_PER_G_PROTEIN_CARBS.multiply(e.carbs()));
        if (e.kcal().subtract(atwater).abs().compareTo(atwater.multiply(TOLERANCE)) > 0) {
            reasons.add("kcal %s is not within 20%% of 4*protein + 9*fat + 4*carbs = %s"
                    .formatted(e.kcal().stripTrailingZeros().toPlainString(), atwater.stripTrailingZeros().toPlainString()));
        }
        return reasons.isEmpty() ? null : String.join("; ", reasons);
    }
}
