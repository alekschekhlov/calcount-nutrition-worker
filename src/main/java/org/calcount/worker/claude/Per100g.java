package org.calcount.worker.claude;

import java.math.BigDecimal;

/**
 * Claude's own estimate of a food it could not find, per 100 g. MealValidator checks it before use.
 *
 * @param kcal energy, kcal
 * @param protein grams
 * @param fat grams
 * @param carbs grams
 */
public record Per100g(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs) {}
