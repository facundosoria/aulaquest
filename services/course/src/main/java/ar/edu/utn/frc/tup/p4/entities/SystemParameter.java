package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Read-only view of a catalog entry of system_parameter, such as a final
 * academic status. The catalog is seeded by the migrations; the service only
 * reads it to validate the dynamic codes other entities store.
 */
@Entity
@Immutable
@Table(name = "system_parameter")
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SystemParameter {

    /** Category of the final academic statuses an enrollment can end with. */
    public static final String FINAL_ACADEMIC_STATUS = "FINAL_ACADEMIC_STATUS";

    /** Maximum allowed characters for the category and code columns. */
    public static final int MAX_CODE_LENGTH = 50;

    /** Maximum allowed characters for the name column. */
    public static final int MAX_NAME_LENGTH = 100;

    /** Primary key. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Catalog the entry belongs to. */
    @Column(nullable = false, length = MAX_CODE_LENGTH)
    private String category;

    /** Stable code stored by the entities that reference the catalog. */
    @Column(nullable = false, length = MAX_CODE_LENGTH)
    private String code;

    /** Human-readable name. */
    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    /** Creation timestamp, used to keep the catalog in its seeded order. */
    @Column(name = "created_datetime", nullable = false)
    private LocalDateTime createdDatetime;

    /** Whether the entry is still offered. */
    @Column(name = "is_active", nullable = false)
    private boolean active;
}
