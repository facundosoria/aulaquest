package ar.edu.utn.frc.tup.p4.community.cohorts.services;

import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AssignModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorAssignmentResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.RevokeModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.UpdateModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.CohortModeratorAssignmentEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.entities.ModeratorExpirationChangeEntity;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortCommunityJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.CohortModeratorAssignmentJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.repositories.ModeratorExpirationChangeJpaRepository;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortAccessGuard;
import ar.edu.utn.frc.tup.p4.community.cohorts.security.CohortPermission;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.CommunityActivityPublisher;
import ar.edu.utn.frc.tup.p4.community.integration.users.AuthorSummary;
import ar.edu.utn.frc.tup.p4.community.integration.users.UserDisplayNames;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Management of student moderators (HU-C1.3): lists, assigns and revokes the
 * assignments of a cohort. Only roles with {@code can_assign_moderators} may
 * use it.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CohortModeratorService {

    /** Wire role a user must hold in the cohort to become a moderator. */
    private static final String STUDENT_ROLE = "STUDENT";

    /** Nanoseconds used to round to PostgreSQL timestamp precision. */
    private static final int HALF_MICROSECOND_NANOS = 500;

    /** Lifecycle notification publisher. */
    private final CommunityActivityPublisher notifications;

    /** Authorization guard of the cohort. */
    private final CohortAccessGuard accessGuard;

    /** Remote membership port, used to check that the target is a student. */
    private final CohortMembershipPort membershipPort;

    /** Provisions the community the assignments hang from. */
    private final CohortCommunityService communityService;

    /** Community persistence, used to serialize assignments per cohort. */
    private final CohortCommunityJpaRepository communityRepository;

    /** Moderator assignment persistence. */
    private final CohortModeratorAssignmentJpaRepository assignmentRepository;

    /** Transaction template for the check-then-insert of an assignment. */
    private final TransactionTemplate transactionTemplate;

    /** Audit of the moves of an assignment's expiration. */
    private final ModeratorExpirationChangeJpaRepository changeRepository;

    /** Names of the designated students, resolved in batch. */
    private final UserDisplayNames displayNames;

    /** Longest designation in days; zero or less means no limit. */
    private final long maxDurationDays;

    /**
     * Constructs the service with its collaborators.
     *
     * @param pAccessGuard authorization guard
     * @param pMembershipPort cohort membership port
     * @param pCommunityService community provisioning
     * @param pCommunityRepository cohort community repository
     * @param pAssignmentRepository moderator assignment repository
     * @param pNotifications lifecycle notification publisher
     * @param pTransactionTemplate transaction template
     * @param pChangeRepository audit of the moves of an expiration
     * @param pDisplayNames batch resolver of the student names
     * @param pMaxDurationDays longest designation in days; zero means no limit
     */
    public CohortModeratorService(final CohortAccessGuard pAccessGuard,
                                  final CohortMembershipPort pMembershipPort,
                                  final CohortCommunityService pCommunityService,
                                  final CohortCommunityJpaRepository pCommunityRepository,
                                  final CohortModeratorAssignmentJpaRepository pAssignmentRepository,
                                  final CommunityActivityPublisher pNotifications,
                                  final TransactionTemplate pTransactionTemplate,
                                  final ModeratorExpirationChangeJpaRepository pChangeRepository,
                                  final UserDisplayNames pDisplayNames,
                                  @Value("${app.moderators.max-duration-days:0}") final long pMaxDurationDays) {
        this.notifications = pNotifications;
        this.changeRepository = pChangeRepository;
        this.displayNames = pDisplayNames;
        this.maxDurationDays = pMaxDurationDays;
        this.accessGuard = pAccessGuard;
        this.membershipPort = pMembershipPort;
        this.communityService = pCommunityService;
        this.communityRepository = pCommunityRepository;
        this.assignmentRepository = pAssignmentRepository;
        this.transactionTemplate = pTransactionTemplate;
    }

    /**
     * Lists one page of the active and historical assignments of the cohort. Like the reports
     * tray, the search also matches the resolved names and the dates as the front shows them,
     * so the history is filtered, sorted and cut into pages after the query, in memory. The
     * role is a call to tpi-course, so it is resolved with no transaction open.
     *
     * @param cohortId cohort to list
     * @param request validated filters, order and pagination
     * @param caller gateway identity of the caller
     * @return the page, the total matching the filters and the students with a valid assignment
     */
    public ModeratorPageResponse list(final UUID cohortId, final ModeratorListRequest request,
                                      final GatewayPrincipal caller) {
        accessGuard.require(cohortId, caller, CohortPermission.ASSIGN_MODERATORS);
        final Instant now = Instant.now();
        final Map<UUID, List<ModeratorExpirationChangeEntity>> changes = changeRepository
                .findByCohortIdOrderByChangedAtAsc(cohortId).stream()
                .collect(Collectors.groupingBy(ModeratorExpirationChangeEntity::getAssignmentId));
        final List<CohortModeratorAssignmentEntity> assignments =
                assignmentRepository.findByCohortIdOrderByAssignedAtDesc(cohortId);
        // One lookup for every student, assigner and revoker of the cohort.
        final Map<UUID, AuthorSummary> names = displayNames.resolve(peopleOf(assignments));
        final List<ModeratorAssignmentResponse> matched = ModeratorHistoryFilter.apply(assignments.stream()
                .map(assignment -> withNames(assignment, now,
                        changes.getOrDefault(assignment.getId(), List.of()), names))
                .toList(), request);
        final List<UUID> activeStudents = assignments.stream()
                .filter(assignment -> assignment.isActiveAt(now))
                .map(CohortModeratorAssignmentEntity::getStudentUserId)
                .distinct()
                .toList();
        final int from = Math.min(request.page() * request.size(), matched.size());
        final int to = Math.min(from + request.size(), matched.size());
        return new ModeratorPageResponse(matched.subList(from, to), request.page(), request.size(),
                matched.size(), activeStudents);
    }


    /**
     * Designates a student of the cohort as moderator. The target must be a
     * STUDENT of the cohort (422) without a valid assignment (409). The cohort
     * community row is locked while checking and inserting, so two concurrent
     * requests cannot both pass: the schema has no unique index to stop them.
     * Evicts the cached membership of the student once the insert committed.
     *
     * @param cohortId cohort of the assignment
     * @param request student, optional reason and expiration
     * @param caller gateway identity of the designating teacher or admin
     * @return the created assignment
     */
    public ModeratorAssignmentResponse assign(final UUID cohortId, final AssignModeratorRequest request,
                                              final GatewayPrincipal caller) {
        accessGuard.require(cohortId, caller, CohortPermission.ASSIGN_MODERATORS);
        requireWithinMaxDuration(request.expiresAt());
        final UUID studentId = request.studentUserId();
        requireStudent(cohortId, studentId);
        communityService.ensureProvisioned(cohortId);

        final Instant now = Instant.now();
        final CohortModeratorAssignmentEntity saved = transactionTemplate.execute(status -> {
            // Row lock serialises concurrent assigns: no unique index backs the duplicate check.
            communityRepository.findByCohortIdForUpdate(cohortId)
                    .orElseThrow(() -> CommunityException.notFound("Comunidad de cohorte no encontrada"));
            if (assignmentRepository.existsActiveModeratorAssignment(cohortId, studentId, now)) {
                throw CommunityException.conflict("El alumno ya es moderador vigente de la cohorte");
            }
            final CohortModeratorAssignmentEntity assignment = new CohortModeratorAssignmentEntity();
            assignment.setId(UUID.randomUUID());
            assignment.setCohortId(cohortId);
            assignment.setStudentUserId(studentId);
            assignment.setAssignedByUserId(caller.userId());
            assignment.setAssignedAt(now);
            assignment.setExpiresAt(request.expiresAt());
            assignment.setReason(trimmedOrNull(request.reason()));
            final CohortModeratorAssignmentEntity stored = assignmentRepository.saveAndFlush(assignment);
            notifications.moderatorChanged(stored, "ASSIGNED", null, caller.userId());
            return stored;
        });
        // Moderator status is read from the database on every request, so the
        // only cache in the role path is the tpi-course membership one.
        membershipPort.invalidateMembership(cohortId, studentId);
        return withNames(saved, now, List.of());
    }

    /**
     * Moves the expiration of the valid assignment of a student and, when one is
     * given, replaces its reason. The assignment keeps a single row; who moved
     * the expiration, when, and the previous and new values are audited in
     * {@code moderator_expiration_changes}. Fails with 404 when the student has no
     * valid assignment: an expired or revoked one is replaced by designating again.
     * The role is a call to tpi-course, so it is resolved before the write transaction opens.
     *
     * @param cohortId cohort of the assignment
     * @param studentUserId student whose assignment is updated
     * @param request new expiration and optional reason
     * @param caller gateway identity of the updating teacher or admin
     * @return the updated assignment with its history of expirations
     */
    public ModeratorAssignmentResponse update(final UUID cohortId, final UUID studentUserId,
                                              final UpdateModeratorRequest request, final GatewayPrincipal caller) {
        accessGuard.require(cohortId, caller, CohortPermission.ASSIGN_MODERATORS);
        requireWithinMaxDuration(request.expiresAt());
        final Instant now = Instant.now();
        final CohortModeratorAssignmentEntity moved = transactionTemplate.execute(
                status -> moveExpiration(cohortId, studentUserId, request, caller, now));
        // The names are a call to users-service: resolved once the write transaction closed.
        return withNames(moved, now, changeRepository.findByCohortIdOrderByChangedAtAsc(cohortId).stream()
                .filter(found -> found.getAssignmentId().equals(moved.getId()))
                .toList());
    }

    private CohortModeratorAssignmentEntity moveExpiration(final UUID cohortId, final UUID studentUserId,
                                                           final UpdateModeratorRequest request,
                                                           final GatewayPrincipal caller, final Instant now) {
        communityRepository.findByCohortIdForUpdate(cohortId);
        final CohortModeratorAssignmentEntity current = assignmentRepository
                .findByCohortIdAndStudentUserId(cohortId, studentUserId).stream()
                .filter(assignment -> assignment.isActiveAt(now))
                .max(Comparator.comparing(CohortModeratorAssignmentEntity::getAssignedAt))
                .orElseThrow(() -> CommunityException.notFound(
                        "El alumno no tiene una designacion de moderador vigente"));

        final Instant previousExpiration = current.getExpiresAt();
        final ModeratorExpirationChangeEntity change = new ModeratorExpirationChangeEntity();
        change.setId(UUID.randomUUID());
        change.setAssignmentId(current.getId());
        change.setCohortId(cohortId);
        change.setChangedByUserId(caller.userId());
        change.setChangedAt(now);
        change.setPreviousExpiresAt(current.getExpiresAt());
        change.setNewExpiresAt(request.expiresAt());
        changeRepository.save(change);

        current.setExpiresAt(request.expiresAt());
        final String reason = trimmedOrNull(request.reason());
        if (reason != null) {
            current.setReason(reason);
        }
        assignmentRepository.save(current);
        if (!Objects.equals(databasePrecision(previousExpiration), databasePrecision(current.getExpiresAt()))) {
            notifications.moderatorChanged(current, "EXPIRATION_CHANGED", previousExpiration, caller.userId());
        }
        return current;
    }

    /**
     * Revokes the valid assignment of a student, stamping who and when. Fails
     * with 404 when the student has no valid assignment. Evicts the cached
     * membership of the student once the revocation committed. The role is a call to
     * tpi-course, so it is resolved before the write transaction opens.
     *
     * @param cohortId cohort of the assignment
     * @param studentUserId student whose assignment is revoked
     * @param request revocation reason
     * @param caller gateway identity of the revoking teacher or admin
     */
    public void revoke(final UUID cohortId, final UUID studentUserId, final RevokeModeratorRequest request,
                       final GatewayPrincipal caller) {
        accessGuard.require(cohortId, caller, CohortPermission.ASSIGN_MODERATORS);
        transactionTemplate.execute(status -> revokeActive(cohortId, studentUserId, request, caller));
        membershipPort.invalidateMembership(cohortId, studentUserId);
    }

    private int revokeActive(final UUID cohortId, final UUID studentUserId, final RevokeModeratorRequest request,
                             final GatewayPrincipal caller) {
        communityRepository.findByCohortIdForUpdate(cohortId);
        final Instant now = Instant.now();
        final List<CohortModeratorAssignmentEntity> active = assignmentRepository
                .findByCohortIdAndStudentUserId(cohortId, studentUserId).stream()
                .filter(assignment -> assignment.isActiveAt(now))
                .toList();
        if (active.isEmpty()) {
            throw CommunityException.notFound("El alumno no tiene una designacion de moderador vigente");
        }
        final String reason = request.revocationReason().trim();
        active.forEach(assignment -> {
            assignment.setRevokedAt(now);
            assignment.setRevokedByUserId(caller.userId());
            assignment.setRevocationReason(reason);
        });
        assignmentRepository.saveAll(active);
        notifications.moderatorChanged(active.getFirst(), "REVOKED", null, caller.userId());
        return active.size();
    }

    // With a limit set, a designation needs an expiration and cannot go past it (422).
    private void requireWithinMaxDuration(final Instant expiresAt) {
        if (maxDurationDays <= 0) {
            return;
        }
        if (expiresAt == null) {
            throw CommunityException.validationFailed(
                    "expires_at es obligatorio: las designaciones duran como maximo " + maxDurationDays + " dias");
        }
        if (expiresAt.isAfter(Instant.now().plus(Duration.ofDays(maxDurationDays)))) {
            throw CommunityException.validationFailed(
                    "expires_at supera el maximo de " + maxDurationDays + " dias para una designacion");
        }
    }


    // Resolves the names of one assignment: a single lookup for its three people.
    private ModeratorAssignmentResponse withNames(final CohortModeratorAssignmentEntity assignment,
                                                  final Instant now,
                                                  final List<ModeratorExpirationChangeEntity> changes) {
        return withNames(assignment, now, changes, displayNames.resolve(peopleOf(List.of(assignment))));
    }

    private static ModeratorAssignmentResponse withNames(final CohortModeratorAssignmentEntity assignment,
                                                         final Instant now,
                                                         final List<ModeratorExpirationChangeEntity> changes,
                                                         final Map<UUID, AuthorSummary> names) {
        final UUID revokedBy = assignment.getRevokedByUserId();
        final ModeratorAssignmentResponse.ModeratorNames people = new ModeratorAssignmentResponse.ModeratorNames(
                nameIn(names, assignment.getStudentUserId()),
                nameIn(names, assignment.getAssignedByUserId()),
                revokedBy == null ? null : nameIn(names, revokedBy));
        return ModeratorAssignmentResponse.from(assignment, now, changes, people);
    }

    private static Set<UUID> peopleOf(final Collection<CohortModeratorAssignmentEntity> assignments) {
        return assignments.stream()
                .flatMap(assignment -> Stream.of(assignment.getStudentUserId(), assignment.getAssignedByUserId(),
                        assignment.getRevokedByUserId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private static String nameIn(final Map<UUID, AuthorSummary> names, final UUID userId) {
        return names.getOrDefault(userId, AuthorSummary.named(UserDisplayNames.FALLBACK)).displayName();
    }
    private void requireStudent(final UUID cohortId, final UUID studentId) {
        final boolean student = membershipPort.findRole(cohortId, studentId)
                .filter(STUDENT_ROLE::equalsIgnoreCase)
                .isPresent();
        if (!student) {
            throw CommunityException.validationFailed("El usuario indicado no es alumno de la cohorte");
        }
    }

    private static String trimmedOrNull(final String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static Instant databasePrecision(final Instant value) {
        // PostgreSQL rounds timestamp fractions to microseconds; replaying the same
        // request must not turn that storage precision into a new date-change notice.
        return value == null ? null
                : value.plusNanos(HALF_MICROSECOND_NANOS).truncatedTo(ChronoUnit.MICROS);
    }
}
