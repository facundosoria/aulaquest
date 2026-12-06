package ar.edu.utn.frc.tup.p4.community.cohorts.entities;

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
 * Entidad JPA correspondiente a la tabla cohort_communities.
 */
@Entity
@Table(name = "cohort_communities")
@Getter
@Setter
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CohortCommunityEntity {

    /** Identificador unico de la entidad. */
    @Id
    private UUID id;

    /** Identificador de la cohorte asociada. */
    @Column(name = "cohort_id", nullable = false, unique = true)
    private UUID cohortId;

    /** Organization that owns the cohort. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;

    /** Identificador del curso base al que pertenece la cohorte. */
    @Column(name = "course_base_id", nullable = false)
    private UUID courseBaseId;

    /** Nombre descriptivo de la comunidad de cohorte. */
    @Column(name = "name", nullable = false)
    private String name;

    /** Estado de la comunidad (ACTIVE o READ_ONLY). */
    @Column(name = "status", nullable = false)
    private String status;

    /** Momento de creacion de la comunidad. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** Momento del archivado (paso a READ_ONLY); null mientras siga activa. */
    @Column(name = "archived_at")
    private Instant archivedAt;

    /** True while READ_ONLY because an administrator archived it; the course archive then releases (D18). */
    @Column(name = "archived_by_admin", nullable = false)
    private boolean archivedByAdmin;

    /**
     * Creates a cohort community with its owning organization.
     * @param pId community identifier
     * @param pCohortId course cohort identifier
     * @param pOrganizationId owner organization
     * @param pCourseBaseId parent course identifier
     * @param pName display name
     * @param pStatus initial community status
     */
    public CohortCommunityEntity(final UUID pId, final UUID pCohortId, final UUID pOrganizationId,
            final UUID pCourseBaseId, final String pName, final String pStatus) {
        this.id = pId;
        this.cohortId = pCohortId;
        this.organizationId = pOrganizationId;
        this.courseBaseId = pCourseBaseId;
        this.name = pName;
        this.status = pStatus;
    }

    /**
     * Comprueba si la comunidad se encuentra en modo solo lectura.
     *
     * @return true si el estado es READ_ONLY
     */
    public boolean isReadOnly() {
        return "READ_ONLY".equalsIgnoreCase(status);
    }
}
