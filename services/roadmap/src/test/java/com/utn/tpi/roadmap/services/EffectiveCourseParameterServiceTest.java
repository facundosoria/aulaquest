package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseParametersClient;
import com.utn.tpi.roadmap.clients.courses.CourseParametersProperties;
import com.utn.tpi.roadmap.clients.courses.CourseParametersUnavailableException;
import com.utn.tpi.roadmap.clients.courses.EffectiveCourseParameters;
import com.utn.tpi.roadmap.clients.ClientMode;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EffectiveCourseParameterServiceTest {

    private final CourseParametersProperties properties = new CourseParametersProperties(
            "http://gateway", "/configuration", Duration.ofSeconds(2), "course-service",
            "course.parameters.read", ClientMode.STUB, Duration.ofSeconds(60), 100);

    private OrganizationContext.Scope organization;

    @BeforeEach
    void bindOrganization() {
        organization = OrganizationContext.open(TestOrganization.ID);
    }

    @AfterEach
    void releaseOrganization() {
        organization.close();
    }

    @Test
    void theSameCohortIsCachedPerOrganization() {
        UUID cohort = UUID.randomUUID();
        UUID otherOrganization = UUID.fromString("00000000-0000-4000-8000-0000000000b2");
        CourseParametersClient courses = mock(CourseParametersClient.class);
        ParCatalogClient global = mock(ParCatalogClient.class);
        when(courses.forCourse(cohort)).thenReturn(
                new EffectiveCourseParameters(cohort, Map.of("easy", 10, "medium", 20, "hard", 30),
                        List.of(new ParLevel(1, 0)), 4, 2, true),
                new EffectiveCourseParameters(cohort, Map.of("easy", 11, "medium", 21, "hard", 31),
                        List.of(new ParLevel(1, 0)), 5, 3, true));
        EffectiveCourseParameterService service = new EffectiveCourseParameterService(courses, global, properties);

        Integer first = service.maxRetries(cohort);
        Integer second = OrganizationContext.withOrganization(otherOrganization, () -> service.maxRetries(cohort));
        Integer firstAgain = service.maxRetries(cohort);

        assertThat(first).isEqualTo(4);
        assertThat(second).isEqualTo(5);
        assertThat(firstAgain).isEqualTo(4);
        verify(courses, times(2)).forCourse(cohort);
    }

    @Test
    void prefersTheCohortValues() {
        UUID cohort = UUID.randomUUID();
        CourseParametersClient courses = mock(CourseParametersClient.class);
        ParCatalogClient global = mock(ParCatalogClient.class);
        EffectiveCourseParameters values = new EffectiveCourseParameters(cohort,
                Map.of("easy", 10, "medium", 20, "hard", 30, "ultra", 90),
                List.of(new ParLevel(1, 0), new ParLevel(2, 100)), 4, 2, true);
        when(courses.forCourse(cohort)).thenReturn(values);

        EffectiveCourseParameterService service =
                new EffectiveCourseParameterService(courses, global, properties);

        assertThat(service.levelCurve(cohort)).hasSize(2);
        assertThat(service.difficultyOptions(cohort)).containsEntry("ultra", 90);
        assertThat(service.isDifficultyCatalogAvailable(cohort)).isTrue();
        assertThat(service.maxRetries(cohort)).isEqualTo(4);
        assertThat(service.hasDifficulty(cohort, "ultra")).isTrue();
    }

    @Test
    void fallsBackToGlobalWhenCoursesFails() {
        UUID cohort = UUID.randomUUID();
        CourseParametersClient courses = mock(CourseParametersClient.class);
        ParCatalogClient global = mock(ParCatalogClient.class);
        when(courses.forCourse(cohort)).thenThrow(new CourseParametersUnavailableException("down"));
        when(global.difficultyXp()).thenReturn(Map.of("easy", 100, "medium", 250, "hard", 500));
        when(global.levelCurve()).thenReturn(List.of(new ParLevel(1, 0)));

        EffectiveCourseParameterService service =
                new EffectiveCourseParameterService(courses, global, properties);

        assertThat(service.difficultyOptions(cohort)).containsEntry("medium", 250);
        assertThat(service.isDifficultyCatalogAvailable(cohort)).isTrue();
        assertThat(service.levelCurve(cohort)).hasSize(1);
        assertThat(service.maxRetries(cohort)).isNull();
    }

    @Test
    void maxRetriesOrNull_should_returnTheCeiling_when_par13IsAvailable() {
        UUID cohort = UUID.randomUUID();
        EffectiveCourseParameterService service = spiedService();
        doReturn(3).when(service).maxRetries(cohort);

        assertThat(service.maxRetriesOrNull(cohort)).isEqualTo(3);
    }

    @ParameterizedTest
    @MethodSource("par13Outages")
    void maxRetriesOrNull_should_returnNull_when_par13IsUnavailable(RuntimeException outage) {
        UUID cohort = UUID.randomUUID();
        EffectiveCourseParameterService service = spiedService();
        doThrow(outage).when(service).maxRetries(cohort);

        assertThat(service.maxRetriesOrNull(cohort)).isNull();
    }

    private static Stream<RuntimeException> par13Outages() {
        return Stream.of(new ParUnavailableException("PAR-13 no disponible"),
                new CourseParametersUnavailableException("down"));
    }

    private EffectiveCourseParameterService spiedService() {
        return spy(new EffectiveCourseParameterService(
                mock(CourseParametersClient.class), mock(ParCatalogClient.class), properties));
    }

    @Test
    void keepsLevelCurveWhenPar01IsUnavailable() {
        UUID cohort = UUID.randomUUID();
        CourseParametersClient courses = mock(CourseParametersClient.class);
        ParCatalogClient global = mock(ParCatalogClient.class);
        when(courses.forCourse(cohort)).thenThrow(new CourseParametersUnavailableException("down"));
        when(global.difficultyXp()).thenThrow(new ParUnavailableException("PAR-01 no disponible"));
        when(global.levelCurve()).thenReturn(List.of(new ParLevel(1, 0), new ParLevel(2, 100)));

        EffectiveCourseParameterService service =
                new EffectiveCourseParameterService(courses, global, properties);

        assertThat(service.levelCurve(cohort)).hasSize(2);
        assertThat(service.difficultyOptions(cohort)).isEmpty();
        assertThat(service.isDifficultyCatalogAvailable(cohort)).isFalse();
        assertThat(service.hasDifficulty(cohort, "ultra")).isFalse();
    }

    @Test
    void lenientReadReturnsThePartialAnswerWhenOnlyTheLevelCurveIsMissing() {
        UUID cohort = UUID.randomUUID();
        CourseParametersClient courses = mock(CourseParametersClient.class);
        ParCatalogClient global = mock(ParCatalogClient.class);
        when(courses.forCourse(cohort)).thenThrow(new CourseParametersUnavailableException("down"));
        when(global.difficultyXp()).thenReturn(Map.of("easy", 100));
        when(global.levelCurve()).thenThrow(new ParUnavailableException("PAR-09 no disponible"));

        EffectiveCourseParameterService service =
                new EffectiveCourseParameterService(courses, global, properties);
        EffectiveCourseParameters partial = service.forCourseLenient(cohort);

        assertThat(partial.levelCurve()).isEmpty();
        assertThat(partial.difficultyOptions()).containsEntry("easy", 100);
        assertThat(partial.difficultyCatalogAvailable()).isTrue();
    }

    @Test
    void theStrictReadStillFailsWithoutTheLevelCurveSoLevelsAndRankingKeepTheirFallback() {
        UUID cohort = UUID.randomUUID();
        CourseParametersClient courses = mock(CourseParametersClient.class);
        ParCatalogClient global = mock(ParCatalogClient.class);
        when(courses.forCourse(cohort)).thenThrow(new CourseParametersUnavailableException("down"));
        when(global.difficultyXp()).thenReturn(Map.of("easy", 100));
        when(global.levelCurve()).thenThrow(new ParUnavailableException("PAR-09 no disponible"));

        EffectiveCourseParameterService service =
                new EffectiveCourseParameterService(courses, global, properties);

        assertThatThrownBy(() -> service.levelCurve(cohort)).isInstanceOf(ParUnavailableException.class);
    }

    @Test
    void lenientReadStillFailsWhenBackofficeGivesNothing() {
        UUID cohort = UUID.randomUUID();
        CourseParametersClient courses = mock(CourseParametersClient.class);
        ParCatalogClient global = mock(ParCatalogClient.class);
        when(courses.forCourse(cohort)).thenThrow(new CourseParametersUnavailableException("down"));
        when(global.difficultyXp()).thenThrow(new ParUnavailableException("PAR-01 no disponible"));
        when(global.levelCurve()).thenThrow(new ParUnavailableException("PAR-09 no disponible"));

        EffectiveCourseParameterService service =
                new EffectiveCourseParameterService(courses, global, properties);

        assertThatThrownBy(() -> service.forCourseLenient(cohort)).isInstanceOf(ParUnavailableException.class);
    }
}
