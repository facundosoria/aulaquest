package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

/**
 * Durable reservation of a readable repository name. One case-insensitive
 * namespace is shared by challenge templates and attempt repositories.
 */
@Entity
@Table(name = "repository_name_reservations", uniqueConstraints = {
        @UniqueConstraint(name = "uq_repository_reservation_owner",
                columnNames = {"reservation_kind", "owner_id"}),
        @UniqueConstraint(name = "uq_repository_reservation_ordinal",
                columnNames = {"reservation_kind", "practical_challenge_id", "student_id", "academic_ordinal"})
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class RepositoryNameReservationEntity implements Persistable<String> {

    /**
     * Kind of resource that owns the reservation.
     */
    public enum Kind {
        /** A challenge template repository. */
        TEMPLATE,
        /** A student attempt repository. */
        ATTEMPT
    }

    /** Maximum repository name length accepted by the provider. */
    private static final int NAME_LENGTH = 100;

    /** Storage width of the reservation kind. */
    private static final int KIND_LENGTH = 16;

    /** Storage width of the reservation owner id. */
    private static final int OWNER_LENGTH = 64;

    /** Storage width of a challenge id. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Maximum length of a GitHub login. */
    private static final int USERNAME_LENGTH = 39;

    /** Highest attempt ordinal allowed for one student in one challenge. */
    private static final int MAX_ATTEMPT_ORDINAL = 999;

    /** Tells Spring Data to INSERT a new reservation instead of merging its assigned key. */
    @Transient
    @Getter(AccessLevel.NONE)
    @Builder.Default
    private boolean isNewEntity = true;

    /** Lowercase unique key of the reserved name. */
    @Id
    @Column(name = "canonical_repository_name", nullable = false, updatable = false, length = NAME_LENGTH)
    private String canonicalRepositoryName;

    /** Reserved name with its original casing, used for the actual repository. */
    @Column(name = "repository_name", nullable = false, updatable = false, length = NAME_LENGTH)
    private String repositoryName;

    /** Kind of resource that owns the reservation. */
    @Enumerated(EnumType.STRING)
    @Column(name = "reservation_kind", nullable = false, updatable = false, length = KIND_LENGTH)
    private Kind kind;

    /** Trusted owner: challenge id for templates, attempt id for attempts. */
    @Column(name = "owner_id", nullable = false, updatable = false, length = OWNER_LENGTH)
    private String ownerId;

    /** Challenge that owns the reservation. */
    @Column(name = "practical_challenge_id", updatable = false, length = CHALLENGE_ID_LENGTH)
    private String practicalChallengeId;

    /** Student that owns an attempt reservation. */
    @Column(name = "student_id", updatable = false)
    private String studentId;

    /** Attempt ordinal, or null for a template reservation. */
    @Column(name = "academic_ordinal", updatable = false)
    private Integer academicOrdinal;

    /** Immutable normalized title captured when the template name was reserved. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "name_title_seed", updatable = false)
    private String titleSeed;

    /** Immutable lowercase professor login captured with the template name. */
    @Column(name = "professor_username_seed", updatable = false, length = USERNAME_LENGTH)
    private String usernameSeed;

    /** Instant the reservation was created. */
    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    /**
     * Canonical primary key of the reservation.
     * @return the lowercase canonical name
     */
    @Override
    public String getId() {
        return canonicalRepositoryName;
    }

    /**
     * Whether this reservation has not been persisted or loaded yet.
     * @return true for a new reservation
     */
    @Override
    public boolean isNew() {
        return isNewEntity;
    }

    /**
     * Marks the reservation as existing after persisting or loading it.
     */
    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNewEntity = false;
    }

    /**
     * Creates a template reservation.
     * @param repositoryName the candidate name
     * @param challengeId the owning challenge
     * @param titleSeed immutable normalized title
     * @param usernameSeed immutable lowercase professor login
     * @return the reservation
     */
    public static RepositoryNameReservationEntity template(String repositoryName, String challengeId,
            String titleSeed, String usernameSeed) {
        return RepositoryNameReservationEntity.builder()
                .canonicalRepositoryName(canonical(repositoryName))
                .repositoryName(requireText(repositoryName, "repositoryName"))
                .kind(Kind.TEMPLATE)
                .ownerId(requireText(challengeId, "challengeId"))
                .practicalChallengeId(challengeId)
                .titleSeed(requireText(titleSeed, "titleSeed"))
                .usernameSeed(requireText(usernameSeed, "usernameSeed"))
                .build();
    }

    /**
     * Creates an attempt reservation.
     * @param repositoryName the candidate name
     * @param attemptId the owning attempt
     * @param challengeId the owning challenge
     * @param studentId the owning student
     * @param ordinal the attempt ordinal
     * @return the reservation
     */
    public static RepositoryNameReservationEntity attempt(String repositoryName, String attemptId,
            String challengeId, String studentId, int ordinal) {
        if (ordinal < 1 || ordinal > MAX_ATTEMPT_ORDINAL) {
            throw new IllegalArgumentException("The attempt ordinal is invalid");
        }
        return RepositoryNameReservationEntity.builder()
                .canonicalRepositoryName(canonical(repositoryName))
                .repositoryName(requireText(repositoryName, "repositoryName"))
                .kind(Kind.ATTEMPT)
                .ownerId(requireText(attemptId, "attemptId"))
                .practicalChallengeId(requireText(challengeId, "challengeId"))
                .studentId(requireText(studentId, "studentId"))
                .academicOrdinal(ordinal)
                .build();
    }

    /**
     * Builds the case-insensitive unique key of a repository name.
     * @param repositoryName the actual name
     * @return its lowercase form
     */
    public static String canonical(String repositoryName) {
        return Objects.requireNonNull(repositoryName, "repositoryName").toLowerCase(Locale.ROOT);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("The " + field + " is required");
        }
        return value;
    }
}
