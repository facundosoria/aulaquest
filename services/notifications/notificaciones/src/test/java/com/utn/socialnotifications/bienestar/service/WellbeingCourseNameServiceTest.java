package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.port.CourseNamePort;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingCourseNameServiceTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T10:00:00Z");

    private CourseNamePort courseName;
    private WellbeingCourseNameService service;

    @BeforeEach
    void setUp() {
        courseName = mock(CourseNamePort.class);
        service = new WellbeingCourseNameService(courseName, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void cachesTheResolvedName() {
        when(courseName.courseName(COURSE, Organizations.ORG_A)).thenReturn(Optional.of("Programación IV"));

        assertEquals("Programación IV", service.nameFor(COURSE, Organizations.ORG_A, "tu curso"));
        assertEquals("Programación IV", service.nameFor(COURSE, Organizations.ORG_A, "tu curso"));
        verify(courseName, times(1)).courseName(COURSE, Organizations.ORG_A);
    }

    @Test
    void doesNotAskCoursesWithoutAnOrganization() {
        assertEquals("Curso de prueba", service.nameFor(COURSE, null, "Curso de prueba"));
        verify(courseName, org.mockito.Mockito.never()).courseName(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test
    void usesTheCallerFallbackWhenCoursesCannotAnswer() {
        when(courseName.courseName(COURSE, Organizations.ORG_A)).thenReturn(Optional.empty());

        assertEquals("Curso de prueba", service.nameFor(COURSE, Organizations.ORG_A, "Curso de prueba"));
    }

    @Test
    void usesTheGenericFallbackWhenThereIsNoCallerFallback() {
        when(courseName.courseName(COURSE, Organizations.ORG_A)).thenReturn(Optional.empty());

        assertEquals(WellbeingCourseNameService.FALLBACK, service.nameFor(COURSE, Organizations.ORG_A, null));
    }

    @Test
    void usesTheCallerFallbackWhenCoursesThrows() {
        when(courseName.courseName(COURSE, Organizations.ORG_A)).thenThrow(new IllegalStateException("malformed response"));

        assertEquals("Curso de prueba", service.nameFor(COURSE, Organizations.ORG_A, "Curso de prueba"));
    }
}
