package org.calcount.worker.meal;

import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.calcount.messages.ErrorCode;
import org.calcount.messages.FoodKind;
import org.calcount.messages.MealRequest;
import org.calcount.messages.MealResult;
import org.calcount.messages.Source;
import org.calcount.messages.Verification;
import org.calcount.worker.WorkerProperties;
import org.calcount.worker.claude.ClaudeMealParser;
import org.calcount.worker.claude.ClaudeMealParser.Photo;
import org.calcount.worker.claude.ParsedMeal;
import org.calcount.worker.claude.UnusableAnswerException;
import org.calcount.worker.client.PhotoFetcher;
import org.calcount.worker.food.AliasRequest;
import org.calcount.worker.food.EntriesRequest;
import org.calcount.worker.food.EntryItemRequest;
import org.calcount.worker.food.FoodCandidate;
import org.calcount.worker.food.FoodServiceClient;
import org.calcount.worker.food.UsageRequest;
import org.calcount.worker.meal.MealResolver.Resolution;
import org.calcount.worker.meal.MealResolver.Resolved;
import org.calcount.worker.meal.MealValidator.Kind;
import org.calcount.worker.meal.MealValidator.Problem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * One request in, one result out (spec: Processing flow). Claude parses and searches; this class
 * validates, computes nutrients and talks to food-service. Retryable failures are thrown for the
 * Kafka error handler; a finished answer, good or bad, is returned as a result.
 *
 * Every write is idempotent (Idempotency-Key = request_id), so a redelivered message is safe.
 */
@Service
public class MealProcessor {

    private static final Logger log = LoggerFactory.getLogger(MealProcessor.class);
    private static final String PHOTO_PROMPT = "What food is in this photo?";

    private final FoodServiceClient food;
    private final ClaudeMealParser claude;
    private final PhotoFetcher photos;
    private final ResultBuilder results;
    private final WorkerProperties properties;
    private final MeterRegistry metrics;

    MealProcessor(FoodServiceClient food, ClaudeMealParser claude, PhotoFetcher photos, ResultBuilder results,
            WorkerProperties properties, MeterRegistry metrics) {
        this.food = food;
        this.claude = claude;
        this.photos = photos;
        this.results = results;
        this.properties = properties;
        this.metrics = metrics;
    }

    public MealResult process(MealRequest request) {
        MealResult result = switch (request.kind()) {
            case TEXT, PHOTO -> freeForm(request);
            case BARCODE -> barcode(request);
            case LOG_FOOD -> logFood(request);
            default -> results.failed(request, ErrorCode.INTERNAL, false,
                    "request kind " + request.kind().wire() + " is not supported yet");
        };
        metrics.counter("worker.results", "kind", request.kind().wire(), "status", result.status().wire())
                .increment();
        return result;
    }

    // --- barcode: alone it logs nothing, with a quantity it logs at once ---

    /**
     * A barcode says what the product is, not how much was eaten, and a misread digit or a wrong match
     * would silently enter the diary. So a barcode on its own only offers the product (the user then
     * picks the product and the weight: log_food). With a quantity next to it the user has said how
     * much, and the meal is logged at once.
     */
    private MealResult barcode(MealRequest request) {
        String quantity = request.text();
        if (quantity == null || quantity.isBlank()) {
            return chooseProduct(request);
        }
        BigDecimal grams = WeightHint.parse(quantity);
        return grams != null ? logBarcodeWithWeight(request, grams) : barcodeWithQuantity(request);
    }

    /** The product to pick, or the label photo flow / an answer when no source knows the barcode. */
    private MealResult chooseProduct(MealRequest request) {
        var user = request.user();
        Optional<FoodCandidate> found = food.barcode(request.barcode(), user.id(), user.country(), user.language());
        return found.isPresent() ? results.chooseProduct(request, found.get()) : unknownBarcode(request);
    }

    private MealResult unknownBarcode(MealRequest request) {
        return properties.labelPhotoEnabled()
                ? results.needsLabelPhoto(request)
                : results.failed(request, ErrorCode.NO_FOOD_FOUND, false, "no source knows barcode");
    }

    /** A plain weight in grams next to the barcode: read in code, no Claude. */
    private MealResult logBarcodeWithWeight(MealRequest request, BigDecimal grams) {
        var user = request.user();
        Optional<FoodCandidate> found = food.barcode(request.barcode(), user.id(), user.country(), user.language());
        return found.isPresent() ? logProduct(request, found.get(), grams) : unknownBarcode(request);
    }

    /**
     * Any other quantity ("one cup", "2 pieces", "150 g and 2 eggs"): Claude looks the barcode up and
     * converts the quantity. Only an answer that resolves the barcode product with a stated quantity is
     * logged; anything else (no quantity, the barcode not used, an unusable answer) is not guessed at and
     * the user gets the product to pick instead.
     */
    private MealResult barcodeWithQuantity(MealRequest request) {
        Understanding understood = understand(request, request.barcode() + " " + request.text().trim(), null);
        if (understood.failure() == null && statesBarcodeQuantity(understood.resolutions())) {
            return save(request, understood.resolutions());
        }
        return chooseProduct(request);
    }

    private static boolean statesBarcodeQuantity(List<Resolution> resolutions) {
        List<Resolved> barcodeItems = resolutions.stream().filter(Resolved.class::isInstance)
                .map(Resolved.class::cast).filter(item -> "barcode".equals(item.matchType())).toList();
        return !barcodeItems.isEmpty() && barcodeItems.stream().noneMatch(Resolved::assumedGrams);
    }

    // --- log_food: the user picked a product and a weight ---

    private MealResult logFood(MealRequest request) {
        var user = request.user();
        BigDecimal grams = request.grams();
        if (request.foodId() == null || grams == null || grams.signum() <= 0
                || grams.compareTo(MealValidator.MAX_GRAMS) > 0) {
            return results.failed(request, ErrorCode.VALIDATION_FAILED, false,
                    "log_food needs a food_id and grams between 0 and 5000");
        }
        Optional<FoodCandidate> found = food.byId(request.foodId(), user.id(), user.language());
        if (found.isEmpty()) {
            return results.failed(request, ErrorCode.NO_FOOD_FOUND, false, "the product is no longer available");
        }
        return logProduct(request, found.get(), grams);
    }

    /** One product at a weight the user stated (or chose), so it is not an assumed portion. */
    private MealResult logProduct(MealRequest request, FoodCandidate product, BigDecimal grams) {
        if (grams.signum() <= 0 || grams.compareTo(MealValidator.MAX_GRAMS) > 0) {
            return results.failed(request, ErrorCode.VALIDATION_FAILED, false, "the weight must be 0 to 5000 g");
        }
        BigDecimal weight = grams.setScale(1, java.math.RoundingMode.HALF_UP);
        var nutrients = NutrientCalculator.scale(product.per100g().kcal(), product.per100g().protein(),
                product.per100g().fat(), product.per100g().carbs(), weight);
        Resolved item = new Resolved(0, weight.stripTrailingZeros().toPlainString() + " g " + product.name(),
                product.name(), null, product.id(), FoodKind.fromWire(product.kind()), weight, null, false,
                nutrients, Source.fromWire(product.source()), Verification.fromWire(product.verification()),
                "direct");
        return save(request, List.of(item));
    }

    // --- text and photo: Claude parses, code validates ---

    private MealResult freeForm(MealRequest request) {
        Photo photo = request.kind() == org.calcount.messages.RequestKind.PHOTO
                ? photos.fetch(request.client().provider(), request.photoRef()) : null;
        String text = request.text() != null && !request.text().isBlank() ? request.text()
                : photo != null ? PHOTO_PROMPT : "";
        if (text.isEmpty()) {
            return results.failed(request, ErrorCode.NO_FOOD_FOUND, false, "the message has no text and no photo");
        }
        Understanding understood = understand(request, text, photo);
        return understood.failure() != null ? understood.failure() : save(request, understood.resolutions());
    }

    /** Items ready to save, or the failed result that ends the request. */
    private record Understanding(List<Resolution> resolutions, MealResult failure) {}

    /** Asks Claude, validates (with one corrective call), and resolves the items; nothing is saved here. */
    private Understanding understand(MealRequest request, String text, Photo photo) {
        Attempt attempt = ask(request, text, photo, null);
        if (!attempt.problems().isEmpty()) {
            // One more call with the reasons; the second answer decides.
            attempt = ask(request, text, photo, MealValidator.describe(attempt.problems()));
        }
        boolean unusable = attempt.meal() == null
                || attempt.problems().stream().anyMatch(p -> p.kind() == Kind.STRUCTURAL);
        if (unusable) {
            return failure(results.failed(request, ErrorCode.VALIDATION_FAILED, false,
                    "Claude's answer failed validation twice"));
        }
        if (attempt.meal().items().isEmpty()) {
            return failure(results.failed(request, ErrorCode.NO_FOOD_FOUND, false, "the message contains no food"));
        }

        // What is left are items whose own estimate is implausible: they are rejected, the rest is saved.
        Set<Integer> rejected = attempt.problems().stream().map(Problem::index).collect(Collectors.toSet());
        List<Resolution> resolutions = MealResolver.resolve(attempt.meal(), attempt.seen(), rejected);
        boolean anySaved = resolutions.stream().anyMatch(Resolved.class::isInstance);
        if (!anySaved) {
            return failure(rejected.isEmpty()
                    ? results.failed(request, ErrorCode.NO_FOOD_FOUND, false, "nothing in the message could be matched")
                    : results.failed(request, ErrorCode.VALIDATION_FAILED, false, "every estimate was implausible"));
        }
        return new Understanding(resolutions, null);
    }

    private static Understanding failure(MealResult result) {
        return new Understanding(List.of(), result);
    }

    /** What one call to Claude produced: a usable-or-not meal, the foods it saw, and what is wrong with it. */
    private record Attempt(ParsedMeal meal, java.util.Map<Long, FoodCandidate> seen, List<Problem> problems) {}

    private Attempt ask(MealRequest request, String text, Photo photo, String correction) {
        ClaudeMealParser.Result result;
        try {
            result = claude.parse(request.user(), text, photo, correction);
        } catch (UnusableAnswerException e) {
            log.warn("Claude's answer did not fit the schema: {}", e.getMessage());
            return new Attempt(null, java.util.Map.of(), List.of(new Problem(0, Kind.STRUCTURAL,
                    "the answer was not valid JSON for the requested schema")));
        }
        reportUsage(request, result);
        return new Attempt(result.meal(), result.seenFoods(), MealValidator.validate(result.meal(), result.seenFoods()));
    }

    /** Tokens are counted once per Claude call: the llmCallId is the Idempotency-Key of the report. */
    private void reportUsage(MealRequest request, ClaudeMealParser.Result result) {
        var usage = result.usage();
        var user = request.user();
        food.postUsage(user.id(), UUID.randomUUID().toString(), new UsageRequest(
                LocalDate.now(ZoneId.of(user.timezone())), result.model(),
                orZero(usage.getPromptTokens()), orZero(usage.getCompletionTokens()),
                orZero(usage.getCacheReadInputTokens()), orZero(usage.getCacheWriteInputTokens())));
    }

    // --- saving: shared by barcode and free-form ---

    private MealResult save(MealRequest request, List<Resolution> resolutions) {
        List<Resolved> saved = resolutions.stream().filter(Resolved.class::isInstance).map(Resolved.class::cast)
                .toList();
        List<EntryItemRequest> items = new ArrayList<>();
        for (Resolved r : saved) {
            var n = r.nutrients();
            items.add(new EntryItemRequest(r.index(), r.foodId(), r.rawText(), r.displayName(), r.grams(),
                    r.pieces(), r.source().wire(), n.kcal(), n.protein(), n.fat(), n.carbs()));
        }
        var response = food.postEntries(request.requestId().toString(),
                new EntriesRequest(request.requestId(), request.user().id(), items));
        saveAliases(request, saved);
        return results.saved(request, resolutions, response);
    }

    /**
     * A food matched by full-text or trigram search gets an alias, so next time it is an exact match.
     * Best effort: an alias is an optimization, and the meal is already saved.
     */
    private void saveAliases(MealRequest request, List<Resolved> saved) {
        for (Resolved r : saved) {
            boolean searched = "fts".equals(r.matchType()) || "trigram".equals(r.matchType());
            if (r.foodId() == null || !searched || r.canonicalName() == null || r.canonicalName().isBlank()) {
                continue;
            }
            try {
                food.postAlias(request.requestId() + ":" + r.index(),
                        new AliasRequest(r.canonicalName(), r.foodId(), request.user().id()));
            } catch (RuntimeException e) {
                log.warn("Could not save the alias for item {}: {}", r.index(), e.getMessage());
            }
        }
    }

    private static long orZero(Number value) {
        return value == null ? 0 : value.longValue();
    }
}
