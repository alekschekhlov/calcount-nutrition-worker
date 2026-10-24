package org.calcount.worker.food;

import java.time.LocalDate;

public record UsageRequest(
        LocalDate date, String model, long inputTokens, long outputTokens, long cacheReadTokens,
        long cacheWriteTokens) {}
