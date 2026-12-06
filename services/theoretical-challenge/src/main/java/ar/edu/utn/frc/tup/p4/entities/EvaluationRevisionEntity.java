package ar.edu.utn.frc.tup.p4.entities;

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

/** HU53, CI-70/CI-71: trabajo y preparacion separados de la nota vigente. */
@Entity
@Table(name = "evaluation_revision", schema = "teoricos")
@Getter
@Setter
@NoArgsConstructor
public class EvaluationRevisionEntity extends SoftDeletable {

    /** JSON y estados tecnicos sin limite artificial de varchar. */
    private static final String TEXT_COLUMN = "TEXT";

    /** Identidad de esta preparacion. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    /** Pedido al que pertenece. */

    @Column(name = "recalculation_id")
    private Long recalculationId;

    /** Evaluacion bloqueada al preparar y confirmar. */

    @Column(name = "evaluation_id")
    private UUID evaluationId;

    /** PENDING, PREPARING, CONFIRMED, DISCARDED o INCOMPATIBLE. */

    @Column(name = "status", columnDefinition = TEXT_COLUMN)
    private String status;

    /** Revision vigente al preparar. */

    @Column(name = "base_grade_revision")
    private Integer baseGradeRevision;

    /** Revision academica confirmada; null sin rectificacion. */

    @Column(name = "grade_revision")
    private Integer gradeRevision;

    /** Detalle vigente al preparar, para detectar cambios docentes. */

    @Column(name = "base_snapshot", columnDefinition = TEXT_COLUMN)
    private String baseSnapshot;

    /** Detalle candidato, nunca expuesto antes del commit. */

    @Column(name = "items_snapshot", columnDefinition = TEXT_COLUMN)
    private String itemsSnapshot;

    /** Huella utilizada para preparar. */

    @Column(name = "criterion_fingerprint", columnDefinition = TEXT_COLUMN)
    private String criterionFingerprint;

    /** Preguntas manuales que necesitan resolucion docente. */

    @Column(name = "incompatible_items", columnDefinition = TEXT_COLUMN)
    private String incompatibleItems;

    /** Cuando se creo el trabajo. */

    @Column(name = "created_at")
    private Instant createdAt;

    /** Cuando termino o se descarto. */

    @Column(name = "completed_at")
    private Instant completedAt;

}

