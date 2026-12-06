package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.port.LivesLimitPort;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingLivesLimitServiceTest {

    private static final UUID COURSE_A = UUID.randomUUID();
    private static final UUID COURSE_B = UUID.randomUUID();
    private static final UUID ORGANIZATION = Organizations.ORG_A;
    private static final UUID OTHER_ORGANIZATION = Organizations.ORG_B;
    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");

    private LivesLimitPort port;
    private MutableClock clock;
    private WellbeingLivesLimitService service;

    @BeforeEach
    void setUp() {
        port = mock(LivesLimitPort.class);
        clock = new MutableClock(NOW);
        service = new WellbeingLivesLimitService(port, Duration.ofSeconds(60), clock);
    }

    @Test
    void cachesEachCourseIndependently() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(5));
        when(port.maxLives(COURSE_B, ORGANIZATION)).thenReturn(Optional.of(3));

        assertEquals(Optional.of(5), service.maxLives(COURSE_A, ORGANIZATION));
        assertEquals(Optional.of(5), service.maxLives(COURSE_A, ORGANIZATION));
        assertEquals(Optional.of(3), service.maxLives(COURSE_B, ORGANIZATION));

        verify(port, times(1)).maxLives(COURSE_A, ORGANIZATION);
        verify(port, times(1)).maxLives(COURSE_B, ORGANIZATION);
    }

    @Test
    void cachesEachOrganizationIndependently() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(5));
        when(port.maxLives(COURSE_A, OTHER_ORGANIZATION)).thenReturn(Optional.of(3));

        assertEquals(Optional.of(5), service.maxLives(COURSE_A, ORGANIZATION));
        assertEquals(Optional.of(3), service.maxLives(COURSE_A, OTHER_ORGANIZATION));

        verify(port, times(1)).maxLives(COURSE_A, ORGANIZATION);
        verify(port, times(1)).maxLives(COURSE_A, OTHER_ORGANIZATION);
    }

    @Test
    void refreshesAfterTheTtlExpires() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(5));

        assertEquals(Optional.of(5), service.maxLives(COURSE_A, ORGANIZATION));
        clock.advance(Duration.ofSeconds(61));
        assertEquals(Optional.of(5), service.maxLives(COURSE_A, ORGANIZATION));

        verify(port, times(2)).maxLives(COURSE_A, ORGANIZATION);
    }

    @Test
    void doesNotInventAFallbackWhenCoursesIsUnavailable() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.empty());

        assertTrue(service.maxLives(COURSE_A, ORGANIZATION).isEmpty());
    }

    @Test
    void acceptsAZeroCeiling() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(0));

        assertEquals(Optional.of(0), service.maxLives(COURSE_A, ORGANIZATION));
    }

    @Test
    void invalidatesOnlyTheRequestedCourse() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(5));
        when(port.maxLives(COURSE_B, ORGANIZATION)).thenReturn(Optional.of(3));
        service.maxLives(COURSE_A, ORGANIZATION);
        service.maxLives(COURSE_B, ORGANIZATION);

        service.invalidate(COURSE_A, ORGANIZATION);
        service.maxLives(COURSE_A, ORGANIZATION);
        service.maxLives(COURSE_B, ORGANIZATION);

        verify(port, times(2)).maxLives(COURSE_A, ORGANIZATION);
        verify(port, times(1)).maxLives(COURSE_B, ORGANIZATION);
    }

    @Test
    void invalidatesEveryCourse() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(5));
        when(port.maxLives(COURSE_B, ORGANIZATION)).thenReturn(Optional.of(3));
        service.maxLives(COURSE_A, ORGANIZATION);
        service.maxLives(COURSE_B, ORGANIZATION);

        service.invalidateAll();
        service.maxLives(COURSE_A, ORGANIZATION);
        service.maxLives(COURSE_B, ORGANIZATION);

        verify(port, times(2)).maxLives(COURSE_A, ORGANIZATION);
        verify(port, times(2)).maxLives(COURSE_B, ORGANIZATION);
    }

    @Test
    void invalidatesOnlyTheCeilingsOfTheRequestedOrganization() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(5));
        when(port.maxLives(COURSE_B, ORGANIZATION)).thenReturn(Optional.of(3));
        when(port.maxLives(COURSE_A, OTHER_ORGANIZATION)).thenReturn(Optional.of(4));
        service.maxLives(COURSE_A, ORGANIZATION);
        service.maxLives(COURSE_B, ORGANIZATION);
        service.maxLives(COURSE_A, OTHER_ORGANIZATION);

        service.invalidateOrganization(ORGANIZATION);
        service.maxLives(COURSE_A, ORGANIZATION);
        service.maxLives(COURSE_B, ORGANIZATION);
        service.maxLives(COURSE_A, OTHER_ORGANIZATION);

        verify(port, times(2)).maxLives(COURSE_A, ORGANIZATION);
        verify(port, times(2)).maxLives(COURSE_B, ORGANIZATION);
        verify(port, times(1)).maxLives(COURSE_A, OTHER_ORGANIZATION);
    }

    @Test
    void aFailedRefreshKeepsThePreviousCachedValueUntilTheTtl() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.of(5)).thenReturn(Optional.empty());

        assertEquals(Optional.of(5), service.maxLives(COURSE_A, ORGANIZATION));
        clock.advance(Duration.ofSeconds(61));

        assertTrue(service.maxLives(COURSE_A, ORGANIZATION).isEmpty());
    }

    @Test
    void doesNotRetryAFailedCourseBeforeTheBackoff() {
        when(port.maxLives(COURSE_A, ORGANIZATION)).thenReturn(Optional.empty());

        assertTrue(service.maxLives(COURSE_A, ORGANIZATION).isEmpty());
        clock.advance(Duration.ofSeconds(10));
        assertTrue(service.maxLives(COURSE_A, ORGANIZATION).isEmpty());
        verify(port, times(1)).maxLives(COURSE_A, ORGANIZATION);

        clock.advance(Duration.ofSeconds(21));
        assertTrue(service.maxLives(COURSE_A, ORGANIZATION).isEmpty());
        verify(port, times(2)).maxLives(COURSE_A, ORGANIZATION);
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(final Instant initial) {
            this.now = initial;
        }

        void advance(final Duration duration) {
            this.now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
