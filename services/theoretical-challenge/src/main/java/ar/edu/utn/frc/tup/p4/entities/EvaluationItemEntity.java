package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.ColumnDefault;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * El detalle de una pregunta dentro de una evaluacion corregida (HU32-CA5): cuanto
 * valia y cuanto obtuvo el alumno.
 *
 * <p>CI-69 - los dos puntajes tienen 2 decimales, igual que {@code content_items.points}.
 * La migracion garantiza que lo obtenido nunca supera a lo asignado.</p>
 *
 * <p>Apunta a la fila de {@code content_items} y no a la version de la pregunta: el
 * puntaje asignado depende del contenido, no del banco.</p>
 */
@Entity
@Table(
        name = "evaluation_item",
        schema = "teoricos",
        uniqueConstraints = @UniqueConstraint(name = "uq_evaluation_item", columnNames = {"evaluation_id", "content_item_id"})
)
@Getter
@NoArgsConstructor
public class EvaluationItemEntity extends SoftDeletable {

    /** 3 digitos enteros y 2 decimales, igual que en el contenido. */
    private static final int POINTS_PRECISION = 5;

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Identificador de la fila. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** La evaluacion a la que pertenece este detalle. */
    @Column(name = "evaluation_id", nullable = false, updatable = false)
    private UUID evaluationId;

    /** La pregunta del contenido que se corrigio. */
    @Column(name = "content_item_id", nullable = false, updatable = false)
    private Long contentItemId;

    /** Cuanto valia la pregunta en el contenido. */
    @Column(name = "points_assigned", nullable = false, precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal pointsAssigned;

    /** Puntaje obtenido, incluso negativo si hay penalizacion; null mientras esta pendiente. */
    @Column(name = "points_obtained", precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal pointsObtained;

    /** Decision del usuario 2026-10-25: HU53 conserva este puntaje docente sin cambiar el tipo de pregunta. */
    @ColumnDefault("false")
    @Column(name = "teacher_score_fixed", nullable = false)
    private boolean teacherScoreFixed;

    /** HU33: PENDING hasta tener puntaje, FINAL cuando ya se corrigio. */
    @Column(name = "status", nullable = false)
    private String status;

    /**
     * Crea el detalle de una pregunta ya corregida.
     *
     * @param ofEvaluation la evaluacion que lo incluye
     * @param ofContentItem la fila de {@code content_items} corregida
     * @param assigned     cuanto valia la pregunta
     * @param obtained     cuanto obtuvo el alumno
     */
    public EvaluationItemEntity(final UUID ofEvaluation, final Long ofContentItem,
                                final BigDecimal assigned, final BigDecimal obtained) {
        this.evaluationId = ofEvaluation;
        this.contentItemId = ofContentItem;
        this.pointsAssigned = assigned;
        this.pointsObtained = obtained;
        this.status = obtained == null ? EvaluationStatus.PENDING : EvaluationStatus.FINAL;
    }

    /**
     * Registra el puntaje manual de una pregunta pendiente (HU33/HU36).
     *
     * @param obtained puntaje entre cero y el asignado, con hasta dos decimales
     */
    public void recordManualScore(final BigDecimal obtained) {
        if (obtained == null || obtained.signum() < 0 || obtained.compareTo(pointsAssigned) > 0
                || obtained.stripTrailingZeros().scale() > POINTS_SCALE) {
            throw new IllegalArgumentException("El puntaje manual debe estar entre cero y el asignado, con dos decimales");
        }
        if (!EvaluationStatus.PENDING.equals(status)) {
            throw new IllegalStateException("La pregunta ya esta corregida");
        }
        pointsObtained = obtained.setScale(POINTS_SCALE);
        status = EvaluationStatus.FINAL;
    }

    /**
     * Actualiza el puntaje manual de una pregunta ya corregida (HU34-CA1).
     *
     * @param obtained puntaje entre cero y el asignado, con hasta dos decimales
     */
    public void updateManualScore(final BigDecimal obtained) {
        if (obtained == null || obtained.signum() < 0 || obtained.compareTo(pointsAssigned) > 0
                || obtained.stripTrailingZeros().scale() > POINTS_SCALE) {
            throw new IllegalArgumentException("El puntaje manual debe estar entre cero y el asignado, con dos decimales");
        }
        pointsObtained = obtained.setScale(POINTS_SCALE);
    }

    /** Decision del usuario 2026-10-25: fija el puntaje rectificado por HU34 frente a futuros recalculos (CI-70). */
    public void fixTeacherScore() {
        teacherScoreFixed = true;
    }

    /**
     * HU53: aplica un detalle ya preparado y compatible, bajo el lock de la evaluacion.
     * @param assigned nuevo maximo
     * @param obtained puntaje automatico o manual conservado; null si sigue pendiente
     */
    public void applyRecalculatedScore(final BigDecimal assigned, final BigDecimal obtained) {
        pointsAssigned = assigned.setScale(POINTS_SCALE);
        pointsObtained = obtained;
        if (pointsObtained != null) {
            pointsObtained = pointsObtained.setScale(POINTS_SCALE);
        }
        status = obtained == null ? EvaluationStatus.PENDING : EvaluationStatus.FINAL;
    }
}
