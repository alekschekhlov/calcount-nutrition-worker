package org.calcount.worker.claude;

import java.util.List;

/** The structured answer of Claude for one message. Empty items means: no food in the message. */
public record ParsedMeal(List<ParsedItem> items) {}
