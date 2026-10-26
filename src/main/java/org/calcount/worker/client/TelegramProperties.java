package org.calcount.worker.client;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Properties under {@code worker.telegram}.
 *
 * @param baseUrl Bot API root (env TELEGRAM_BASE_URL); only tests and proxies change the default
 *        https://api.telegram.org
 * @param botToken bot token (secret, env TELEGRAM_BOT_TOKEN); default empty, which makes every photo
 *        request fail with a non-retryable PhotoRejectedException
 */
@ConfigurationProperties("worker.telegram")
public record TelegramProperties(
        @DefaultValue("https://api.telegram.org") String baseUrl,
        @DefaultValue("") String botToken) {}
