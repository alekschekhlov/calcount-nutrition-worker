package org.calcount.worker.meal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.calcount.worker.meal.Samples.BANANA;
import static org.calcount.worker.meal.Samples.YOGURT;
import static org.calcount.worker.meal.Samples.byFood;
import static org.calcount.worker.meal.Samples.byPieces;
import static org.calcount.worker.meal.Samples.estimate;
import static org.calcount.worker.meal.Samples.seen;
import static org.calcount.worker.meal.Samples.unresolved;

import java.util.List;
import java.util.Set;
import org.calcount.messages.NotFoundReason;
import org.calcount.messages.Source;
import org.calcount.worker.claude.ParsedMeal;
import org.calcount.worker.meal.MealResolver.Resolved;
import org.calcount.worker.meal.MealResolver.Unresolved;
import org.junit.jupiter.api.Test;

class MealResolverTest {

    private List<MealResolver.Resolution> resolve(Set<Integer> rejected, org.calcount.worker.claude.ParsedItem... items) {
        return MealResolver.resolve(new ParsedMeal(List.of(items)), seen(BANANA, YOGURT), rejected);
    }

    @Test
    void aFoundFoodGetsItsNutrientsComputedInCode() {
        var resolved = (Resolved) resolve(Set.of(), byFood(42, "150")).get(0);

        assertThat(resolved.foodId()).isEqualTo(42L);
        assertThat(resolved.grams()).isEqualByComparingTo("150");
        assertThat(resolved.nutrients().kcal()).isEqualByComparingTo("133.5");
        assertThat(resolved.source()).isEqualTo(Source.REFERENCE);
        assertThat(resolved.matchType()).isEqualTo("fts");
    }

    @Test
    void piecesAreConvertedWithTheServingSize() {
        var resolved = (Resolved) resolve(Set.of(), byPieces(77, "2")).get(0);

        assertThat(resolved.grams()).isEqualByComparingTo("250");
        assertThat(resolved.pieces()).isEqualByComparingTo("2");
        assertThat(resolved.nutrients().kcal()).isEqualByComparingTo("152.5");
    }

    @Test
    void anEstimateIsMarkedAsAnLlmEstimateWithoutAFood() {
        var resolved = (Resolved) resolve(Set.of(), estimate("200", 29, 1.5, 1.5, 2.3)).get(0);

        assertThat(resolved.foodId()).isNull();
        assertThat(resolved.source()).isEqualTo(Source.LLM_ESTIMATE);
        assertThat(resolved.verification()).isNull();
        assertThat(resolved.assumedGrams()).isTrue();
        assertThat(resolved.nutrients().kcal()).isEqualByComparingTo("58.0");
    }

    @Test
    void anUnresolvedItemIsNotFound() {
        var item = (Unresolved) resolve(Set.of(), unresolved("no idea")).get(0);

        assertThat(item.reason()).isEqualTo(NotFoundReason.NO_MATCH);
    }

    @Test
    void rejectedEstimatesBecomeNotFoundWithTheirReason() {
        var out = resolve(Set.of(1), byFood(42, "100"), estimate("100", 100, 10, 10, 10));

        assertThat(out.get(0)).isInstanceOf(Resolved.class);
        assertThat(((Unresolved) out.get(1)).reason()).isEqualTo(NotFoundReason.ESTIMATE_REJECTED);
    }

    @Test
    void keepsTheOriginalItemIndexes() {
        var out = resolve(Set.of(), unresolved("x"), byFood(42, "100"));

        assertThat(out.get(0).index()).isZero();
        assertThat(out.get(1).index()).isEqualTo(1);
    }
}
