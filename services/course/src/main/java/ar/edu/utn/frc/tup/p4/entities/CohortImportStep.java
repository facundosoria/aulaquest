package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One expected step of a course import, for example {@code challenge:d1}.
 */
@Entity
@Table(name = "cohort_import_step")
@Getter
@Setter
@NoArgsConstructor
@IdClass(CohortImportStepId.class)
public class CohortImportStep {

    /** Width of the service column. */
    private static final int SERVICE_LENGTH = 80;

    /** Width of the status column. */
    private static final int STATUS_LENGTH = 20;

    /** Width of the resource id: UUIDs, Theory numeric ids and Practical string ids. */
    private static final int RESOURCE_ID_LENGTH = 64;

    /** Width of the error code column. */
    private static final int ERROR_CODE_LENGTH = 120;

    /** Course import identifier. */
    @Id
    @Column(name = "import_id")
    private UUID importId;

    /** Step key. */
    @Id
    @Column(name = "step_key")
    private String stepKey;

    /** Service that runs the step. */
    @Column(nullable = false, length = SERVICE_LENGTH)
    private String service;

    /** Identifier created by the step, as text: not every service uses UUIDs. */
    @Column(name = "resource_id", length = RESOURCE_ID_LENGTH)
    private String resourceId;

    /** PENDING, COMPLETED, FAILED or SKIPPED. */
    @Column(nullable = false, length = STATUS_LENGTH)
    private String status;

    /** Stable error code when the step failed. */
    @Column(name = "error_code", length = ERROR_CODE_LENGTH)
    private String errorCode;

    /** Creation time. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Last update time. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
