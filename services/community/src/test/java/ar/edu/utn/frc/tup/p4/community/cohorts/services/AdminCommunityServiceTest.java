package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityDetailResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminCommunityPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminReprovisionRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AdminUpdateCommunityStatusRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.AdminCommunityStatsRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ModerationAuditEntry;
import ar.edu.utn.frc.tup.p4.community.moderation.entities.ModerationAuditLogEntity;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ModerationAuditService;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.stats.domain.CohortActivity;
import ar.edu.utn.frc.tup.p4.community.stats.repositories.CohortStatsRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Unit tests for AdminCommunityService business logic and moderation audit integration.
 */
class AdminCommunityServiceTest {

    private static final UUID ORG_ID = UUID.randomUUID();
    private static final UUID OTHER_ORG_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID COURSE_BASE_ID = UUID.randomUUID();
    private static final GatewayPrincipal PRINCIPAL = GatewayPrincipal.person(USER_ID, ORG_ID, Set.of("ADMIN"));
    private static final Instant NOW = Instant.parse("2026-10-29T18:00:00Z");

    private CohortCommunityJpaRepository communityRepository;
    private CohortCommunityService cohortCommunityService;
    private AdminCommunityStatsRepository adminStatsRepository;
    private CohortStatsRepository cohortStatsRepository;
    private CourseClient courseClient;
    private ModerationAuditService moderationAuditService;
    private OrganizationPolicy organizationPolicy;
    private Clock clock;
    private AdminCommunityService service;

    @BeforeEach
    void setUp() {
        communityRepository = mock(CohortCommunityJpaRepository.class);
        cohortCommunityService = mock(CohortCommunityService.class);
        adminStatsRepository = mock(AdminCommunityStatsRepository.class);
        cohortStatsRepository = mock(CohortStatsRepository.class);
        courseClient = mock(CourseClient.class);
        moderationAuditService = mock(ModerationAuditService.class);
        organizationPolicy = new OrganizationPolicy();
        clock = Clock.fixed(NOW, ZoneOffset.UTC);

        service = new AdminCommunityService(
                communityRepository,
                cohortCommunityService,
                adminStatsRepository,
                cohortStatsRepository,
                courseClient,
                moderationAuditService,
                organizationPolicy
        );
        service.setClock(clock);
    }

    @Test
    @DisplayName("list returns paged summaries with aggregated counters")
    void listReturnsPagedSummaries() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Alfa", "ACTIVE"
        );
        community.setCreatedAt(NOW.minusSeconds(3600));

        when(communityRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(community)));

        final AdminCommunityStatsRepository.CommunityCounters counters =
                new AdminCommunityStatsRepository.CommunityCounters(15L, 8L, 2L, 1L, 6L);
        when(adminStatsRepository.findCounters(eq(List.of(COHORT_ID)), any(Instant.class)))
                .thenReturn(Map.of(COHORT_ID, counters));

        final AdminCommunityListRequest request = new AdminCommunityListRequest(
                AdminCommunityListRequest.Status.ACTIVE, null, "Alfa", 0, 10,
                AdminCommunityListRequest.Sort.CREATED_AT, AdminCommunityListRequest.Direction.DESC
        );

        final AdminCommunityPageResponse response = service.list(request, PRINCIPAL);

        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).name()).isEqualTo("Comunidad Alfa");
        assertThat(response.items().get(0).postsCount()).isEqualTo(15L);
        assertThat(response.items().get(0).questionsCount()).isEqualTo(8L);
        assertThat(response.items().get(0).questionsUnansweredCount()).isEqualTo(2L);
        assertThat(response.items().get(0).openReportsCount()).isEqualTo(1L);
        assertThat(response.items().get(0).activeParticipants7d()).isEqualTo(6L);
        assertThat(response.total()).isEqualTo(1L);
    }

    @Test
    @DisplayName("list with cross-organization filter throws not found")
    void listCrossOrgThrowsNotFound() {
        final AdminCommunityListRequest request = new AdminCommunityListRequest(
                null, OTHER_ORG_ID, null, 0, 10, null, null
        );

        assertThatThrownBy(() -> service.list(request, PRINCIPAL))
                .isInstanceOf(CommunityException.class)
                .hasMessage("Resource not found");
    }

    @Test
    @DisplayName("get returns full community detail with visual indicators and metrics")
    void getReturnsFullDetail() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Alfa", "ACTIVE"
        );
        when(cohortCommunityService.ensureProvisioned(COHORT_ID, ORG_ID)).thenReturn(community);
        when(courseClient.getCohortColor(COHORT_ID, ORG_ID)).thenReturn(Optional.of("#00FF00"));

        final CohortActivity activity = new CohortActivity(
                20L, 2L, 8L, 1500.0, 4L, 1L, 7L, 6L
        );
        when(cohortStatsRepository.activity(eq(COHORT_ID), any(Instant.class))).thenReturn(activity);

        final AdminCommunityDetailResponse detail = service.get(COHORT_ID, PRINCIPAL);

        assertThat(detail.cohortId()).isEqualTo(COHORT_ID);
        assertThat(detail.name()).isEqualTo("Comunidad Alfa");
        assertThat(detail.cohortColor()).isEqualTo("#00FF00");
        assertThat(detail.postsCount()).isEqualTo(20L);
        assertThat(detail.questionsCount()).isEqualTo(10L); // 2 unanswered + 8 answered
        assertThat(detail.questionsUnansweredCount()).isEqualTo(2L);
        assertThat(detail.medianFirstResponseSeconds()).isEqualTo(1500.0);
        assertThat(detail.questionsResolvedPct()).isEqualTo(60.0); // 6 / 10 * 100
        assertThat(detail.answersValidatedByTeacher()).isEqualTo(4L);
    }

    @Test
    @DisplayName("get when community has zero questions returns null resolved percentage")
    void getZeroQuestionsReturnsNullResolvedPct() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Vacia", "ACTIVE"
        );
        when(cohortCommunityService.ensureProvisioned(COHORT_ID, ORG_ID)).thenReturn(community);
        when(courseClient.getCohortColor(COHORT_ID, ORG_ID)).thenReturn(Optional.empty());

        final CohortActivity activity = new CohortActivity(
                0L, 0L, 0L, null, 0L, 0L, 0L, 0L
        );
        when(cohortStatsRepository.activity(eq(COHORT_ID), any(Instant.class))).thenReturn(activity);

        final AdminCommunityDetailResponse detail = service.get(COHORT_ID, PRINCIPAL);

        assertThat(detail.questionsCount()).isZero();
        assertThat(detail.questionsResolvedPct()).isNull();
        assertThat(detail.cohortColor()).isNull();
    }

    @Test
    @DisplayName("updateStatus archives active community and records audit")
    void updateStatusArchivesActiveCommunity() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Activa", "ACTIVE"
        );
        when(communityRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));
        when(communityRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        final CohortActivity activity = new CohortActivity(5L, 1L, 2L, null, 0L, 0L, 2L, 1L);
        when(cohortStatsRepository.activity(eq(COHORT_ID), any(Instant.class))).thenReturn(activity);

        final AdminUpdateCommunityStatusRequest request =
                new AdminUpdateCommunityStatusRequest("READ_ONLY", "Fin de cursada del ciclo");

        final AdminCommunityDetailResponse response = service.updateStatus(COHORT_ID, request, PRINCIPAL);

        assertThat(response.status()).isEqualTo("READ_ONLY");
        assertThat(community.getArchivedAt()).isEqualTo(NOW);
        assertThat(community.isArchivedByAdmin()).isTrue();
        verifyNoInteractions(cohortCommunityService);

        final ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        final ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.cohortId()).isEqualTo(COHORT_ID);
        assertThat(entry.action()).isEqualTo(ModerationAuditLogEntity.ACTION_ARCHIVE_COMMUNITY);
        assertThat(entry.targetType()).isEqualTo(ModerationAuditLogEntity.TARGET_TYPE_COMMUNITY);
        assertThat(entry.reason()).isEqualTo("Fin de cursada del ciclo");
        assertThat(((Map<?, ?>) entry.before()).get("status")).isEqualTo("ACTIVE");
        assertThat(((Map<?, ?>) entry.after()).get("status")).isEqualTo("READ_ONLY");
    }

    @Test
    @DisplayName("updateStatus reactivates read-only community and clears archivedAt")
    void updateStatusReactivatesReadOnlyCommunity() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Archivada", "READ_ONLY"
        );
        community.setArchivedAt(NOW.minusSeconds(86400));
        community.setArchivedByAdmin(true);

        when(communityRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));
        when(communityRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        final CohortActivity activity = new CohortActivity(0L, 0L, 0L, null, 0L, 0L, 0L, 0L);
        when(cohortStatsRepository.activity(eq(COHORT_ID), any(Instant.class))).thenReturn(activity);

        final AdminUpdateCommunityStatusRequest request =
                new AdminUpdateCommunityStatusRequest("ACTIVE", "Reapertura para mesa de examen");

        final AdminCommunityDetailResponse response = service.updateStatus(COHORT_ID, request, PRINCIPAL);

        assertThat(response.status()).isEqualTo("ACTIVE");
        assertThat(community.getArchivedAt()).isNull();
        assertThat(community.isArchivedByAdmin()).isFalse();
        verifyNoInteractions(cohortCommunityService);

        final ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        final ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.action()).isEqualTo(ModerationAuditLogEntity.ACTION_REACTIVATE_COMMUNITY);
        assertThat(((Map<?, ?>) entry.before()).get("status")).isEqualTo("READ_ONLY");
        assertThat(((Map<?, ?>) entry.after()).get("status")).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("updateStatus throws conflict when target status is same as current")
    void updateStatusThrowsConflictWhenSameStatus() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad Activa", "ACTIVE"
        );
        when(communityRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final AdminUpdateCommunityStatusRequest request =
                new AdminUpdateCommunityStatusRequest("ACTIVE", "Mismo estado");

        assertThatThrownBy(() -> service.updateStatus(COHORT_ID, request, PRINCIPAL))
                .isInstanceOf(CommunityException.class)
                .hasMessageContaining("La comunidad ya se encuentra en estado ACTIVE");
        verifyNoInteractions(cohortCommunityService);
    }

    @Test
    @DisplayName("updateStatus on cross-organization community throws not found")
    void updateStatusCrossOrgThrowsNotFound() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, OTHER_ORG_ID, COURSE_BASE_ID, "Comunidad Ajena", "ACTIVE"
        );
        when(communityRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));

        final AdminUpdateCommunityStatusRequest request =
                new AdminUpdateCommunityStatusRequest("READ_ONLY", "Intento invalido");

        assertThatThrownBy(() -> service.updateStatus(COHORT_ID, request, PRINCIPAL))
                .isInstanceOf(CommunityException.class)
                .hasMessage("Resource not found");
    }

    @Test
    @DisplayName("reprovision updates existing community name and audits change")
    void reprovisionUpdatesExistingCommunity() {
        final CohortCommunityEntity community = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Comunidad de la cohorte", "ACTIVE"
        );
        when(communityRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.of(community));
        when(communityRepository.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));

        final CourseClient.CourseCohort cohort = new CourseClient.CourseCohort(
                COURSE_BASE_ID, "Programacion IV 2026", "ACTIVE", ORG_ID,
                new CourseClient.CohortSettings("P4-2026")
        );
        when(courseClient.getCohort(COHORT_ID, ORG_ID)).thenReturn(cohort);

        final CohortActivity activity = new CohortActivity(0L, 0L, 0L, null, 0L, 0L, 0L, 0L);
        when(cohortStatsRepository.activity(eq(COHORT_ID), any(Instant.class))).thenReturn(activity);

        final AdminReprovisionRequest request = new AdminReprovisionRequest("Sincronizacion de nombre corregido");
        final AdminCommunityDetailResponse response = service.reprovision(COHORT_ID, request, PRINCIPAL);

        assertThat(response.name()).isEqualTo("P4-2026");
        assertThat(community.getName()).isEqualTo("P4-2026");

        final ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        final ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.action()).isEqualTo(ModerationAuditLogEntity.ACTION_REPROVISION_COMMUNITY);
        assertThat(entry.reason()).isEqualTo("Sincronizacion de nombre corregido");
        assertThat(((Map<?, ?>) entry.before()).get("name")).isEqualTo("Comunidad de la cohorte");
        assertThat(((Map<?, ?>) entry.after()).get("name")).isEqualTo("P4-2026");
    }

    @Test
    @DisplayName("reprovision creates new community using ensureProvisioned when none existed")
    void reprovisionCreatesNewCommunity() {
        when(communityRepository.findByCohortId(COHORT_ID)).thenReturn(Optional.empty());

        final CohortCommunityEntity provisioned = new CohortCommunityEntity(
                UUID.randomUUID(), COHORT_ID, ORG_ID, COURSE_BASE_ID, "Diseno de Sistemas", "READ_ONLY"
        );
        provisioned.setArchivedAt(NOW);
        when(cohortCommunityService.ensureProvisioned(COHORT_ID, ORG_ID)).thenReturn(provisioned);

        final CohortActivity activity = new CohortActivity(0L, 0L, 0L, null, 0L, 0L, 0L, 0L);
        when(cohortStatsRepository.activity(eq(COHORT_ID), any(Instant.class))).thenReturn(activity);

        final AdminReprovisionRequest request = new AdminReprovisionRequest("   ");
        final AdminCommunityDetailResponse response = service.reprovision(COHORT_ID, request, PRINCIPAL);

        assertThat(response.name()).isEqualTo("Diseno de Sistemas");
        assertThat(response.status()).isEqualTo("READ_ONLY");
        verify(cohortCommunityService).ensureProvisioned(COHORT_ID, ORG_ID);

        final ArgumentCaptor<ModerationAuditEntry> captor = ArgumentCaptor.forClass(ModerationAuditEntry.class);
        verify(moderationAuditService).recordAudit(captor.capture());
        final ModerationAuditEntry entry = captor.getValue();
        assertThat(entry.reason()).isEqualTo("Reprovisionamiento manual por administrador");
        assertThat(((Map<?, ?>) entry.before())).isEmpty();
        assertThat(((Map<?, ?>) entry.after()).get("name")).isEqualTo("Diseno de Sistemas");
    }
}
