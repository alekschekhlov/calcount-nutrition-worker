package org.calcount.worker.food;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;

/** What food-service answers for a search, a barcode or a recent-foods request. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FoodCandidate(
        long id, String name, String brand, NutrientValues per100g, BigDecimal servingG, String kind, Integer pieces,
        String verification, String source, String matchType, Double score) {}
