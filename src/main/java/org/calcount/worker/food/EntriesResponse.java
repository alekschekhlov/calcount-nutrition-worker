package org.calcount.worker.food;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Answer of {@code POST /entries}; a replay of the same Idempotency-Key returns the same ids.
 *
 * @param entries the created entry id for each item index
 * @param dayTotals the user's totals for the day after this write
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EntriesResponse(List<EntryRef> entries, DayTotals dayTotals) {

    /** Maps an item index of the request to its entry. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EntryRef(int itemIndex, long entryId) {}

    /** Sums for one day; kcal and macros in kcal and grams. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DayTotals(LocalDate date, int entries, BigDecimal kcal, BigDecimal protein, BigDecimal fat,
            BigDecimal carbs) {}
}
