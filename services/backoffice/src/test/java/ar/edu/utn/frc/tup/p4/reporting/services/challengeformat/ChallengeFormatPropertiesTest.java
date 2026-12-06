package ar.edu.utn.frc.tup.p4.reporting.services.challengeformat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
class ChallengeFormatPropertiesTest {

    private static final Instant CUTOVER = Instant.parse("2026-10-12T03:00:00Z");

    private final ChallengeFormatProperties properties = new ChallengeFormatProperties();

    @Test
    @DisplayName("Without a cutover nothing is legacy: only the v8 names are read")
    void isLegacy_noCutoverConfigured_returnsFalse() {
        // THEN
        assertNull(properties.getV8Cutover());
        assertFalse(properties.isLegacy(Instant.parse("2020-01-01T00:00:00Z")));
    }

    @Test
    @DisplayName("An event dated before the cutover is legacy")
    void isLegacy_beforeCutover_returnsTrue() {
        // GIVEN
        properties.setV8Cutover(CUTOVER);

        // THEN
        assertTrue(properties.isLegacy(CUTOVER.minusSeconds(1)));
    }

    @Test
    @DisplayName("An event dated exactly at the cutover is already v8")
    void isLegacy_atCutover_returnsFalse() {
        // GIVEN
        properties.setV8Cutover(CUTOVER);

        // THEN
        assertFalse(properties.isLegacy(CUTOVER));
    }

    @Test
    @DisplayName("An event dated after the cutover is v8")
    void isLegacy_afterCutover_returnsFalse() {
        // GIVEN
        properties.setV8Cutover(CUTOVER);

        // THEN
        assertFalse(properties.isLegacy(CUTOVER.plusSeconds(1)));
    }

    @Test
    @DisplayName("An event without a date is never legacy")
    void isLegacy_nullInstant_returnsFalse() {
        // GIVEN
        properties.setV8Cutover(CUTOVER);

        // THEN
        assertFalse(properties.isLegacy(null));
    }

    @Test
    @DisplayName("The ingestion.challenge.v8-cutover property binds an ISO-8601 instant")
    void bind_isoInstant_setsTheCutover() {
        // GIVEN
        Binder binder = new Binder(new MapConfigurationPropertySource(
                Map.of("ingestion.challenge.v8-cutover", "2026-10-12T03:00:00Z")));

        // WHEN
        ChallengeFormatProperties bound = binder.bind("ingestion.challenge", ChallengeFormatProperties.class)
                .get();

        // THEN
        assertEquals(CUTOVER, bound.getV8Cutover());
    }

    @Test
    @DisplayName("Without the property the binder leaves no cutover")
    void bind_noProperty_leavesNoCutover() {
        // GIVEN
        Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("unrelated.key", "x")));

        // WHEN
        ChallengeFormatProperties bound = binder.bindOrCreate("ingestion.challenge", ChallengeFormatProperties.class);

        // THEN
        assertNull(bound.getV8Cutover());
    }
}
