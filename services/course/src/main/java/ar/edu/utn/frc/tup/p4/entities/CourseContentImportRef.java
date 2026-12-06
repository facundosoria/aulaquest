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
 * Idempotency record of a material created through
 * {@code POST /course-cohorts/{id}/contents} on behalf of a course import:
 * one row per {@code (import_id, material_ref)}.
 */
@Entity
@Table(name = "course_content_import_ref")
@IdClass(CourseContentImportRefId.class)
@Getter
@Setter
@NoArgsConstructor
public class CourseContentImportRef {

    /** Width of a material ref. */
    private static final int REF_LENGTH = 32;

    /** Course import identifier. */
    @Id
    @Column(name = "import_id")
    private UUID importId;

    /** Material reference inside the import document. */
    @Id
    @Column(name = "material_ref", length = REF_LENGTH)
    private String materialRef;

    /** Content created for the material; set before the transaction commits. */
    @Column(name = "content_id")
    private UUID contentId;

    /** SHA-256 of the request, without credentials. */
    @Column(name = "request_hash", nullable = false, length = CohortImport.HASH_LENGTH)
    private String requestHash;

    /** User that created the content. */
    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    /** Creation time. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
