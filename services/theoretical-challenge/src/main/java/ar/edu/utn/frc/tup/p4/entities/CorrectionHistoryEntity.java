package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * CI-76 - Las marcas temporales se modelan como Instant y persisten como timestamptz.
 * CI-69 - Puntajes y notas con BigDecimal, NUMERIC(5,2), 2 decimales.
 *
 * <p>Historial auditado e inmutable de correcciones manuales (HU34-CA1, CA3 / Task #4796).
 * Cada modificacion o primera correccion asienta una fila inmutable con el profesor,
 * las notas anterior y nueva, el motivo y el instante en que ocurrio.</p>
 */
@Entity
@Table(name = "correction_history", schema = "teoricos")
@Immutable
@Getter
@NoArgsConstructor
public class CorrectionHistoryEntity {

    /** Longitud maxima del identificador del profesor, igual que {@code manual_correction.corrected_by}. */
    private static final int TEACHER_ID_LENGTH = 64;

    /** Precision de puntajes segun CI-69. */
    private static final int POINTS_PRECISION = 5;

    /** Escala de puntajes segun CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Longitud del motivo de la sugerencia, igual que {@code manual_correction.suggestion_reason}. */
    private static final int SUGGESTION_REASON_LENGTH = 64;

    /** Identificador unico del registro de auditoria. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Identificador de la correccion manual auditada. */
    @Column(name = "manual_correction_id", nullable = false, updatable = false)
    private UUID manualCorrectionId;

    /** Profesor que realizo la correccion. */
    @Column(name = "teacher_id", nullable = false, updatable = false, length = TEACHER_ID_LENGTH)
    private String teacherId;

    /** Nota previa que tenia la pregunta; {@code null} en la primera correccion. */
    @Column(name = "previous_points", updatable = false, precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal previousPoints;

    /** Nueva nota asentada por el profesor. */
    @Column(name = "new_points", nullable = false, updatable = false, precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal newPoints;

    /** Motivo del cambio de nota; obligatorio al modificar una nota previa. */
    @Column(name = "reason", updatable = false)
    private String reason;

    /** HU91-CA2 - Lo que se le habia sugerido al profesor: correcta o incorrecta; null sin sugerencia. */
    @Column(name = "suggestion_correct", updatable = false)
    private Boolean suggestionCorrect;

    /** HU91-CA2 - El motivo de la sugerencia original, tal como llego del Tema 07. */
    @Column(name = "suggestion_reason", updatable = false, length = SUGGESTION_REASON_LENGTH)
    private String suggestionReason;

    /** HU91-CA2 - El puntaje que sugeria: el completo si era correcta, 0 si no. */
    @Column(name = "suggested_points", updatable = false, precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal suggestedPoints;

    /** Instante en que se registro la correccion. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Construye un registro inmutable de auditoria para una correccion manual.
     *
     * @param targetCorrectionId identificador anonimo de la correccion manual
     * @param actingTeacherId    profesor que asento o modifico la nota
     * @param beforePoints       nota que tenia previamente (o null si es la primera vez)
     * @param updatedPoints      nueva nota asignada
     * @param changeReason       motivo del cambio
     * @param occurredAt         instante de la correccion
     */
    public CorrectionHistoryEntity(final UUID targetCorrectionId, final String actingTeacherId,
                                   final BigDecimal beforePoints, final BigDecimal updatedPoints,
                                   final String changeReason, final Instant occurredAt) {
        this.manualCorrectionId = targetCorrectionId;
        this.teacherId = actingTeacherId;
        this.previousPoints = beforePoints;
        this.newPoints = updatedPoints;
        this.reason = changeReason;
        this.createdAt = occurredAt;
    }

    /**
     * HU91-CA2 - Guarda junto a la correccion la sugerencia que el profesor tenia delante cuando
     * decidio, aunque haya puesto otro puntaje.
     *
     * @param correct         si se sugeria correcta
     * @param suggestedReason el motivo de la sugerencia
     * @param points          el puntaje sugerido
     * @return esta misma fila, todavia sin guardar
     */
    public CorrectionHistoryEntity withSuggestion(final Boolean correct, final String suggestedReason,
                                                  final BigDecimal points) {
        this.suggestionCorrect = correct;
        this.suggestionReason = suggestedReason;
        this.suggestedPoints = points;
        return this;
    }
}
