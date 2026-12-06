package ar.edu.utn.frc.tup.p4.community.challenges.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity of the challenge_releases table: a challenge that is released in a cohort (D18).
 */
@Entity
@Table(name = "challenge_releases")
@IdClass(ChallengeReleaseId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeReleaseEntity {

    /** Course cohort in which the challenge is released. */
    @Id
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Released challenge. */
    @Id
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;

    /** Instant at which the release was recorded. */
    @Column(name = "released_at", nullable = false)
    private Instant releasedAt;
}
