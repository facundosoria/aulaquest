package com.utn.socialnotifications.notifications.terms;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the terms notices. The active user directory is the tpi-users adapter
 * ({@code GET /api/users/active-ids}); setting {@code app.notifications.terms.active-users.enabled=false}
 * swaps it for the placeholder, which skips the fan-out.
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public class TermsNotificationConfig {

    /**
     * Active user directory backed by tpi-users.
     *
     * @param enabled whether the adapter is on.
     * @param endpoint full URL of {@code /api/users/active-ids}.
     * @param audience token audience.
     * @param timeoutMs connect and read timeout.
     * @param maxRetries attempts per page.
     * @param restTemplateBuilder HTTP client builder.
     * @param tokenProvider service token source.
     * @return the adapter, or the placeholder when it is disabled.
     */
    @Bean
    @ConditionalOnMissingBean(ActiveUserDirectory.class)
    public ActiveUserDirectory activeUserDirectory(
            @Value("${app.notifications.terms.active-users.enabled:true}") final boolean enabled,
            @Value("${app.notifications.terms.active-users.endpoint:${app.chat.directory.endpoint}/active-ids}")
            final String endpoint,
            @Value("${app.notifications.terms.active-users.audience:users-service}") final String audience,
            @Value("${app.notifications.terms.active-users.timeout-ms:3000}") final long timeoutMs,
            @Value("${app.notifications.terms.active-users.max-retries:1}") final int maxRetries,
            final RestTemplateBuilder restTemplateBuilder,
            final ServiceTokenProvider tokenProvider) {
        if (!enabled) {
            return new UnconfiguredActiveUserDirectory();
        }
        return new HttpActiveUserDirectory(endpoint, audience, timeoutMs, maxRetries, restTemplateBuilder,
                tokenProvider);
    }
}
