package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorTranscriptRole;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * One ordered turn of the tutor transcript owned by an attempt.
 */
@Entity
@Table(name = "tutor_transcript_messages", uniqueConstraints =
        @UniqueConstraint(name = "uq_tutor_message_attempt_position", columnNames = {"attempt_id", "position"}))
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class TutorTranscriptMessageEntity {

    /** Transcript role maximum length. */
    private static final int ROLE_LENGTH = 16;

    /** Generated transcript message identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "message_id", updatable = false)
    private UUID id;

    /** Owning attempt. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "attempt_id", nullable = false)
    private AttemptEntity attempt;

    /** Speaker of this turn. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = ROLE_LENGTH)
    private TutorTranscriptRole role;

    /** Message content. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String content;

    /** Zero-based ordering position inside the attempt. */
    @Column(nullable = false)
    private long position;

    /** Persistence time. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
