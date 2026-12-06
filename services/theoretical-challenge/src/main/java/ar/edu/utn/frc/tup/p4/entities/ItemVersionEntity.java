package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ItemType;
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
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Comparator;

/**
 * CI-76 - Las marcas temporales se modelan como Instant y persisten como timestamptz.
 *
 * <p>Entidad que almacena una version especifica e inmutable del contenido de una pregunta
 * (HU10). Cada edicion de la pregunta genera un nuevo registro de esta entidad con un
 * versionNumber incremental.</p>
 *
 * <p>{@code type}, {@code payload} y {@code criterion} son de HU12: viven en la version y no
 * en el item porque cambiar el tipo o la clave de una pregunta es, igual que cambiar el
 * enunciado, una edicion que tiene que generar una version nueva sin alterar las anteriores.</p>
 */
@Entity
@Table(
        name = "item_versions",
        schema = "teoricos",
        uniqueConstraints = @UniqueConstraint(name = "uq_item_version", columnNames = {"item_id", "version_number"})
)
@BatchSize(size = ItemEntity.FETCH_BATCH_SIZE)
@Getter
@Setter
@NoArgsConstructor
public class ItemVersionEntity extends SoftDeletable {

    /** Longitud maxima del tipo de pregunta: CALCULATED_MULTIPLE_CHOICE tiene 26 (HU38). */
    private static final int TYPE_LENGTH = 40;

    /** Identificador unico de esta version especifica del contenido. */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "item_versions_id_seq")
    @SequenceGenerator(name = "item_versions_id_seq", sequenceName = "teoricos.item_versions_id_seq",
            allocationSize = PersistenceBatching.ID_ALLOCATION_SIZE)
    private Long id;

    /** Referencia al item dueno de esta version. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false)
    private ItemEntity item;

    /** Numero correlativo de version (1, 2, 3...). */
    @Column(name = "version_number", nullable = false)
    private Integer versionNumber;

    /** Texto o consigna de la pregunta correspondiente a esta version. */
    @Column(name = "statement", nullable = false, columnDefinition = "TEXT")
    private String statement;

    /** Uno de los cuatro tipos autocorregibles del sprint (HU12). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = TYPE_LENGTH)
    private ItemType type;

    /**
     * Lo que ve el alumno, como texto JSON ya serializado (HU12).
     *
     * <p>Sin {@code columnDefinition} a proposito: {@code @JdbcTypeCode(SqlTypes.JSON)}
     * ya le dice a cada dialecto que tipo de columna usar (jsonb en Postgres, ver V7;
     * el nativo de H2 en los tests). Fijarlo a mano rompe el dialecto que no sea Postgres.</p>
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String payload;

    /** La clave de correccion, como texto JSON ya serializado (HU12). Mismo motivo que {@link #payload}. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private String criterion;

    /** Fecha y hora de creacion de esta version en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * HU123 - Si se pide la sugerencia de correccion con IA de las respuestas a esta pregunta. Solo la respuesta
     * abierta la usa; en los demas tipos queda en {@code false}. Vive en la version, igual que la clave: el
     * contenido compuesto la copia con ella (HU50) y no entra en la clasificacion de una edicion (HU48).
     */
    @Column(name = "ai_correction", nullable = false)
    private boolean aiCorrection;

    /**
     * Constructor para instanciar una nueva version del contenido de un item.
     *
     * @param parentItem item padre
     * @param versionNum numero correlativo de la version
     * @param versionStatement enunciado o consigna
     * @param versionType tipo autocorregible de la pregunta
     * @param versionPayload lo que ve el alumno, como texto JSON
     * @param versionCriterion la clave de correccion, como texto JSON
     * @param createdInstant fecha y hora de creacion
     */
    public ItemVersionEntity(final ItemEntity parentItem, final Integer versionNum,
                             final String versionStatement, final ItemType versionType,
                             final String versionPayload, final String versionCriterion,
                             final Instant createdInstant) {
        this.item = parentItem;
        this.versionNumber = versionNum;
        this.statement = versionStatement;
        this.type = versionType;
        this.payload = versionPayload;
        this.criterion = versionCriterion;
        this.createdAt = createdInstant;
    }

    /**
     * CI-68 (HU52) - La version con cuyo criterio se corrige una respuesta dada sobre esta: la
     * <strong>vigente</strong> de su pregunta, no esta.
     *
     * <p>El alumno abre el intento sobre la version compuesta y su respuesta guarda ese
     * {@code itemVersionId} (CI-53): registra lo que vio, no con que se corrige. Si mientras
     * tanto el profesor arreglo la clave, la entrega se corrige con la clave arreglada y la
     * primera nota ya sale bien. Corregir por la version vista y recalcular despues emitiria a
     * proposito una revision 1 equivocada, y una entrega que llega despues de un recalculo ya
     * terminado no la tocaria ninguno.</p>
     *
     * <p>Solo una copia de HU50 (CI-72) sigue a su ultima version: la edita solo el profesor de
     * ese contenido. Un contenido anterior a HU50 apunta a una version del banco, y seguir al
     * banco moveria sus notas con ediciones pensadas para otros cuestionarios, que es justo lo
     * que la copia evita; esa respuesta se sigue corrigiendo con esta version.</p>
     *
     * @return la ultima version no dada de baja de la copia, o esta misma si no es una copia
     */
    public ItemVersionEntity gradingVersion() {
        if (item == null || !item.isCopy()) {
            return this;
        }
        return item.getVersions().stream()
                .filter(version -> !version.isDeleted())
                .max(Comparator.comparing(ItemVersionEntity::getVersionNumber))
                .orElse(this);
    }
}
