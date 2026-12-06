package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * D24 T-R4 - Un criterio de una version de rubrica guardada: en que lugar va, que version del criterio guardado
 * usa y cuanto pesa. Apunta a una version fija: si despues se edita el criterio suelto, la rubrica no cambia.
 */
@Entity
@Table(name = "saved_rubric_criterion", schema = "teoricos")
@Getter
@NoArgsConstructor
public class SavedRubricCriterionEntity extends SoftDeletable {

    /** Precision del peso, NUMERIC(5,2) (CI-69). */
    private static final int WEIGHT_PRECISION = 5;

    /** Decimales del peso. */
    private static final int WEIGHT_SCALE = 2;

    /** Identificador interno. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** La version de rubrica. */
    @Column(name = "saved_rubric_version_id", nullable = false, updatable = false)
    private Long savedRubricVersionId;

    /** El lugar del criterio en la rubrica, desde 1. */
    @Column(name = "position", nullable = false, updatable = false)
    private int position;

    /** La version del criterio guardado. */
    @Column(name = "saved_criterion_version_id", nullable = false, updatable = false)
    private Long savedCriterionVersionId;

    /** El peso, mayor que 0 y hasta 100; los de una rubrica suman 100. */
    @Column(name = "weight", nullable = false, updatable = false, precision = WEIGHT_PRECISION, scale = WEIGHT_SCALE)
    private BigDecimal weight;

    /**
     * Un criterio de la rubrica.
     *
     * @param rubricVersionId    la version de rubrica
     * @param place              su lugar, desde 1
     * @param criterionVersionId la version del criterio guardado
     * @param criterionWeight    su peso
     */
    public SavedRubricCriterionEntity(final Long rubricVersionId, final int place, final Long criterionVersionId,
                                      final BigDecimal criterionWeight) {
        super();
        this.savedRubricVersionId = rubricVersionId;
        this.position = place;
        this.savedCriterionVersionId = criterionVersionId;
        this.weight = criterionWeight;
    }
}
