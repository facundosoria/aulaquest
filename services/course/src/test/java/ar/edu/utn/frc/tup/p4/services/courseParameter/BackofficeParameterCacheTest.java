package ar.edu.utn.frc.tup.p4.services.courseParameter;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterClient;
import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterException;
import ar.edu.utn.frc.tup.p4.dtos.external.BackofficeParameterResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies organization-key isolation and event invalidation in the parameter cache. */
class BackofficeParameterCacheTest {

    private static final UUID ORGANIZATION_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID ORGANIZATION_B = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
    private static final UUID ORGANIZATION_C = UUID.fromString("00000000-0000-4000-8000-0000000000c3");

    @Test
    void cachesEffectiveValuesByOrganizationAndKey() {
        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        when(client.fetchCourseDefaults(ORGANIZATION_A)).thenReturn(List.of(parameter("PAR-12", 3, 1)));
        when(client.fetchCourseDefaults(ORGANIZATION_B)).thenReturn(List.of(parameter("PAR-12", 8, 1)));
        BackofficeParameterCache cache = new BackofficeParameterCache(client);

        assertEquals(3, cache.get(ORGANIZATION_A, "PAR-12").orElseThrow().getValue());
        assertEquals(8, cache.get(ORGANIZATION_B, "PAR-12").orElseThrow().getValue());
        assertEquals(3, cache.get(ORGANIZATION_A, "PAR-12").orElseThrow().getValue());

        verify(client).fetchCourseDefaults(ORGANIZATION_A);
        verify(client).fetchCourseDefaults(ORGANIZATION_B);
    }

    @Test
    void organizationEventUpdatesOnlyAnExistingOrganizationKeyAndRedeliveryIsIdempotent() {
        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        when(client.fetchCourseDefaults(ORGANIZATION_A)).thenReturn(List.of(parameter("PAR-12", 3, 1)));
        when(client.fetchCourseDefaults(ORGANIZATION_B)).thenReturn(List.of(parameter("PAR-12", 8, 1)));
        BackofficeParameterCache cache = new BackofficeParameterCache(client);
        cache.getAll(ORGANIZATION_A);
        cache.getAll(ORGANIZATION_B);

        cache.applyGlobalConfigurationChanged(ORGANIZATION_A, "PAR-12", "COURSE", 4, 2);
        cache.applyGlobalConfigurationChanged(ORGANIZATION_A, "PAR-12", "COURSE", 9, 2);
        cache.applyGlobalConfigurationChanged(ORGANIZATION_A, "PAR-99", "COURSE", 5, 2);

        assertEquals(4, cache.get(ORGANIZATION_A, "PAR-12").orElseThrow().getValue());
        assertEquals(8, cache.get(ORGANIZATION_B, "PAR-12").orElseThrow().getValue());
        assertFalse(cache.get(ORGANIZATION_A, "PAR-99").isPresent());
        verify(client, never()).fetchCourseDefault("PAR-99", ORGANIZATION_A);
    }

    @Test
    void platformEventInvalidatesTheKeyAcrossOrganizationsAndRedeliveryDoesNotEvictAgain() {
        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        when(client.fetchCourseDefaults(ORGANIZATION_A)).thenReturn(List.of(parameter("PAR-12", 3, 1)));
        when(client.fetchCourseDefaults(ORGANIZATION_B)).thenReturn(List.of(parameter("PAR-12", 8, 1)));
        when(client.fetchCourseDefaults(ORGANIZATION_C)).thenReturn(List.of(parameter("PAR-12", 3, 1)));
        when(client.fetchCourseDefault("PAR-12", ORGANIZATION_A)).thenReturn(parameter("PAR-12", 4, 2));
        when(client.fetchCourseDefault("PAR-12", ORGANIZATION_B)).thenReturn(parameter("PAR-12", 9, 2));
        when(client.fetchCourseDefault("PAR-12", ORGANIZATION_C)).thenReturn(parameter("PAR-12", 4, 2));
        BackofficeParameterCache cache = new BackofficeParameterCache(client);
        cache.getAll(ORGANIZATION_A);
        cache.getAll(ORGANIZATION_B);
        cache.getAll(ORGANIZATION_C);

        cache.applyGlobalConfigurationChanged(null, "PAR-12", "COURSE", 4, 2);

        assertEquals(4, cache.get(ORGANIZATION_A, "PAR-12").orElseThrow().getValue());
        assertEquals(9, cache.get(ORGANIZATION_B, "PAR-12").orElseThrow().getValue());
        assertEquals(4, cache.get(ORGANIZATION_C, "PAR-12").orElseThrow().getValue());

        when(client.fetchCourseDefault("PAR-12", ORGANIZATION_A)).thenReturn(parameter("PAR-12", 100, 3));
        cache.applyGlobalConfigurationChanged(null, "PAR-12", "COURSE", 4, 2);
        assertEquals(4, cache.get(ORGANIZATION_A, "PAR-12").orElseThrow().getValue());

        verify(client).fetchCourseDefault("PAR-12", ORGANIZATION_A);
        verify(client).fetchCourseDefault("PAR-12", ORGANIZATION_B);
        verify(client).fetchCourseDefault("PAR-12", ORGANIZATION_C);
    }

    @Test
    void definitionEventInvalidatesOnlyItsOrganizationSnapshot() {
        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        when(client.fetchCourseDefaults(ORGANIZATION_A)).thenReturn(List.of(parameter("PAR-12", 3, 1)));
        when(client.fetchCourseDefaults(ORGANIZATION_B)).thenReturn(List.of(parameter("PAR-12", 8, 1)));
        BackofficeParameterCache cache = new BackofficeParameterCache(client);
        cache.getAll(ORGANIZATION_A);
        cache.getAll(ORGANIZATION_B);

        cache.invalidateCourseDefaults(ORGANIZATION_A);
        assertFalse(cache.hasValidSnapshot(ORGANIZATION_A));
        assertTrue(cache.hasValidSnapshot(ORGANIZATION_B));
        when(client.fetchCourseDefaults(ORGANIZATION_A)).thenReturn(List.of(parameter("org.new", 7, 1)));

        assertEquals("org.new", cache.getAll(ORGANIZATION_A).getFirst().getKey());
        assertEquals(8, cache.get(ORGANIZATION_B, "PAR-12").orElseThrow().getValue());
    }

    @Test
    void missingOrganizationCannotLoadDefaults() {
        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        BackofficeParameterCache cache = new BackofficeParameterCache(client);

        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> cache.getAll(null));

        verify(client, never()).fetchCourseDefaults(null);
    }

    @Test
    void getEffectiveCachesSystemParametersWithinTtlWithoutExposingThemAsCourseDefaults() {
        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        MutableClock clock = new MutableClock(Instant.parse("2026-11-15T12:00:00Z"));
        when(client.fetchCourseDefaults(ORGANIZATION_A)).thenReturn(List.of(parameter("PAR-12", 3, 1)));
        when(client.fetchEffectiveParameter("PAR-18", ORGANIZATION_A))
                .thenReturn(systemParameter("PAR-18", 5, 1))
                .thenReturn(systemParameter("PAR-18", 9, 2));
        BackofficeParameterCache cache = new BackofficeParameterCache(client, clock);

        assertEquals(5, cache.getEffective(ORGANIZATION_A, "PAR-18").orElseThrow().getValue());
        clock.advance(Duration.ofMinutes(4));
        assertEquals(5, cache.getEffective(ORGANIZATION_A, "PAR-18").orElseThrow().getValue());
        verify(client, times(1)).fetchEffectiveParameter("PAR-18", ORGANIZATION_A);

        clock.advance(Duration.ofMinutes(2));
        assertEquals(9, cache.getEffective(ORGANIZATION_A, "PAR-18").orElseThrow().getValue());
        verify(client, times(2)).fetchEffectiveParameter("PAR-18", ORGANIZATION_A);

        assertFalse(cache.get(ORGANIZATION_A, "PAR-18").isPresent());
        assertEquals(List.of("PAR-12"),
                cache.getAll(ORGANIZATION_A).stream().map(BackofficeParameterResponse::getKey).toList());
    }

    @Test
    void getEffectiveHandlesNotFoundInvalidTypeAndServiceUnavailable() {
        BackofficeParameterClient client = mock(BackofficeParameterClient.class);
        when(client.fetchEffectiveParameter("PAR-404", ORGANIZATION_A))
                .thenThrow(new BackofficeParameterException("Missing", HttpStatus.NOT_FOUND));
        when(client.fetchEffectiveParameter("PAR-18", ORGANIZATION_A))
                .thenReturn(systemParameter("PAR-18", "invalid", 1));
        when(client.fetchEffectiveParameter("PAR-18", ORGANIZATION_B))
                .thenThrow(new BackofficeParameterException("Unavailable", HttpStatus.SERVICE_UNAVAILABLE));
        BackofficeParameterCache cache = new BackofficeParameterCache(client);

        assertFalse(cache.getEffective(ORGANIZATION_A, "PAR-404").isPresent());
        assertFalse(cache.getEffective(ORGANIZATION_A, "PAR-18").isPresent());
        assertThrows(BackofficeParameterException.class, () -> cache.getEffective(ORGANIZATION_B, "PAR-18"));
    }

    private static BackofficeParameterResponse parameter(String key, Object value, int version) {
        return typedParameter(key, "COURSE", value, version);
    }

    private static BackofficeParameterResponse systemParameter(String key, Object value, int version) {
        return typedParameter(key, "SYSTEM", value, version);
    }

    private static BackofficeParameterResponse typedParameter(String key, String parameterType,
            Object value, int version) {
        BackofficeParameterResponse response = new BackofficeParameterResponse();
        response.setKey(key);
        response.setName("Parameter " + key);
        response.setParameterType(parameterType);
        response.setValueType("INTEGER");
        response.setValue(value);
        response.setVersion(version);
        return response;
    }

    private static final class MutableClock extends Clock {

        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        private void advance(Duration delta) {
            current = current.plus(delta);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
