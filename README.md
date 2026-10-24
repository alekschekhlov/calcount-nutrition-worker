# calcount-nutrition-worker

Turns "banana 150 grams and a coffee" into diary entries. Reads `meals.requests.v1`, asks Claude (Spring AI
2.0, Anthropic) to parse the message with four read-only food tools, validates the answer, computes the
nutrients in code, writes through food-service and publishes `meals.results.v1`. Spec: `../spec.md`
(nutrition-worker and related sections); messages: `../messages.md`, library `../messages-schema`.

## What it does

| Request `kind` | Flow |
| --- | --- |
| `text` | Claude (tools `searchFood`, `searchReference`, `lookupBarcode`, `recentFoods`) → validate → entries. The food is named in words, so it is logged at once |
| `photo` | The photo is downloaded through Telegram `getFile` and attached to the Claude call; logged at once |
| `barcode` | Decided by `text` (the rest of the message). **Empty**: no Claude, nothing is logged: `choose_product` with the product(s) found (unknown barcode → `needs_label_photo`, or `failed` while that flow is off). **A plain weight** (`150 g`): no Claude, the product is logged with that weight, `assumed_grams: false`. **Any other quantity** (`one cup`, `150 g and 2 eggs`): Claude with `lookupBarcode` converts it and the meal is logged; if no stated quantity is resolved for the barcode product, nothing is logged and the answer is `choose_product` |
| `log_food` | No Claude: the user picked a product and a weight. `GET /foods/{id}`, nutrients computed in code, `POST /entries`, `saved` with `assumed_grams: false` |
| `recipe`, `label_photo` | Not supported yet: answered with `failed` / `internal` |

A barcode on its own is never logged: it says what the product is, not how much was eaten, and a misread
digit or a wrong match would silently enter the diary. The gateway shows the product(s) as buttons, then asks for
the weight (serving, 100 g, or a typed one); that choice comes back as `log_food`. A barcode with a quantity is
logged at once, because the user said how much. A package photo whose barcode the scanner cannot read is a food
photo (estimated by Claude, logged at once). See "Barcode flow" in `../spec.md`.

Claude never writes: there is no save tool. Weights and nutrients are computed here (`per100 x grams / 100`,
rounded to 0.1), and every write to food-service carries an `Idempotency-Key` (`request_id`, `request_id:item`,
or a fresh `llmCallId` per Claude call for token usage).

## Validation

A foodId must come from a tool of this request; the weight is 0 to 5000 g; pieces need a serving size; an
estimate must have protein+fat+carbs <= 100, kcal <= 900 and kcal within 20 % of 4P+9F+4C. A rejected answer
gets one corrective call with the reasons. After that, an item with only an implausible estimate becomes
`not_found / estimate_rejected` and the rest is saved; any other problem is `failed / validation_failed`.

Claude is instructed with the generated JSON schema and validated (and re-asked on a real violation, up to
3 more calls) against a copy that lets optional fields be `null` (`NullableSchema`). Without that, every
honest `null` fails validation and costs four calls.

## Errors and retries

| Situation | Result |
| --- | --- |
| Claude 408/409/429/5xx/timeout, food-service 5xx/409/429/timeout, Telegram 5xx | Kafka retries with exponential backoff (1 s, x2, up to 60 s, 4 retries), then DLQ + `failed` result |
| Claude 4xx (bad key), food-service 4xx, unusable photo, unparseable message | No retry: DLQ at once (+ `failed` result when the request can be read) |
| Tool cannot reach food-service | `spring.ai.tools.throw-exception-on-error=true`: the message fails and is retried; the model is never told, so it cannot invent an estimate |

The DLQ `meals.requests.dlq.v1` (one partition) holds the original record byte for byte; our headers are
`error_code` and `error_retryable` next to Spring Kafka's `kafka_dlt-*`. Replay = copy the value back to
`meals.requests.v1`; every write is idempotent.

## Configuration

| Variable | Source | Meaning |
| --- | --- | --- |
| `SPRING_KAFKA_BOOTSTRAP_SERVERS` | ConfigMap | Kafka |
| `FOOD_SERVICE_URL` | ConfigMap | food-service base URL |
| `ANTHROPIC_API_KEY` | Secret | Claude API key |
| `TELEGRAM_BOT_TOKEN` | Secret | `getFile` for photos |
| `worker.label-photo-enabled` | ConfigMap | Ask for a nutrition-table photo when a barcode is found nowhere (off until the label flow exists) |
| `worker.retry.*` | ConfigMap | Backoff of the Kafka error handler |

Model, token limits, tool-call limits and prompt caching are `spring.ai.*` properties in `application.yml`.
`terminationGracePeriodSeconds` should be 60 s: on shutdown the listener waits up to 45 s for the current record.

## Build

`./gradlew build` needs Java 25 and Docker (a real Kafka via Testcontainers; WireMock plays Anthropic,
food-service and Telegram: no real network). While `messages-schema` is unpublished the build uses the
sibling folder; CI resolves it from GitHub Packages.

Image: `docker build --build-context messages-schema=../messages-schema -t calcount-nutrition-worker:dev .`
