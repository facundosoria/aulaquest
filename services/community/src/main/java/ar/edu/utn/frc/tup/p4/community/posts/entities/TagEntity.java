package ar.edu.utn.frc.tup.p4.community.posts.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * JPA entity mapped to the tags table.
 */
@Entity
@Table(name = "tags")
@Getter
@Setter
@NoArgsConstructor
public class TagEntity {

    /** Unique identifier of the tag. */
    @Id
    private UUID id;

    /** Cohort to which this tag belongs. */
    @Column(name = "cohort_id", nullable = false)
    private UUID cohortId;

    /** Maximum character length for tag name. */
    public static final int MAX_TAG_LENGTH = 50;

    /** Display name of the tag. */
    @Column(name = "name", nullable = false, length = MAX_TAG_LENGTH)
    private String name;

    /** Normalized lowercase name. */
    @Column(name = "normalized_name", nullable = false, length = MAX_TAG_LENGTH)
    private String normalizedName;

    /** Usage count across posts. */
    @Column(name = "usage_count", nullable = false)
    private int usageCount;

    /** User who created the tag. */
    @Column(name = "created_by_user_id", nullable = false)
    private UUID createdByUserId;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
