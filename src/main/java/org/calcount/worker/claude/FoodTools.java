package org.calcount.worker.claude;

import java.util.List;
import java.util.Map;
import org.calcount.worker.food.FoodCandidate;
import org.calcount.worker.food.FoodServiceClient;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * The read-only tools of Claude. lookupBarcode is only used for a barcode written together with a quantity
 * ("8410000000000 one cup"); a barcode on its own never reaches Claude (the user picks the product).
 * There is deliberately no "save" tool: a model that calls it twice, or
 * with the wrong weight, would go unnoticed. userId, language and country reach the tools through
 * ToolContext and are never sent to the model. Every candidate a tool returns is remembered in
 * "seenFoods", so the validator can check that Claude only uses ids that really came from a tool.
 * The {@code @Tool} and {@code @ToolParam} descriptions are the model's only documentation of a tool;
 * reword them like a prompt, not like Javadoc. A food-service failure is thrown, not returned to the
 * model (spring.ai.tools.throw-exception-on-error), so Claude cannot invent data when the service is down.
 */
@Component
public class FoodTools {

    // Keys of the ToolContext map built in ClaudeMealParser.parse.
    static final String USER_ID = "userId";
    static final String LANGUAGE = "language";
    static final String COUNTRY = "country";
    static final String SEEN_FOODS = "seenFoods";

    /** Candidates per searchFood call; the tool description tells Claude the same number. */
    private static final int LIMIT = 5;

    private final FoodServiceClient food;

    FoodTools(FoodServiceClient food) {
        this.food = food;
    }

    /**
     * Search of the foods visible to the user, by name.
     *
     * @param query product name from the model
     * @param context carries userId, language and country (country may be null)
     * @return up to 5 candidates, best first; empty when nothing matches
     */
    @Tool(description = """
            Searches the food reference by name. Pass the name in the user's language, nominative
            singular: "banana", "buckwheat, boiled". Returns up to 5 candidates with nutrients per 100 g,
            how they matched (matchType) and a score.""")
    public List<FoodCandidate> searchFood(
            @ToolParam(description = "Normalized product name in the user's language") String query,
            ToolContext context) {
        Map<String, Object> ctx = context.getContext();
        return remember(context, food.search(query, (Long) ctx.get(USER_ID), (String) ctx.get(LANGUAGE),
                (String) ctx.get(COUNTRY), LIMIT));
    }

    /**
     * USDA generic-food search. food-service saves the hits, with {@code localName} as the user's name for
     * them, so the next searchFood finds them.
     *
     * @param query English product name
     * @param localName the name in the user's language, or null
     * @param context carries language and country (country may be null)
     * @return candidates; empty when nothing matches
     */
    @Tool(description = """
            Searches the USDA reference of generic foods by their English name and saves the hits under the
            user's own name for them. Use it when searchFood found nothing that fits.""")
    public List<FoodCandidate> searchReference(
            @ToolParam(description = "Product name in English") String query,
            @ToolParam(description = "The same product's name in the user's language", required = false)
            String localName,
            ToolContext context) {
        Map<String, Object> ctx = context.getContext();
        return remember(context, food.referenceSearch(query, localName, (String) ctx.get(LANGUAGE),
                (String) ctx.get(COUNTRY)));
    }

    /**
     * @param barcode digits, as the model read them from the message
     * @param context carries userId, country and language
     * @return the product, or null (the tool result Claude sees) when no source knows the barcode
     */
    @Tool(description = "Looks up a packaged product by its barcode (8 to 14 digits). Returns the product, or null.")
    public FoodCandidate lookupBarcode(
            @ToolParam(description = "The barcode digits") String barcode, ToolContext context) {
        Map<String, Object> ctx = context.getContext();
        FoodCandidate found = food.barcode(barcode, (Long) ctx.get(USER_ID), (String) ctx.get(COUNTRY),
                (String) ctx.get(LANGUAGE)).orElse(null);
        if (found != null) {
            remember(context, List.of(found));
        }
        return found;
    }

    /**
     * @param context carries userId
     * @return up to 20 products the user logged recently, newest first
     */
    @Tool(description = """
            The user's last 20 foods, newest first. Use it for phrases like "same as yesterday" or
            "my porridge".""")
    public List<FoodCandidate> recentFoods(ToolContext context) {
        return remember(context, food.recentFoods((Long) context.getContext().get(USER_ID), 20));
    }

    /** Records the candidates in the per-request seen map and returns them unchanged. */
    @SuppressWarnings("unchecked")
    private static List<FoodCandidate> remember(ToolContext context, List<FoodCandidate> candidates) {
        Map<Long, FoodCandidate> seen = (Map<Long, FoodCandidate>) context.getContext().get(SEEN_FOODS);
        candidates.forEach(candidate -> seen.put(candidate.id(), candidate));
        return candidates;
    }
}
