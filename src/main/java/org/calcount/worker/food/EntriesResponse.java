package org.calcount.worker.food;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record EntriesResponse(List<EntryRef> entries, DayTotals dayTotals) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EntryRef(int itemIndex, long entryId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record DayTotals(LocalDate date, int entries, BigDecimal kcal, BigDecimal protein, BigDecimal fat,
            BigDecimal carbs) {}
}
