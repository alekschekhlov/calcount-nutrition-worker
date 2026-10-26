package org.calcount.worker.food;

import java.time.LocalDate;

/**
 * Body of {@code POST /users/{id}/usage}: tokens of one Claude call (summed over its tool rounds).
 * Idempotency-Key is a fresh llmCallId per call, not the request_id, so a redelivery that calls Claude
 * again is counted again.
 *
 * @param date the user's local date (their timezone), the day the tokens are booked on
 * @param model model name that answered
 * @param inputTokens prompt tokens
 * @param outputTokens completion tokens
 * @param cacheReadTokens prompt tokens served from the cache
 * @param cacheWriteTokens prompt tokens written to the cache
 */
public record UsageRequest(
        LocalDate date, String model, long inputTokens, long outputTokens, long cacheReadTokens,
        long cacheWriteTokens) {}
