package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.RecalculationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/** HU53, CI-70/CI-71: pedido durable creado junto con la edicion. */
@Entity
@Table(name = "recalculation", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class RecalculationEntity extends SoftDeletable {

    /** Snapshots y contexto original sin truncamiento. */
    private static final String TEXT_COLUMN = "TEXT";

    /** Orden total del pedido; independiente del reloj. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    /** Progreso del pedido; la cola por evaluacion sigue siendo la fuente del avance. */
    @Column(name = "status", columnDefinition = TEXT_COLUMN)
    private String status = RecalculationStatus.PENDING;

    /** Identidad que usa la auditoria de HU54. */

    @Column(name = "operation_id")
    private UUID operationId;

    /** Contenido afectado. */

    @Column(name = "content_id")
    private UUID contentId;

    /** Reservada; queda null mientras el contenido no tenga un versionado propio. */

    @Column(name = "content_version")
    private Integer contentVersion;

    /** Pregunta editada; null para una ponderacion. */

    @Column(name = "item_id")
    private Long itemId;

    /** Version anterior de la pregunta. */

    @Column(name = "previous_version_id")
    private Long previousVersionId;

    /** Version nueva de la pregunta. */

    @Column(name = "new_version_id")
    private Long newVersionId;

    /** Profesor original, obtenido de la identidad autorizada. */

    @Column(name = "actor_id", columnDefinition = TEXT_COLUMN)
    private String actorId;

    /** Motivo de la edicion. */

    @Column(name = "reason", columnDefinition = TEXT_COLUMN)
    private String reason;

    /** Instante original en UTC (CI-76). */

    @Column(name = "requested_at")
    private Instant requestedAt;

    /** Huella de la definicion congelada (CI-71). */

    @Column(name = "criterion_fingerprint", columnDefinition = TEXT_COLUMN)
    private String criterionFingerprint;

    /** Versiones y puntajes inmutables del pedido. */

    @Column(name = "definition_snapshot", columnDefinition = TEXT_COLUMN)
    private String definitionSnapshot;

    /** Cantidad de entregas seleccionadas al guardar. */

    @Column(name = "affected_count")
    private Integer affectedCount;

}

