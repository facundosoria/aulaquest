package com.utn.tpi.roadmap.services;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.accounting.LostLivesClient;
import com.utn.tpi.roadmap.clients.accounting.LostLivesUnavailableException;
import com.utn.tpi.roadmap.clients.backoffice.ParCatalogClient;
import com.utn.tpi.roadmap.clients.backoffice.ParLevel;
import com.utn.tpi.roadmap.clients.backoffice.ParUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseGroupsClient;
import com.utn.tpi.roadmap.clients.users.UserProfile;
import com.utn.tpi.roadmap.clients.users.UserProfilesClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.dtos.RankingDtos.StaffRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.RankingDataStatus;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de la caché de respaldo en memoria y del estado de datos
 * del ranking (T-45.7): FRESH, DEGRADED, STALE, TTL y degradación ante fallo de BD.
 */
@ExtendWith(MockitoExtension.class)
class RankingFallbackCacheTest {

    @Mock
    private StudentCourseRepository studentCourses;

    /** Roadmaps del curso para el ámbito de XP (T-17.3); vacío, cuenta como antes. */
    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private XpMovementRepository xpMovements;

    @Mock
    private EnrollmentResolver enrollmentResolver;

    @Mock
    private BadgeAwardRepository badgeAwards;

    @Mock
    private LostLivesClient lostLives;

    @Mock
    private CompletedNodeRepository completedNodes;

    @Mock
    private NodeRepository nodes;

    @Mock
    private EffectiveCourseParameterService parameters;

    @Mock
    private UserProfilesClient profiles;

    @Mock
    private RankingSnapshot snapshot;

    @Mock
    private CourseGroupsClient groups;

    private static final Duration PAGE_CACHE_TTL = Duration.ofSeconds(10);

    private final UUID cohortId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final AtomicLong millis = new AtomicLong(1_700_000_000_000L);

    private RankingService rankingService;

    @BeforeEach
    void setUp() {
        RankingFallbackCacheProperties properties = new RankingFallbackCacheProperties(Duration.ofHours(24), 500);
        java.time.Clock testClock = new java.time.Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override
            public java.time.Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.ofEpochMilli(millis.get());
            }
        };
        RankingFallbackCache fallbackCache = new RankingFallbackCache(properties, testClock, nanos::get);
        XpScopeService xpScopes = new XpScopeService(roadmaps, xpMovements);
        rankingService = new RankingService(
                studentCourses,
                enrollmentResolver,
                badgeAwards,
                lostLives,
                completedNodes,
                nodes,
                parameters,
                profiles,
                snapshot,
                xpScopes,
                fallbackCache,
                new RankingGroupFilter(groups),
                roadmaps,
                xpMovements,
                new com.utn.tpi.roadmap.services.dashboard.CourseComparisonService(
                        new com.utn.tpi.roadmap.services.dashboard.DashboardProperties(5)),
                new RankingPageCache(new RankingPageCacheProperties(PAGE_CACHE_TTL, 50), nanos::get),
                new RankingCelebrations(mock(com.utn.tpi.roadmap.repositories.StudentGlobalAvatarRepository.class),
                        new com.fasterxml.jackson.databind.ObjectMapper()),
                mock(com.utn.tpi.roadmap.repositories.CourseRankingSettingsRepository.class),
                new RankingMotorScores(new RankingScoreProperties(com.utn.tpi.roadmap.models.RankingScoreSource.LOCAL,
                        new RankingScoreProperties.MotorScoresCache(Duration.ofSeconds(10), Duration.ofSeconds(60), 50)),
                        mock(org.springframework.beans.factory.ObjectProvider.class), xpScopes, nodes)
        );

        lenient().doAnswer(invocation -> {
            Supplier<?> supplier = invocation.getArgument(0);
            return supplier.get();
        }).when(snapshot).read(any());
    }

    private void mockActiveStudent(UUID cohort, UUID student) {
        StudentCourseEntity entity = new StudentCourseEntity();
        entity.setCourseCohortId(cohort);
        entity.setStudentId(student);
        entity.setActive(true);
        entity.setTotalXp(500);

        when(studentCourses.findByCourseCohortIdAndActiveTrueOrderByStudentIdAsc(cohort))
                .thenReturn(List.of(entity));
    }

    @Test
    void previewUsesAPlaceholderAndMarksMissingProfilesAsDegraded() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 0));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));
        when(profiles.profilesOf(List.of(studentId))).thenReturn(Map.of());

        StudentRankingView view = rankingService.preview(cohortId, studentId, RankingSettings.DEFAULT);

        assertThat(view.dataStatus()).isEqualTo(RankingDataStatus.DEGRADED);
        assertThat(view.me().pseudonym()).isEqualTo("Estudiante #01");
        assertThat(view.list().getFirst().studentId()).isEqualTo(studentId);
    }

    @Test
    void previewReportsDatabaseFailureAsRankingUnavailable() {
        doThrow(new DataAccessResourceFailureException("Postgres connection refused"))
                .when(snapshot).read(any());

        assertThatThrownBy(() -> rankingService.preview(cohortId, studentId, RankingSettings.DEFAULT))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getStatusCode().value()).isEqualTo(503);
                    assertThat(error.getMessageKey()).isEqualTo("ranking.unavailable");
                });
    }

    @Test
    @DisplayName("Ranking de alumno devuelve FRESH cuando Accounting y Backoffice responden")
    void studentViewReturnsFreshWhenServicesAvailable() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 1));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));

        when(profiles.profilesOf(List.of(studentId))).thenReturn(Map.of(studentId,
                new UserProfile(studentId, "Camila", "Sosa", null, null)));

        StudentRankingView view = rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null);

        assertThat(view.dataStatus()).isEqualTo(RankingDataStatus.FRESH);
        assertThat(view.generatedAt()).isEqualTo(Instant.ofEpochMilli(millis.get()));
        verify(enrollmentResolver).requireEnrolled(cohortId, studentId);
    }

    @Test
    @DisplayName("Ranking de alumno devuelve DEGRADED si Accounting no responde")
    void studentViewReturnsDegradedWhenAccountingFails() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId))
                .thenThrow(new LostLivesUnavailableException("Accounting caído", new IllegalStateException("timeout")));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));

        StudentRankingView view = rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null);

        assertThat(view.dataStatus()).isEqualTo(RankingDataStatus.DEGRADED);
    }

    @Test
    @DisplayName("Ranking de alumno devuelve DEGRADED si Backoffice no responde")
    void studentViewReturnsDegradedWhenBackofficeFails() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 0));
        when(parameters.levelCurve(cohortId))
                .thenThrow(new ParUnavailableException(new IllegalStateException("Backoffice caído")));

        StudentRankingView view = rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null);

        assertThat(view.dataStatus()).isEqualTo(RankingDataStatus.DEGRADED);
    }

    @Test
    @DisplayName("La vista del alumno devuelve 503 si falla la base")
    void studentViewThrows503WhenDatabaseFails() {
        doThrow(new DataAccessResourceFailureException("Postgres down"))
                .when(snapshot).read(any());

        Logger logger = (Logger) LoggerFactory.getLogger(RankingService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            assertThatThrownBy(() -> rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null))
                    .isInstanceOf(ApiException.class)
                    .satisfies(ex -> {
                        ApiException apiEx = (ApiException) ex;
                        assertThat(apiEx.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(apiEx.getDetailMessageCode()).isEqualTo("error.ranking.unavailable");
                    });

            assertThat(appender.list).anyMatch(event -> event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("ranking.unavailable"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("Alumno no matriculado lanza 403 aunque antes pudiera ver el ranking")
    void studentNotEnrolledAlwaysThrows403() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of());
        when(parameters.levelCurve(cohortId)).thenReturn(List.of());

        // El alumno tenía acceso en la consulta anterior
        rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null);
        clearInvocations(snapshot);

        // Simulamos desmatriculación
        doThrow(new ApiException(HttpStatus.FORBIDDEN, "student.not-enrolled", cohortId))
                .when(enrollmentResolver).requireEnrolled(cohortId, studentId);

        Logger logger = (Logger) LoggerFactory.getLogger(RankingService.class);
        Level originalLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatThrownBy(() -> rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null))
                    .isInstanceOf(ApiException.class)
                    .satisfies(ex -> {
                        ApiException apiEx = (ApiException) ex;
                        assertThat(apiEx.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                        assertThat(apiEx.getDetailMessageCode()).isEqualTo("error.student.not-enrolled");
                    });

            // El rechazo queda en INFO con los ids, sin datos personales.
            assertThat(appender.list).anyMatch(event -> event.getLevel() == Level.INFO
                    && event.getFormattedMessage().contains(cohortId.toString())
                    && event.getFormattedMessage().contains(studentId.toString()));
            verify(snapshot, never()).read(any());
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(originalLevel);
        }
    }

    @Test
    @DisplayName("Fallo de BD al verificar matrícula lanza 503 aunque antes pudiera ver el ranking")
    void studentViewThrows503WhenEnrollmentCheckFailsOnDatabaseError() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of());
        when(parameters.levelCurve(cohortId)).thenReturn(List.of());

        // El alumno tenía acceso en la consulta anterior
        rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null);
        clearInvocations(snapshot);

        // Simulamos fallo de BD durante la verificación de matrícula
        doThrow(new DataAccessResourceFailureException("Postgres connection failure"))
                .when(enrollmentResolver).requireEnrolled(cohortId, studentId);

        Logger logger = (Logger) LoggerFactory.getLogger(RankingService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            assertThatThrownBy(() -> rankingService.configuredStudentView(XpScope.ofCourse(cohortId), studentId, null, null))
                    .isInstanceOf(ApiException.class)
                    .satisfies(ex -> {
                        ApiException apiEx = (ApiException) ex;
                        assertThat(apiEx.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(apiEx.getDetailMessageCode()).isEqualTo("error.ranking.unavailable");
                    });

            assertThat(appender.list).anyMatch(event -> event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("Postgres connection failure"));
            verify(snapshot, never()).read(any());
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("Staff view devuelve STALE si falla la BD y hay caché previa")
    void staffViewReturnsStaleOnDatabaseFailure() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 0));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));
        when(profiles.profilesOf(any())).thenReturn(Map.of(studentId,
                new UserProfile(studentId, "Camila", "Sosa", "404909", null)));

        Instant originalTime = Instant.ofEpochMilli(millis.get());
        StaffRankingView fresh = rankingService.staffView(cohortId);
        assertThat(fresh.dataStatus()).isEqualTo(RankingDataStatus.FRESH);

        doThrow(new DataAccessResourceFailureException("Postgres down"))
                .when(snapshot).read(any());

        StaffRankingView stale = rankingService.staffView(cohortId);
        assertThat(stale.dataStatus()).isEqualTo(RankingDataStatus.STALE);
        assertThat(stale.generatedAt()).isEqualTo(originalTime);
    }

    @Test
    @DisplayName("La caché es por ámbito: el ranking de un roadmap propio no sirve el del curso (T-17.3)")
    void staleViewIsNeverServedAcrossScopes() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 0));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));
        when(profiles.profilesOf(any())).thenReturn(Map.of(studentId,
                new UserProfile(studentId, "Camila", "Sosa", "404909", null)));
        rankingService.staffView(cohortId);

        doThrow(new DataAccessResourceFailureException("Postgres down"))
                .when(snapshot).read(any());

        UUID ownRoadmapId = UUID.randomUUID();
        XpScope ownRoadmap = new XpScope(cohortId, ownRoadmapId);
        assertThatThrownBy(() -> rankingService.staffViewIn(ownRoadmap))
                .isInstanceOfSatisfying(ApiException.class, ex ->
                        assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(rankingService.staffViewIn(XpScope.ofCourse(cohortId)).dataStatus())
                .isEqualTo(RankingDataStatus.STALE);
    }

    @Test
    @DisplayName("Staff view devuelve DEGRADED si Users no devuelve el perfil de alguna fila")
    void staffViewReturnsDegradedWhenUsersMissesProfiles() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 0));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));
        // Users caído: profilesOf nunca falla, devuelve lo que pudo leer (nada).
        when(profiles.profilesOf(any())).thenReturn(Map.of());

        StaffRankingView view = rankingService.staffView(cohortId);

        assertThat(view.dataStatus()).isEqualTo(RankingDataStatus.DEGRADED);
        assertThat(view.rows()).singleElement()
                .satisfies(row -> assertThat(row.pseudonym()).isNotNull());
    }

    private void mockFreshStaffCohort() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 0));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));
        when(profiles.profilesOf(any())).thenReturn(Map.of(studentId,
                new UserProfile(studentId, "Camila", "Sosa", "404909", null)));
    }

    private RankingPageRequest firstPage() {
        return RankingPageRequest.of(0, 5, null, null, null);
    }

    @Test
    @DisplayName("Las páginas del profesor reusan la vista completa mientras no vence el TTL")
    void pagedStaffViewIsBuiltOnceWithinTtl() {
        mockFreshStaffCohort();

        StaffRankingView first = rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());
        nanos.addAndGet(PAGE_CACHE_TTL.toNanos() - 1);
        StaffRankingView second = rankingService.staffViewIn(XpScope.ofCourse(cohortId), null,
                RankingPageRequest.of(0, 5, "xp,asc", "sosa", null));

        assertThat(first.dataStatus()).isEqualTo(RankingDataStatus.FRESH);
        assertThat(second.generatedAt()).isEqualTo(first.generatedAt());
        assertThat(second.rows()).hasSize(1);
        verify(snapshot, times(1)).read(any());
    }

    @Test
    @DisplayName("Vencido el TTL, la siguiente página rearma la vista completa")
    void pagedStaffViewIsRebuiltAfterTtl() {
        mockFreshStaffCohort();

        rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());
        nanos.addAndGet(PAGE_CACHE_TTL.toNanos() + 1);
        rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());

        verify(snapshot, times(2)).read(any());
    }

    @Test
    @DisplayName("El pedido sin paginar nunca usa ni llena la caché corta")
    void unpagedStaffViewBypassesPageCache() {
        mockFreshStaffCohort();

        rankingService.staffView(cohortId);
        rankingService.staffView(cohortId);
        verify(snapshot, times(2)).read(any());

        rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());
        verify(snapshot, times(3)).read(any());
    }

    @Test
    @DisplayName("Una vista DEGRADED no se guarda en la caché corta")
    void degradedViewIsNotKeptByPageCache() {
        mockActiveStudent(cohortId, studentId);
        when(lostLives.lostLivesOf(cohortId)).thenReturn(Map.of(studentId, 0));
        when(parameters.levelCurve(cohortId)).thenReturn(List.of(new ParLevel(1, 0)));
        when(profiles.profilesOf(any())).thenReturn(Map.of());

        StaffRankingView first = rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());
        rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());

        assertThat(first.dataStatus()).isEqualTo(RankingDataStatus.DEGRADED);
        verify(snapshot, times(2)).read(any());
    }

    @Test
    @DisplayName("La caché corta es por ámbito: un roadmap propio no ve la vista del curso")
    void pageCacheIsPerScope() {
        mockFreshStaffCohort();

        rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());
        rankingService.staffViewIn(new XpScope(cohortId, UUID.randomUUID()), null, firstPage());

        verify(snapshot, times(2)).read(any());
    }

    @Test
    @DisplayName("Un STALE por caída de la base no queda en la caché corta")
    void staleFallbackIsNotKeptByPageCache() {
        mockFreshStaffCohort();
        rankingService.staffView(cohortId);
        doThrow(new DataAccessResourceFailureException("Postgres down")).when(snapshot).read(any());

        StaffRankingView page = rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());
        assertThat(page.dataStatus()).isEqualTo(RankingDataStatus.STALE);

        clearInvocations(snapshot);
        doAnswer(invocation -> ((Supplier<?>) invocation.getArgument(0)).get()).when(snapshot).read(any());
        StaffRankingView recovered = rankingService.staffViewIn(XpScope.ofCourse(cohortId), null, firstPage());
        assertThat(recovered.dataStatus()).isEqualTo(RankingDataStatus.FRESH);
        verify(snapshot, times(1)).read(any());
    }

    @Test
    @DisplayName("Caché de respaldo separa por comisión y un STALE de una comisión nunca sirve el de otra ni el del curso (D5)")
    void fallbackCacheDistinguishesGroups() {
        RankingFallbackCache cache = new RankingFallbackCache(
                new RankingFallbackCacheProperties(Duration.ofHours(24), 500),
                java.time.Clock.systemUTC(),
                Ticker.systemTicker()
        );
        UUID group1 = UUID.randomUUID();
        UUID group2 = UUID.randomUUID();

        StaffRankingView staffGroup1 = new StaffRankingView(List.of(), null, 0,
                RankingDataStatus.FRESH, Instant.now(), List.of(), RankingOrder.XP, null, null, null, null);
        StaffRankingView staffCourse = new StaffRankingView(List.of(), null, 0,
                RankingDataStatus.FRESH, Instant.now(), List.of(), RankingOrder.XP, null, null, null, null);

        cache.putStaff(cohortId, group1, staffGroup1);
        cache.putStaff(cohortId, null, staffCourse);

        assertThat(cache.getStaff(cohortId, group1)).contains(staffGroup1);
        assertThat(cache.getStaff(cohortId, null)).contains(staffCourse);
        assertThat(cache.getStaff(cohortId)).contains(staffCourse);
        assertThat(cache.getStaff(cohortId, group2)).isEmpty();

    }
}
