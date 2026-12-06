package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.CohortCommunityResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.CohortMeResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.community.challenges.services.ChallengeReleaseRecorder;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class CohortCommunityServiceTest {

    @Mock
    private CohortCommunityJpaRepository communityRepository;

    @Mock
    private CohortAccessGuard accessGuard;

    @Mock
    private CourseClient courseClient;

    @Mock
    private TransactionTemplate transactionTemplate;

    private ChallengeReleaseRecorder releases;

    private CohortCommunityService service;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID courseBaseId = UUID.randomUUID();
    private final String courseName = "Matematica Discreta 2026";

    @BeforeEach
    void setUp() {
        releases = mock(ChallengeReleaseRecorder.class);
        service = new CohortCommunityService(
                communityRepository, accessGuard, courseClient, transactionTemplate, releases);
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT")),
                null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void mockTransactionExecution() {
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            final TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });
        when(communityRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static void assignTestOrganization(final CohortCommunityEntity community) {
        community.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("Cuando la comunidad ya existe, ensureProvisioned la retorna sin consultar tpi-course")
    void ensureProvisioned_whenAlreadyExists_returnsExistingWithoutCallingCourse() {
        final CohortCommunityEntity existing = new CohortCommunityEntity();
        existing.setId(UUID.randomUUID());
        existing.setCohortId(cohortId);
        assignTestOrganization(existing);
        existing.setName(courseName);
        existing.setStatus("ACTIVE");

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(existing));

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result).isSameAs(existing);
        verify(communityRepository).findByCohortId(cohortId);
        verify(courseClient, never()).getCohort(any(), any());
    }

    @Test
    @DisplayName("A scoped Courses answer without owner is accepted")
    void validateEventOrganization_whenOwnerMissing_succeeds() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE"));

        assertThatCode(() -> service.validateEventOrganization(cohortId, TestOrganizations.ORGANIZATION_ID))
                .doesNotThrowAnyException();
        verify(courseClient).getCohort(cohortId, TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("An event owner is checked against Courses")
    void validateEventOrganization_whenOwnerMatches_succeeds() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE", TestOrganizations.ORGANIZATION_ID));

        service.validateEventOrganization(cohortId, TestOrganizations.ORGANIZATION_ID);

        verify(courseClient).getCohort(cohortId, TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("An event whose owner differs from Courses is rejected")
    void validateEventOrganization_whenOwnerDiffers_isRejected() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE",
                        TestOrganizations.OTHER_ORGANIZATION_ID));

        assertThatThrownBy(() -> service.validateEventOrganization(cohortId, TestOrganizations.ORGANIZATION_ID))
                .isInstanceOf(CommunityException.class);
        verify(courseClient).getCohort(cohortId, TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("Status ARCHIVED se mapea a READ_ONLY con archived_at seteado")
    void ensureProvisioned_whenCourseStatusArchived_mapsToReadOnlyWithArchivedAt() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ARCHIVED", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isNotNull();
        assertThat(result.getName()).isEqualTo(courseName);
        assertThat(result.getCohortId()).isEqualTo(cohortId);
        assertThat(result.getCourseBaseId()).isEqualTo(courseBaseId);
    }

    @Test
    @DisplayName("Status archived en minusculas se mapea a READ_ONLY con archived_at seteado")
    void ensureProvisioned_whenCourseStatusArchivedLowerCase_mapsToReadOnlyWithArchivedAt() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "archived", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isNotNull();
    }

    @Test
    @DisplayName("Status READ_ONLY se mapea a READ_ONLY con archived_at nulo")
    void ensureProvisioned_whenCourseStatusReadOnly_mapsToReadOnlyWithNullArchivedAt() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "READ_ONLY", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isNull();
    }

    @Test
    @DisplayName("Status read_only en minusculas se mapea a READ_ONLY con archived_at nulo")
    void ensureProvisioned_whenCourseStatusReadOnlyLowerCase_mapsToReadOnlyWithNullArchivedAt() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "read_only", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isNull();
    }

    @Test
    @DisplayName("Status active en minusculas se mapea a ACTIVE con archived_at nulo")
    void ensureProvisioned_whenCourseStatusActiveLowerCase_mapsToActive() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "active", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getStatus()).isEqualTo("ACTIVE");
        assertThat(result.getArchivedAt()).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"ACTIVE", "IN_PROGRESS", "DRAFT", "PAUSED", "CANCELED"})
    @DisplayName("Status nulo o cualquier otro no archivado se mapea a ACTIVE con archived_at nulo")
    void ensureProvisioned_whenCourseStatusNullOrOtherNonArchived_mapsToActive(final String rawStatus) {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, rawStatus, TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getStatus()).isEqualTo("ACTIVE");
        assertThat(result.getArchivedAt()).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   \t"})
    @DisplayName("Si tpi-course no envia el nombre del curso, la comunidad se crea ACTIVE con el nombre por defecto")
    void ensureProvisioned_whenCourseNameNullOrBlank_usesFallbackName(final String rawName) {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, rawName, "ACTIVE", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getName()).isEqualTo("Comunidad de la cohorte");
        assertThat(result.getStatus()).isEqualTo("ACTIVE");
        assertThat(result.getCohortId()).isEqualTo(cohortId);
        assertThat(result.getCourseBaseId()).isEqualTo(courseBaseId);
        verify(communityRepository).saveAndFlush(result);
    }

    @Test
    @DisplayName("Si la cohorte tiene display_name, la comunidad se llama asi aunque haya nombre de curso")
    void ensureProvisioned_whenDisplayNameProvided_prefersItOverCourseName() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE",
                        TestOrganizations.ORGANIZATION_ID, new CourseClient.CohortSettings("Prueba NPS")));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getName()).isEqualTo("Prueba NPS");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   \t"})
    @DisplayName("Si display_name falta o esta en blanco, usa el nombre del curso")
    void ensureProvisioned_whenDisplayNameNullOrBlank_usesCourseName(final String rawDisplayName) {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE",
                        TestOrganizations.ORGANIZATION_ID, new CourseClient.CohortSettings(rawDisplayName)));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getName()).isEqualTo(courseName);
    }

    @Test
    @DisplayName("Si no hay display_name ni nombre de curso, usa el nombre por defecto")
    void ensureProvisioned_whenNeitherNameProvided_usesFallbackName() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, null, "ACTIVE",
                        TestOrganizations.ORGANIZATION_ID, new CourseClient.CohortSettings(" ")));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getName()).isEqualTo("Comunidad de la cohorte");
    }

    @Test
    @DisplayName("Si tpi-course envia el nombre del curso, la comunidad lo conserva tal cual")
    void ensureProvisioned_whenCourseNameProvided_keepsCourseName() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result.getName()).isEqualTo(courseName);
    }

    @Test
    @DisplayName("Cuando hay carrera en createFromCourse y gana otro hilo, retorna la entidad existente")
    void ensureProvisioned_whenRaceConditionLost_returnsWinnerCommunity() {
        final CohortCommunityEntity winner = new CohortCommunityEntity();
        winner.setId(UUID.randomUUID());
        winner.setCohortId(cohortId);
        assignTestOrganization(winner);
        winner.setStatus("ACTIVE");

        when(communityRepository.findByCohortId(cohortId))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE", TestOrganizations.ORGANIZATION_ID));
        when(transactionTemplate.execute(any())).thenThrow(
                new DataIntegrityViolationException("duplicate key value violates unique constraint"));

        final CohortCommunityEntity result = service.ensureProvisioned(cohortId);

        assertThat(result).isSameAs(winner);
    }

    @Test
    @DisplayName("Cuando hay error de integridad y no se encuentra la comunidad, relanza la excepcion")
    void ensureProvisioned_whenIntegrityViolationAndNotFound_rethrowsException() {
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE", TestOrganizations.ORGANIZATION_ID));
        when(transactionTemplate.execute(any())).thenThrow(
                new DataIntegrityViolationException("check constraint failed"));

        assertThatThrownBy(() -> service.ensureProvisioned(cohortId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("archive pasa una comunidad activa existente a READ_ONLY con archived_at")
    void archive_whenCommunityExistsAndIsActive_setsReadOnlyAndArchivedAt() {
        mockTransactionExecution();
        final Instant archivedAt = Instant.parse("2026-12-20T03:00:00Z");
        final CohortCommunityEntity existing = new CohortCommunityEntity();
        existing.setId(UUID.randomUUID());
        existing.setCohortId(cohortId);
        assignTestOrganization(existing);
        existing.setName(courseName);
        existing.setStatus("ACTIVE");

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(existing));
        when(communityRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final CohortCommunityEntity result = service.archive(cohortId, archivedAt);

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isEqualTo(archivedAt);
        verify(communityRepository).saveAndFlush(existing);
        verify(releases).archive(cohortId, archivedAt);
    }

    @Test
    @DisplayName("archive sobre una comunidad READ_ONLY sin archived_at lo completa pero no anuncia resoluciones")
    void archive_whenCommunityIsReadOnlyWithoutArchivedAt_setsArchivedAtButDoesNotAnnounce() {
        mockTransactionExecution();
        final Instant archivedAt = Instant.parse("2026-12-20T03:00:00Z");
        final CohortCommunityEntity existing = new CohortCommunityEntity();
        existing.setId(UUID.randomUUID());
        existing.setCohortId(cohortId);
        assignTestOrganization(existing);
        existing.setName(courseName);
        existing.setStatus("READ_ONLY");

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(existing));
        when(communityRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final CohortCommunityEntity result = service.archive(cohortId, archivedAt);

        assertThat(result.getArchivedAt()).isEqualTo(archivedAt);
        verify(communityRepository).saveAndFlush(existing);
        verify(releases, never()).archive(any(), any());
    }

    @Test
    @DisplayName("archive sobre una comunidad ya READ_ONLY con archived_at es idempotente")
    void archive_whenCommunityAlreadyReadOnlyWithArchivedAt_isIdempotent() {
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            final TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });
        final Instant existingArchivedAt = Instant.parse("2026-11-01T00:00:00Z");
        final CohortCommunityEntity existing = new CohortCommunityEntity();
        existing.setId(UUID.randomUUID());
        existing.setCohortId(cohortId);
        assignTestOrganization(existing);
        existing.setName(courseName);
        existing.setStatus("READ_ONLY");
        existing.setArchivedAt(existingArchivedAt);

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(existing));

        final CohortCommunityEntity result = service.archive(cohortId, Instant.parse("2026-12-20T03:00:00Z"));

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isEqualTo(existingArchivedAt);
        verify(communityRepository, never()).saveAndFlush(any());
        verify(releases, never()).archive(any(), any());
    }

    @Test
    @DisplayName("archive sobre una comunidad que no existe la provisiona y la deja en READ_ONLY con archived_at")
    void archive_whenCommunityDoesNotExist_provisionsAsReadOnlyWithArchivedAt() {
        final Instant archivedAt = Instant.parse("2026-12-20T03:00:00Z");
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.empty());
        when(courseClient.getCohort(cohortId, TestOrganizations.ORGANIZATION_ID)).thenReturn(
                new CourseClient.CourseCohort(courseBaseId, courseName, "ACTIVE", TestOrganizations.ORGANIZATION_ID));
        mockTransactionExecution();

        final CohortCommunityEntity result = service.archive(cohortId, archivedAt);

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isEqualTo(archivedAt);
    }

    @Test
    @DisplayName("archive con archivedAt nulo asigna la fecha actual")
    void archive_whenArchivedAtIsNull_usesCurrentInstant() {
        mockTransactionExecution();
        final CohortCommunityEntity existing = new CohortCommunityEntity();
        existing.setId(UUID.randomUUID());
        existing.setCohortId(cohortId);
        assignTestOrganization(existing);
        existing.setStatus("ACTIVE");

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(existing));
        when(communityRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final CohortCommunityEntity result = service.archive(cohortId, null);

        assertThat(result.getStatus()).isEqualTo("READ_ONLY");
        assertThat(result.getArchivedAt()).isNotNull();
    }

    @Test
    @DisplayName("getCommunity valida acceso con el guard y devuelve CohortCommunityResponse")
    void getCommunity_validatesAccessAndReturnsResponse() {
        final GatewayPrincipal caller = GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final CohortCommunityEntity entity = new CohortCommunityEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(cohortId);
        assignTestOrganization(entity);
        entity.setCourseBaseId(courseBaseId);
        entity.setName(courseName);
        entity.setStatus("ACTIVE");
        entity.setCreatedAt(Instant.now());

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(entity));

        final CohortCommunityResponse response = service.getCommunity(cohortId, caller);

        verify(accessGuard).requireMember(eq(cohortId), eq(caller), any());
        assertThat(response.id()).isEqualTo(entity.getId());
        assertThat(response.cohortId()).isEqualTo(cohortId);
        assertThat(response.name()).isEqualTo(courseName);
        assertThat(response.status()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("getCommunity devuelve el color de la cohorte que informa tpi-course")
    void getCommunity_whenCourseKnowsTheColor_returnsItAsCohortColor() {
        final GatewayPrincipal caller = GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final CohortCommunityEntity entity = new CohortCommunityEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(cohortId);
        entity.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        entity.setStatus("ACTIVE");

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(entity));
        when(courseClient.getCohortColor(cohortId, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(Optional.of("#3A86FF"));

        final CohortCommunityResponse response = service.getCommunity(cohortId, caller);

        assertThat(response.cohortColor()).isEqualTo("#3A86FF");
    }

    @Test
    @DisplayName("getCommunity deja el color en null si la cohorte no tiene o tpi-course no lo informa")
    void getCommunity_whenThereIsNoColor_returnsNullColor() {
        final GatewayPrincipal caller = GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final CohortCommunityEntity entity = new CohortCommunityEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(cohortId);
        entity.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        entity.setStatus("ACTIVE");

        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(entity));
        when(courseClient.getCohortColor(cohortId, TestOrganizations.ORGANIZATION_ID))
                .thenReturn(Optional.empty());

        final CohortCommunityResponse response = service.getCommunity(cohortId, caller);

        assertThat(response.cohortColor()).isNull();
    }

    @Test
    @DisplayName("getMe valida acceso con el guard y devuelve CohortMeResponse con rol y permisos")
    void getMe_validatesAccessAndReturnsResponse() {
        final UUID userId = UUID.randomUUID();
        final GatewayPrincipal caller = GatewayPrincipal.person(userId, TestOrganizations.ORGANIZATION_ID, Set.of("STUDENT"));
        final CohortCommunityEntity entity = new CohortCommunityEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(cohortId);
        assignTestOrganization(entity);
        entity.setStatus("ACTIVE");

        when(accessGuard.requireMember(eq(cohortId), eq(caller), any()))
                .thenReturn(CommunityRole.STUDENT_MODERATOR);
        when(communityRepository.findByCohortId(cohortId)).thenReturn(Optional.of(entity));

        final CohortMeResponse me = service.getMe(cohortId, caller);

        assertThat(me.userId()).isEqualTo(userId);
        assertThat(me.cohortId()).isEqualTo(cohortId);
        assertThat(me.cohortRole()).isEqualTo("STUDENT");
        assertThat(me.isCohortModerator()).isTrue();
        assertThat(me.isReadOnly()).isFalse();
        assertThat(me.permissions()).isNotNull();
    }
}
