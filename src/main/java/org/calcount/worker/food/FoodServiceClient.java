package org.calcount.worker.food;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * The only way the worker reaches the database. Every POST carries an Idempotency-Key. Failures are
 * sorted into "try again" ({@link FoodServiceUnavailableException}) and "will never work"
 * ({@link FoodServiceRejectedException}). Timeouts: 2 s to connect, 10 s per response. Every method
 * throws those two exceptions; they are not repeated below.
 */
@Component
public class FoodServiceClient {

    private static final String KEY = "Idempotency-Key";

    private final RestClient client;

    FoodServiceClient(FoodServiceProperties properties) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
    }

    /**
     * {@code GET /foods/search}: foods visible to the user matched by name.
     *
     * @param lang user language, picks the full-text configuration
     * @param country user's country, or null to skip local ranking
     * @param limit maximum candidates
     */
    public List<FoodCandidate> search(String query, long userId, String lang, String country, int limit) {
        return call(() -> client.get().uri(uri -> {
            uri.path("/foods/search").queryParam("q", "{q}").queryParam("userId", userId)
                    .queryParam("lang", lang).queryParam("limit", limit);
            if (country != null) {
                uri.queryParam("country", country);
            }
            return uri.build(java.util.Map.of("q", query));
        }).retrieve().body(new ParameterizedTypeReference<List<FoodCandidate>>() {}));
    }

    /**
     * {@code GET /foods/reference-search}: USDA generic foods, saved in food-service.
     *
     * @param query English name
     * @param localName the user-language name to store as an alias, or null/blank
     * @param country user's country, or null
     */
    public List<FoodCandidate> referenceSearch(String query, String localName, String lang, String country) {
        return call(() -> client.get().uri(uri -> {
            uri.path("/foods/reference-search").queryParam("q", "{q}").queryParam("lang", lang);
            if (country != null) {
                uri.queryParam("country", country);
            }
            if (localName != null && !localName.isBlank()) {
                uri.queryParam("localName", "{localName}");
            }
            return uri.build(localName == null ? java.util.Map.of("q", query)
                    : java.util.Map.of("q", query, "localName", localName));
        }).retrieve().body(new ParameterizedTypeReference<List<FoodCandidate>>() {}));
    }

    /** Empty when no source knows the barcode (404). A source outage is an exception (503). */
    public Optional<FoodCandidate> barcode(String code, long userId, String country, String lang) {
        try {
            return Optional.ofNullable(call(() -> client.get().uri(uri -> {
                uri.path("/foods/barcode/{code}").queryParam("userId", userId).queryParam("lang", lang);
                if (country != null) {
                    uri.queryParam("country", country);
                }
                return uri.build(code);
            }).retrieve().body(FoodCandidate.class)));
        } catch (FoodServiceRejectedException e) {
            if (e.getCause() instanceof HttpClientErrorException.NotFound) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** Empty when the food does not exist or is not visible to the user (404). */
    public Optional<FoodCandidate> byId(long foodId, long userId, String lang) {
        try {
            return Optional.ofNullable(call(() -> client.get()
                    .uri("/foods/{id}?userId={userId}&lang={lang}", foodId, userId, lang)
                    .retrieve().body(FoodCandidate.class)));
        } catch (FoodServiceRejectedException e) {
            if (e.getCause() instanceof HttpClientErrorException.NotFound) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** {@code GET /users/{id}/recent-foods}: the user's last foods, newest first, at most {@code limit}. */
    public List<FoodCandidate> recentFoods(long userId, int limit) {
        return call(() -> client.get().uri("/users/{id}/recent-foods?limit={limit}", userId, limit)
                .retrieve().body(new ParameterizedTypeReference<List<FoodCandidate>>() {}));
    }

    /**
     * {@code POST /entries}.
     *
     * @param idempotencyKey the request_id; a repeat returns the stored response
     */
    public EntriesResponse postEntries(String idempotencyKey, EntriesRequest request) {
        return call(() -> client.post().uri("/entries").header(KEY, idempotencyKey).body(request)
                .retrieve().body(EntriesResponse.class));
    }

    /**
     * {@code POST /foods/aliases}.
     *
     * @param idempotencyKey {@code request_id:item_index}
     */
    public void postAlias(String idempotencyKey, AliasRequest request) {
        call(() -> client.post().uri("/foods/aliases").header(KEY, idempotencyKey).body(request)
                .retrieve().toBodilessEntity());
    }

    /**
     * {@code POST /users/{id}/usage}.
     *
     * @param llmCallId fresh per Claude call; used as the Idempotency-Key so an HTTP retry counts once
     */
    public void postUsage(long userId, String llmCallId, UsageRequest request) {
        call(() -> client.post().uri("/users/{id}/usage", userId).header(KEY, llmCallId).body(request)
                .retrieve().toBodilessEntity());
    }

    /**
     * Runs one HTTP call and sorts failures: network errors, 5xx, 408, 409 (same key still running) and 429
     * are retryable; every other 4xx is final. The original exception stays as the cause, which
     * barcode() and byId() use to tell a 404 from other rejections.
     */
    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResourceAccessException | HttpServerErrorException e) {
            throw new FoodServiceUnavailableException("food-service did not answer: " + e.getMessage(), e);
        } catch (HttpClientErrorException e) {
            HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
            if (status == HttpStatus.CONFLICT || status == HttpStatus.TOO_MANY_REQUESTS
                    || status == HttpStatus.REQUEST_TIMEOUT) {
                throw new FoodServiceUnavailableException("food-service asked to retry: " + e.getStatusCode(), e);
            }
            throw new FoodServiceRejectedException("food-service rejected the request: " + e.getStatusCode(), e);
        }
    }
}
