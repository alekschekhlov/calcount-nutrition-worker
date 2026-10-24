package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.calcount.messages.Topics;
import org.junit.jupiter.api.Test;

class BarcodeAndPhotoFlowTest extends WorkerTestBase {

    private static final String BARCODE = "8410000000000";

    private String barcodeRequest(UUID id) {
        return Stubs.request(id, "barcode", null, BARCODE, null);
    }

    @Test
    void aBarcodeNeedsNoClaudeAndLogsOneServingMarkedAsAssumed() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE)).willReturn(okJson(Stubs.YOGURT)));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9820}]", 1, 76.3));
        UUID id = UUID.randomUUID();

        var json = process(id, barcodeRequest(id)).json();

        assertThat(json.get("status").asString()).isEqualTo("saved");
        var item = json.get("items").get(0);
        assertThat(item.get("name").asString()).isEqualTo("Yogur natural");
        assertThat(item.get("grams").asDouble()).isEqualTo(125.0);
        assertThat(item.get("assumed_grams").asBoolean()).isTrue();
        assertThat(item.get("kcal").asDouble()).isEqualTo(76.3);          // 61 * 125 / 100 = 76.25
        assertThat(item.get("protein").asDouble()).isEqualTo(4.4);
        assertThat(item.get("source").asString()).isEqualTo("off");
        assertThat(item.get("raw_text").asString()).isEqualTo(BARCODE);
        assertThat(anthropicCalls()).isEmpty();
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/foods/barcode/" + BARCODE))
                .withQueryParam("userId", equalTo("42")).withQueryParam("country", equalTo("ES"))
                .withQueryParam("lang", equalTo("es")));
        wiremock.verify(1, postRequestedFor(urlPathEqualTo("/entries"))
                .withHeader("Idempotency-Key", equalTo(id.toString()))
                .withRequestBody(matchingJsonPath("$.items[0].foodId", equalTo("77")))
                .withRequestBody(matchingJsonPath("$.items[0].grams", equalTo("125")))
                .withRequestBody(matchingJsonPath("$.items[0].source", equalTo("off"))));
        assertThat(aliasCalls()).as("a barcode is already an exact match").isEmpty();
        assertThat(usageCalls()).as("no Claude call, no tokens").isEmpty();
    }

    @Test
    void aProductWithoutAServingSizeIsLoggedAsOneHundredGrams() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE))
                .willReturn(okJson(Stubs.YOGURT.replace("\"servingG\":125", "\"servingG\":null"))));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9821}]", 1, 61));
        UUID id = UUID.randomUUID();

        var item = process(id, barcodeRequest(id)).json().get("items").get(0);

        assertThat(item.get("grams").asDouble()).isEqualTo(100.0);
        assertThat(item.get("assumed_grams").asBoolean()).isTrue();
        assertThat(item.get("kcal").asDouble()).isEqualTo(61.0);
    }

    @Test
    void anUnknownBarcodeIsAnAnswerNotAnError() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE)).willReturn(aResponse().withStatus(404)));
        UUID id = UUID.randomUUID();

        var json = process(id, barcodeRequest(id)).json();

        assertThat(json.get("status").asString()).isEqualTo("failed");
        assertThat(json.get("error").get("code").asString()).isEqualTo("no_food_found");
        assertThat(json.get("error").get("retryable").asBoolean()).isFalse();
        assertThat(probe.none(Topics.MEALS_REQUESTS_DLQ, id, java.time.Duration.ofSeconds(2))).isTrue();
        assertThat(barcodeCalls()).hasSize(1);
    }

    @Test
    void aSourceOutageIsRetriedNotReportedAsUnknown() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE)).willReturn(aResponse().withStatus(503)));
        UUID id = UUID.randomUUID();

        var json = process(id, barcodeRequest(id)).json();

        assertThat(json.get("error").get("code").asString()).isEqualTo("food_service_unavailable");
        assertThat(barcodeCalls()).hasSize(3);
        assertThat(probe.await(Topics.MEALS_REQUESTS_DLQ, id, WAIT).headers())
                .containsEntry("error_code", "food_service_unavailable");
    }

    @Test
    void aPhotoIsDownloadedFromTelegramAndSentToClaudeAsAnImage() {
        wiremock.stubFor(get(urlPathEqualTo("/botTESTTOKEN/getFile")).withQueryParam("file_id", equalTo("AgACphoto"))
                .willReturn(okJson("{\"ok\":true,\"result\":{\"file_id\":\"AgACphoto\",\"file_path\":\"photos/file_1.jpg\"}}")));
        wiremock.stubFor(get(urlPathEqualTo("/file/botTESTTOKEN/photos/file_1.jpg"))
                .willReturn(aResponse().withBody("FAKEJPEG")));
        Stubs.anthropicAlways(wiremock, Stubs.claudeText("""
                {"items":[{"rawText":"plate of pasta","displayName":"Pasta","canonicalName":"pasta","grams":300,
                  "assumedGrams":true,"estimate":{"kcal":160,"protein":5.8,"fat":0.9,"carbs":30}}]}""", 900, 60));
        Stubs.foodEntries(wiremock, Stubs.entriesResponse("[{\"itemIndex\":0,\"entryId\":9822}]", 1, 480));
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.request(id, "photo", "mi comida", null, "AgACphoto")).json();

        assertThat(json.get("status").asString()).as(json.toString()).isEqualTo("saved");
        String call = anthropicCalls().get(0).getBodyAsString();
        assertThat(call).contains("\"type\":\"image\"").contains("image/jpeg")
                .contains("RkFLRUpQRUc=")      // base64 of FAKEJPEG
                .contains("mi comida");
    }

    @Test
    void aPhotoTelegramWillNotGiveIsAnswerNotRetried() {
        wiremock.stubFor(get(urlPathEqualTo("/botTESTTOKEN/getFile")).willReturn(aResponse().withStatus(400)));
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.request(id, "photo", null, null, "gone")).json();

        assertThat(json.get("error").get("code").asString()).isEqualTo("internal");
        assertThat(anthropicCalls()).isEmpty();
        assertThat(wiremock.findAll(getRequestedFor(urlPathEqualTo("/botTESTTOKEN/getFile")))).hasSize(1);
    }
}
