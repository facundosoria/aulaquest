package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.PublicationRevisionStatus;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Journal of a publication freeze: the Motor definition digest a freeze was requested for and
 * what Tema 05 answered with. A CONFIRMED row is never rewritten.
 */
@Entity
@Table(name = "challenge_publication_revision")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengePublicationRevisionEntity {

    /** Row identifier. */
    @Id
    private UUID id;

    /** Challenge the freeze belongs to. */
    private UUID challengeId;

    /** Idempotency identity of the freeze request sent to Tema 05. */
    private UUID operationId;

    /** SHA-256 of the academic definition the freeze was requested for; null for LEGACY rows. */
    private String draftRevision;

    /** Freeze state. */
    @Enumerated(EnumType.STRING)
    private PublicationRevisionStatus status;

    /** Opaque publication identity returned by Tema 05; null until CONFIRMED. */
    private String publicationId;

    /** Opaque content revision returned by Tema 05; null until CONFIRMED. */
    private String practicalRevision;

    /** Practical {@code main} commit the freeze was confirmed against; null until CONFIRMED. */
    private String mainSha;

    /** Practical {@code tests} commit (zero sha when absent); null until CONFIRMED. */
    private String testsSha;

    /** Finalized ledger version the Practical refs belong to; null until CONFIRMED. */
    private UUID ledgerVersionId;

    /** Raw hash of the Practical composition document; null until CONFIRMED. */
    private String compositionSha256;

    /** Hash of the private evaluation, the grading source; null until CONFIRMED. */
    private String evaluationSha256;

    /** Time the freeze was recorded. */
    private LocalDateTime createdAt;

    /** Time Tema 05 confirmed the freeze; null until CONFIRMED. */
    private LocalDateTime confirmedAt;

    /** Time the challenge was published with this row; set once, null for every row it was not published with. */
    private LocalDateTime publishedAt;
}
