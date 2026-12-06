package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Recoverable state of a course JSON import: the canonical document, its hash
 * and the identifiers Courses created for each document reference.
 */
@Entity
@Table(name = "cohort_import")
@Getter
@Setter
@NoArgsConstructor
public class CohortImport {

    /** Width of a SHA-256 hexadecimal hash. */
    public static final int HASH_LENGTH = 64;

    /** Width of the status column. */
    private static final int STATUS_LENGTH = 20;

    /** Width of the worker id column. */
    private static final int WORKER_ID_LENGTH = 128;

    /** Width of the last error code column. */
    private static final int ERROR_CODE_LENGTH = 64;

    /** Waiting for a worker to claim it. */
    public static final String QUEUED = "QUEUED";

    /** Claimed by a worker; the course is being created. */
    public static final String CREATING = "CREATING";

    /** Course created; the frontend runs the remaining steps. */
    public static final String IN_PROGRESS = "IN_PROGRESS";

    /** Creation failed and will not be retried. */
    public static final String FAILED = "FAILED";

    /** Client-generated import identifier. */
    @Id
    @Column(name = "import_id")
    private UUID importId;

    /** Organization the import belongs to. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Cohort created by the import. */
    @Column(name = "cohort_id")
    private UUID cohortId;

    /** Subject used or created by the import. */
    @Column(name = "course_base_id")
    private UUID courseBaseId;

    /** Canonical validated document, stored as JSONB (V76). */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false)
    private Map<String, Object> payload;

    /** SHA-256 of the canonical document. */
    @Column(name = "payload_hash", nullable = false, length = HASH_LENGTH)
    private String payloadHash;

    /** QUEUED, CREATING, IN_PROGRESS, INCOMPLETE, COMPLETED or FAILED. */
    @Column(nullable = false, length = STATUS_LENGTH)
    private String status;

    /** Worker that claimed the creation, or null. */
    @Column(name = "locked_by", length = WORKER_ID_LENGTH)
    private String lockedBy;

    /** Lease of the worker, for recovering a crashed creation. */
    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    /** Last heartbeat of the worker. */
    @Column(name = "heartbeat_at")
    private LocalDateTime heartbeatAt;

    /** Creation attempts consumed. */
    @Column(nullable = false)
    private int attempts;

    /** Moment from which the queued creation can be retried. */
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;

    /** Stable code of the last creation failure. */
    @Column(name = "last_error_code", length = ERROR_CODE_LENGTH)
    private String lastErrorCode;

    /** Violations of a failed creation, so the client can explain it. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "violations")
    private List<CourseImportViolationDto> violations;

    /** Unit and section ref to section identifier. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "section_ids", nullable = false)
    private Map<String, String> sectionIds = new LinkedHashMap<>();

    /** Material ref to content identifier. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "material_ids", nullable = false)
    private Map<String, String> materialIds = new LinkedHashMap<>();

    /** User that created the import. */
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    /** Whether the creator may manage cohorts (GESTOR): the worker restores that role. */
    @Column(name = "creator_gestor", nullable = false)
    private Boolean creatorGestor = Boolean.FALSE;

    /**
     * Whether an AI agent created the import. The worker has no agent
     * context, so it is stored: an agent import whose steps are all done
     * by Courses ends COMPLETED at creation.
     */
    @Column(name = "created_by_agent", nullable = false)
    private Boolean createdByAgent = Boolean.FALSE;

    /** Creation time. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Last update time. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
