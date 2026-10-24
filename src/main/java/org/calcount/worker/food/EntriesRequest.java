package org.calcount.worker.food;

import java.util.List;
import java.util.UUID;

public record EntriesRequest(UUID requestId, long userId, List<EntryItemRequest> items) {}
