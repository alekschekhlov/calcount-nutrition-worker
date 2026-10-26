package org.calcount.worker.food;

/**
 * Body of {@code POST /foods/aliases}: a user-specific name that resolves straight to a food next time.
 * Idempotency-Key is {@code request_id:item_index}.
 *
 * @param alias the normalised name Claude gave ({@code canonicalName})
 * @param foodId the food the alias points to
 * @param userId internal user id the alias belongs to
 */
public record AliasRequest(String alias, long foodId, long userId) {}
