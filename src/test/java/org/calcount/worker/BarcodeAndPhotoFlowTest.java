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
    void aBarcodeIsNeverLoggedItOffersTheProductToPick() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE)).willReturn(okJson(Stubs.YOGURT)));
        UUID id = UUID.randomUUID();

        var json = process(id, barcodeRequest(id)).json();

        assertThat(json.get("status").asString()).isEqualTo("choose_product");
        assertThat(json.get("items").isNull()).isTrue();
        assertThat(json.get("day_totals").isNull()).isTrue();
        var choice = json.get("product_choice");
        assertThat(choice.get("barcode").asString()).isEqualTo(BARCODE);
        assertThat(choice.get("suggested_grams").isNull()).isTrue();
        assertThat(choice.get("choices")).hasSize(1);
        var product = choice.get("choices").get(0);
        assertThat(product.get("food_id").asLong()).isEqualTo(77);
        assertThat(product.get("name").asString()).isEqualTo("Yogur natural");
        assertThat(product.get("brand").asString()).isEqualTo("Hacendado");
        assertThat(product.get("serving_g").asDouble()).isEqualTo(125.0);
        assertThat(product.get("per100g").get("kcal").asDouble()).isEqualTo(61.0);
        assertThat(product.get("source").asString()).isEqualTo("off");
        assertThat(product.get("verification").asString()).isEqualTo("verified");
        wiremock.verify(1, getRequestedFor(urlPathEqualTo("/foods/barcode/" + BARCODE))
                .withQueryParam("userId", equalTo("42")).withQueryParam("country", equalTo("ES"))
                .withQueryParam("lang", equalTo("es")));
        // Nothing is written and Claude is not asked.
        assertThat(entriesCalls()).isEmpty();
        assertThat(aliasCalls()).isEmpty();
        assertThat(usageCalls()).isEmpty();
        assertThat(anthropicCalls()).isEmpty();
    }

    @Test
    void aWeightWrittenNextToTheBarcodeIsOnlyASuggestion() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE)).willReturn(okJson(Stubs.YOGURT)));
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.request(id, "barcode", "150 g", BARCODE, null)).json();

        assertThat(json.get("status").asString()).isEqualTo("choose_product");
        assertThat(json.get("product_choice").get("suggested_grams").asDouble()).isEqualTo(150.0);
        assertThat(entriesCalls()).as("a weight in the message does not make the barcode loggable").isEmpty();
        assertThat(anthropicCalls()).isEmpty();
    }

    @Test
    void wordsNextToTheBarcodeThatAreNotAWeightAreIgnored() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE)).willReturn(okJson(Stubs.YOGURT)));
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.request(id, "barcode", "y dos huevos", BARCODE, null)).json();

        assertThat(json.get("status").asString()).isEqualTo("choose_product");
        assertThat(json.get("product_choice").get("suggested_grams").isNull()).isTrue();
        assertThat(entriesCalls()).isEmpty();
    }

    @Test
    void aProductWithoutAServingSizeHasNoServing() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/" + BARCODE))
                .willReturn(okJson(Stubs.YOGURT.replace("\"servingG\":125", "\"servingG\":null"))));
        UUID id = UUID.randomUUID();

        var product = process(id, barcodeRequest(id)).json().get("product_choice").get("choices").get(0);

        assertThat(product.get("serving_g").isNull()).isTrue();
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
