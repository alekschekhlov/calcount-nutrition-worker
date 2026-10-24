package org.calcount.worker.client;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("worker.telegram")
public record TelegramProperties(
        @DefaultValue("https://api.telegram.org") String baseUrl,
        @DefaultValue("") String botToken) {}
