package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AssignModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorAssignmentResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.RevokeModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.UpdateModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortCommunityEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortModeratorAssignmentEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.ModeratorExpirationChangeEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.ModeratorExpirationChangeJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.ErrorTypes;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
class CohortModeratorServiceTest {

    @Mock
    private CohortPermissionService permissionService;

    @Mock
    private CohortMembershipPort membershipPort;

    @Mock
    private CohortCommunityService communityService;

    @Mock
    private CohortCommunityJpaRepository communityRepository;

    @Mock
    private CohortModeratorAssignmentJpaRepository assignmentRepository;

    @Mock
    private TransactionTemplate transactionTemplate;

    @Mock
    private ModeratorExpirationChangeJpaRepository changeRepository;

    @Mock
    private UserDisplayNames displayNames;

    private CohortModeratorService service;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    /** Designation time of every fixture assignment. */
    private static final Instant ASSIGNED_AT = Instant.now().minus(10, ChronoUnit.DAYS);

    /** Every status, first page, newest first. */
    private static final ModeratorListRequest ALL = new ModeratorListRequest(null, null, null, null, null, null);

    private final UUID callerId = UUID.randomUUID();
    private final GatewayPrincipal caller = GatewayPrincipal.person(callerId, Set.of());

    @BeforeEach
    void setUp() {
        service = serviceWithMaxDuration(0);
    }

    private CohortModeratorService serviceWithMaxDuration(final long maxDurationDays) {
        return new CohortModeratorService(new CohortAccessGuard(permissionService), membershipPort,
                communityService, communityRepository, assignmentRepository, mock(ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher.class), transactionTemplate, changeRepository,
                displayNames, maxDurationDays);
    }

    private void callerHasRole(final CommunityRole role) {
        when(permissionService.resolveRole(cohortId, new UserIdentity(callerId, Set.of()))).thenReturn(role);
    }

    private void transactionRuns() {
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            final TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });
    }

    private CohortCommunityEntity community(final String status) {
        final CohortCommunityEntity community = new CohortCommunityEntity();
        community.setCohortId(cohortId);
        community.setStatus(status);
        return community;
    }

    private CohortModeratorAssignmentEntity assignment(final Instant expiresAt, final Instant revokedAt) {
        final CohortModeratorAssignmentEntity entity = new CohortModeratorAssignmentEntity();
        entity.setId(UUID.randomUUID());
        entity.setCohortId(cohortId);
        entity.setStudentUserId(studentId);
        entity.setAssignedByUserId(callerId);
        // One fixed time, so the default order (newest first) keeps the order of the query.
        entity.setAssignedAt(ASSIGNED_AT);
        entity.setExpiresAt(expiresAt);
        entity.setRevokedAt(revokedAt);
        return entity;
    }

    @Test
    @DisplayName("assign persists the assignment stamped with the caller and evicts the student membership")
    void assign_validStudent_savesAssignmentAndInvalidatesMembership() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        final Instant expiresAt = Instant.now().plus(30, ChronoUnit.DAYS);
        when(membershipPort.findRole(cohortId, studentId)).thenReturn(Optional.of("student"));
        when(communityRepository.findByCohortIdForUpdate(cohortId)).thenReturn(Optional.of(community("ACTIVE")));
        when(assignmentRepository.existsActiveModeratorAssignment(any(), any(), any())).thenReturn(false);
        when(assignmentRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        final ModeratorAssignmentResponse response = service.assign(cohortId,
                new AssignModeratorRequest(studentId, "  Ayuda mucho  ", expiresAt), caller);

        final ArgumentCaptor<CohortModeratorAssignmentEntity> saved =
                ArgumentCaptor.forClass(CohortModeratorAssignmentEntity.class);
        verify(assignmentRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getCohortId()).isEqualTo(cohortId);
        assertThat(saved.getValue().getStudentUserId()).isEqualTo(studentId);
        assertThat(saved.getValue().getAssignedByUserId()).isEqualTo(callerId);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(expiresAt);
        assertThat(saved.getValue().getReason()).isEqualTo("Ayuda mucho");
        assertThat(response.active()).isTrue();
        assertThat(response.studentUserId()).isEqualTo(studentId);
        verify(communityService).ensureProvisioned(cohortId);
        verify(membershipPort).invalidateMembership(cohortId, studentId);
    }

    @Test
    @DisplayName("assign with a student that already has a valid assignment throws 409 conflict")
    void assign_activeAssignmentExists_throwsConflict() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        when(membershipPort.findRole(cohortId, studentId)).thenReturn(Optional.of("STUDENT"));
        when(communityRepository.findByCohortIdForUpdate(cohortId)).thenReturn(Optional.of(community("ACTIVE")));
        when(assignmentRepository.existsActiveModeratorAssignment(any(), any(), any())).thenReturn(true);

        assertThatThrownBy(() -> service.assign(cohortId, new AssignModeratorRequest(studentId, null, null), caller))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getType()).isEqualTo(ErrorTypes.CONFLICT);
                    assertThat(ex.getStatus().value()).isEqualTo(409);
                });
        verify(assignmentRepository, never()).saveAndFlush(any());
        verify(membershipPort, never()).invalidateMembership(any(), any());
    }

    @Test
    @DisplayName("assign with a target that is not a STUDENT of the cohort throws 422 validation-failed")
    void assign_targetIsProfessor_throwsValidationFailed() {
        callerHasRole(CommunityRole.PROFESSOR);
        when(membershipPort.findRole(cohortId, studentId)).thenReturn(Optional.of("PROFESSOR"));

        assertThatThrownBy(() -> service.assign(cohortId, new AssignModeratorRequest(studentId, null, null), caller))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getType()).isEqualTo(ErrorTypes.VALIDATION_FAILED);
                    assertThat(ex.getStatus().value()).isEqualTo(422);
                });
        verifyNoInteractions(assignmentRepository, communityRepository, communityService);
    }

    @Test
    @DisplayName("assign with a target that is not a member of the cohort throws 422 validation-failed")
    void assign_targetIsNotMember_throwsValidationFailed() {
        callerHasRole(CommunityRole.ADMIN);
        when(membershipPort.findRole(cohortId, studentId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.assign(cohortId, new AssignModeratorRequest(studentId, null, null), caller))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(422));
        verifyNoInteractions(assignmentRepository);
    }

    @Test
    @DisplayName("update moves the expiration of the valid assignment and audits who, when, previous and new value")
    void update_activeAssignment_movesExpirationAndAuditsTheChange() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        final Instant previous = Instant.now().plus(5, ChronoUnit.DAYS);
        final Instant moved = Instant.now().plus(20, ChronoUnit.DAYS);
        final CohortModeratorAssignmentEntity active = assignment(previous, null);
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId)).thenReturn(List.of(active));

        final ModeratorAssignmentResponse response = service.update(cohortId, studentId,
                new UpdateModeratorRequest(moved, "  Sigue ayudando  "), caller);

        assertThat(active.getExpiresAt()).isEqualTo(moved);
        assertThat(active.getReason()).isEqualTo("Sigue ayudando");
        verify(assignmentRepository).save(active);
        final ArgumentCaptor<ModeratorExpirationChangeEntity> audited =
                ArgumentCaptor.forClass(ModeratorExpirationChangeEntity.class);
        verify(changeRepository).save(audited.capture());
        assertThat(audited.getValue().getAssignmentId()).isEqualTo(active.getId());
        assertThat(audited.getValue().getCohortId()).isEqualTo(cohortId);
        assertThat(audited.getValue().getChangedByUserId()).isEqualTo(callerId);
        assertThat(audited.getValue().getPreviousExpiresAt()).isEqualTo(previous);
        assertThat(audited.getValue().getNewExpiresAt()).isEqualTo(moved);
        assertThat(response.expiresAt()).isEqualTo(moved);
    }

    @Test
    @DisplayName("update audits an indefinite assignment with a null previous expiration")
    void update_indefiniteAssignment_auditsNullPrevious() {
        callerHasRole(CommunityRole.ADMIN);
        transactionRuns();
        final CohortModeratorAssignmentEntity active = assignment(null, null);
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId)).thenReturn(List.of(active));

        service.update(cohortId, studentId, new UpdateModeratorRequest(Instant.now().plus(3, ChronoUnit.DAYS), null),
                caller);

        final ArgumentCaptor<ModeratorExpirationChangeEntity> audited =
                ArgumentCaptor.forClass(ModeratorExpirationChangeEntity.class);
        verify(changeRepository).save(audited.capture());
        assertThat(audited.getValue().getPreviousExpiresAt()).isNull();
        assertThat(active.getReason()).isNull();
    }

    @Test
    @DisplayName("update with an expired or revoked assignment throws 404 and audits nothing")
    void update_noActiveAssignment_throwsNotFound() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId)).thenReturn(List.of(
                assignment(Instant.now().minus(1, ChronoUnit.DAYS), null),
                assignment(null, Instant.now().minus(2, ChronoUnit.DAYS))));

        assertThatThrownBy(() -> service.update(cohortId, studentId,
                new UpdateModeratorRequest(Instant.now().plus(3, ChronoUnit.DAYS), null), caller))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(404));
        verifyNoInteractions(changeRepository);
        verify(assignmentRepository, never()).save(any());
    }

    @Test
    @DisplayName("update past the longest designation throws 422 and changes nothing")
    void update_pastTheMaxDuration_throwsValidationFailed() {
        callerHasRole(CommunityRole.PROFESSOR);
        final CohortModeratorService limited = serviceWithMaxDuration(30);

        assertThatThrownBy(() -> limited.update(cohortId, studentId,
                new UpdateModeratorRequest(Instant.now().plus(90, ChronoUnit.DAYS), null), caller))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(422));
        verifyNoInteractions(assignmentRepository, changeRepository);
    }

    @Test
    @DisplayName("assign past the longest designation, or indefinite when there is a limit, throws 422")
    void assign_pastTheMaxDuration_throwsValidationFailed() {
        callerHasRole(CommunityRole.PROFESSOR);
        final CohortModeratorService limited = serviceWithMaxDuration(30);

        assertThatThrownBy(() -> limited.assign(cohortId, new AssignModeratorRequest(studentId, null,
                Instant.now().plus(90, ChronoUnit.DAYS)), caller))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(422));
        assertThatThrownBy(() -> limited.assign(cohortId, new AssignModeratorRequest(studentId, null, null), caller))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(422));
        verifyNoInteractions(assignmentRepository, communityRepository);
    }

    @Test
    @DisplayName("revoke stamps revoked_at, revoked_by and the reason, and evicts the student membership")
    void revoke_activeAssignment_stampsRevocationAndInvalidatesMembership() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        final CohortModeratorAssignmentEntity active = assignment(null, null);
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId))
                .thenReturn(List.of(active));
        final Instant before = Instant.now();

        service.revoke(cohortId, studentId, new RevokeModeratorRequest("  Ya no colabora  "), caller);

        assertThat(active.getRevokedAt()).isBetween(before, Instant.now());
        assertThat(active.getRevokedByUserId()).isEqualTo(callerId);
        assertThat(active.getRevocationReason()).isEqualTo("Ya no colabora");
        verify(assignmentRepository).saveAll(List.of(active));
        verify(membershipPort).invalidateMembership(cohortId, studentId);
    }

    @Test
    @DisplayName("revoke ignores expired and already revoked assignments and throws 404 when none is valid")
    void revoke_noActiveAssignment_throwsNotFound() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        final CohortModeratorAssignmentEntity expired = assignment(Instant.now().minusSeconds(60), null);
        final CohortModeratorAssignmentEntity revoked = assignment(null, Instant.now().minusSeconds(60));
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId))
                .thenReturn(List.of(expired, revoked));

        assertThatThrownBy(() -> service.revoke(cohortId, studentId, new RevokeModeratorRequest("motivo"), caller))
                .isInstanceOfSatisfying(CommunityException.class, ex -> {
                    assertThat(ex.getType()).isEqualTo(ErrorTypes.NOT_FOUND);
                    assertThat(ex.getStatus().value()).isEqualTo(404);
                });
        assertThat(expired.getRevokedAt()).isNull();
        assertThat(revoked.getRevocationReason()).isNull();
        verify(assignmentRepository, never()).saveAll(any());
        verify(membershipPort, never()).invalidateMembership(any(), any());
    }

    @Test
    @DisplayName("list resolves every distinct person in one batch and puts the student name in each response")
    void list_resolvesStudentNamesInOneBatch() {
        callerHasRole(CommunityRole.GESTOR);
        final UUID otherStudentId = UUID.randomUUID();
        final CohortModeratorAssignmentEntity first = assignment(null, null);
        final CohortModeratorAssignmentEntity again = assignment(null, Instant.now().minusSeconds(60));
        final CohortModeratorAssignmentEntity other = assignment(null, null);
        other.setStudentUserId(otherStudentId);
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId))
                .thenReturn(List.of(first, again, other));
        when(displayNames.resolve(any())).thenReturn(Map.of(
                studentId, AuthorSummary.named("Ana Perez"),
                otherStudentId, AuthorSummary.named(UserDisplayNames.DEACTIVATED)));

        final List<ModeratorAssignmentResponse> result = service.list(cohortId, ALL, caller).items();

        assertThat(result).extracting(ModeratorAssignmentResponse::studentName)
                .containsExactly("Ana Perez", "Ana Perez", UserDisplayNames.DEACTIVATED);
        verify(displayNames).resolve(Set.of(studentId, otherStudentId, callerId));
    }

    @Test
    @DisplayName("list names who assigned and who revoked each assignment, and no revoker while active")
    void list_namesAssignerAndRevoker() {
        callerHasRole(CommunityRole.GESTOR);
        final UUID revokerId = UUID.randomUUID();
        final CohortModeratorAssignmentEntity active = assignment(null, null);
        final CohortModeratorAssignmentEntity revoked = assignment(null, Instant.now().minusSeconds(60));
        revoked.setRevokedByUserId(revokerId);
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId))
                .thenReturn(List.of(active, revoked));
        when(displayNames.resolve(any())).thenReturn(Map.of(
                studentId, AuthorSummary.named("Ana Perez"),
                callerId, AuthorSummary.named("Prof. Rodriguez"),
                revokerId, AuthorSummary.named("Gestor UTN")));

        final List<ModeratorAssignmentResponse> result = service.list(cohortId, ALL, caller).items();

        assertThat(result).extracting(ModeratorAssignmentResponse::assignedByName)
                .containsExactly("Prof. Rodriguez", "Prof. Rodriguez");
        assertThat(result).extracting(ModeratorAssignmentResponse::revokedByName)
                .containsExactly(null, "Gestor UTN");
        verify(displayNames).resolve(Set.of(studentId, callerId, revokerId));
    }

    @Test
    @DisplayName("list keeps answering with the fallback name when the resolver has no entry")
    void list_withoutResolvedName_usesFallback() {
        callerHasRole(CommunityRole.GESTOR);
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId))
                .thenReturn(List.of(assignment(null, null)));
        when(displayNames.resolve(any())).thenReturn(Map.of());

        final List<ModeratorAssignmentResponse> result = service.list(cohortId, ALL, caller).items();

        assertThat(result).extracting(ModeratorAssignmentResponse::studentName)
                .containsExactly(UserDisplayNames.FALLBACK);
    }

    @Test
    @DisplayName("assign and update also answer with the student name")
    void assignAndUpdate_includeStudentName() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        when(displayNames.resolve(any())).thenReturn(Map.of(studentId, AuthorSummary.named("Ana Perez")));
        when(membershipPort.findRole(cohortId, studentId)).thenReturn(Optional.of("student"));
        when(communityRepository.findByCohortIdForUpdate(cohortId)).thenReturn(Optional.of(community("ACTIVE")));
        when(assignmentRepository.existsActiveModeratorAssignment(any(), any(), any())).thenReturn(false);
        when(assignmentRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        final CohortModeratorAssignmentEntity active = assignment(null, null);
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId)).thenReturn(List.of(active));

        final ModeratorAssignmentResponse assigned = service.assign(cohortId,
                new AssignModeratorRequest(studentId, "motivo", null), caller);
        final ModeratorAssignmentResponse updated = service.update(cohortId, studentId,
                new UpdateModeratorRequest(null, "otro"), caller);

        assertThat(assigned.studentName()).isEqualTo("Ana Perez");
        assertThat(updated.studentName()).isEqualTo("Ana Perez");
        assertThat(assigned.assignedByName()).isEqualTo(UserDisplayNames.FALLBACK);
        assertThat(assigned.revokedByName()).isNull();
    }

    @Test
    @DisplayName("list marks active only the assignments without revocation and without a past expiry")
    void list_marksActiveFlagWithSingleValidityRule() {
        callerHasRole(CommunityRole.GESTOR);
        final CohortModeratorAssignmentEntity indefinite = assignment(null, null);
        final CohortModeratorAssignmentEntity future = assignment(Instant.now().plus(1, ChronoUnit.DAYS), null);
        final CohortModeratorAssignmentEntity expired = assignment(Instant.now().minusSeconds(60), null);
        final CohortModeratorAssignmentEntity revoked = assignment(null, Instant.now().minusSeconds(60));
        // Same designation time, so the default order (newest first) keeps the order of the query.
        final Instant assignedAt = indefinite.getAssignedAt();
        List.of(future, expired, revoked).forEach(entity -> entity.setAssignedAt(assignedAt));
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId))
                .thenReturn(List.of(indefinite, future, expired, revoked));

        final List<ModeratorAssignmentResponse> result = service.list(cohortId, ALL, caller).items();

        assertThat(result).extracting(ModeratorAssignmentResponse::id)
                .containsExactly(indefinite.getId(), future.getId(), expired.getId(), revoked.getId());
        assertThat(result).extracting(ModeratorAssignmentResponse::active)
                .containsExactly(true, true, false, false);
    }

    @Test
    @DisplayName("list cuts the requested page and counts every assignment that matches")
    void list_pagesTheHistory() {
        callerHasRole(CommunityRole.GESTOR);
        final List<CohortModeratorAssignmentEntity> history = new java.util.ArrayList<>();
        for (int index = 0; index < 12; index++) {
            final CohortModeratorAssignmentEntity revoked = assignment(null, Instant.now().minusSeconds(60));
            revoked.setStudentUserId(UUID.randomUUID());
            revoked.setAssignedAt(Instant.now().minus(index + 1L, ChronoUnit.DAYS));
            history.add(revoked);
        }
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId)).thenReturn(history);
        when(displayNames.resolve(any())).thenReturn(Map.of());

        final ModeratorPageResponse second = service.list(cohortId,
                new ModeratorListRequest(null, 1, 10, null, null, null), caller);

        assertThat(second.total()).isEqualTo(12);
        assertThat(second.items()).extracting(ModeratorAssignmentResponse::id)
                .containsExactly(history.get(10).getId(), history.get(11).getId());
    }

    @Test
    @DisplayName("list keeps only the status asked for, and reports every active student anyway")
    void list_filtersByStatusAndKeepsTheActiveStudents() {
        callerHasRole(CommunityRole.GESTOR);
        final CohortModeratorAssignmentEntity active = assignment(null, null);
        final CohortModeratorAssignmentEntity revoked = assignment(null, Instant.now().minusSeconds(60));
        revoked.setStudentUserId(UUID.randomUUID());
        final CohortModeratorAssignmentEntity expired = assignment(Instant.now().minusSeconds(60), null);
        expired.setStudentUserId(UUID.randomUUID());
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId))
                .thenReturn(List.of(active, revoked, expired));
        when(displayNames.resolve(any())).thenReturn(Map.of());

        final ModeratorPageResponse page = service.list(cohortId,
                new ModeratorListRequest(ModeratorListRequest.Status.EXPIRED, null, null, null, null, null), caller);

        assertThat(page.items()).extracting(ModeratorAssignmentResponse::id).containsExactly(expired.getId());
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.activeStudentIds()).containsExactly(studentId);
    }

    @Test
    @DisplayName("list searches the names, the reasons, the status words and the dates")
    void list_searchesNamesReasonsStatusAndDates() {
        callerHasRole(CommunityRole.GESTOR);
        final UUID otherStudent = UUID.randomUUID();
        final CohortModeratorAssignmentEntity ana = assignment(null, null);
        ana.setReason("Ayuda con el TP");
        ana.setAssignedAt(Instant.parse("2026-10-20T17:05:00Z"));
        final CohortModeratorAssignmentEntity bruno = assignment(null, Instant.now().minusSeconds(60));
        bruno.setStudentUserId(otherStudent);
        bruno.setAssignedAt(Instant.parse("2026-09-01T12:00:00Z"));
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId)).thenReturn(List.of(ana, bruno));
        when(displayNames.resolve(any())).thenReturn(Map.of(
                studentId, AuthorSummary.named("Ana Perez"),
                otherStudent, AuthorSummary.named("Bruno Gomez")));

        assertThat(idsFor("bruno")).containsExactly(bruno.getId());
        assertThat(idsFor("tp")).containsExactly(ana.getId());
        assertThat(idsFor("revocado")).containsExactly(bruno.getId());
        // 17:05 UTC is 14:05 in Buenos Aires, the way the front prints it.
        assertThat(idsFor("20/10 14:05")).containsExactly(ana.getId());
    }

    @Test
    @DisplayName("list sorts by the column asked for, leaving empty values last in both directions")
    void list_sortsByColumnWithEmptyValuesLast() {
        callerHasRole(CommunityRole.GESTOR);
        final CohortModeratorAssignmentEntity soon = assignment(Instant.now().plus(1, ChronoUnit.DAYS), null);
        final CohortModeratorAssignmentEntity later = assignment(Instant.now().plus(9, ChronoUnit.DAYS), null);
        later.setStudentUserId(UUID.randomUUID());
        final CohortModeratorAssignmentEntity never = assignment(null, null);
        never.setStudentUserId(UUID.randomUUID());
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId)).thenReturn(List.of(never, soon, later));
        when(displayNames.resolve(any())).thenReturn(Map.of());

        assertThat(sorted(ModeratorListRequest.Direction.ASC))
                .containsExactly(soon.getId(), later.getId(), never.getId());
        assertThat(sorted(ModeratorListRequest.Direction.DESC))
                .containsExactly(later.getId(), soon.getId(), never.getId());
    }

    private List<UUID> idsFor(final String search) {
        return service.list(cohortId, new ModeratorListRequest(null, null, null, search, null, null), caller)
                .items().stream().map(ModeratorAssignmentResponse::id).toList();
    }

    private List<UUID> sorted(final ModeratorListRequest.Direction direction) {
        return service.list(cohortId, new ModeratorListRequest(null, null, null, null,
                        ModeratorListRequest.Sort.EXPIRES_AT, direction), caller)
                .items().stream().map(ModeratorAssignmentResponse::id).toList();
    }

    @ParameterizedTest
    @EnumSource(value = CommunityRole.class, names = {"PROFESSOR_READ_ONLY", "STUDENT_MODERATOR", "STUDENT", "NONE"})
    @DisplayName("list, assign and revoke throw 403 for roles without can_assign_moderators")
    void allOperations_roleWithoutPermission_throwAccessDenied(final CommunityRole role) {
        callerHasRole(role);
        final AssignModeratorRequest assign = new AssignModeratorRequest(studentId, null, null);
        final RevokeModeratorRequest revoke = new RevokeModeratorRequest("motivo");

        assertThatThrownBy(() -> service.list(cohortId, ALL, caller)).isInstanceOf(CommunityException.class)
                .extracting(ex -> ((CommunityException) ex).getStatus().value()).isEqualTo(403);
        assertThatThrownBy(() -> service.assign(cohortId, assign, caller)).isInstanceOf(CommunityException.class)
                .extracting(ex -> ((CommunityException) ex).getType()).isEqualTo(ErrorTypes.ACCESS_DENIED);
        assertThatThrownBy(() -> service.revoke(cohortId, studentId, revoke, caller))
                .isInstanceOf(CommunityException.class)
                .extracting(ex -> ((CommunityException) ex).getStatus().value()).isEqualTo(403);
        verifyNoInteractions(assignmentRepository, communityRepository, membershipPort, communityService);
    }

    @ParameterizedTest
    @EnumSource(value = CommunityRole.class, names = {"PROFESSOR", "GESTOR", "ADMIN"})
    @DisplayName("list is allowed for teaching staff, including GESTOR, and for ADMIN")
    void list_staffRole_isAllowed(final CommunityRole role) {
        callerHasRole(role);
        when(assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId)).thenReturn(List.of());

        assertThat(service.list(cohortId, ALL, caller).items()).isEmpty();
    }

    @Test
    @DisplayName("a service identity is rejected with 403 before touching any collaborator")
    void list_serviceIdentity_throwsAccessDenied() {
        final GatewayPrincipal serviceCaller = GatewayPrincipal.service("some-service", Set.of());

        assertThatThrownBy(() -> service.list(cohortId, ALL, serviceCaller))
                .isInstanceOfSatisfying(CommunityException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(403));
        verifyNoInteractions(assignmentRepository, membershipPort);
    }

    @Test
    @DisplayName("revoke resuelve el rol antes de abrir la transaccion y quita la membresia del cache despues (issue 111)")
    void revoke_resolvesTheRoleBeforeTheTransactionAndEvictsAfterIt() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        final CohortModeratorAssignmentEntity active = assignment(null, null);
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId))
                .thenReturn(List.of(active));

        service.revoke(cohortId, studentId, new RevokeModeratorRequest("motivo"), caller);

        final InOrder order = inOrder(permissionService, transactionTemplate, assignmentRepository, membershipPort);
        order.verify(permissionService).resolveRole(cohortId, new UserIdentity(callerId, Set.of()));
        order.verify(transactionTemplate).execute(any());
        order.verify(assignmentRepository).saveAll(List.of(active));
        order.verify(membershipPort).invalidateMembership(cohortId, studentId);
        verify(permissionService, org.mockito.Mockito.times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("revoke no abre la transaccion cuando el rol no puede asignar moderadores")
    void revoke_opensNoTransactionWithoutPermission() {
        callerHasRole(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.revoke(cohortId, studentId, new RevokeModeratorRequest("motivo"), caller))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(transactionTemplate);
    }

    @Test
    @DisplayName("revoke no quita la membresia del cache si la transaccion falla")
    void revoke_keepsTheCacheWhenTheTransactionFails() {
        callerHasRole(CommunityRole.PROFESSOR);
        when(transactionTemplate.execute(any())).thenThrow(new IllegalStateException("commit failed"));

        assertThatThrownBy(() -> service.revoke(cohortId, studentId, new RevokeModeratorRequest("motivo"), caller))
                .isInstanceOf(IllegalStateException.class);

        verify(membershipPort, never()).invalidateMembership(any(), any());
    }

    @Test
    @DisplayName("update resuelve el rol antes de abrir la transaccion y audita dentro de ella (issue 111)")
    void update_resolvesTheRoleBeforeTheTransaction() {
        callerHasRole(CommunityRole.PROFESSOR);
        transactionRuns();
        final CohortModeratorAssignmentEntity active = assignment(null, null);
        when(assignmentRepository.findByCohortIdAndStudentUserId(cohortId, studentId)).thenReturn(List.of(active));

        service.update(cohortId, studentId, new UpdateModeratorRequest(Instant.now().plus(3, ChronoUnit.DAYS), null),
                caller);

        final InOrder order = inOrder(permissionService, transactionTemplate, changeRepository, assignmentRepository);
        order.verify(permissionService).resolveRole(cohortId, new UserIdentity(callerId, Set.of()));
        order.verify(transactionTemplate).execute(any());
        order.verify(changeRepository).save(any(ModeratorExpirationChangeEntity.class));
        order.verify(assignmentRepository).save(active);
        verify(permissionService, org.mockito.Mockito.times(1)).resolveRole(any(), any());
    }

    @Test
    @DisplayName("update no abre la transaccion cuando el rol no puede asignar moderadores")
    void update_opensNoTransactionWithoutPermission() {
        callerHasRole(CommunityRole.STUDENT);

        assertThatThrownBy(() -> service.update(cohortId, studentId,
                new UpdateModeratorRequest(Instant.now().plus(3, ChronoUnit.DAYS), null), caller))
                .isInstanceOf(CommunityException.class);

        verifyNoInteractions(transactionTemplate, changeRepository);
    }
}
