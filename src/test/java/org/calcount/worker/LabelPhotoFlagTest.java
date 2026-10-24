package org.calcount.worker;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "worker.label-photo-enabled=true")
class LabelPhotoFlagTest extends WorkerTestBase {

    @Test
    void anUnknownBarcodeAsksForAPhotoOfTheNutritionTable() {
        wiremock.stubFor(get(urlPathEqualTo("/foods/barcode/8410000000000")).willReturn(aResponse().withStatus(404)));
        UUID id = UUID.randomUUID();

        var json = process(id, Stubs.request(id, "barcode", null, "8410000000000", null)).json();

        assertThat(json.get("status").asString()).isEqualTo("needs_label_photo");
        assertThat(json.get("label_request").get("barcode").asString()).isEqualTo("8410000000000");
        assertThat(json.get("error").isNull()).isTrue();
        assertThat(json.get("items").isNull()).isTrue();
    }
}
