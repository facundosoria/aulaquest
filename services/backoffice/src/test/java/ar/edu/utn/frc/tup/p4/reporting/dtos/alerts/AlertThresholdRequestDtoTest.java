package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Wire binding of the threshold request (H-10): the update must tell an absent
 * duration_minutes, which keeps the stored duration, from an explicit null, which clears it.
 */
@Tag("unit")
@DisplayName("AlertThresholdRequestDto duration_minutes presence on the wire")
class AlertThresholdRequestDtoTest {

    private static final String BODY_PREFIX = "{\"indicator\": \"FAILURE_RATE\", \"max_value\": 9";

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("read: an absent duration_minutes is not present, and an absent enabled stays null")
    void read_absentDuration_isNotPresent() {
        // GIVEN
        final String body = BODY_PREFIX + "}";

        // WHEN
        final AlertThresholdRequestDto request = mapper.readValue(body, AlertThresholdRequestDto.class);

        // THEN
        assertFalse(request.isDurationMinutesPresent());
        assertNull(request.getDurationMinutes());
        assertNull(request.getEnabled());
    }

    @Test
    @DisplayName("read: an explicit null duration_minutes is present with a null value")
    void read_explicitNullDuration_isPresent() {
        // GIVEN
        final String body = BODY_PREFIX + ", \"duration_minutes\": null}";

        // WHEN
        final AlertThresholdRequestDto request = mapper.readValue(body, AlertThresholdRequestDto.class);

        // THEN
        assertTrue(request.isDurationMinutesPresent());
        assertNull(request.getDurationMinutes());
    }

    @Test
    @DisplayName("read: an explicit false enabled is deserialized as false")
    void read_explicitFalseEnabled_isFalse() {
        // GIVEN
        final String body = BODY_PREFIX + ", \"enabled\": false}";

        // WHEN
        final AlertThresholdRequestDto request = mapper.readValue(body, AlertThresholdRequestDto.class);

        // THEN
        assertFalse(request.getEnabled());
    }

    @Test
    @DisplayName("read: a duration value is present")
    void read_durationValue_isPresent() {
        // GIVEN
        final String body = BODY_PREFIX + ", \"duration_minutes\": 45}";

        // WHEN
        final AlertThresholdRequestDto request = mapper.readValue(body, AlertThresholdRequestDto.class);

        // THEN
        assertTrue(request.isDurationMinutesPresent());
        assertEquals(45, request.getDurationMinutes());
    }

    @ParameterizedTest(name = "body flag {0}")
    @DisplayName("read: a presence flag in the body does not mark an absent duration as present")
    @ValueSource(strings = {"durationMinutesPresent", "duration_minutes_present"})
    void read_presenceFlagWithoutDuration_isNotPresent(final String flagName) {
        // GIVEN: without @JsonIgnore this body would clear the stored duration
        final String body = BODY_PREFIX + ", \"" + flagName + "\": true}";

        // WHEN
        final AlertThresholdRequestDto request = mapper.readValue(body, AlertThresholdRequestDto.class);

        // THEN
        assertFalse(request.isDurationMinutesPresent());
        assertNull(request.getDurationMinutes());
    }

    @Test
    @DisplayName("builder: a duration value counts as present and no value does not")
    void builder_durationValue_countsAsPresent() {
        // GIVEN / WHEN
        final AlertThresholdRequestDto withDuration = AlertThresholdRequestDto.builder().durationMinutes(30).build();
        final AlertThresholdRequestDto withoutDuration = AlertThresholdRequestDto.builder().build();

        // THEN
        assertTrue(withDuration.isDurationMinutesPresent());
        assertFalse(withoutDuration.isDurationMinutesPresent());
        assertTrue(withoutDuration.getEnabled());
    }
}
