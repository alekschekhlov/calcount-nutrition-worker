package org.calcount.worker.meal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.calcount.worker.meal.Samples.BANANA;
import static org.calcount.worker.meal.Samples.YOGURT;
import static org.calcount.worker.meal.Samples.byFood;
import static org.calcount.worker.meal.Samples.byPieces;
import static org.calcount.worker.meal.Samples.estimate;
import static org.calcount.worker.meal.Samples.seen;
import static org.calcount.worker.meal.Samples.unresolved;

import java.math.BigDecimal;
import java.util.List;
import org.calcount.worker.claude.ParsedItem;
import org.calcount.worker.claude.ParsedMeal;
import org.calcount.worker.meal.MealValidator.Kind;
import org.junit.jupiter.api.Test;

class MealValidatorTest {

    private List<MealValidator.Problem> check(ParsedItem... items) {
        return MealValidator.validate(new ParsedMeal(List.of(items)), seen(BANANA, YOGURT));
    }

    @Test
    void aFoodFromAToolWithAWeightIsValid() {
        assertThat(check(byFood(42, "150"), byPieces(77, "2"))).isEmpty();
    }

    @Test
    void aCoherentEstimateIsValid() {
        // 1.5 P + 1.5 F + 2.3 C: 4*1.5 + 9*1.5 + 4*2.3 = 28.7 kcal, estimate says 29.
        assertThat(check(estimate("200", 29, 1.5, 1.5, 2.3))).isEmpty();
    }

    @Test
    void anUnresolvedItemNeedsNoOtherFields() {
        assertThat(check(unresolved("no such product"))).isEmpty();
    }

    @Test
    void aFoodIdNoToolReturnedIsRejected() {
        var problems = check(byFood(999, "100"));

        assertThat(problems).singleElement().satisfies(p -> {
            assertThat(p.index()).isZero();
            assertThat(p.kind()).isEqualTo(Kind.STRUCTURAL);
            assertThat(p.message()).contains("999");
        });
    }

    @Test
    void exactlyOneOfFoodIdAndEstimate() {
        var both = new ParsedItem("raw", "n", "n", new BigDecimal("100"), null, false, 42L,
                estimate("100", 50, 1, 1, 1).estimate(), null);
        var neither = new ParsedItem("raw", "n", "n", new BigDecimal("100"), null, false, null, null, null);

        assertThat(check(both)).singleElement().extracting(MealValidator.Problem::kind).isEqualTo(Kind.STRUCTURAL);
        assertThat(check(neither)).singleElement().extracting(MealValidator.Problem::kind).isEqualTo(Kind.STRUCTURAL);
    }

    @Test
    void theWeightMustBeBetweenZeroAndFiveThousandGrams() {
        assertThat(check(byFood(42, "0"))).hasSize(1);
        assertThat(check(byFood(42, "-5"))).hasSize(1);
        assertThat(check(byFood(42, "5001"))).hasSize(1);
        assertThat(check(byFood(42, "5000"))).isEmpty();
    }

    @Test
    void piecesNeedAServingSize() {
        // Banana has no serving size, the yogurt has 125 g.
        assertThat(check(byPieces(42, "2"))).singleElement().extracting(MealValidator.Problem::message)
                .asString().contains("serving");
        assertThat(check(byPieces(77, "2"))).isEmpty();
    }

    @Test
    void piecesTimesTheServingSizeMustStayWithinTheWeightLimit() {
        assertThat(check(byPieces(77, "41"))).hasSize(1);
    }

    @Test
    void aWeightIsRequiredAndGramsAndPiecesAreExclusive() {
        var none = new ParsedItem("raw", "n", "n", null, null, false, 42L, null, null);
        var both = new ParsedItem("raw", "n", "n", new BigDecimal("100"), new BigDecimal("2"), false, 77L, null, null);

        assertThat(check(none)).hasSize(1);
        assertThat(check(both)).hasSize(1);
    }

    @Test
    void anEstimateThatBreaksThePhysicsIsAnEstimateProblem() {
        assertThat(check(estimate("100", 120, 60, 40, 30))).as("macros over 100 g")
                .singleElement().extracting(MealValidator.Problem::kind).isEqualTo(Kind.ESTIMATE);
        assertThat(check(estimate("100", 950, 10, 90, 0))).as("kcal over 900")
                .extracting(MealValidator.Problem::kind).contains(Kind.ESTIMATE);
        assertThat(check(estimate("100", 100, 10, 10, 10))).as("kcal far from 4P+9F+4C = 170")
                .singleElement().extracting(MealValidator.Problem::kind).isEqualTo(Kind.ESTIMATE);
        assertThat(check(estimate("100", 100, -1, 5, 5))).as("negative")
                .extracting(MealValidator.Problem::kind).contains(Kind.ESTIMATE);
    }

    @Test
    void theEstimateToleranceIsTwentyPercent() {
        // 4*10 + 9*10 + 4*10 = 170 kcal; 20 percent is 34.
        assertThat(check(estimate("100", 136, 10, 10, 10))).isEmpty();
        assertThat(check(estimate("100", 204, 10, 10, 10))).isEmpty();
        assertThat(check(estimate("100", 135, 10, 10, 10))).hasSize(1);
        assertThat(check(estimate("100", 205, 10, 10, 10))).hasSize(1);
    }

    @Test
    void reportsEveryProblemWithItsItemIndex() {
        var problems = check(byFood(42, "100"), byFood(999, "100"), estimate("100", 100, 10, 10, 10));

        assertThat(problems).extracting(MealValidator.Problem::index).containsExactly(1, 2);
    }

    @Test
    void describesTheProblemsForTheRetryPrompt() {
        var problems = check(byFood(999, "100"));

        assertThat(MealValidator.describe(problems)).contains("item 1").contains("999");
    }
}
