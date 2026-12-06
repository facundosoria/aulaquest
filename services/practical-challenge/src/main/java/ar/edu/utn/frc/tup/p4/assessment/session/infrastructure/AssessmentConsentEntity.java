package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * The consent a student accepted when linking the app (SES-004). It is kept for
 * the attempt, so the version and the text hash can be retrieved later. The
 * session is a plain column: the consent is inserted before the session.
 */
@Entity
@Table(name = "assessment_consents",
        uniqueConstraints = @UniqueConstraint(name = "uq_consent_session", columnNames = "session_id"),
        indexes = @Index(name = "idx_consent_attempt", columnList = "attempt_id"))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AssessmentConsentEntity {

    /** Maximum length of an attempt identifier. */
    private static final int ID_LENGTH = 36;

    /** Maximum length of a consent version. */
    private static final int VERSION_LENGTH = 64;

    /** Maximum length of a text hash. */
    private static final int HASH_LENGTH = 128;

    /** Generated identifier of the consent. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "consent_id", updatable = false)
    private UUID id;

    /** Session the consent was given for. */
    @Column(name = "session_id", nullable = false, updatable = false)
    private UUID sessionId;

    /** Attempt the consent covers. */
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;

    /** Student who accepted. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private String studentId;

    /** Version of the consent text. */
    @Column(name = "consent_version", nullable = false, updatable = false, length = VERSION_LENGTH)
    private String consentVersion;

    /** Moment the student accepted it, as reported by the app. */
    @Column(name = "accepted_at", nullable = false, updatable = false)
    private Instant acceptedAt;

    /** Hash of the consent text the student saw. */
    @Column(name = "text_hash", nullable = false, updatable = false, length = HASH_LENGTH)
    private String textHash;

    /** Moment the server recorded it. */
    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;
}
