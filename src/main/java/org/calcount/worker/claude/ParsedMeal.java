package org.calcount.worker.claude;

import java.util.List;

/**
 * The structured answer of Claude for one message. Empty items means: no food in the message.
 *
 * @param items one entry per food in the message, in message order (the list index is the item index)
 */
public record ParsedMeal(List<ParsedItem> items) {}
