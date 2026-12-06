package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentDrawRuleEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.DistributionMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio de los contenidos teoricos compuestos (HU14).
 *
 * <p>Las preguntas del contenido viajan con el por la cascada de
 * {@link ContentEntity}: no hay un repositorio aparte para ellas porque no se
 * tocan sueltas.</p>
 */
@Repository
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface ContentRepository extends NoDeleteRepository<ContentEntity, UUID> {

    /**
     * HU112: organizations represented by persisted content, including logically deleted content.
     * @return organization ids in stable order
     */
    @Query("select distinct c.organizationId from ContentEntity c order by c.organizationId")
    List<UUID> findDistinctOrganizationIds();

    /**
     * QA H-01: las versiones anteriores con la ponderacion vigente pendiente y sin intentos abiertos, de la
     * marca mas vieja a la mas nueva.
     * @param organizationId organizacion
     * @param page tamano del lote
     * @return ids de las versiones listas para recibir la ponderacion
     */
    @Query("select c.id from ContentEntity c where c.organizationId = :organizationId "
            + "and c.pointsSyncRequestedAt is not null and c.deletedAt is null "
            + "and not exists (select d.id from DraftAttemptEntity d where d.contentId = c.id "
            + "and d.closed = false and d.deletedAt is null) "
            + "order by c.pointsSyncRequestedAt, c.id")
    List<UUID> findPointsSyncDue(@Param("organizationId") UUID organizationId, Pageable page);

    /**
     * Numero de una version, contando tambien las anteriores dadas de baja.
     * @param challengeId desafio
     * @param createdAt instante de composicion serializado por challenge_owner
     * @return numero de version
     */
    long countByChallengeIdAndCreatedAtLessThanEqual(UUID challengeId, Instant createdAt);

    /**
     * HU112 - A live content item in the caller organization.
     * @param id content id
     * @param organizationId caller organization
     * @return the content if it belongs to the organization
     */
    Optional<ContentEntity> findByIdAndOrganizationIdAndDeletedAtIsNull(UUID id, UUID organizationId);

    /**
     * HU53: contenidos vivos que usan cualquier version del item.
     * @param itemId pregunta editada
     * @return contenidos afectados; las versiones historicas no se filtran
     */
    @Query("select distinct c.id from ContentItemEntity ci join ci.content c join ci.itemVersion v "
            + "where v.item.id = :itemId and v.item.deletedAt is null and ci.deletedAt is null and c.deletedAt is null "
            + "order by c.id")
    List<UUID> findActiveIdsUsingItem(@Param("itemId") Long itemId);

    /**
     * El desafio del contenido sin cargar la entidad: quien despues la bloquea la lee fresca.
     * @param id contenido
     * @return el desafio; vacio si no existe o no tiene desafio
     */
    @Query("select c.challengeId from ContentEntity c where c.id = :id")
    Optional<UUID> findChallengeIdById(@Param("id") UUID id);

    /**
     * HU112: live contents in the caller organization that use any version of an item.
     * @param itemId edited item
     * @param organizationId caller organization
     * @return affected content ids in that organization
     */
    @Query("select distinct c.id from ContentItemEntity ci join ci.content c join ci.itemVersion v "
            + "where v.item.id = :itemId and c.organizationId = :organizationId "
            + "and v.item.deletedAt is null and ci.deletedAt is null and c.deletedAt is null order by c.id")
    List<UUID> findActiveIdsUsingItemAndOrganizationId(@Param("itemId") Long itemId,
                                                        @Param("organizationId") UUID organizationId);

    /**
     * HU53: serializa el registro de ediciones solapadas antes de asignarles el orden durable.
     * No lo toma el worker ni el profesor al corregir una evaluacion.
     * @param id contenido
     * @return contenido vivo bloqueado hasta confirmar la edicion
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ContentEntity c where c.id = :id and c.deletedAt is null")
    Optional<ContentEntity> lockById(@Param("id") UUID id);

    /**
     * HU53: un cierre concurrente ve el criterio nuevo o entra en el alcance del pedido.
     * Los cierres comparten este bloqueo; no esperan al worker.
     * @param id contenido del intento
     * @return contenido bloqueado en modo compartido
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from ContentEntity c where c.id = :id and c.deletedAt is null")
    Optional<ContentEntity> lockForGrading(@Param("id") UUID id);

    /**
     * Reparto equitativo: bloquea las reglas equitativas del contenido para que dos entradas simultaneas no
     * lean el mismo conteo.
     *
     * <p>La apertura solo tiene el contenido y el desafio en modo compartido, que no ordena a dos aperturas. Este
     * bloqueo si las ordena, y solo a las de reglas equitativas: las reglas al azar y los cierres no lo toman. Alcanza
     * con las reglas del contenido vigente porque todas las aperturas en curso usan el mismo (la edicion espera al
     * bloqueo compartido del contenido). El orden por id evita que dos aperturas tomen varias reglas al reves.</p>
     *
     * @param contentId el contenido vigente, ya bloqueado en modo compartido
     * @param mode      {@code BALANCED}
     * @return las reglas equitativas vivas, bloqueadas hasta el fin de la transaccion
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ContentDrawRuleEntity r where r.content.id = :contentId and r.distributionMode = :mode "
            + "and r.deletedAt is null order by r.id")
    List<ContentDrawRuleEntity> lockRulesByMode(@Param("contentId") UUID contentId, @Param("mode") DistributionMode mode);
    /**
     * CI-53: las versiones de pregunta que compone un contenido, sin traer las preguntas.
     *
     * <p>El contenido compuesto es inmutable, asi que leerlo no necesita bloqueo: la
     * coordinacion entre guardado, lectura y cierre se hace sobre la fila del intento.</p>
     *
     * @param contentId el contenido
     * @return los ids de {@code item_versions} que lo componen; vacio si no existe
     */
    @Query("select ci.itemVersion.id from ContentItemEntity ci where ci.content.id = :contentId")
    java.util.Set<Long> findComposedVersionIds(@Param("contentId") UUID contentId);

    /**
     * HU60 CA1: el listado de "Mis cuestionarios", del mas nuevo al mas viejo.
     *
     * <p>Cuenta las preguntas con un {@code count} agrupado en la misma consulta,
     * en vez de traer la coleccion completa de cada contenido: eso evitaba un
     * N+1 (una consulta extra por fila de la pagina, disparada al pedir
     * {@code content.getItems().size()} sobre la relacion lazy).</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param authorId el profesor que compuso los contenidos
     * @param pageable la pagina pedida
     * @return una pagina de resumenes propios, ordenada por fecha descendente
     */
    @Query(
            value = "select new ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse("
                    + "c.id, c.totalPoints, c.correction, count(i), c.createdAt, c.gradeScale, c.quizMode, "
                    + "c.presentationMode, c.navigation, c.levelKind, c.shuffleQuestions) "
                    + "from ContentEntity c left join c.items i "
                    + "where c.organizationId = :organizationId and c.authorId = :authorId "
                    + "group by c.id, c.totalPoints, c.correction, c.createdAt, c.gradeScale, c.quizMode, "
                    + "c.presentationMode, c.navigation, c.levelKind, c.shuffleQuestions "
                    + "order by c.createdAt desc, c.id",
            countQuery = "select count(c) from ContentEntity c "
                    + "where c.organizationId = :organizationId and c.authorId = :authorId")
    Page<ContentSummaryResponse> findSummariesByAuthorId(@Param("organizationId") UUID organizationId,
                                                         @Param("authorId") String authorId, Pageable pageable);

    /**
     * Catalogo del curso o copias propias sin curso.
     *
     * <p>F-01: "Mis cuestionarios" nunca incluye contenido de una cohorte, aunque el profesor sea su autor:
     * ese contenido se lista por curso ({@code cohortId}) y no en el banco personal. Las filas legacy sin
     * {@code owner_type} siguen contando como propias.</p>
     *
     * @param organizationId HU112: organizacion de quien consulta
     * @param authorId identidad
     * @param cohortId curso opcional
     * @param pageable pagina
     * @return resumenes activos
     */
    @Query(
            value = "select new ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse("
                    + "c.id, c.totalPoints, c.correction, count(i), c.createdAt, c.gradeScale, c.quizMode, "
                    + "c.presentationMode, c.navigation, c.levelKind, c.shuffleQuestions) "
                    + "from ContentEntity c left join c.items i "
                    + "where c.organizationId = :organizationId and c.deletedAt is null "
                    + "and (i is null or i.deletedAt is null) "
                    + "and ((:cohortId is not null and c.courseCohortId = :cohortId) "
                    + "or (:cohortId is null and c.courseCohortId is null and c.authorId = :authorId "
                    + "and (c.ownerType is null "
                    + "or c.ownerType <> ar.edu.utn.frc.tup.p4.models.ContentOwnerType.COHORT))) "
                    + "group by c.id, c.totalPoints, c.correction, c.createdAt, c.gradeScale, c.quizMode, "
                    + "c.presentationMode, c.navigation, c.levelKind, c.shuffleQuestions "
                    + "order by c.createdAt desc, c.id",
            countQuery = "select count(c) from ContentEntity c "
                    + "where c.organizationId = :organizationId and c.deletedAt is null "
                    + "and ((:cohortId is not null and c.courseCohortId = :cohortId) "
                    + "or (:cohortId is null and c.courseCohortId is null and c.authorId = :authorId "
                    + "and (c.ownerType is null "
                    + "or c.ownerType <> ar.edu.utn.frc.tup.p4.models.ContentOwnerType.COHORT)))")
    Page<ContentSummaryResponse> findSummariesByCourse(@Param("organizationId") UUID organizationId,
                                                        @Param("authorId") String authorId,
                                                        @Param("cohortId") UUID cohortId, Pageable pageable);

    /**
     * HU71: la escala de nota de un contenido, sin cargar sus preguntas.
     *
     * @param contentId el contenido
     * @return su escala, o vacio si el contenido no existe
     */
    @Query("select c.gradeScale from ContentEntity c where c.id = :contentId")
    Optional<Integer> findGradeScaleById(@Param("contentId") UUID contentId);

    /**
     * HU112: the grade scale of live content in the caller organization.
     * @param contentId content id
     * @param organizationId caller organization
     * @return the configured scale, if the content belongs to that organization
     */
    @Query("select c.gradeScale from ContentEntity c where c.id = :contentId "
            + "and c.organizationId = :organizationId and c.deletedAt is null")
    Optional<Integer> findGradeScaleByIdAndOrganizationId(@Param("contentId") UUID contentId,
                                                           @Param("organizationId") UUID organizationId);

    /**
     * HU79: el modo de un contenido, sin cargar sus preguntas. Con {@code WIZARD} el intento se
     * resuelve de a una pregunta y los caminos del cuestionario comun quedan cerrados.
     *
     * @param contentId el contenido
     * @return su modo, o vacio si el contenido no existe
     */
    @Query("select c.quizMode from ContentEntity c where c.id = :contentId")
    Optional<QuizMode> findQuizModeById(@Param("contentId") UUID contentId);

    /**
     * HU64 CA3: si el desafio ya tenia contenido, el evento no se repite.
     *
     * @param challengeId el desafio del motor
     * @return si ya hay algun contenido para ese desafio
     */
    boolean existsByChallengeId(UUID challengeId);

    /**
     * HU112 - The organization of a content, the one its children (attempts, evaluations, corrections)
     * inherit. It reads deleted contents too: an event about an old evaluation still belongs to it.
     *
     * @param id the content
     * @return its organization, or empty if the content does not exist
     */
    @Query("select c.organizationId from ContentEntity c where c.id = :id")
    Optional<UUID> findOrganizationIdById(@Param("id") UUID id);

    /**
     * Los ids de todas las composiciones vigentes de un desafio: cada edicion deja una nueva, y los intentos
     * de cualquiera de ellas cuentan para decidir si el cuestionario se puede editar.
     *
     * @param challengeId el desafio del motor
     * @return los ids de sus contenidos sin dar de baja
     */
    @Query("select c.id from ContentEntity c where c.challengeId = :challengeId and c.deletedAt is null")
    List<UUID> findActiveIdsByChallengeId(@Param("challengeId") UUID challengeId);

    /**
     * HU112: live content ids for a challenge, restricted to one organization.
     * @param challengeId engine challenge
     * @param organizationId caller organization
     * @return active content ids
     */
    @Query("select c.id from ContentEntity c where c.challengeId = :challengeId "
            + "and c.organizationId = :organizationId and c.deletedAt is null order by c.id")
    List<UUID> findActiveIdsByChallengeIdAndOrganizationId(@Param("challengeId") UUID challengeId,
                                                            @Param("organizationId") UUID organizationId);

    /**
     * HU65: el contenido vigente de un desafio es el ultimo compuesto.
     *
     * @param challengeId el desafio del motor
     * @return el contenido vigente, si hay alguno
     */
    Optional<ContentEntity> findFirstByChallengeIdOrderByCreatedAtDesc(UUID challengeId);

    /**
     * Todos los cuestionarios de varios desafios en una sola consulta (elegibilidad en lote). Del mismo modo que
     * {@link #findFirstByChallengeIdOrderByCreatedAtDesc}, incluye los dados de baja: el vigente es el ultimo compuesto.
     *
     * @param challengeIds los desafios del motor
     * @return los cuestionarios de esos desafios, sin orden garantizado
     */
    List<ContentEntity> findByChallengeIdIn(Collection<UUID> challengeIds);

    /**
     * HU89: el contenido vigente de un desafio publicado en el marketplace del motor.
     *
     * <p>A diferencia de {@link #findFirstByChallengeIdOrderByCreatedAtDesc}, ignora los
     * contenidos dados de baja: no se copia ni se muestra algo que ya no existe para nadie.</p>
     *
     * @param challengeId el desafio del motor
     * @return el contenido vigente y vivo, si hay alguno
     */
    Optional<ContentEntity> findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(UUID challengeId);

    /**
     * HU89: el contenido vigente de un desafio, bloqueado para copiarlo.
     *
     * <p>Misma busqueda que {@link #findFirstByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc},
     * pero con {@code FOR UPDATE}: la edicion de puntajes (HU49) guarda la misma fila, asi que
     * espera a que termine la copia y la copia espera a una edicion en curso. La revision que se
     * compara es la de lo que se copia. Se bloquea en la misma lectura y no despues, para no
     * quedarse con una instancia ya cargada antes del bloqueo.</p>
     *
     * @param challengeId el desafio del motor
     * @return el contenido vigente y vivo, bloqueado hasta el fin de la transaccion
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<ContentEntity> findTopByChallengeIdAndDeletedAtIsNullOrderByCreatedAtDesc(UUID challengeId);

    /**
     * CI-73 (HU48): si alguna version de la pregunta esta en un contenido activo con ese modo de correccion.
     *
     * <p>Cuenta cualquier version del item, no solo la vigente: un contenido compuesto antes de HU50
     * apunta a una version del banco y sigue usando la pregunta. Filtra la baja logica del contenido y
     * de su fila (AGENTS 6.4); la version no, porque un contenido puede usar una version ya reemplazada.</p>
     *
     * @param itemId     la pregunta
     * @param correction el modo de correccion buscado
     * @return {@code true} si hay al menos un contenido asi
     */
    @Query("select count(ci) > 0 from ContentItemEntity ci join ci.content c join ci.itemVersion v "
            + "where v.item.id = :itemId and c.correction = :correction "
            + "and c.deletedAt is null and ci.deletedAt is null")
    boolean existsActiveContentUsingItem(@Param("itemId") Long itemId, @Param("correction") CorrectionMode correction);

    /**
     * HU52 (CI-68): si alguna version de la pregunta esta en un contenido activo de ese modo de
     * cuestionario. Mismos cruces y filtros que {@link #existsActiveContentUsingItem}.
     *
     * @param itemId   la pregunta
     * @param quizMode el modo del cuestionario buscado
     * @return {@code true} si hay al menos un contenido asi
     */
    @Query("select count(ci) > 0 from ContentItemEntity ci join ci.content c join ci.itemVersion v "
            + "where v.item.id = :itemId and c.quizMode = :quizMode "
            + "and c.deletedAt is null and ci.deletedAt is null")
    boolean existsActiveContentUsingItemInQuizMode(@Param("itemId") Long itemId, @Param("quizMode") QuizMode quizMode);

    /**
     * HU51 (CI-72): un contenido vivo que usa alguna version de la pregunta, con su cohorte.
     *
     * @param contentId      el contenido
     * @param courseCohortId su cohorte, o {@code null} si no tiene curso identificado
     */
    record ItemUsage(UUID contentId, UUID courseCohortId) {
    }

    /**
     * HU51 (CI-72): los contenidos vivos que usan alguna version de la pregunta, con su cohorte.
     *
     * <p>Mismos cruces y filtros que {@link #existsActiveContentUsingItem}: cualquier version del item, la
     * baja logica del contenido y de su fila filtrada, la version no.</p>
     *
     * @param itemId la pregunta
     * @return un elemento por contenido
     */
    @Query("select distinct new ar.edu.utn.frc.tup.p4.repositories.ContentRepository$ItemUsage(c.id, c.courseCohortId) "
            + "from ContentItemEntity ci join ci.content c join ci.itemVersion v "
            + "where v.item.id = :item and c.deletedAt is null and ci.deletedAt is null")
    List<ItemUsage> findActiveUsagesOfItem(@Param("item") Long itemId);

    /**
     * HU51 (CI-54): si alguna version de la pregunta esta en un contenido vivo de una cohorte archivada.
     *
     * <p>HU112: the archive counts only for contents of the organization it was projected for.</p>
     *
     * @param itemId la pregunta
     * @return {@code true} si hay al menos un contenido asi
     */
    @Query("select count(ci) > 0 from ContentItemEntity ci join ci.content c join ci.itemVersion v "
            + "where v.item.id = :item and c.deletedAt is null and ci.deletedAt is null "
            + "and exists (select s.courseCohortId from CourseCohortStateEntity s "
            + "where s.courseCohortId = c.courseCohortId and s.organizationId = c.organizationId "
            + "and s.deletedAt is null)")
    boolean existsActiveContentUsingItemInArchivedCohort(@Param("item") Long itemId);

    /**
     * Issue #169: si la cohorte tiene algo de Teoricos, para distinguir {@code NO_DATA} de un {@code OK} en cero.
     *
     * <p>Cuenta un contenido vivo de la cohorte, o uno dado de baja que todavia tiene entregas vivas: las entregas
     * de un cuestionario reemplazado siguen siendo de la cohorte. Un contenido sin cohorte no cuenta en ninguna.</p>
     *
     * @param organizationId HU112: la organizacion de quien consulta
     * @param cohortId       la cohorte
     * @return {@code true} si la cohorte tiene contenidos o entregas teoricas
     */
    @Query("select count(c) > 0 from ContentEntity c "
            + "where c.organizationId = :organizationId and c.courseCohortId = :cohortId "
            + "and (c.deletedAt is null or exists (select e.id from EvaluationEntity e "
            + "where e.contentId = c.id and e.deletedAt is null))")
    boolean hasTheoryInCohort(@Param("organizationId") UUID organizationId, @Param("cohortId") UUID cohortId);
}
