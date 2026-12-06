package com.utn.socialnotifications.notifications.terms;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.restclient.RestTemplateBuilder;

/**
 * Unit tests for {@link TermsNotificationConfig}.
 */
@DisplayName("#223 - terms active user directory wiring")
@SuppressWarnings("PMD.AtLeastOneConstructor")
class TermsNotificationConfigTest {

    private static final String URL = "http://gateway:9000/api/users/active-ids";

    private final TermsNotificationConfig config = new TermsNotificationConfig();

    @Test
    @DisplayName("wires the tpi-users adapter by default, so the fan-out is no longer skipped")
    void wiresTheAdapter() {
        ActiveUserDirectory directory = config.activeUserDirectory(true, URL, "users-service", 1000L, 3,
                new RestTemplateBuilder(), mock(ServiceTokenProvider.class));

        assertInstanceOf(HttpActiveUserDirectory.class, directory);
        assertTrue(directory.isConfigured());
    }

    @Test
    @DisplayName("falls back to the placeholder when the adapter is disabled")
    void disabledFallsBackToThePlaceholder() {
        ActiveUserDirectory directory = config.activeUserDirectory(false, URL, "users-service", 1000L, 3,
                new RestTemplateBuilder(), mock(ServiceTokenProvider.class));

        assertInstanceOf(UnconfiguredActiveUserDirectory.class, directory);
        assertFalse(directory.isConfigured());
    }
}
