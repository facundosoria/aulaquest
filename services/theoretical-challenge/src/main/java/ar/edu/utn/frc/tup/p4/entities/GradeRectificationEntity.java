package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU54 - Asiento inmutable de una rectificacion: el cambio de una nota que el motor ya tenia
 * (contrato G04-Motor v0.4, §4.2).
 *
 * <p>Su id es el {@code audit_id} de {@code CHALLENGE_GRADE_RECTIFIED} y del snapshot de
 * {@code /correction}. Como {@link CorrectionHistoryEntity}, no extiende {@link SoftDeletable}: un
 * asiento de auditoria no se da de baja ni se modifica (HU34-CA3). El detalle de cada pregunta
 * manual sigue en {@code correction_history}; este asiento es el del intento.</p>
 *
 * <p>CI-69: notas con 2 decimales de 0 a 100. CI-76: Instant y timestamptz.</p>
 */
@Entity
@Table(name = "grade_rectification", schema = "teoricos")
@Immutable
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class GradeRectificationEntity {

    /** Longitud del origen, igual que la columna. */
    private static final int ORIGIN_LENGTH = 30;

    /** Longitud del actor, igual que {@code correction_history.teacher_id}. */
    private static final int ACTOR_LENGTH = 64;

    /** Precision de las notas segun CI-69. */
    private static final int GRADE_PRECISION = 5;

    /** Escala de las notas segun CI-69. */
    private static final int GRADE_SCALE = 2;

    /** El {@code audit_id}: lo asigna la aplicacion para poder ponerlo en el evento. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** La evaluacion rectificada. */
    @Column(name = "evaluation_id", nullable = false, updatable = false)
    private UUID evaluationId;

    /** La revision academica que crea este asiento; empieza en 2. */
    @Column(name = "grade_revision", nullable = false, updatable = false)
    private int gradeRevision;

    /** La nota que tenia el motor antes de este cambio. */
    @Column(name = "previous_grade", nullable = false, updatable = false,
            precision = GRADE_PRECISION, scale = GRADE_SCALE)
    private BigDecimal previousGrade;

    /** La nota nueva. */
    @Column(name = "new_grade", nullable = false, updatable = false, precision = GRADE_PRECISION, scale = GRADE_SCALE)
    private BigDecimal newGrade;

    /** Que origino el cambio: el recalculo de HU53 o un profesor. */
    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, updatable = false, length = ORIGIN_LENGTH)
    private RectificationOrigin origin;

    /** El motivo, obligatorio. */
    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;

    /** Quien origino el cambio, tal como lo trajo el gateway. */
    @Column(name = "actor_id", nullable = false, updatable = false, length = ACTOR_LENGTH)
    private String actorId;

    /** HU53: el trabajo de recalculo que lo produjo; {@code null} si lo cambio un profesor. */
    @Column(name = "recalculation_id", updatable = false)
    private UUID recalculationId;

    /** El detalle por pregunta con el que quedo la nota, en JSON snake_case. */
    @Column(name = "items_snapshot", nullable = false, updatable = false)
    private String itemsSnapshot;

    /** Cuando se confirmo el cambio. */
    @Column(name = "rectified_at", nullable = false, updatable = false)
    private Instant rectifiedAt;
}
