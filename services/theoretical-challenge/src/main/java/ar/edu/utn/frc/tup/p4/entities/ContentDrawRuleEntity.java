package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Bolsa de preguntas: una regla de sorteo de un contenido compuesto. Cada intento recibe
 * {@code drawCount} preguntas distintas de las que pertenecen a la regla
 * ({@code ContentItemEntity.drawRule}).
 *
 * <p>Es parte de la foto inmutable del contenido, como sus preguntas: editar las reglas compone un
 * contenido nuevo.</p>
 */
@Entity
@Table(
        name = "content_draw_rules",
        schema = "teoricos",
        uniqueConstraints = @UniqueConstraint(name = "uq_content_draw_rule_number",
                columnNames = {"content_id", "rule_number"})
)
@Getter
@Setter
@NoArgsConstructor
public class ContentDrawRuleEntity extends SoftDeletable {

    /** El largo de la columna distribution_mode. */
    private static final int MODE_LENGTH = 16;

    /** Identificador de la regla. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** El contenido al que pertenece la regla. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "content_id", nullable = false)
    private ContentEntity content;

    /** El numero con el que el pedido de composicion nombra la regla, desde 1. */
    @Column(name = "rule_number", nullable = false)
    private Integer ruleNumber;

    /** Cuantas preguntas de la regla recibe cada intento. */
    @Column(name = "draw_count", nullable = false)
    private Integer drawCount;

    /** Reparto equitativo: al azar o las menos recibidas primero. */
    @Enumerated(EnumType.STRING)
    @Column(name = "distribution_mode", nullable = false, length = MODE_LENGTH)
    private DistributionMode distributionMode;

    /**
     * Una regla de un contenido.
     *
     * @param parentContent el contenido
     * @param number        el numero de la regla dentro del contenido
     * @param count         cuantas preguntas sortea
     * @param mode          como las elige; {@code null} es al azar
     */
    public ContentDrawRuleEntity(final ContentEntity parentContent, final Integer number, final Integer count,
                                 final DistributionMode mode) {
        this.content = parentContent;
        this.ruleNumber = number;
        this.drawCount = count;
        this.distributionMode = DistributionMode.orDefault(mode);
    }

    /**
     * Reparto equitativo: si la regla elige las menos recibidas.
     *
     * @return {@code true} si es {@link DistributionMode#BALANCED}
     */
    public boolean isBalanced() {
        return distributionMode == DistributionMode.BALANCED;
    }
}
