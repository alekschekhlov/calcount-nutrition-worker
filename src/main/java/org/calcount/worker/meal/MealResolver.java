package org.calcount.worker.meal;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.calcount.messages.FoodKind;
import org.calcount.messages.NotFoundReason;
import org.calcount.messages.Nutrients;
import org.calcount.messages.Source;
import org.calcount.messages.Verification;
import org.calcount.worker.claude.ParsedItem;
import org.calcount.worker.claude.ParsedMeal;
import org.calcount.worker.food.FoodCandidate;

/** Turns a validated answer into items with their weight and nutrients computed in code. */
final class MealResolver {

    /** Outcome for one item of the answer; index is its position in the parsed meal. */

    sealed interface Resolution permits Resolved, Unresolved {
        int index();
    }

    /**
     * An item that can be saved. foodId is null for a Claude estimate; matchType is how a food was found
     * (null for an estimate). canonicalName may be null (direct logging has none).
     */
    record Resolved(int index, String rawText, String displayName, String canonicalName, Long foodId, FoodKind kind,
            BigDecimal grams, BigDecimal pieces, boolean assumedGrams, Nutrients nutrients, Source source,
            Verification verification, String matchType) implements Resolution {}

    /** An item that is reported to the user but not saved. */
    record Unresolved(int index, String rawText, String displayName, NotFoundReason reason) implements Resolution {}

    private MealResolver() {}

    /**
     * One resolution per item, in order. An item Claude marked unresolved becomes NO_MATCH, a rejected
     * estimate ESTIMATE_REJECTED; the rest get weight and nutrients computed here.
     *
     * @param seen the foods tools returned; the validator has already checked every foodId is in it
     * @param estimateRejected indexes of items whose estimate stayed implausible after the retry
     * @throws IllegalStateException a foodId is not in {@code seen} (validation was skipped: a bug)
     */
    static List<Resolution> resolve(ParsedMeal meal, Map<Long, FoodCandidate> seen, Set<Integer> estimateRejected) {
        List<Resolution> out = new ArrayList<>();
        List<ParsedItem> items = meal.items();
        for (int i = 0; i < items.size(); i++) {
            ParsedItem item = items.get(i);
            if (item.unresolvedReason() != null && !item.unresolvedReason().isBlank()) {
                out.add(new Unresolved(i, item.rawText(), item.displayName(), NotFoundReason.NO_MATCH));
            } else if (estimateRejected.contains(i)) {
                out.add(new Unresolved(i, item.rawText(), item.displayName(), NotFoundReason.ESTIMATE_REJECTED));
            } else {
                out.add(item.foodId() != null ? food(i, item, seen) : estimate(i, item));
            }
        }
        return out;
    }

    /** A found food: grams from pieces times serving size when pieces were given. */
    private static Resolved food(int index, ParsedItem item, Map<Long, FoodCandidate> seen) {
        FoodCandidate food = seen.get(item.foodId());
        if (food == null) {
            throw new IllegalStateException("foodId " + item.foodId() + " was not validated");
        }
        BigDecimal grams = item.pieces() != null
                ? NutrientCalculator.gramsOf(item.pieces(), food.servingG()) : item.grams();
        Nutrients nutrients = NutrientCalculator.scale(food.per100g().kcal(), food.per100g().protein(),
                food.per100g().fat(), food.per100g().carbs(), grams);
        return new Resolved(index, item.rawText(), item.displayName(), item.canonicalName(), food.id(),
                FoodKind.fromWire(food.kind()), grams, item.pieces(), item.assumedGrams(), nutrients,
                Source.fromWire(food.source()), Verification.fromWire(food.verification()), food.matchType());
    }

    /** No food id: the estimate is Claude's, so no kind, verification or match type. */
    private static Resolved estimate(int index, ParsedItem item) {
        return new Resolved(index, item.rawText(), item.displayName(), item.canonicalName(), null, FoodKind.PRODUCT,
                item.grams(), null, item.assumedGrams(), NutrientCalculator.scale(item.estimate(), item.grams()),
                Source.LLM_ESTIMATE, null, null);
    }
}
