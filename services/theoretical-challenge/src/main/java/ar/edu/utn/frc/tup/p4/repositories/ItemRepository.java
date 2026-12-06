package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemUsageResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemBankRow;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryFilter;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Repositorio Spring Data JPA para la gestion de Items del banco de preguntas (HU10).
 */
@Repository
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface ItemRepository extends NoDeleteRepository<ItemEntity, Long> {

    /**
     * Vocales acentuadas, dieresis, enie y cedilla: lo que la busqueda ignora. Van tambien en
     * mayuscula porque {@code lower()} de PostgreSQL solo las baja si la base tiene un
     * {@code LC_CTYPE} con Unicode; con {@code C} dejaria "OPCIÓN" sin tocar.
     */
    String ACCENTED = "áàäâãéèëêíìïîóòöôõúùüûñçÁÀÄÂÃÉÈËÊÍÌÏÎÓÒÖÔÕÚÙÜÛÑÇ";

    /** Lo que reemplaza a cada caracter de {@link #ACCENTED}, en el mismo orden. */
    String PLAIN = "aaaaaeeeeiiiiooooouuuuncaaaaaeeeeiiiiooooouuuunc";

    /** El enunciado vigente en minuscula y sin acentos, en SQL portable (PostgreSQL y H2). */
    String FOLDED_STATEMENT = "cast(function('translate', lower(v.statement), '" + ACCENTED + "', '" + PLAIN
            + "') as String)";

    /**
     * Los filtros del listado, compartidos por la pagina y por su conteo.
     *
     * <p>HU50: las copias que se hacen al componer no son del banco. Sin el
     * {@code sourceItemId is null}, cada contenido compuesto sumaria al listado una
     * fila por pregunta, identica a la original.</p>
     *
     * <p>HU110: {@code :categoryId} deja solo las preguntas de esa categoria (BAN-07: o de alguna de sus
     * subcategorias) y {@code :uncategorized}
     * solo las que no tienen ninguna categoria viva del curso de la pregunta (BAN-07: las personales anteriores ya
     * no cuentan); el mismo predicado que las etiquetas de {@code ItemCategoryLinkRepository.findTagsOf}.</p>
     *
     * <p>HU111: {@code :cohortId} deja las preguntas de ese curso, de todos sus docentes: el banco es del curso y no
     * de quien la escribio. Que el profesor sea docente del curso ya lo valido Cursos antes de llegar aca. Sin
     * curso, el banco es lo que escribio el profesor.</p>
     */
    String BANK_FILTER = "from ItemEntity i join i.versions v "
            + "where i.organizationId = :organizationId "
            + "and ((:cohortId is not null and i.courseCohortId = :cohortId) "
            + "or (:cohortId is null and i.authorId = :authorId)) "
            + "and i.deletedAt is null and i.sourceItemId is null and i.inBank = true "
            + "and v.versionNumber = (select max(v2.versionNumber) from ItemVersionEntity v2 where v2.item = i) "
            + "and (:type is null or v.type = :type) "
            + "and (:pattern is null or " + FOLDED_STATEMENT + " like :pattern escape '\\') "
            + "and (:#{#category.categoryId()} is null or exists (select cl from ItemCategoryLinkEntity cl "
            + "join ItemCategoryEntity cc on cc.id = cl.categoryId "
            + "where (cc.id = :#{#category.categoryId()} or cc.parentId = :#{#category.categoryId()}) "
            + "and cl.itemId = i.id and cl.deletedAt is null and cc.deletedAt is null)) "
            + "and (:#{#category.onlyUncategorized()} = false or not exists (select ul from ItemCategoryLinkEntity ul "
            + "join ItemCategoryEntity uc on uc.id = ul.categoryId "
            + "where ul.itemId = i.id and ul.deletedAt is null and uc.deletedAt is null "
            + "and uc.courseCohortId = i.courseCohortId))";

    /**
     * HU89: los filtros del catalogo de preguntas publicadas, compartidos por la pagina y su
     * conteo. Mismas reglas de version vigente y de busqueda que {@link #BANK_FILTER}, sobre las
     * preguntas de todos los profesores que tienen una publicacion activa.
     *
     * <p>HU112: only publications of the caller's organization, plus those shared as {@code PLATFORM} by
     * any organization. Filtering by author only applies inside the caller's organization, so an author
     * id of another organization never narrows (and never reveals) anything.</p>
     */
    String MARKETPLACE_FILTER = "from ItemVersionEntity v join v.item i "
            + "where i.sharingId is not null and i.deletedAt is null and i.sourceItemId is null "
            + "and (i.organizationId = :organizationId "
            + "or i.sharingScope = ar.edu.utn.frc.tup.p4.models.SharingScope.PLATFORM) "
            + "and v.versionNumber = (select max(v2.versionNumber) from ItemVersionEntity v2 where v2.item = i) "
            + "and (:type is null or v.type = :type) "
            + "and (:author is null or (i.authorId = :author and i.organizationId = :organizationId)) "
            + "and (:pattern is null or " + FOLDED_STATEMENT + " like :pattern escape '\\')";

    /**
     * HU50: en cuantos cuestionarios en uso se copio la pregunta {@code i} del listado.
     *
     * <p>Cuenta desafios y solo con su contenido vigente: recomponer un desafio crea
     * un contenido nuevo y el motor abre los intentos sobre el ultimo
     * ({@link ContentRepository#findFirstByChallengeIdOrderByCreatedAtDesc}), asi que
     * los reemplazados ya no los ve ningun alumno. Un contenido con dos versiones de
     * la misma pregunta tambien cuenta una vez. Va como subconsulta dentro de la fila,
     * para no hacer una consulta mas por cada pregunta de la pagina.</p>
     *
     * <p>HU89: solo las copias de quien consulta ({@code :authorId}), o las de un contenido del mismo curso que
     * la pregunta (el banco es del curso, y otro docente la compone). Un contenido de otro curso que compuso otro
     * docente no se cuenta: quien consulta no tiene por que enterarse de el. Copiar un desafio del marketplace copia
     * sus preguntas con la misma trazabilidad, y sin este filtro el uso de otro profesor sumaria en el banco del
     * autor original.</p>
     */
    String USED_IN_CONTENTS = "select count(distinct uc.challengeId) from ContentItemEntity uci "
            + "join uci.content uc join uci.itemVersion ucv join ucv.item ucopy "
            + "where ucopy.sourceItemId = i.id and (ucopy.authorId = :authorId "
            + "or (i.courseCohortId is not null and uc.courseCohortId = i.courseCohortId)) "
            + "and ucopy.deletedAt is null and ucv.deletedAt is null "
            + "and uci.deletedAt is null and uc.deletedAt is null "
            + "and uc.createdAt = (select max(ucc.createdAt) from ContentEntity ucc "
            + "where ucc.challengeId = uc.challengeId and ucc.deletedAt is null)";

    /**
     * HU50: los contenidos vigentes en los que se copio una pregunta del banco, del mas
     * nuevo al mas viejo.
     *
     * <p>Una fila por copia: el profesor ve el contenido y la copia que tiene que
     * editar si quiere arreglarla ahi. Solo el contenido vigente de cada desafio, por
     * el mismo motivo que {@link #USED_IN_CONTENTS}: editar la copia de uno
     * reemplazado no arregla nada de lo que ven los alumnos. Los contenidos
     * compuestos antes de HU50 apuntan al banco y no tienen copia, asi que no
     * aparecen.</p>
     *
     * <p>HU89: solo las copias de quien consulta o de los contenidos de su curso, por lo mismo que
     * {@link #USED_IN_CONTENTS}. Ademas, mostrar la copia de otro profesor le daria al
     * autor original el id de un contenido ajeno.</p>
     *
     * @param itemId   la pregunta del banco
     * @param callerId quien consulta: ve sus propias copias y las de los contenidos del curso de la pregunta
     * @return las copias de la pregunta, con su contenido
     */
    @Query("select new ar.edu.utn.frc.tup.p4.dtos.item.ItemUsageResponse("
            + "c.id, c.challengeId, copyItem.id, copyItem.sourceItemVersionId, c.createdAt) "
            + "from ContentItemEntity ci join ci.content c join ci.itemVersion cv join cv.item copyItem "
            + "where copyItem.sourceItemId = :itemId "
            + "and (copyItem.authorId = :callerId "
            + "or c.courseCohortId = (select bank.courseCohortId from ItemEntity bank where bank.id = :itemId)) "
            + "and copyItem.deletedAt is null and cv.deletedAt is null "
            + "and ci.deletedAt is null and c.deletedAt is null "
            + "and c.createdAt = (select max(cc.createdAt) from ContentEntity cc "
            + "where cc.challengeId = c.challengeId and cc.deletedAt is null) "
            + "order by c.createdAt desc, c.id, copyItem.id")
    List<ItemUsageResponse> findCopiesOf(@Param("itemId") Long itemId, @Param("callerId") String callerId);

    /**
     * Las preguntas activas del banco de un autor, sin las copias de sus contenidos (HU11, HU50).
     *
     * @param authorId el dueno del banco
     * @return las preguntas originales del autor que no estan dadas de baja
     */
    List<ItemEntity> findAllByAuthorIdAndDeletedAtIsNullAndSourceItemIdIsNull(String authorId);

    /**
     * Una pagina del banco activo de un autor, ya proyectada a la fila del listado (HU58).
     *
     * <p>Una sola consulta por pagina: une cada item con su version vigente (la de mayor
     * {@code versionNumber}) y arma la fila ahi mismo. Antes se traian las entidades y, por
     * cada una, todas sus versiones para contarlas: hasta 50 consultas extra por pagina. El
     * total de versiones es el numero de la vigente, porque las versiones se numeran 1..n
     * sin huecos y nunca se borran.</p>
     *
     * <p>La busqueda ignora mayusculas y acentos: "opcion" encuentra "Opción". El patron
     * tiene que llegar ya en minuscula, sin acentos y escapado ({@code ItemListingQuery}).
     * El {@code order by} lo agrega el {@link Pageable}, desde la lista blanca de
     * {@link ar.edu.utn.frc.tup.p4.models.ItemSortField}.</p>
     *
     * <p>HU110: la fila sale sin categorias; el servicio las lee en lote para toda la pagina.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param authorId      dueno del banco
     * @param type          tipo de la version vigente, o {@code null} para todos
     * @param pattern       patron {@code like} sobre el enunciado, o {@code null} para no buscar
     * @param category      HU110: la categoria del profesor por la que filtrar, "Sin categoria" o ninguna
     * @param cohortId      HU111: el curso por el que filtrar, o {@code null} para todos
     * @param pageable      pagina, tamano y orden pedidos
     * @return la pagina de filas del listado, con sus totales
     */
    @Query(value = "select new ar.edu.utn.frc.tup.p4.models.ItemBankRow("
            + "i.id, v.id, v.versionNumber, v.statement, v.type, i.authorId, v.versionNumber, v.createdAt, "
            + "(" + USED_IN_CONTENTS + "), i.sharingId, i.sharedAt, i.courseCohortId) "
            + BANK_FILTER,
            countQuery = "select count(i) " + BANK_FILTER)
    Page<ItemBankRow> searchBankSummaries(@Param("organizationId") UUID organizationId,
                                          @Param("authorId") String authorId, @Param("type") ItemType type,
                                          @Param("pattern") String pattern,
                                          @Param("category") ItemCategoryFilter category,
                                          @Param("cohortId") UUID cohortId, Pageable pageable);

    /**
     * Loads one active item only if it belongs to the given author (HU11).
     *
     * <p>Excludes logically deleted items: a deleted item is neither readable nor
     * editable through the administration API.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param id       identity of the item
     * @param authorId author that must own it
     * @return the active item owned by the author, empty otherwise
     */
    Optional<ItemEntity> findByIdAndOrganizationIdAndAuthorIdAndDeletedAtIsNull(Long id, UUID organizationId,
                                                                               String authorId);

    /**
     * An active item of the organization, whoever authored it: a quiz copy is edited by the course, not by the
     * author of the copy, so the caller decides who may touch it.
     *
     * @param id             identity of the item
     * @param organizationId the caller's organization
     * @return the active item of the organization, empty otherwise
     */
    Optional<ItemEntity> findByIdAndOrganizationIdAndDeletedAtIsNull(Long id, UUID organizationId);

    /**
     * Loads an item of the organization, deleted or not.
     *
     * @param id             identity of the item
     * @param organizationId HU112: the caller's organization
     * @return the item, empty if it does not exist in that organization
     */
    Optional<ItemEntity> findByIdAndOrganizationId(Long id, UUID organizationId);

    /**
     * HU84: el item vivo de un profesor que ya se importo de esa pregunta del generador.
     *
     * <p>Solo entre los items del mismo autor y no borrados, igual que el indice
     * {@code ux_items_author_origin}: un profesor no ve ni reusa el item de otro por el origen, y
     * puede volver a importar una pregunta que borro.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param authorId            el profesor que importa
     * @param generationRequestId el pedido de generacion de Tema 07
     * @param position            la posicion de la pregunta en el borrador
     * @return el item importado, o vacio si esa pregunta todavia no se importo
     */
    Optional<ItemEntity> findByOrganizationIdAndAuthorIdAndOriginGenerationRequestIdAndOriginPositionAndDeletedAtIsNull(
            UUID organizationId, String authorId, UUID generationRequestId, Integer position);

    /**
     * HU108: de un lote de origenes, los que el profesor ya importo y siguen vivos, en una sola consulta.
     *
     * <p>Mismo criterio que {@code ux_items_author_origin}: solo los items del autor que no estan borrados.</p>
     *
     * @param organizationId       HU112: the caller's organization, filtered in the predicate
     * @param authorId             el profesor que importa
     * @param position             la posicion del origen
     * @param generationRequestIds los pedidos de generacion del lote
     * @return los pedidos que ya tienen un item vivo del profesor
     */
    @Query("select i.originGenerationRequestId from ItemEntity i where i.organizationId = :organizationId "
            + "and i.authorId = :authorId "
            + "and i.originPosition = :position and i.originGenerationRequestId in :ids and i.deletedAt is null")
    Set<UUID> findImportedOrigins(@Param("organizationId") UUID organizationId, @Param("authorId") String authorId,
                                  @Param("position") Integer position, @Param("ids") Collection<UUID> generationRequestIds);

    /**
     * Tells whether an item exists and belongs to the author, deleted or not (HU11).
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param id       identity of the item
     * @param authorId author that must own it
     * @return true when the item exists and is owned by that author
     */
    boolean existsByIdAndOrganizationIdAndAuthorId(Long id, UUID organizationId, String authorId);

    /**
     * Atomically marks a still-active item as logically deleted (HU11 CA2). Who may delete it is decided before,
     * by {@code BankItemAccess}.
     *
     * <p>The {@code deleted_at is null} guard makes the deletion idempotent even
     * under concurrent requests: only the call that actually transitions the item
     * reports one affected row, so the audit entry is written exactly once.</p>
     *
     * <p>HU50: una copia de un contenido nunca se da de baja suelta ({@code sourceItemId is null}).</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param id        identity of the item to delete
     * @param deletedAt instant of the deletion
     * @return the number of rows changed: 1 on a real deletion, 0 otherwise
     */
    @Modifying
    @Query("update ItemEntity i set i.deletedAt = :deletedAt "
            + "where i.id = :id and i.organizationId = :organizationId "
            + "and i.deletedAt is null and i.sourceItemId is null")
    int markDeleted(@Param("id") Long id, @Param("organizationId") UUID organizationId,
                    @Param("deletedAt") Instant deletedAt);

    /**
     * HU52 (CI-68, opcion C) - Bloquea la pregunta en exclusiva para editar la clave de una pregunta
     * del mago. Espera a las confirmaciones que la estan corrigiendo ({@link #lockForGrading}) y las
     * que lleguen esperan al commit de la edicion: ninguna informa con una clave y cierra con otra.
     *
     * @param id la pregunta
     * @return la pregunta bloqueada, o vacio si no existe
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ItemEntity i where i.id = :id")
    Optional<ItemEntity> lockForEdit(@Param("id") Long id);

    /**
     * HU52 (CI-68, opcion C) - Bloquea en modo compartido la pregunta de una version, para corregir una
     * confirmacion del mago. Las confirmaciones de distintos alumnos no se esperan entre si; una
     * edicion de la clave ({@link #lockForEdit}) si.
     *
     * @param versionId la version de la pregunta que se confirma
     * @return la pregunta bloqueada, o vacio si la version no existe
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select i from ItemEntity i where i.id = (select v.item.id from ItemVersionEntity v where v.id = :versionId)")
    Optional<ItemEntity> lockForGrading(@Param("versionId") Long versionId);

    /**
     * HU89: una pagina del catalogo de preguntas publicadas, de la publicacion mas nueva a la
     * mas vieja.
     *
     * <p>Devuelve la version vigente con su pregunta: el servicio arma la vista sin la clave de
     * correccion. El orden es fijo y lo aprovecha {@code idx_items_active_sharing}.</p>
     *
     * @param organizationId HU112: the caller's organization; rows of other organizations appear only when shared as PLATFORM
     * @param type     tipo de la version vigente, o {@code null} para todos
     * @param author   el profesor que la publico, o {@code null} para todos
     * @param pattern  patron {@code like} sobre el enunciado, o {@code null} para no buscar
     * @param pageable pagina y tamano pedidos, sin orden
     * @return la pagina de versiones vigentes publicadas
     */
    @Query(value = "select v " + MARKETPLACE_FILTER + " order by i.sharedAt desc, i.id desc",
            countQuery = "select count(v) " + MARKETPLACE_FILTER)
    Page<ItemVersionEntity> searchMarketplace(@Param("organizationId") UUID organizationId,
                                              @Param("type") ItemType type, @Param("author") String author,
                                              @Param("pattern") String pattern, Pageable pageable);

    /**
     * HU89: una pregunta con una publicacion activa, de cualquier profesor.
     *
     * @param id la pregunta
     * @return la pregunta publicada y viva, o vacio
     */
    Optional<ItemEntity> findByIdAndSharingIdIsNotNullAndDeletedAtIsNull(Long id);

    /**
     * HU89: la copia viva que un docente del curso ya hizo de esa version del catalogo (HU111): el banco es del
     * curso, asi que se copia una vez por curso y no una por profesor.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param cohortId  el curso del banco al que copia
     * @param versionId la version publicada que se copio
     * @return la copia anterior en ese curso, o vacio si todavia no se la copio ahi
     */
    Optional<ItemEntity> findByOrganizationIdAndCourseCohortIdAndMarketplaceSourceVersionIdAndDeletedAtIsNull(
            UUID organizationId, UUID cohortId, Long versionId);
}
