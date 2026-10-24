package org.calcount.worker.meal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WeightHintTest {

    @Test
    void readsAWeightInGramsInTheUsualWays() {
        assertThat(WeightHint.parse("150")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse("150g")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse("150 g")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse("150 gr")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse("150 grams")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse("150 г")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse("150 грамм")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse("150 gramos")).isEqualByComparingTo("150");
    }

    @Test
    void toleratesPunctuationAndCaseAndDecimals() {
        assertThat(WeightHint.parse("  - 150 G. ")).isEqualByComparingTo("150");
        assertThat(WeightHint.parse(", 87,5 g")).isEqualByComparingTo("87.5");
        assertThat(WeightHint.parse("87.5g")).isEqualByComparingTo("87.5");
    }

    @Test
    void anythingElseIsNoHint() {
        assertThat(WeightHint.parse(null)).isNull();
        assertThat(WeightHint.parse("")).isNull();
        assertThat(WeightHint.parse("   ")).isNull();
        assertThat(WeightHint.parse("dos huevos")).isNull();
        assertThat(WeightHint.parse("150 g of cheese")).isNull();
        assertThat(WeightHint.parse("2 pieces")).isNull();
        assertThat(WeightHint.parse("250 ml")).isNull();
    }

    @Test
    void theWeightMustBePlausible() {
        assertThat(WeightHint.parse("0")).isNull();
        assertThat(WeightHint.parse("5000")).isEqualByComparingTo("5000");
        assertThat(WeightHint.parse("5001")).isNull();
    }
}
