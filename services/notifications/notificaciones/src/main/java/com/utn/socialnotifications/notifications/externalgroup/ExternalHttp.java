package com.utn.socialnotifications.notifications.externalgroup;

import com.fasterxml.jackson.core.io.JsonStringEncoder;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for Telegram and Discord. Connect waits 3 seconds, read waits 5.
 */
public final class ExternalHttp {

    /** How long a connection attempt may take. */
    public static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);

    /** How long a response may take to arrive. */
    public static final Duration READ_TIMEOUT = Duration.ofSeconds(5);

    private ExternalHttp() {
        // Utility class.
    }

    /**
     * Builds a client that does not follow redirects.
     *
     * @param baseUrl optional base URL. Blank leaves the request URL absolute.
     * @return the client.
     */
    @SuppressWarnings("PMD.CloseResource") // The HttpClient lives as long as the RestClient built on it.
    public static RestClient client(final String baseUrl) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build());
        factory.setReadTimeout(READ_TIMEOUT);
        RestClient.Builder builder = RestClient.builder().requestFactory(factory);
        if (baseUrl != null && !baseUrl.isBlank()) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    /**
     * Quotes free text as a JSON string, control characters included.
     * A raw tab makes Telegram and Discord reject the post with 400.
     *
     * @param value text to quote.
     * @return the quoted JSON string.
     */
    public static String jsonString(final String value) {
        return "\"" + new String(JsonStringEncoder.getInstance().quoteAsString(value)) + "\"";
    }
}
