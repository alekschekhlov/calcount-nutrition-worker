package org.calcount.worker.food;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;

/**
 * Nutrients as food-service sends them: per 100 g for a candidate.
 *
 * @param kcal energy, kcal
 * @param protein grams
 * @param fat grams
 * @param carbs grams
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NutrientValues(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs) {}
