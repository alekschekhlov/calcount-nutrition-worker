package org.calcount.worker.meal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.calcount.worker.claude.Per100g;
import org.junit.jupiter.api.Test;

class NutrientCalculatorTest {

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test
    void scalesPer100gToTheWeightAndRoundsToATenth() {
        var result = NutrientCalculator.scale(d("89"), d("1.1"), d("0.3"), d("22.8"), d("150"));

        assertThat(result.kcal()).isEqualByComparingTo("133.5");
        assertThat(result.protein()).isEqualByComparingTo("1.7");
        assertThat(result.fat()).isEqualByComparingTo("0.5");
        assertThat(result.carbs()).isEqualByComparingTo("34.2");
    }

    @Test
    void roundsHalfUp() {
        // 0.25 g * 50 / 100 = 0.125 -> 0.1; 0.35 * 50 / 100 = 0.175 -> 0.2
        var result = NutrientCalculator.scale(d("0"), d("0.25"), d("0.35"), d("0"), d("50"));

        assertThat(result.protein()).isEqualByComparingTo("0.1");
        assertThat(result.fat()).isEqualByComparingTo("0.2");
    }

    @Test
    void scalesAnEstimate() {
        var result = NutrientCalculator.scale(new Per100g(d("29"), d("1.5"), d("1.5"), d("2.3")), d("200"));

        assertThat(result.kcal()).isEqualByComparingTo("58.0");
        assertThat(result.carbs()).isEqualByComparingTo("4.6");
    }

    @Test
    void piecesBecomeGramsThroughTheServingSize() {
        assertThat(NutrientCalculator.gramsOf(d("3"), d("61.5"))).isEqualByComparingTo("184.5");
        assertThat(NutrientCalculator.gramsOf(d("0.5"), d("125"))).isEqualByComparingTo("62.5");
    }
}
