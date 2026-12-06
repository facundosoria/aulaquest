package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity;
import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity.Kind;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.RepositoryNameReservationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOrdinalExhaustedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidRepositoryNameException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reserves readable repository names in one durable, case-insensitive
 * namespace shared by challenge templates and attempt repositories.
 */
@Service
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class RepositoryNamingService {

    /** Highest attempt ordinal allowed for one student in one challenge. */
    private static final int MAX_ATTEMPT_ORDINAL = 999;

    /** Bound of the collision retries for a template name. */
    private static final int MAX_TEMPLATE_CANDIDATES = 10_000;

    /** Safe message used when a challenge has no template reservation to advance. */
    private static final String RESERVATION_MISSING = "The challenge has no repository name reservation";

    /** Durable reservations shared by templates and attempts. */
    private final RepositoryNameReservationJpaRepository reservations;

    /** Challenges that own template reservations and attempt ordinals. */
    private final PracticalChallengeJpaRepository challenges;

    /** Per-candidate transaction used to survive unique-constraint races. */
    private final TransactionTemplate requiresNew;

    /**
     * Creates the naming service.
     * @param reservationRepository durable name reservations
     * @param challengeRepository challenge repository
     * @param transactions transaction manager
     */
    public RepositoryNamingService(RepositoryNameReservationJpaRepository reservationRepository,
            PracticalChallengeJpaRepository challengeRepository, PlatformTransactionManager transactions) {
        this.reservations = reservationRepository;
        this.challenges = challengeRepository;
        this.requiresNew = new TransactionTemplate(transactions);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Reserves the first free readable name for a challenge template.
     * @param challengeId the owning challenge
     * @param title the challenge title
     * @param professorGithubUsername the professor GitHub login
     * @return the reserved name, idempotently for the same challenge
     */
    public String reserveTemplateName(String challengeId, String title, String professorGithubUsername) {
        Optional<RepositoryNameReservationEntity> existing = existingTemplate(challengeId);
        if (existing.isPresent()) {
            return existing.get().getRepositoryName();
        }
        String titleSeed = ChallengeRepositorySlug.titleSeed(title);
        String usernameSeed = ChallengeRepositorySlug.normalizedUsername(professorGithubUsername);
        for (int ordinal = 1; ordinal <= MAX_TEMPLATE_CANDIDATES; ordinal++) {
            int candidateOrdinal = ordinal;
            try {
                String reserved = requiresNew.execute(
                        status -> tryReserveTemplate(challengeId, titleSeed, usernameSeed, candidateOrdinal));
                if (reserved != null) {
                    return reserved;
                }
            } catch (DataIntegrityViolationException collision) {
                Optional<RepositoryNameReservationEntity> concurrent = existingTemplate(challengeId);
                if (concurrent.isPresent()) {
                    return concurrent.get().getRepositoryName();
                }
            }
        }
        throw new InvalidRepositoryNameException("No free template repository name is available");
    }

    /**
     * Advances a non-materialized template reservation to the next free
     * candidate and persists the advanced slug together with the reservation in
     * one transaction. The immutable title and login seeds are read from the
     * reservation, never from mutable request data. A materialized challenge is
     * never renamed.
     * @param challengeId the owning challenge
     * @param unavailableNames names already used in the Git provider
     * @return the advanced reservation, or the current one when it became free
     */
    @Transactional
    public String reserveNextTemplateName(String challengeId, Collection<String> unavailableNames) {
        Set<String> unavailable = canonicalSet(unavailableNames);
        PracticalChallengeEntity challenge = challenges.findByIdForUpdate(challengeId)
                .orElseThrow(() -> new InvalidRepositoryNameException("The challenge does not exist"));
        RepositoryNameReservationEntity current = existingTemplate(challengeId)
                .orElseThrow(() -> new InvalidRepositoryNameException(RESERVATION_MISSING));
        if (challenge.getProvisioningStatus() != ProvisioningStatus.PROVISIONING
                || !current.getRepositoryName().equals(challenge.getRepositorySlug())) {
            throw new RepositoryConflictException(
                    "The template repository name is already materialized and cannot change");
        }
        if (!unavailable.contains(current.getCanonicalRepositoryName())) {
            return current.getRepositoryName();
        }
        String reserved = null;
        for (int ordinal = 1; reserved == null && ordinal <= MAX_TEMPLATE_CANDIDATES; ordinal++) {
            String candidate = ChallengeRepositorySlug.templateName(
                    current.getTitleSeed(), current.getUsernameSeed(), ordinal);
            String canonical = RepositoryNameReservationEntity.canonical(candidate);
            if (unavailable.contains(canonical) || reservations.existsByCanonicalRepositoryName(canonical)) {
                continue;
            }
            try {
                reservations.delete(current);
                reservations.flush();
                reservations.saveAndFlush(RepositoryNameReservationEntity.template(
                        candidate, challengeId, current.getTitleSeed(), current.getUsernameSeed()));
            } catch (DataIntegrityViolationException collision) {
                throw new RepositoryConflictException(
                        "The template repository name was reserved concurrently", collision);
            }
            challenge.recordRepositorySlug(candidate);
            reserved = candidate;
        }
        if (reserved == null) {
            throw new InvalidRepositoryNameException("No free template repository name is available");
        }
        return reserved;
    }

    /**
     * Reserves the exact immutable name of a student attempt. The challenge row
     * lock serializes ordinal allocation for the same challenge without locking
     * a whole cohort.
     * @param attemptId the owning attempt
     * @param challengeId the owning challenge
     * @param studentId the owning student
     * @param studentLegajo the authoritative legajo, case preserved
     * @return the reserved name, idempotently for the same attempt
     */
    @Transactional
    public AttemptRepositoryName reserveAttemptName(String attemptId, String challengeId, String studentId,
            String studentLegajo) {
        PracticalChallengeEntity challenge = challenges.findByIdForUpdate(challengeId)
                .orElseThrow(() -> new InvalidRepositoryNameException("The challenge does not exist"));
        String templateSlug = challenge.getRepositorySlug();
        if (templateSlug == null || templateSlug.isBlank()) {
            throw new InvalidRepositoryNameException("The challenge has no readable repository slug");
        }
        Optional<RepositoryNameReservationEntity> existing = reservations.findByKindAndOwnerId(Kind.ATTEMPT, attemptId);
        if (existing.isPresent()) {
            return replayAttempt(existing.get(), challengeId, studentId, templateSlug, studentLegajo);
        }
        if (studentId == null || studentId.isBlank()) {
            throw new InvalidRepositoryNameException("The attempt has no student identity");
        }
        Integer maxOrdinal = reservations.findMaxAcademicOrdinal(Kind.ATTEMPT, challengeId, studentId);
        int ordinal = maxOrdinal == null ? 1 : maxOrdinal + 1;
        if (ordinal > MAX_ATTEMPT_ORDINAL) {
            throw new AttemptOrdinalExhaustedException(
                    "The student exhausted the attempt repository names of this challenge");
        }
        AttemptRepositoryName name = AttemptRepositoryName.of(templateSlug, studentLegajo, ordinal);
        if (reservations.existsByCanonicalRepositoryName(RepositoryNameReservationEntity.canonical(name.name()))) {
            log.warn("ATTEMPT_NAME_RESERVED name={} challenge={} student={} ordinal={}", name.name(), challengeId,
                    studentId, ordinal);
            throw new RepositoryConflictException("The attempt repository name is already reserved");
        }
        try {
            reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(
                    name.name(), attemptId, challengeId, studentId, ordinal));
        } catch (DataIntegrityViolationException collision) {
            throw new RepositoryConflictException("The attempt repository name is already reserved", collision);
        }
        return name;
    }

    private String tryReserveTemplate(String challengeId, String titleSeed, String usernameSeed, int ordinal) {
        Optional<RepositoryNameReservationEntity> existing = existingTemplate(challengeId);
        if (existing.isPresent()) {
            return existing.get().getRepositoryName();
        }
        String candidate = ChallengeRepositorySlug.templateName(titleSeed, usernameSeed, ordinal);
        if (reservations.existsByCanonicalRepositoryName(RepositoryNameReservationEntity.canonical(candidate))) {
            return null;
        }
        reservations.saveAndFlush(RepositoryNameReservationEntity.template(
                candidate, challengeId, titleSeed, usernameSeed));
        return candidate;
    }

    private AttemptRepositoryName replayAttempt(RepositoryNameReservationEntity existing, String challengeId,
            String studentId, String templateSlug, String studentLegajo) {
        if (!Objects.equals(existing.getPracticalChallengeId(), challengeId)
                || !Objects.equals(existing.getStudentId(), studentId)
                || existing.getAcademicOrdinal() == null) {
            throw new RepositoryConflictException("The attempt repository reservation belongs to another owner");
        }
        AttemptRepositoryName expected;
        try {
            expected = AttemptRepositoryName.of(templateSlug, studentLegajo, existing.getAcademicOrdinal());
        } catch (InvalidRepositoryNameException invalid) {
            throw new RepositoryConflictException("The attempt repository reservation is inconsistent", invalid);
        }
        if (!expected.name().equalsIgnoreCase(existing.getRepositoryName())) {
            throw new RepositoryConflictException("The attempt repository reservation is inconsistent");
        }
        return new AttemptRepositoryName(existing.getRepositoryName(), expected.ordinal());
    }

    private Optional<RepositoryNameReservationEntity> existingTemplate(String challengeId) {
        return reservations.findByKindAndOwnerId(Kind.TEMPLATE, challengeId);
    }

    private static Set<String> canonicalSet(Collection<String> names) {
        if (names == null) {
            return Set.of();
        }
        return names.stream()
                .filter(Objects::nonNull)
                .map(name -> name.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }
}
