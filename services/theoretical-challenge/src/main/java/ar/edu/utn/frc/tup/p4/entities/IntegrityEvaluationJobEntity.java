package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** ITG-03 / TRX-02: trabajo durable de integridad, separado de la entrega. CI-76: fechas UTC. */
@Entity
@Table(name = "integrity_evaluation_job", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class IntegrityEvaluationJobEntity extends SoftDeletable {
    /** Una tarea por evaluacion cerrada. */
    @Id
    @Column(name = "evaluation_id")
    private UUID evaluationId;
    /** Intento del Motor. */
    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;
    /** Organizacion propietaria del contenido. */
    @Column(name = "organization_id", nullable = false)
    private UUID organizationId;
    /** Instante de encolado. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    /** Nulo hasta confirmar alertas y finalizacion juntas. */
    @Column(name = "completed_at")
    private Instant completedAt;
    /** Intentos fallidos; al llegar al maximo la tarea queda para revision manual. */
    @Column(name = "attempts", nullable = false)
    private int attempts;
    /** Desde cuando se puede volver a intentar; se corre tras cada fallo. */
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;
}
