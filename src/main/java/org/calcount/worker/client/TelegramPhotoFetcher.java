package org.calcount.worker.client;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.calcount.worker.claude.ClaudeMealParser.Photo;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** Bot API getFile, then the file itself. The bot token only lives in this class and the URL. */
@Component
class TelegramPhotoFetcher implements PhotoFetcher {

    /** Anthropic accepts images up to 5 MB. */
    static final int MAX_BYTES = 5 * 1024 * 1024;

    private final RestClient client;
    private final String token;

    TelegramPhotoFetcher(TelegramProperties properties) {
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
        this.token = properties.botToken();
    }

    /**
     * Two calls: {@code getFile} gives a file_path, then the file is downloaded. Telegram 5xx, timeouts
     * and 429 are retryable; other errors, an unknown provider, a blank token and a missing, empty or
     * oversize file are not. The type comes from the extension and defaults to JPEG.
     */
    @Override
    public Photo fetch(String provider, String photoRef) {
        if (!"telegram".equals(provider)) {
            throw new PhotoRejectedException("Unknown client provider '" + provider + "'", null);
        }
        if (token.isBlank()) {
            throw new PhotoRejectedException("TELEGRAM_BOT_TOKEN is not set", null);
        }
        try {
            Map<?, ?> file = client.get().uri(uri -> uri.pathSegment("bot" + token, "getFile")
                    .queryParam("file_id", "{id}").build(Map.of("id", photoRef))).retrieve().body(Map.class);
            Object result = file == null ? null : file.get("result");
            Object path = result instanceof Map<?, ?> map ? map.get("file_path") : null;
            if (path == null) {
                throw new PhotoRejectedException("Telegram returned no file_path", null);
            }
            // file_path is "photos/file_1.jpg": build it from segments so the slash is kept, not encoded.
            byte[] bytes = client.get().uri(uri -> {
                uri.pathSegment("file", "bot" + token);
                for (String segment : path.toString().split("/")) {
                    uri.pathSegment(segment);
                }
                return uri.build();
            }).retrieve().body(byte[].class);
            if (bytes == null || bytes.length == 0) {
                throw new PhotoRejectedException("Telegram returned an empty file", null);
            }
            if (bytes.length > MAX_BYTES) {
                throw new PhotoRejectedException("The photo is larger than 5 MB", null);
            }
            return new Photo(bytes, mimeType(path.toString()));
        } catch (ResourceAccessException | HttpServerErrorException e) {
            throw new PhotoUnavailableException("Telegram did not answer: " + why(e), e);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 429) {
                throw new PhotoUnavailableException("Telegram asked to slow down", e);
            }
            throw new PhotoRejectedException("Telegram refused the file request: " + e.getStatusCode(), e);
        }
    }

    /** What went wrong, for logs: the status or the root cause, with the bot token (part of every URL) hidden. */
    private String why(Exception e) {
        if (e instanceof HttpServerErrorException server) {
            return server.getStatusCode().toString();
        }
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return (root.getClass().getSimpleName() + ": " + root.getMessage()).replace(token, "***");
    }

    /** Guesses the image type from the file extension; JPEG when unknown. */
    private static MimeType mimeType(String path) {
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".png")) {
            return MimeTypeUtils.IMAGE_PNG;
        }
        if (lower.endsWith(".gif")) {
            return MimeTypeUtils.IMAGE_GIF;
        }
        if (lower.endsWith(".webp")) {
            return MimeType.valueOf("image/webp");
        }
        return MimeTypeUtils.IMAGE_JPEG;
    }
}
