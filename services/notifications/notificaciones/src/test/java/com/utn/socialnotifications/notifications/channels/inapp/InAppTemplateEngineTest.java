package com.utn.socialnotifications.notifications.channels.inapp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class InAppTemplateEngineTest {

    private InAppTemplateEngine engine;

    @BeforeEach
    void setUp() {
        engine = new InAppTemplateEngine();
    }

    @Test
    void pendingTourTemplateHasMessageAndTargetUrl() {
        InAppTemplate result = engine.resolve("PENDING_TOUR", Map.of());

        assertNotNull(result.message());
        assertNotNull(result.targetUrl());
        assertTrue(result.message().contains("recorrido guiado"));
    }

    @Test
    void incompleteProfileTemplateHasMessageAndTargetUrl() {
        InAppTemplate result = engine.resolve("INCOMPLETE_PROFILE", Map.of());

        assertNotNull(result.message());
        assertNotNull(result.targetUrl());
        assertEquals("/perfil", result.targetUrl());
        assertTrue(result.message().contains("perfil"));
    }

    @Test
    void passwordChangedTemplateHasNoTargetUrl() {
        Map<String, String> vars = Map.of(
                InAppTemplateEngine.VAR_DATE, "22/09/2026",
                InAppTemplateEngine.VAR_TIME, "01:30"
        );

        InAppTemplate result = engine.resolve("PASSWORD_CHANGED", vars);

        assertNull(result.targetUrl(), "PASSWORD_CHANGED must never include a target URL");
        assertNotNull(result.message());
    }

    @Test
    void passwordChangedTemplateIncludesDateAndTime() {
        Map<String, String> vars = Map.of(
                InAppTemplateEngine.VAR_DATE, "22/09/2026",
                InAppTemplateEngine.VAR_TIME, "01:30"
        );

        InAppTemplate result = engine.resolve("PASSWORD_CHANGED", vars);

        assertTrue(result.message().contains("22/09/2026"),
                "Message should contain the event date");
        assertTrue(result.message().contains("01:30"),
                "Message should contain the event time");
    }

    @Test
    void passwordChangedTemplateDoesNotContainPassword() {
        Map<String, String> vars = Map.of(
                InAppTemplateEngine.VAR_DATE, "22/09/2026",
                InAppTemplateEngine.VAR_TIME, "01:30",
                "password", "super-secret-123"
        );

        InAppTemplate result = engine.resolve("PASSWORD_CHANGED", vars);

        assertTrue(!result.message().contains("super-secret-123"),
                "Message must never expose credentials");
    }

    @Test
    void unknownEventTypeThrowsUnknownEventTypeException() {
        assertThrows(UnknownEventTypeException.class,
                () -> engine.resolve("INVALID_EVENT", Map.of()));
    }
}
