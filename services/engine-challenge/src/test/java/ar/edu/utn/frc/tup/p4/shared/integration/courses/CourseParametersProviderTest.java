package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseParametersClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Tests the global cache policy and the uncached cohort read. */
@ExtendWith(MockitoExtension.class)
class CourseParametersProviderTest {

    private static final Duration TTL = Duration.ofMinutes(10);
    private static final Duration BACKOFF = Duration.ofSeconds(30);
    private static final UUID COHORT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;

    @Mock
    private CourseParametersClient client;

    @Mock
    private Clock clock;

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-10-20T12:00:00Z"));

    @Test
    void negativeRefreshFailureBackoffIsRejectedNamingTheProperty() {
        assertThatThrownBy(() -> new CourseParametersProvider(
                client, TTL, Duration.ofSeconds(-1), Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("app.courses.parameters-refresh-failure-backoff");

        verifyNoInteractions(client);
    }

    @Test
    void globalCatalogIsReusedWithinTtl() {
        CourseParameters catalog = catalog(3);
        when(client.fetch()).thenReturn(catalog);
        CourseParametersProvider provider = new CourseParametersProvider(
                client, TTL, BACKOFF, Clock.systemUTC());

        assertThat(provider.current()).isSameAs(catalog);
        assertThat(provider.current()).isSameAs(catalog);

        verify(client).fetch();
    }

    @Test
    void globalCatalogRefreshesAfterTtl() {
        useControlledClock();
        when(client.fetch()).thenReturn(catalog(3), catalog(5));
        CourseParametersProvider provider = new CourseParametersProvider(client, TTL, BACKOFF, clock);

        assertThat(provider.current().maxRetries()).isEqualTo(3);
        advance(TTL.plusSeconds(1));
        assertThat(provider.current().maxRetries()).isEqualTo(5);

        verify(client, times(2)).fetch();
    }

    @Test
    void lastKnownGoodGlobalCatalogIsServedAfterARefreshFailure() {
        when(client.fetch()).thenReturn(catalog(3))
                .thenThrow(new CourseServiceUnavailableException());
        CourseParametersProvider provider = new CourseParametersProvider(
                client, Duration.ZERO, BACKOFF, Clock.systemUTC());

        assertThat(provider.current().maxRetries()).isEqualTo(3);
        assertThat(provider.current().maxRetries()).isEqualTo(3);

        verify(client, times(2)).fetch();
    }

    @Test
    void coldStartFailureIsPropagated() {
        when(client.fetch()).thenThrow(new CourseServiceUnavailableException());
        CourseParametersProvider provider = new CourseParametersProvider(
                client, TTL, BACKOFF, Clock.systemUTC());

        assertThatThrownBy(provider::current)
                .isInstanceOf(CourseServiceUnavailableException.class);
    }

    @Test
    void aFailedRefreshDoesNotRepeatBeforeTheBackoffEnds() {
        useControlledClock();
        when(client.fetch()).thenReturn(catalog(3))
                .thenThrow(new CourseServiceUnavailableException())
                .thenReturn(catalog(5));
        CourseParametersProvider provider = new CourseParametersProvider(client, TTL, BACKOFF, clock);

        assertThat(provider.current().maxRetries()).isEqualTo(3);
        advance(TTL.plusSeconds(1));
        assertThat(provider.current().maxRetries()).isEqualTo(3);
        assertThat(provider.current().maxRetries()).isEqualTo(3);
        verify(client, times(2)).fetch();

        advance(BACKOFF.plusSeconds(1));
        assertThat(provider.current().maxRetries()).isEqualTo(5);
        verify(client, times(3)).fetch();
    }

    @Test
    void coldFailureIsBackedOffAndRetriedAfterTheWindow() {
        useControlledClock();
        when(client.fetch()).thenThrow(new CourseServiceUnavailableException()).thenReturn(catalog(5));
        CourseParametersProvider provider = new CourseParametersProvider(client, TTL, BACKOFF, clock);
        assertThatThrownBy(provider::current).isInstanceOf(CourseServiceUnavailableException.class);
        assertThatThrownBy(provider::current).isInstanceOf(CourseServiceUnavailableException.class);
        verify(client).fetch();
        advance(BACKOFF);
        assertThat(provider.current().maxRetries()).isEqualTo(5);
    }

    @Test
    void lastKnownGoodCannotOutliveMaximumAgeEvenDuringBackoff() {
        useControlledClock();
        when(client.fetch()).thenReturn(catalog(3)).thenThrow(new CourseServiceUnavailableException());
        CourseParametersProvider provider = new CourseParametersProvider(client, TTL, BACKOFF, clock, TTL.plusSeconds(5));
        provider.current();
        advance(TTL);
        assertThat(provider.current().maxRetries()).isEqualTo(3);
        advance(Duration.ofSeconds(5));
        assertThatThrownBy(provider::current).isInstanceOf(CourseServiceUnavailableException.class);
        verify(client, times(2)).fetch();
    }

    @Test
    void forCourseReadsCoursesEveryTimeWithoutACache() {
        when(client.fetchForCourse(COHORT_ID, ORGANIZATION_ID)).thenReturn(catalog(4));
        CourseParametersProvider provider = new CourseParametersProvider(
                client, TTL, BACKOFF, Clock.systemUTC());

        assertThat(provider.forCourse(COHORT_ID, ORGANIZATION_ID).maxRetries()).isEqualTo(4);
        assertThat(provider.forCourse(COHORT_ID, ORGANIZATION_ID).maxRetries()).isEqualTo(4);

        verify(client, times(2)).fetchForCourse(COHORT_ID, ORGANIZATION_ID);
    }

    @Test
    void forCourseNeverFallsBackToTheGlobalCatalog() {
        when(client.fetchForCourse(COHORT_ID, ORGANIZATION_ID)).thenThrow(new CourseServiceUnavailableException());
        CourseParametersProvider provider = new CourseParametersProvider(
                client, TTL, BACKOFF, Clock.systemUTC());

        assertThatThrownBy(() -> provider.forCourse(COHORT_ID, ORGANIZATION_ID))
                .isInstanceOf(CourseServiceUnavailableException.class);
        verify(client, never()).fetch();
    }

    private void useControlledClock() {
        when(clock.instant()).thenAnswer(invocation -> now.get());
    }

    private void advance(Duration duration) {
        now.updateAndGet(instant -> instant.plus(duration));
    }

    private static CourseParameters catalog(int maxRetries) {
        return new CourseParameters(
                Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30),
                15,
                20,
                maxRetries,
                Map.of("mandatory", 100, "optional", 50),
                Map.of(
                        CourseParameters.PAR_01, 1,
                        CourseParameters.PAR_02, 1,
                        CourseParameters.PAR_03, 1,
                        CourseParameters.PAR_04, 1,
                        CourseParameters.PAR_05, 1,
                        CourseParameters.PAR_13, 1),
                null, null, null);
    }
}
