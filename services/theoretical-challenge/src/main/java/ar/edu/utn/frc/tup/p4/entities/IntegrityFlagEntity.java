package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagSeverity;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/** HU113: alerta por pregunta que requiere revisión humana y no interviene en la nota.
 * {@code createdAt} es {@code Instant} sobre {@code timestamptz} (CI-76). */
@Entity
@Table(name = "integrity_flag", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class IntegrityFlagEntity extends SoftDeletable {
    /** Identificador de la alerta. */
    @Id
    private UUID id;

    /** Intento que generó la alerta. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    /** Evaluación cerrada que originó la alerta. */
    @Column(name = "evaluation_id")
    private UUID evaluationId;

    /** Largo de la columna del código, el mismo que fija la migración. */
    private static final int CODE_LENGTH = 32;

    /** Largo de las columnas de severidad y estado, el mismo que fija la migración. */
    private static final int STATE_LENGTH = 16;

    /** Versión de pregunta asociada. */
    @Column(name = "item_version_id", nullable = false)
    private Long itemVersionId;

    /** Regla que se disparó. */
    @Enumerated(EnumType.STRING)
    @Column(name = "code", nullable = false, length = CODE_LENGTH)
    private IntegrityFlagCode code;

    /** Severidad de revisión humana. */
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = STATE_LENGTH)
    private IntegrityFlagSeverity severity;

    /** Estado operativo de la alerta. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATE_LENGTH)
    private IntegrityFlagStatus status;

    /** IDs y secuencias de los hechos que sustentan la alerta. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evidence", nullable = false)
    private String evidence;

    /** Instante en que se calculó la alerta. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Crea una alerta con estado OPEN.
     * @param flagId identificador de alerta
     * @param deliveryId intento que la originó
     * @param resultId evaluación de cierre
     * @param versionId pregunta asociada
     * @param flagCode regla disparada
     * @param evidenceJson ids y secuencias de evidencia
     * @param created instante de creación
     */
    public IntegrityFlagEntity(final UUID flagId, final UUID deliveryId, final UUID resultId,
                               final Long versionId, final IntegrityFlagCode flagCode,
                               final String evidenceJson, final Instant created) {
        this.id = flagId;
        this.attemptId = deliveryId;
        this.evaluationId = resultId;
        this.itemVersionId = versionId;
        this.code = flagCode;
        this.severity = IntegrityFlagSeverity.REVIEW;
        this.status = IntegrityFlagStatus.OPEN;
        this.evidence = evidenceJson;
        this.createdAt = created;
    }
}
