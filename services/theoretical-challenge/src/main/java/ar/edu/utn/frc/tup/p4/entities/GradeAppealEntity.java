package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.AppealStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU122 - La apelacion del alumno a la nota de una pregunta abierta.
 *
 * <p>No guarda la nota de la pregunta: esa sigue en {@code evaluation_item} y cambia solo por la
 * recorreccion de HU34. Esta fila registra quien apelo, por que, con que puntaje, y como resolvio el
 * docente. El id es al azar para que el docente la vea sin saber de que alumno es (HU56, CI-75).</p>
 */
@Entity
@Table(name = "grade_appeal", schema = "teoricos")
@Getter
@NoArgsConstructor
public class GradeAppealEntity extends SoftDeletable {

    /** Longitud de un identificador del gateway, igual que {@code manual_correction.corrected_by}. */
    private static final int USER_ID_LENGTH = 64;

    /** Longitud de {@code status}, igual que {@code appeal_statuses.code}. */
    private static final int STATUS_LENGTH = 16;

    /** Precision de un puntaje sobre 100 (CI-69). */
    private static final int POINTS_PRECISION = 5;

    /** Los 2 decimales de CI-69. */
    private static final int POINTS_SCALE = 2;

    /** El identificador que ven el alumno y el docente; lo asigna la aplicacion. */
    @Id
    private UUID id;

    /** La pregunta apelada: la entrada de la cola de correccion de esa respuesta. */
    @Column(name = "manual_correction_id", nullable = false, updatable = false)
    private UUID manualCorrectionId;

    /** El alumno que apelo, tal como lo trajo el gateway. Nunca se le muestra al docente. */
    @Column(name = "student_id", nullable = false, updatable = false, length = USER_ID_LENGTH)
    private String studentId;

    /** Por que apela. */
    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;

    /** En que punto esta. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private AppealStatus status;

    /** El puntaje de la pregunta al apelar, sobre 100. */
    @Column(name = "previous_points", nullable = false, updatable = false, precision = POINTS_PRECISION,
            scale = POINTS_SCALE)
    private BigDecimal previousPoints;

    /** El puntaje nuevo; solo en {@link AppealStatus#MODIFIED}. */
    @Column(name = "new_points", precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal newPoints;

    /** La respuesta del docente, obligatoria al resolver. */
    @Column(name = "teacher_response")
    private String teacherResponse;

    /** El docente que resolvio. */
    @Column(name = "resolved_by", length = USER_ID_LENGTH)
    private String resolvedBy;

    /** Cuando apelo (CI-76). */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Cuando se resolvio (CI-76). */
    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /**
     * Crea una apelacion pendiente.
     *
     * @param appealId     el id al azar
     * @param correctionId la entrada de la cola de la pregunta apelada
     * @param student      el alumno del gateway
     * @param motive       el motivo
     * @param points       el puntaje al apelar
     * @param at           cuando apela
     */
    public GradeAppealEntity(final UUID appealId, final UUID correctionId, final String student, final String motive,
                             final BigDecimal points, final Instant at) {
        this.id = appealId;
        this.manualCorrectionId = correctionId;
        this.studentId = student;
        this.reason = motive;
        this.status = AppealStatus.PENDING;
        this.previousPoints = points;
        this.createdAt = at;
    }

    /**
     * Si todavia espera al docente.
     *
     * @return {@code true} en {@link AppealStatus#PENDING}
     */
    public boolean isPending() {
        return AppealStatus.PENDING == status;
    }

    /**
     * El docente mantiene la nota. Solo sobre una apelacion pendiente.
     *
     * @param teacher  quien resuelve
     * @param response su respuesta
     * @param at       cuando
     */
    public void uphold(final String teacher, final String response, final Instant at) {
        resolve(AppealStatus.UPHELD, null, teacher, response, at);
    }

    /**
     * El docente cambia la nota. Solo sobre una apelacion pendiente.
     *
     * @param points   el puntaje nuevo
     * @param teacher  quien resuelve
     * @param response su respuesta
     * @param at       cuando
     */
    public void modify(final BigDecimal points, final String teacher, final String response, final Instant at) {
        resolve(AppealStatus.MODIFIED, points, teacher, response, at);
    }

    private void resolve(final AppealStatus outcome, final BigDecimal points, final String teacher,
                         final String response, final Instant at) {
        if (!isPending()) {
            throw new IllegalStateException("la apelacion " + id + " ya fue resuelta");
        }
        this.status = outcome;
        this.newPoints = points;
        this.resolvedBy = teacher;
        this.teacherResponse = response;
        this.resolvedAt = at;
    }
}
