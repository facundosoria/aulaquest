package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.Map;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Una pregunta dentro de un contenido compuesto (HU14): que version del banco
 * es, en que posicion va y cuanto vale.
 *
 * <p>Apunta a una {@link ItemVersionEntity} y no a un {@link ItemEntity}: es lo
 * unico que hace que una edicion posterior en el banco no altere un contenido
 * que ya se entrego.</p>
 */
@Entity
@Table(
        name = "content_items",
        schema = "teoricos",
        uniqueConstraints = {
                @UniqueConstraint(name = "uq_content_item_order", columnNames = {"content_id", "item_order"}),
                @UniqueConstraint(name = "uq_content_item_version", columnNames = {"content_id", "item_version_id"})
        }
)
@Getter
@Setter
@NoArgsConstructor
public class ContentItemEntity extends SoftDeletable {

    /** 3 digitos enteros y 2 decimales, igual que en el contenido. */
    private static final int POINTS_PRECISION = 5;

    /** Los 2 decimales que pide CI-69. */
    private static final int POINTS_SCALE = 2;

    /** Identificador de la pregunta del contenido; el listado de notas lo expone como question_id, compartido entre entregas. */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "content_items_id_seq")
    @SequenceGenerator(name = "content_items_id_seq", sequenceName = "teoricos.content_items_id_seq",
            allocationSize = PersistenceBatching.ID_ALLOCATION_SIZE)
    private Long id;

    /** El contenido al que pertenece. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "content_id", nullable = false)
    private ContentEntity content;

    /** La version de la pregunta, congelada: no se sigue al item. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_version_id", nullable = false)
    private ItemVersionEntity itemVersion;

    /** La posicion dentro del contenido, desde 1. */
    @Column(name = "item_order", nullable = false)
    private Integer order;

    /** Cuanto vale esta pregunta en este contenido, con 2 decimales (CI-69). */
    @Column(name = "points", nullable = false, precision = POINTS_PRECISION, scale = POINTS_SCALE)
    private BigDecimal points;

    /**
     * Bolsa de preguntas: la regla de sorteo a la que pertenece; {@code null} es una pregunta fija, que
     * reciben todos los intentos. Si pertenece a una regla, {@link #points} es lo que vale cuando sale.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "draw_rule_id")
    private ContentDrawRuleEntity drawRule;

    /**
     * Reparto equitativo: lo que se suma a lo recibido de la pregunta para elegir. Lo calcula la
     * composicion, nunca viene del cliente: una pregunta nueva en una regla ya usada arranca con el menor
     * conteo de las que estaban.
     */
    @Column(name = "distribution_offset", nullable = false)
    private int distributionOffset;

    /**
     * Terminos clave que el profesor ajusto al corregir esta pregunta abierta, con sus sinonimos, en JSON
     * ({@code [{"term": "...", "synonyms": ["..."]}]}). Valen para todas las entregas de la pregunta; {@code null}
     * deja que el Tema 07 los elija solo.
     */
    @Column(name = "key_terms")
    @JdbcTypeCode(SqlTypes.JSON)
    private String keyTerms;

    /**
     * Sube cada vez que cambian los terminos: entra en la clave del pedido de sugerencia, porque con otro cuerpo la
     * clave tiene que ser otra. En 0, la clave es la de siempre.
     */
    @Column(name = "key_terms_revision", nullable = false)
    private int keyTermsRevision;

    /**
     * Crea la fila ya asociada a su contenido.
     *
     * @param parentContent el contenido que la incluye
     * @param version       la version de la pregunta
     * @param itemOrder     la posicion, desde 1
     * @param itemPoints    el puntaje de la pregunta
     */
    public ContentItemEntity(final ContentEntity parentContent, final ItemVersionEntity version,
                             final Integer itemOrder, final BigDecimal itemPoints) {
        this.content = parentContent;
        this.itemVersion = version;
        this.order = itemOrder;
        this.points = itemPoints;
    }

    /**
     * Reparto equitativo: la pregunta del banco de la que sale esta fila, igual en todas las ediciones.
     *
     * @return el id del item de origen
     */
    public Long originItemId() {
        return itemVersion.getItem().originItemId();
    }

    /**
     * Reparto equitativo: lo que cuenta la pregunta para elegir, lo recibido mas su desplazamiento.
     *
     * @param received lo recibido por pregunta de origen en todo el desafio
     * @return el conteo efectivo
     */
    public long effectiveCount(final Map<Long, Long> received) {
        return received.getOrDefault(originItemId(), 0L) + distributionOffset;
    }

    /**
     * Reemplaza los terminos clave del profesor y sube la revision: las sugerencias que se pidan desde ahora
     * llevan otra clave.
     *
     * @param json los terminos en JSON, o {@code null} para volver a los del Tema 07
     */
    public void replaceKeyTerms(final String json) {
        this.keyTerms = json;
        this.keyTermsRevision++;
    }
}
