package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * HU116 - Asiento de la resolucion docente de una alerta de integridad (descartar, anular pregunta o
 * anular intento). Se escribe en la misma transaccion que la nota y la rectificacion, asi que un
 * asiento sin nota o una nota sin asiento no pueden quedar.
 *
 * <p>La app inserta y lee; la base no admite cambiar el contenido del asiento (ver la migracion). Lleva
 * baja logica (HU20), por eso extiende {@link SoftDeletable}.</p>
 *
 * <p>CI-69: notas con 2 decimales de 0 a 100. CI-76: Instant y timestamptz.</p>
 */
@Entity
@Table(name = "integrity_flag_resolution", schema = "teoricos")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IntegrityFlagResolutionEntity extends SoftDeletable {

    /** Longitud de la accion, igual que la columna. */
    private static final int ACTION_LENGTH = 16;

    /** Longitud del actor, igual que {@code grade_rectification.actor_id}. */
    private static final int ACTOR_LENGTH = 64;

    /** Precision de las notas segun CI-69. */
    private static final int GRADE_PRECISION = 5;

    /** Escala de las notas segun CI-69. */
    private static final int GRADE_SCALE = 2;

    /** Identificador del asiento. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** La alerta resuelta. */
    @Column(name = "flag_id", nullable = false, updatable = false)
    private UUID flagId;

    /** La evaluacion a la que pertenece la alerta. */
    @Column(name = "evaluation_id", nullable = false, updatable = false)
    private UUID evaluationId;

    /** Lo que decidio el profesor. */
    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = ACTION_LENGTH)
    private IntegrityResolutionAction action;

    /** El motivo: obligatorio para anular, opcional para descartar. */
    @Column(name = "reason", updatable = false)
    private String reason;

    /** Quien resolvio, tal como lo trajo el gateway. */
    @Column(name = "actor_id", nullable = false, updatable = false, length = ACTOR_LENGTH)
    private String actorId;

    /** La nota antes de la resolucion; {@code null} si el motor todavia no tenia nota. */
    @Column(name = "grade_before", updatable = false, precision = GRADE_PRECISION, scale = GRADE_SCALE)
    private BigDecimal gradeBefore;

    /** La nota despues de la resolucion; {@code null} si el motor todavia no tenia nota. */
    @Column(name = "grade_after", updatable = false, precision = GRADE_PRECISION, scale = GRADE_SCALE)
    private BigDecimal gradeAfter;

    /** Cuando se resolvio. */
    @Column(name = "resolved_at", nullable = false, updatable = false)
    private Instant resolvedAt;
}
