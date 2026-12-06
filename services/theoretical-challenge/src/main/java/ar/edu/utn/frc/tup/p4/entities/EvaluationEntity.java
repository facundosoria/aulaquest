package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Persists the result of closing a theoretical attempt (HU16).
 *
 * <p>CI-76 - all instants are stored as {@code timestamptz} in Postgres.
 * The {@code grade} field is intentionally excluded from all response DTOs:
 * the HTTP response must never carry the grade (HU16 acceptance criteria).</p>
 *
 * <p>The {@code deliveryId} column has a UNIQUE constraint that acts as the
 * idempotency key: a duplicate dispatch triggers a constraint violation and
 * the service returns the existing row without creating a new one (HU16-CA2).</p>
 */
@Entity
@Table(name = "evaluation", schema = "teoricos")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EvaluationEntity extends SoftDeletable {

    /** Surrogate primary key. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /**
     * Delivery identifier sent by G09 in the dispatch request.
     * UNIQUE constraint — serves as idempotency key (HU16-CA2).
     */
    @Column(name = "delivery_id", nullable = false, unique = true, updatable = false)
    private UUID deliveryId;

    /**
     * Attempt number for this delivery (CI-22).
     * Optional — motor resolves attempt order from deliveryId.
     */
    @Column(name = "attempt_number")
    private Integer attemptNumber;

    /**
     * D22: el alumno de la entrega, copiado del borrador al cerrar. Reemplaza la correccion a ciegas
     * estructural de CI-75. Null solo en el despacho del motor sin borrador (HU16-CA5), que no trae al alumno.
     * HU19 lo reemplaza con el mismo codigo que el borrador.
     */
    @Column(name = "student_id")
    private String studentId;

    /** Content identifier, copied from the dispatch binding. */
    @Column(name = "content_id", nullable = false)
    private UUID contentId;

    /** Content version, copied from the dispatch binding. */
    @Column(name = "content_version")
    private Integer contentVersion;

    /**
     * JSON snapshot of the student answers at closure time.
     * Null when there was no draft (HU16-CA5).
     */
    @Column(name = "answers_snapshot")
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    private String answersSnapshot;

    /** Column length for state and correction fields. */
    private static final int TEXT_COLUMN_LENGTH = 30;

    /** Precision for grade numeric column (CI-69: admits 100.00). */
    private static final int GRADE_PRECISION = 5;

    /** Scale for grade numeric column. */
    private static final int GRADE_SCALE = 2;

    /**
     * Processing state (CI-40).
     * Possible values: {@code FINAL}, {@code PENDING}, {@code NO_ANSWERS}.
     */
    @Column(name = "status", nullable = false, length = TEXT_COLUMN_LENGTH)
    private String status;

    /**
     * Correction routing indicator (CI-73).
     * Possible values: {@code IMMEDIATE}, {@code DEFERRED}.
     */
    @Column(name = "correction", nullable = false, length = TEXT_COLUMN_LENGTH)
    private String correction;

    /**
     * Grade assigned after human or automatic correction.
     * This field is NEVER exposed in any HTTP response (HU16 acceptance criteria).
     * CI-69: stored as numeric(5,2) in Postgres.
     */
    @Column(name = "grade", precision = GRADE_PRECISION, scale = GRADE_SCALE)
    private BigDecimal grade;

    /**
     * Timestamp when the evaluation record was created.
     * CI-76: mapped to timestamptz in Postgres.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Timestamp when the attempt was effectively closed.
     * CI-76: mapped to timestamptz in Postgres.
     */
    @Column(name = "closed_at")
    private Instant closedAt;

    /**
     * HU82: hasta cuando el profesor puede corregir una entrega {@code PENDING}. Despues ya no se
     * aceptan puntajes y el barrido la pasa a {@code EXPIRED}. Null si la entrega no espera
     * correccion manual. CI-76: timestamptz.
     */
    @Column(name = "correction_due_at")
    private Instant correctionDueAt;

    /**
     * HU82: cuando el motor nos aviso que vencio el intento ({@code CHALLENGE_ABORTED} con
     * {@code EXPIRED}). En una evaluacion {@code FINAL} marca una nota que el motor no tomo.
     * CI-76: timestamptz.
     */
    @Column(name = "engine_expired_at")
    private Instant engineExpiredAt;

    /**
     * HU96: hasta cuando corrige el profesor solo; despues las respuestas con una sugerencia usable
     * quedan en manos de la IA. Null si la entrega no espera correccion o es anterior a la HU96.
     * CI-76: timestamptz.
     */
    @Column(name = "teacher_due_at")
    private Instant teacherDueAt;

    /**
     * HU96: desde cuando se le avisa al profesor que su plazo vence pronto. Null si el plazo del motor es
     * tan corto que no hay preaviso. CI-76: timestamptz.
     */
    @Column(name = "pre_notice_at")
    private Instant preNoticeAt;

    /**
     * HU96: el ultimo instante en que el profesor puede poner o cambiar notas de una entrega
     * {@code PENDING}; desde ahi el sistema asienta las sugerencias. CI-76: timestamptz.
     */
    @Column(name = "finalize_at")
    private Instant finalizeAt;

    /**
     * HU96: el plazo real del motor (entrega + horas del motor). Despues el motor ya cerro el intento
     * y no se publica ninguna nota. CI-76: timestamptz.
     */
    @Column(name = "engine_due_at")
    private Instant engineDueAt;

    /**
     * HU102: cuando el motor rechazo esta entrega tardia ({@code CHALLENGE_ABORTED} con
     * {@code cause = LATE_DELIVERY_REJECTED}). CI-76: timestamptz.
     */
    @Column(name = "engine_rejected_at")
    private Instant engineRejectedAt;

    /**
     * HU54: la revision academica vigente de la nota (contrato G04-Motor v0.4, §3). La primera nota
     * que recibe el motor es la 1; cada rectificacion confirmada suma uno.
     */
    @Builder.Default
    @ColumnDefault("1")
    @Column(name = "grade_revision", nullable = false)
    private int gradeRevision = 1;

    /** HU53, CI-71: criterio tecnico aplicado; no aumenta grade_revision si la nota no cambia. */
    @Column(name = "criterion_fingerprint", columnDefinition = "TEXT")
    private String criterionFingerprint;

    /**
     * Si la entrega espera la correccion de un profesor: quedan preguntas por corregir y todavia no vencio.
     * El motor lo lee en {@code /finalized} para no cerrarla como una correccion automatica colgada.
     *
     * @return {@code true} mientras la evaluacion esta {@code PENDING}
     */
    public boolean awaitsManualCorrection() {
        return EvaluationStatus.PENDING.equals(status);
    }

    /**
     * HU54/HU68: si el motor tiene esta nota como la del intento. Es lo mismo que puede leer por
     * {@code /correction}: una nota pendiente, vencida, o de una entrega que el motor rechazo o vencio
     * por su cuenta (HU82) no cuenta. Una nota final que llego despues del vencimiento del motor
     * tampoco: el motor ya cerro el intento sin veredicto.
     *
     * @return {@code true} si hay una nota informada al motor
     */
    public boolean hasRecoverableGrade() {
        return !EvaluationStatus.PENDING.equals(status) && !EvaluationStatus.EXPIRED.equals(status)
                && grade != null && engineRejectedAt == null && engineExpiredAt == null;
    }
}
