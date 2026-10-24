package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.UUID;

/** Canned messages for the three services WireMock plays. */
public final class Stubs {

    public static final String BANANA = """
            {"id":42,"name":"Banana","brand":null,"per100g":{"kcal":89,"protein":1.1,"fat":0.3,"carbs":22.8},
             "servingG":null,"kind":"product","pieces":null,"verification":"verified","source":"reference",
             "matchType":"fts","score":0.06}""";

    public static final String YOGURT = """
            {"id":77,"name":"Yogur natural","brand":"Hacendado","per100g":{"kcal":61,"protein":3.5,"fat":3.3,"carbs":4.7},
             "servingG":125,"kind":"product","pieces":null,"verification":"verified","source":"off",
             "matchType":"barcode","score":null}""";

    private Stubs() {}

    // --- Kafka request bodies ---

    public static String request(UUID requestId, String kind, String text, String barcode, String photoRef) {
        return """
                {"schema_version":1,"request_id":"%s","received_at":"2026-10-24T09:15:02Z",
                 "user":{"id":42,"timezone":"Europe/Madrid","language":"es","country":"ES"},
                 "client":{"provider":"telegram","chat_id":"123456789","message_id":"4567"},
                 "kind":"%s","text":%s,"barcode":%s,"photo_ref":%s,"override":false,"food_id":null,"grams":null}"""
                .formatted(requestId, kind, quote(text), quote(barcode), quote(photoRef));
    }

    /** The user picked a product and a weight (button or typed reply). */
    public static String logFoodRequest(UUID requestId, Object foodId, Object grams) {
        return """
                {"schema_version":1,"request_id":"%s","received_at":"2026-10-24T09:15:02Z",
                 "user":{"id":42,"timezone":"Europe/Madrid","language":"es","country":"ES"},
                 "client":{"provider":"telegram","chat_id":"123456789","message_id":"4570"},
                 "kind":"log_food","text":null,"barcode":null,"photo_ref":null,"override":false,
                 "food_id":%s,"grams":%s}""".formatted(requestId, foodId, grams);
    }

    public static String textRequest(UUID requestId, String text) {
        return request(requestId, "text", text, null, null);
    }

    private static String quote(String value) {
        return value == null ? "null" : "\"" + value.replace("\"", "\\\"") + "\"";
    }

    // --- Anthropic Messages API ---

    private static String message(String content, String stopReason, int input, int output, int cacheRead, int cacheWrite) {
        return """
                {"id":"msg_test","type":"message","role":"assistant","model":"claude-haiku-5-5","content":[%s],
                 "stop_reason":"%s","stop_sequence":null,
                 "usage":{"input_tokens":%d,"output_tokens":%d,"cache_creation_input_tokens":%d,
                          "cache_read_input_tokens":%d}}"""
                .formatted(content, stopReason, input, output, cacheWrite, cacheRead);
    }

    /** Claude answers with this text (the ParsedMeal JSON). */
    public static String claudeText(String json, int input, int output) {
        return message("{\"type\":\"text\",\"text\":" + jsonString(json) + "}", "end_turn", input, output, 0, 0);
    }

    public static String claudeText(String json, int input, int output, int cacheRead, int cacheWrite) {
        return message("{\"type\":\"text\",\"text\":" + jsonString(json) + "}", "end_turn", input, output,
                cacheRead, cacheWrite);
    }

    /** Claude asks to call a tool. */
    public static String claudeToolUse(String toolId, String tool, String inputJson, int input, int output) {
        return message("{\"type\":\"tool_use\",\"id\":\"" + toolId + "\",\"name\":\"" + tool + "\",\"input\":"
                + inputJson + "}", "tool_use", input, output, 0, 0);
    }

    private static String jsonString(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    public static void anthropicAlways(WireMockServer server, String body) {
        server.stubFor(post(urlPathEqualTo("/v1/messages")).willReturn(okJson(body)));
    }

    /** First call: a tool use. After the tool result is sent back: the final answer. */
    public static void anthropicToolThenAnswer(WireMockServer server, String toolUse, String answer) {
        server.stubFor(post(urlPathEqualTo("/v1/messages")).atPriority(2).willReturn(okJson(toolUse)));
        server.stubFor(post(urlPathEqualTo("/v1/messages")).atPriority(1)
                .withRequestBody(containing("tool_result")).willReturn(okJson(answer)));
    }

    public static void anthropicStatus(WireMockServer server, int status) {
        server.stubFor(post(urlPathEqualTo("/v1/messages")).willReturn(aResponse().withStatus(status)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"x\"}}")));
    }

    // --- food-service ---

    public static void foodSearch(WireMockServer server, String candidatesJson) {
        server.stubFor(get(urlPathEqualTo("/foods/search")).willReturn(okJson("[" + candidatesJson + "]")));
    }

    public static void foodEntries(WireMockServer server, String responseJson) {
        server.stubFor(post(urlPathEqualTo("/entries")).willReturn(okJson(responseJson)));
    }

    public static void foodAliasesAndUsage(WireMockServer server) {
        server.stubFor(post(urlPathEqualTo("/foods/aliases")).willReturn(okJson("{\"alias\":\"banana\",\"foodId\":42,\"hits\":1}")));
        server.stubFor(post(urlPathMatching("/users/\\d+/usage")).willReturn(aResponse().withStatus(204)));
    }

    public static String entriesResponse(String entriesJson, int count, double kcal) {
        return """
                {"entries":%s,"dayTotals":{"date":"2026-10-24","entries":%d,"kcal":%s,"protein":1.7,"fat":0.5,"carbs":34.2}}"""
                .formatted(entriesJson, count, kcal);
    }

    public static final String ONE_BANANA_ANSWER = """
            {"items":[{"rawText":"banana 150 grams","displayName":"Plátano","canonicalName":"banana","grams":150,
              "pieces":null,"assumedGrams":false,"foodId":42,"estimate":null,"unresolvedReason":null}]}""";
}
