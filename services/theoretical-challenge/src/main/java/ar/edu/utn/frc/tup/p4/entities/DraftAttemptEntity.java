package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.OnTimeLimit;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * HU47: borrador unico por entrega, compartido con el cierre de HU16.
 *
 * <p>HU15 registra propietario y versiones presentadas sin persistir su orden.
 * Antes del primer guardado answers es null. HU47 reemplaza answers y updatedAt;
 * HU16 congela answers en {@link EvaluationEntity} y marca closed sin cambiar
 * la fecha del ultimo guardado y copia studentId a la evaluacion (D22, reemplaza CI-75).</p>
 *
 * <p>CI-76 - all instants are stored as {@code timestamptz}.</p>
 */
@Entity
@Table(name = "draft_attempt", schema = "teoricos")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DraftAttemptEntity extends SoftDeletable {

    /** Surrogate primary key. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /**
     * Delivery identifier — matches the {@code deliveryId} from the dispatch.
     * UNIQUE in Postgres; used to locate the draft by delivery ID.
     */
    @Column(name = "delivery_id", nullable = false, unique = true)
    private UUID deliveryId;

    /** Content (cuestionario) this draft belongs to. */
    @Column(name = "content_id", nullable = false)
    private UUID contentId;

    /** Propietario del borrador; al cerrar se copia a la evaluacion (D22). */
    @Column(name = "student_id")
    private String studentId;

    /** CI-53: conjunto de versiones presentadas, sin orden de alumno. */
    @Column(name = "presented_versions")
    @JdbcTypeCode(SqlTypes.JSON)
    private String presentedVersions;

    /**
     * HU100: el orden sorteado para este intento, como arreglo JSON de versiones. Null si el
     * contenido no mezcla o si el alumno todavia no leyo el intento.
     */
    @Column(name = "question_order")
    @JdbcTypeCode(SqlTypes.JSON)
    private String questionOrder;

    /**
     * Student answers serialized as JSON.
     * Null when the student never saved any answer.
     */
    @Column(name = "answers")
    @JdbcTypeCode(SqlTypes.JSON)
    private String answers;

    /**
     * Whether this draft has already been closed by the G09 dispatch.
     * Set to {@code true} by HU16 during the closure transaction.
     */
    @Column(name = "closed", nullable = false)
    private boolean closed;

    /**
     * Timestamp when the draft was first created.
     * CI-76: mapped to timestamptz in Postgres.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * Timestamp of the last update to this draft.
     * CI-76: mapped to timestamptz in Postgres.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Plazo del intento que mando el motor al abrirlo; {@code null} si no mando ninguno.
     * Despues de este instante no se guarda mas (H-23).
     */
    @Column(name = "closes_at")
    private Instant closesAt;

    /**
     * HU82: Engine's required manual-correction hours persisted when the attempt opens. Legacy rows created before
     * P8 may still contain {@code null}; new requests reject a missing value.
     */
    @Column(name = "correction_deadline_hours")
    private Integer correctionDeadlineHours;

    /**
     * HU102: que hace el motor al vencer el plazo, como lo manda al abrir el intento;
     * {@code null} si no mando nada.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "on_time_limit")
    private OnTimeLimit onTimeLimit;

    /**
     * HU102: cuando el motor cerro el intento sin entrega ({@code CHALLENGE_ABORTED} con
     * {@code cause = TIME_LIMIT_CLOSE}), o {@code null}. CI-76: timestamptz.
     */
    @Column(name = "engine_closed_at")
    private Instant engineClosedAt;

    /**
     * CI-53: fija las versiones que se le mostraron al alumno, la primera vez que lee el intento.
     *
     * @param versionsJson el conjunto de versiones, como arreglo JSON ordenado
     */
    public void present(final String versionsJson) {
        this.presentedVersions = versionsJson;
    }

    /**
     * HU100: fija el orden sorteado para el intento, la primera vez que el alumno lo lee.
     *
     * @param orderJson las versiones en el orden sorteado, como arreglo JSON
     */
    public void order(final String orderJson) {
        this.questionOrder = orderJson;
    }

    /**
     * Reemplaza el borrador entero (HU47).
     *
     * @param answersJson las respuestas, como texto JSON
     * @param savedAt     el instante del guardado
     */
    public void saveAnswers(final String answersJson, final Instant savedAt) {
        this.answers = answersJson;
        this.updatedAt = savedAt;
    }

    /**
     * HU102: el motor reintento la apertura y vale lo ultimo que mando. Despues de encender su
     * flag, un intento abierto con {@code closes_at} en null llega de nuevo con el plazo, y la
     * verificacion del motor compara el plazo que manda con el que devuelve el status.
     *
     * @param deadline        el plazo, truncado a microsegundos
     * @param onTimeLimitSent que hace el motor al vencer, o {@code null}
     * @param correctionHours las horas para corregir (HU82), o {@code null}
     */
    public void reprovision(final Instant deadline, final OnTimeLimit onTimeLimitSent, final Integer correctionHours) {
        this.closesAt = deadline;
        this.onTimeLimit = onTimeLimitSent;
        this.correctionDeadlineHours = correctionHours;
    }

    /**
     * Congela el borrador: despues del cierre no se guarda mas.
     */
    public void close() {
        this.closed = true;
    }

    /**
     * HU102: el motor cerro el intento sin entrega (on_time_limit CLOSE). Se congela como un
     * cierre y queda la marca para que el alumno vea que lo cerro el motor.
     *
     * @param at el instante del aviso
     */
    public void closeByEngine(final Instant at) {
        this.closed = true;
        this.engineClosedAt = at;
    }
}
