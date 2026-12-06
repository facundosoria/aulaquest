package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/**
 * HU51 (CI-54): la proyeccion local de una cohorte archivada por Cursos (Tema 02).
 *
 * <p>Se llena con {@code COURSE_COHORT_ARCHIVED} de {@code courses.events}. Solo se guarda lo que hace
 * falta para rechazar la edicion: que la cohorte esta archivada y desde cuando. Es eventual: entre el
 * archivado en Cursos y la llegada del evento una edicion todavia pasa (riesgo aceptado por la HU).</p>
 */
@Entity
@Table(name = "course_cohort_state", schema = "teoricos")
@IdClass(CourseCohortStateEntity.Key.class)
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class CourseCohortStateEntity extends SoftDeletable {

    /** La cohorte de Cursos. */
    @Id
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /**
     * HU112: the organization of the cohort, the one of the local rows that use it (or the one the event
     * asserted when none does yet). The archive only blocks contents of this organization, and it is part of the
     * key: an archive projected for one organization never stops the archive of another from being projected.
     */
    @Id
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cuando Cursos la archivo, segun el evento. */
    @Column(name = "archived_at", nullable = false)
    private Instant archivedAt;

    /** Cuando llego el evento, en UTC. */
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    /**
     * HU112 - The key of a projected archive: the cohort and the organization it was projected for.
     *
     * @param courseCohortId the cohort
     * @param organizationId its organization
     */
    public record Key(UUID courseCohortId, UUID organizationId) implements Serializable {
    }
}
