package org.calcount.worker.food;

import java.util.List;
import java.util.UUID;

/**
 * Body of {@code POST /entries}: all items of one message. food-service dedupes on
 * (request_id, item_index); the Idempotency-Key header is the same request_id.
 *
 * @param requestId id of the Kafka request
 * @param userId internal user id
 * @param items the resolved items; unresolved ones are not sent
 */
public record EntriesRequest(UUID requestId, long userId, List<EntryItemRequest> items) {}
