package org.calcount.worker;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** One WireMock server stands in for the Anthropic API, food-service and Telegram: no real network. */
@TestConfiguration(proxyBeanMethods = false)
public class WireMockConfig {

    @Bean(destroyMethod = "stop")
    WireMockServer wireMockServer() {
        WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        return server;
    }

    @Bean
    DynamicPropertyRegistrar externalServices(WireMockServer server) {
        return registry -> {
            registry.add("spring.ai.anthropic.base-url", server::baseUrl);
            registry.add("worker.food-service.base-url", server::baseUrl);
            registry.add("worker.telegram.base-url", server::baseUrl);
        };
    }
}
