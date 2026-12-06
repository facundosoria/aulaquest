package ar.edu.utn.frc.tup.p4.vpcr.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.util.UUID;

/** Persisted VPCR authoring aggregate. */
@Entity
@Table(name = "vpcr_content")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ReviewChallengeEntity {
    /** SHA-256 hash length. */
    private static final int HASH_LENGTH = 64;

    /** Database identifier. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Practical challenge identifier. */
    @Column(name = "challenge_id", nullable = false)
    @JsonProperty("challenge_id")
    private String challengeId;

    /** Challenge title. */
    @Column(nullable = false)
    private String title;

    /** Challenge description. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    /** Structured diff serialized as JSON. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String diff;

    /** Content lifecycle status. */
    @Column(nullable = false)
    @Builder.Default
    private String status = "DRAFT";

    /** Current version number. */
    @Column(name = "version_number", nullable = false)
    @JsonProperty("version_number")
    @Builder.Default
    private Integer versionNumber = 1;

    /** Content hash. */
    @Column(name = "content_hash", length = HASH_LENGTH)
    @JsonProperty("content_hash")
    private String contentHash;

    /** Optimistic locking version. */
    @Version
    @Column(name = "lock_version", nullable = false)
    @Builder.Default
    private Long lockVersion = 0L;
}
