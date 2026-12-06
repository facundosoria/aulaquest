package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SharingScope;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * CI-76 - Las marcas temporales se modelan como Instant y persisten como timestamptz.
 *
 * <p>Entidad que representa la identidad inmutable de una pregunta del banco de preguntas (HU10).
 * El id de esta entidad permanece inalterable a lo largo de todas las ediciones.</p>
 */
@Entity
@Table(name = "items", schema = "teoricos")
@BatchSize(size = ItemEntity.FETCH_BATCH_SIZE)
@Getter
@Setter
@NoArgsConstructor
public class ItemEntity extends SoftDeletable {

    /**
     * HU52 (CI-68): cuantas preguntas, versiones o listas de versiones trae Hibernate en una sola
     * consulta al recorrerlas. Corregir busca la version vigente de cada pregunta del contenido; sin
     * lote, eso eran dos consultas mas por pregunta.
     */
    public static final int FETCH_BATCH_SIZE = 50;

    /** Longitud maxima para el identificador de autor. */
    private static final int AUTHOR_ID_LENGTH = 64;

    /** HU112: longitud de {@code sharing_scope}, la misma que el codigo de la tabla de referencia. */
    private static final int SHARING_SCOPE_LENGTH = 16;

    /** Longitud del origen de una pregunta importada, igual que la columna. */
    private static final int ORIGIN_SOURCE_LENGTH = 20;

    /** Identificador unico e inmutable del item. */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "items_id_seq")
    @SequenceGenerator(name = "items_id_seq", sequenceName = "teoricos.items_id_seq",
            allocationSize = PersistenceBatching.ID_ALLOCATION_SIZE)
    private Long id;

    /**
     * HU112 - The organization that owns the question. It comes from the validated gateway context (or
     * from the persisted parent) when the row is created and never changes.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador del autor (extraido de GatewayPrincipal). */
    @Column(name = "author_id", nullable = false, length = AUTHOR_ID_LENGTH)
    private String authorId;

    /** Fecha y hora de creacion del item en UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /**
     * CI-72 - La pregunta del banco de la que salio esta copia, o {@code null} si
     * el item es del banco (HU50).
     */
    @Column(name = "source_item_id", updatable = false)
    private Long sourceItemId;

    /** CI-72 - La version exacta que se copio, o {@code null} si el item es del banco (HU50). */
    @Column(name = "source_item_version_id", updatable = false)
    private Long sourceItemVersionId;

    /**
     * HU84 - El pedido de generacion de Tema 07 del que se importo el item, o {@code null} si se
     * cargo a mano. Con {@link #originPosition} forma el origen, que no cambia despues del alta.
     */
    @Column(name = "origin_generation_request_id", updatable = false)
    private UUID originGenerationRequestId;

    /** HU84 - La posicion de la pregunta en el borrador de Tema 07, desde 1, o {@code null}. */
    @Column(name = "origin_position", updatable = false)
    private Integer originPosition;

    /**
     * HU91 (D1) - La cohorte del pedido de generacion de Tema 07, o {@code null} si el item se cargo a
     * mano o el front no la mando. Con ella se pide la sugerencia de correccion. Una vez puesta no cambia:
     * solo se completa la que faltaba ({@link #completeOriginCohort}).
     */
    @Column(name = "origin_course_cohort_id")
    private UUID originCourseCohortId;

    /**
     * HU108 - De donde vino el origen: el generador de Tema 07 o un archivo, o {@code null} si el item se cargo a
     * mano. Solo el del generador es un pedido que Tema 07 conoce (HU91).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "origin_source", updatable = false, length = ORIGIN_SOURCE_LENGTH)
    private ItemOriginSource originSource;

    /**
     * HU111 - El curso (cohorte del Tema 02) en el que esta la pregunta del banco. Se fija al crearla y
     * no cambia. Es {@code null} en las preguntas anteriores a HU111 y en las copias de un contenido (HU50).
     */
    @Column(name = "course_cohort_id", updatable = false)
    private UUID courseCohortId;

    /**
     * HU89 - La publicacion activa en el catalogo de preguntas, o {@code null} si el profesor no
     * la comparte. Cambia en cada publicacion: retirar y volver a publicar es otra publicacion.
     */
    @Column(name = "sharing_id")
    private UUID sharingId;

    /**
     * Terminos clave que el profesor dejo al corregir la pregunta en un cuestionario, en JSON. Los toma el
     * proximo cuestionario que use la pregunta; {@code null} si nunca los ajusto.
     */
    @Column(name = "key_terms")
    @JdbcTypeCode(SqlTypes.JSON)
    private String keyTerms;

    /** HU89 - Cuando se publico, en UTC. Va y viene junto con {@link #sharingId}. */
    @Column(name = "shared_at")
    private Instant sharedAt;

    /**
     * HU112 - Who sees the publication: the author's organization or every organization. Present exactly
     * while {@link #sharingId} is ({@code ck_items_sharing_scope_complete}).
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "sharing_scope", length = SHARING_SCOPE_LENGTH)
    private SharingScope sharingScope;

    /**
     * HU89 - La pregunta publicada de la que se copio esta, o {@code null}. No es el
     * {@link #sourceItemId} de HU50: esa marca una copia de contenido, que no esta en el banco, y
     * esta pregunta si es del banco de quien la copio.
     */
    @Column(name = "marketplace_source_item_id", updatable = false)
    private Long marketplaceSourceItemId;

    /** HU89 - La version exacta que se copio del catalogo, o {@code null}. */
    @Column(name = "marketplace_source_version_id", updatable = false)
    private Long marketplaceSourceVersionId;

    /**
     * {@code false} en la pregunta unica de un cuestionario: es un item como cualquier otro, pero no se lista en el
     * banco. Se fija al crearla y no cambia.
     */
    @Column(name = "in_bank", nullable = false, updatable = false)
    private boolean inBank = true;

    /** Versiones historicas del contenido de este item. */
    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @OrderBy("versionNumber ASC")
    @BatchSize(size = FETCH_BATCH_SIZE)
    private List<ItemVersionEntity> versions = new ArrayList<>();

    /**
     * Constructor para instanciar un nuevo item con su autor y marca temporal.
     *
     * @param owningOrganizationId HU112: the organization of the author, from the validated context
     * @param initialAuthorId id del autor o profesor que crea el item
     * @param initialCreatedAt fecha y hora de creacion
     */
    public ItemEntity(final UUID owningOrganizationId, final String initialAuthorId,
                      final Instant initialCreatedAt) {
        this.organizationId = owningOrganizationId;
        this.authorId = initialAuthorId;
        this.createdAt = initialCreatedAt;
    }

    /**
     * CI-72 - Copia una version para un contenido: un item nuevo del profesor, con
     * su propia version 1 identica a la elegida (HU50).
     *
     * <p>El contenido apunta a la copia y no al banco. Editar la copia en un
     * contenido no cambia la pregunta del banco ni la copia que tiene otro
     * contenido, asi que tampoco mueve las notas de otra comision.</p>
     *
     * <p>Si lo que se copia ya es una copia, la fuente sigue siendo la pregunta del
     * banco: es la que el profesor reconoce y la que cuenta sus usos. La copia no hereda el
     * origen de Tema 07 (HU84): si lo heredara, chocaria con {@code ux_items_author_origin}.</p>
     *
     * <p>HU112: the copy belongs to the organization of the source, which is the composer's: composing
     * only accepts questions of the composer's own bank.</p>
     *
     * @param source   la version elegida al componer, con su item cargado
     * @param authorId el profesor que compone, que es el dueno de la copia
     * @param copiedAt el instante de la composicion
     * @return la copia, todavia sin guardar
     */
    public static ItemEntity copyOf(final ItemVersionEntity source, final String authorId, final Instant copiedAt) {
        final ItemEntity sourceItem = source.getItem();
        final ItemEntity copy = new ItemEntity(sourceItem.getOrganizationId(), authorId, copiedAt);
        copy.sourceItemId = sourceItem.isCopy() ? sourceItem.getSourceItemId() : sourceItem.getId();
        copy.sourceItemVersionId = source.getId();
        // llm 4.109.0: la copia arranca con los terminos que el profesor dejo en la pregunta del banco.
        copy.keyTerms = sourceItem.getKeyTerms();
        copy.addVersion(source.getStatement(), source.getType(), source.getPayload(), source.getCriterion(),
                copiedAt, source.isAiCorrection());
        return copy;
    }

    /**
     * HU89 - Copia una pregunta publicada al banco de otro profesor.
     *
     * <p>A diferencia de {@link #copyOf}, el resultado es una pregunta del banco: aparece en
     * "Mi banco" de quien la copia, que la puede editar, publicar o dar de baja como cualquier
     * otra. Solo recuerda de donde salio.</p>
     *
     * @param source         la version vigente de la pregunta publicada, con su item cargado
     * @param organizationId HU112: the organization of whoever copies it; for a PLATFORM publication it
     *                       can differ from the source's
     * @param authorId       el profesor que la copia
     * @param cohortId       HU111: el curso del banco al que se copia
     * @param copiedAt       el instante de la copia
     * @return la pregunta nueva, todavia sin guardar
     */
    public static ItemEntity fromMarketplace(final ItemVersionEntity source, final UUID organizationId,
                                             final String authorId, final UUID cohortId, final Instant copiedAt) {
        final ItemEntity copy = new ItemEntity(organizationId, authorId, copiedAt);
        copy.courseCohortId = cohortId;
        copy.marketplaceSourceItemId = source.getItem().getId();
        copy.marketplaceSourceVersionId = source.getId();
        copy.addVersion(source.getStatement(), source.getType(), source.getPayload(), source.getCriterion(),
                copiedAt, source.isAiCorrection());
        return copy;
    }

    /**
     * HU89 - Si la pregunta esta publicada en el catalogo.
     *
     * @return {@code true} si tiene una publicacion activa
     */
    public boolean isShared() {
        return sharingId != null;
    }

    /**
     * HU89 - Publica la pregunta, o deja la publicacion que ya tenia: publicar dos veces no la
     * mueve en el catalogo.
     *
     * <p>HU112: sharing again with another scope only changes who sees it; the publication and its
     * position in the catalogue stay.</p>
     *
     * @param newSharingId la identidad de la publicacion, si es nueva
     * @param scope        HU112: who sees the publication
     * @param at           el instante de la publicacion, si es nueva
     */
    public void share(final UUID newSharingId, final SharingScope scope, final Instant at) {
        if (!isShared()) {
            this.sharingId = newSharingId;
            this.sharedAt = at;
        }
        this.sharingScope = scope;
    }

    /**
     * HU89 - La saca del catalogo. Las copias que ya se hicieron no cambian.
     *
     * <p>En la base, sin publicacion es {@code null} en las dos columnas
     * ({@code ck_items_sharing_complete}): no hay otro valor que signifique "no publicada".</p>
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void withdraw() {
        this.sharingId = null;
        this.sharedAt = null;
        this.sharingScope = null;
    }

    /**
     * Reparto equitativo: la pregunta del banco de la que sale este item. Es lo que no cambia entre
     * ediciones, porque cada composicion copia de nuevo todas las preguntas (HU50).
     *
     * @return el item de origen si es una copia; si no, el propio
     */
    public Long originItemId() {
        return isCopy() ? sourceItemId : id;
    }

    /**
     * Si el item es la copia de un contenido y no una pregunta del banco (HU50).
     *
     * @return {@code true} si salio de copiar una pregunta al componer
     */
    public boolean isCopy() {
        return sourceItemId != null;
    }

    /**
     * Agrega una nueva version al item calculando el numero de version correlativo, sin sugerencia de IA (HU123).
     *
     * @param versionStatement texto o consigna de la pregunta
     * @param versionType tipo autocorregible de la pregunta (HU12)
     * @param versionPayload lo que ve el alumno, como texto JSON (HU12)
     * @param versionCriterion la clave de correccion, como texto JSON (HU12)
     * @param versionCreatedAt fecha y hora de creacion de la version
     * @return la entidad ItemVersionEntity creada y asociada
     */
    public ItemVersionEntity addVersion(final String versionStatement, final ItemType versionType,
                                        final String versionPayload, final String versionCriterion,
                                        final Instant versionCreatedAt) {
        return addVersion(versionStatement, versionType, versionPayload, versionCriterion, versionCreatedAt, false);
    }

    /**
     * Agrega una nueva version al item calculando el numero de version correlativo.
     *
     * @param versionStatement texto o consigna de la pregunta
     * @param versionType tipo autocorregible de la pregunta (HU12)
     * @param versionPayload lo que ve el alumno, como texto JSON (HU12)
     * @param versionCriterion la clave de correccion, como texto JSON (HU12)
     * @param versionCreatedAt fecha y hora de creacion de la version
     * @param versionAiCorrection HU123: si se pide la sugerencia de correccion con IA de las respuestas
     * @return la entidad ItemVersionEntity creada y asociada
     */
    public ItemVersionEntity addVersion(final String versionStatement, final ItemType versionType,
                                        final String versionPayload, final String versionCriterion,
                                        final Instant versionCreatedAt, final boolean versionAiCorrection) {
        final int nextVersionNumber = versions.size() + 1;
        final ItemVersionEntity newVersion = new ItemVersionEntity(this, nextVersionNumber, versionStatement,
                versionType, versionPayload, versionCriterion, versionCreatedAt);
        newVersion.setAiCorrection(versionAiCorrection);
        this.versions.add(newVersion);
        return newVersion;
    }

    /**
     * Obtiene la version vigente (la mas reciente) del item.
     *
     * @return la ultima ItemVersionEntity, o null si no posee versiones
     */
    public ItemVersionEntity getLatestVersion() {
        if (versions.isEmpty()) {
            return null;
        }
        return versions.get(versions.size() - 1);
    }

    /**
     * HU91 - Completa la cohorte de un item importado sin ella, cuando se lo vuelve a importar con la cohorte.
     * Nunca pisa una que ya tenia, ni le pone cohorte a un item sin origen.
     *
     * @param cohort la cohorte que trae la reimportacion, o {@code null}
     * @return {@code true} si la completo
     */
    public boolean completeOriginCohort(final UUID cohort) {
        if (cohort == null || originCourseCohortId != null || originGenerationRequestId == null) {
            return false;
        }
        originCourseCohortId = cohort;
        return true;
    }
}
