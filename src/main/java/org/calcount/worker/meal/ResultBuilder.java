package org.calcount.worker.meal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.calcount.messages.Choice;
import org.calcount.messages.DayTotals;
import org.calcount.messages.ErrorBlock;
import org.calcount.messages.ErrorCode;
import org.calcount.messages.ItemStatus;
import org.calcount.messages.LabelRequest;
import org.calcount.messages.MealRequest;
import org.calcount.messages.MealResult;
import org.calcount.messages.Nutrients;
import org.calcount.messages.ProductChoice;
import org.calcount.messages.ReplyRef;
import org.calcount.messages.ResultItem;
import org.calcount.messages.ResultStatus;
import org.calcount.messages.Source;
import org.calcount.messages.Verification;
import org.calcount.worker.food.EntriesResponse;
import org.calcount.worker.food.FoodCandidate;
import org.calcount.worker.meal.MealResolver.Resolution;
import org.calcount.worker.meal.MealResolver.Resolved;
import org.calcount.worker.meal.MealResolver.Unresolved;
import org.springframework.stereotype.Component;

/** Builds the meals.results.v1 messages. Codes only, never user-facing text. */
@Component
public class ResultBuilder {

    /** Schema version of meals.results.v1 written into every result and header. */
    static final int SCHEMA_VERSION = 1;

    /**
     * Every item saved: status saved; some not found: partial.
     *
     * @param resolutions all items of the meal, in order
     * @param response food-service answer for the saved ones (entry ids and day totals)
     */
    MealResult saved(MealRequest request, List<Resolution> resolutions, EntriesResponse response) {
        Map<Integer, Long> entryIds = response.entries().stream()
                .collect(Collectors.toMap(EntriesResponse.EntryRef::itemIndex, EntriesResponse.EntryRef::entryId));
        List<ResultItem> items = new ArrayList<>();
        boolean allSaved = true;
        for (Resolution resolution : resolutions) {
            if (resolution instanceof Resolved r) {
                items.add(new ResultItem(r.index(), ItemStatus.SAVED, entryIds.get(r.index()), r.foodId(),
                        r.displayName(), r.kind(), r.grams(), r.pieces(), r.assumedGrams(), r.nutrients().kcal(),
                        r.nutrients().protein(), r.nutrients().fat(), r.nutrients().carbs(), r.source(),
                        r.verification(), null, r.rawText()));
            } else if (resolution instanceof Unresolved u) {
                allSaved = false;
                items.add(new ResultItem(u.index(), ItemStatus.NOT_FOUND, null, null, u.displayName(), null, null,
                        null, false, null, null, null, null, null, null, u.reason(), u.rawText()));
            }
        }
        var totals = response.dayTotals();
        return new MealResult(SCHEMA_VERSION, request.requestId(), reply(request), request.user().language(),
                allSaved ? ResultStatus.SAVED : ResultStatus.PARTIAL, items,
                new DayTotals(totals.date(), totals.entries(), totals.kcal(), totals.protein(), totals.fat(),
                        totals.carbs()),
                null, null, null, null, null);
    }

    /**
     * Status failed with an error block; also used by the error handler after the retries ran out.
     *
     * @param retryable whether the same request may succeed later
     * @param detail short English text for logs and support, never shown as such to the user
     */
    public MealResult failed(MealRequest request, ErrorCode code, boolean retryable, String detail) {
        return new MealResult(SCHEMA_VERSION, request.requestId(), reply(request), request.user().language(),
                ResultStatus.FAILED, null, null, null, null, null, null, new ErrorBlock(code, retryable, detail));
    }

    /** Asks the gateway to request a nutrition-table photo for the unknown barcode of the request. */
    MealResult needsLabelPhoto(MealRequest request) {
        return new MealResult(SCHEMA_VERSION, request.requestId(), reply(request), request.user().language(),
                ResultStatus.NEEDS_LABEL_PHOTO, null, null, null, null, new LabelRequest(request.barcode()), null, null);
    }

    /** The barcode was found: let the user pick the product. Nothing is logged. */
    MealResult chooseProduct(MealRequest request, FoodCandidate product) {
        var per100g = product.per100g();
        var choice = new Choice(product.id(), product.name(), product.brand(), product.servingG(),
                new Nutrients(per100g.kcal(), per100g.protein(), per100g.fat(), per100g.carbs()),
                Source.fromWire(product.source()), Verification.fromWire(product.verification()));
        return new MealResult(SCHEMA_VERSION, request.requestId(), reply(request), request.user().language(),
                ResultStatus.CHOOSE_PRODUCT, null, null, null,
                new ProductChoice(request.barcode(), List.of(choice)), null, null, null);
    }

    /** The client block of the request, with message_id turned into reply_to_message_id. */
    private static ReplyRef reply(MealRequest request) {
        var client = request.client();
        return new ReplyRef(client.provider(), client.chatId(), client.messageId());
    }
}
