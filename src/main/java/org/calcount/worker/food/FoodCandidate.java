package org.calcount.worker.food;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;

/** What food-service answers for a search, a barcode or a recent-foods request. * The same record is what Claude sees as a tool result, so its field names are part of the prompt.
 *
 * @param id food id in food-service
 * @param name display name
 * @param brand brand, or null
 * @param per100g nutrients per 100 g
 * @param servingG grams in one serving or piece, or null when unknown (pieces are then not allowed)
 * @param kind wire value of the food kind
 * @param pieces default piece count of a serving, or null
 * @param verification wire value of the verification status
 * @param source wire value of where the food came from
 * @param matchType how a search found it (e.g. exact, fts, trigram, barcode); null when not from a search
 * @param score search relevance, higher is better; null when not from a search
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FoodCandidate(
        long id, String name, String brand, NutrientValues per100g, BigDecimal servingG, String kind, Integer pieces,
        String verification, String source, String matchType, Double score) {}
