package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.SuggestionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for {@link EvaluationEntity}.
 *
 * <p>The {@code findByDeliveryId} method is the idempotency lookup used by HU16:
 * before persisting a new evaluation the service checks whether one already exists
 * for the given delivery ID and returns it as-is if found (HU16-CA2).</p>
 */
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface EvaluationRepository extends NoDeleteRepository<EvaluationEntity, UUID> {

    /**
     * Lee solo el contenido para autorizar antes de tomar el bloqueo de la evaluacion.
     * @param evaluationId entrega
     * @return contenido de la entrega viva
     */
    @Query("select e.contentId from EvaluationEntity e where e.id = :evaluationId and e.deletedAt is null")
    Optional<UUID> findActiveContentId(@Param("evaluationId") UUID evaluationId);

    /**
     * HU53: seleccion de entregas persistidas al guardar la edicion.
     * @param contentId contenido
     * @return evaluaciones vivas
     */
    List<EvaluationEntity> findByContentIdAndDeletedAtIsNull(UUID contentId);

    /**
     * HU112: live evaluations under a content in the caller organization.
     * @param contentId content id
     * @param organizationId caller organization
     * @return evaluations for that organization-owned content
     */
    @Query("select e from EvaluationEntity e join ContentEntity c on c.id = e.contentId "
            + "where e.contentId = :contentId and c.organizationId = :organizationId "
            + "and e.deletedAt is null and c.deletedAt is null")
    List<EvaluationEntity> findByContentIdAndOrganizationIdAndDeletedAtIsNull(@Param("contentId") UUID contentId,
                                                                               @Param("organizationId") UUID organizationId);

    /**
     * D22 - Las entregas vivas de un contenido, para el profesor que es su dueno. El contenido ya viene
     * autorizado y vivo; aca se filtra la baja logica de la entrega.
     *
     * @param contentId el contenido
     * @param pageable  la pagina, con su orden
     * @return la pagina de entregas
     */
    Page<EvaluationEntity> findByContentIdAndDeletedAtIsNull(UUID contentId, Pageable pageable);

    /**
     * D22 / HU19 - Reemplaza el alumno de sus entregas por el codigo que ya recibieron sus borradores.
     *
     * <p>Solo cambia las entregas cuyo borrador ya tiene el codigo: el {@code UPDATE} de los borradores aplica
     * la regla de D13 y la organizacion, y el codigo es un UUID nuevo de esta ejecucion, asi que una entrega de
     * otra organizacion o de un alumno que dejo de cumplir D13 nunca coincide. No filtra {@code deleted_at} ni
     * toca ninguna fecha, igual que el reemplazo de los borradores (D11).</p>
     *
     * @param organizationId organizacion del administrador
     * @param studentId     el identificador original del alumno
     * @param anonymousCode el codigo que ya recibieron sus borradores
     * @return cuantas entregas cambiaron
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update EvaluationEntity e set e.studentId = :anonymousCode where e.studentId = :studentId "
            + "and e.contentId in (select c.id from ContentEntity c where c.organizationId = :organizationId) "
            + "and e.deliveryId in (select d.deliveryId from DraftAttemptEntity d where d.studentId = :anonymousCode "
            + "and d.contentId = e.contentId)")
    int replaceStudentId(@Param("organizationId") UUID organizationId, @Param("studentId") String studentId,
                         @Param("anonymousCode") String anonymousCode);

    /**
     * D22 / HU19 - Los alumnos del lote que todavia aparecen en alguna entrega de la organizacion. Es parte de
     * la verificacion final de la anonimizacion, junto con la de los borradores y las apelaciones.
     *
     * @param organizationId la organizacion del ADMIN, por la del contenido de la entrega
     * @param studentIds     los alumnos del lote, con su identificador original
     * @return los que todavia aparecen, sin repetir
     */
    @Query("select distinct e.studentId from EvaluationEntity e, ContentEntity c where c.id = e.contentId "
            + "and e.studentId in :studentIds and c.organizationId = :organizationId")
    List<String> studentsStillPresent(@Param("organizationId") UUID organizationId,
                                      @Param("studentIds") Collection<String> studentIds);

    /**
     * Serializa las correcciones manuales de una misma evaluacion (HU33).
     *
     * @param id la evaluacion
     * @return la evaluacion bloqueada hasta terminar la transaccion
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from EvaluationEntity e where e.id = :id and e.deletedAt is null")
    Optional<EvaluationEntity> lockById(@Param("id") UUID id);

    /**
     * Finds an evaluation by its delivery identifier.
     *
     * @param deliveryId the delivery UUID sent by G09 in the dispatch
     * @return the existing evaluation, if any
     */
    Optional<EvaluationEntity> findByDeliveryId(UUID deliveryId);

    /**
     * HU112: an evaluation by delivery id, scoped to its content organization.
     * @param deliveryId delivery identifier
     * @param organizationId caller organization
     * @return the evaluation owned by that organization, if present
     */
    @Query("select e from EvaluationEntity e join ContentEntity c on c.id = e.contentId "
            + "where e.deliveryId = :deliveryId and c.organizationId = :organizationId "
            + "and e.deletedAt is null and c.deletedAt is null")
    Optional<EvaluationEntity> findByDeliveryIdAndOrganizationId(@Param("deliveryId") UUID deliveryId,
                                                                  @Param("organizationId") UUID organizationId);

    /**
     * La evaluacion de una entrega sin cargar la entidad: sirve para resolver el id y el contenido y recien
     * despues bloquear con {@link #lockById}, de modo que el bloqueo sea la primera lectura y no devuelva
     * una instancia vieja del contexto de persistencia.
     *
     * @param deliveryId la entrega
     * @param organizationId caller organization
     * @return el id y el contenido de la evaluacion vigente, si existe
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository$DeliveryRef(e.id, e.contentId) "
            + "from EvaluationEntity e join ContentEntity c on c.id = e.contentId "
            + "where e.deliveryId = :deliveryId and c.organizationId = :organizationId "
            + "and e.deletedAt is null and c.deletedAt is null")
    Optional<DeliveryRef> findRefByDeliveryIdAndOrganizationId(@Param("deliveryId") UUID deliveryId,
                                                                @Param("organizationId") UUID organizationId);

    /**
     * El id y el contenido de una evaluacion.
     *
     * @param id        la evaluacion
     * @param contentId su contenido
     */
    record DeliveryRef(UUID id, UUID contentId) {
    }

    /**
     * Si el intento ya se cerro, sin traer la evaluacion.
     *
     * @param deliveryId the attempt UUID
     * @return {@code true} if the attempt already has an evaluation
     */
    boolean existsByDeliveryId(UUID deliveryId);

    /**
     * Verifica la regla de pertenencia (HU18-D3).
     * Trae la evaluacion solo si el contenido asociado fue compuesto por el autor indicado.
     * HU34/HU55 deben usar esta consulta cuando reciban un id de entrega del profesor.
     * Pendiente de integrar en esos endpoints; esta consulta sola no completa la tarea #4734.
     *
     * @param deliveryId el id de entrega (intento)
     * @param authorId el id del profesor
     * @return la evaluacion, si existe y le pertenece al autor
     */
    @Query("SELECT e FROM EvaluationEntity e JOIN ContentEntity c ON e.contentId = c.id "
            + "WHERE e.deliveryId = :deliveryId AND c.authorId = :authorId "
            + "AND e.deletedAt IS NULL AND c.deletedAt IS NULL")
    Optional<EvaluationEntity> findByDeliveryIdAndAuthorId(@Param("deliveryId") UUID deliveryId, @Param("authorId") String authorId);

    /**
     * Verifica la regla de pertenencia (HU18-D3) usando el surrogate key.
     * Trae la evaluacion solo si el contenido asociado fue compuesto por el autor indicado.
     * HU36 debe usar esta consulta antes de corregir una evaluacion; HU34/HU55 tambien si reciben su id.
     * Pendiente de integrar en esos endpoints; no reemplaza las consultas del motor o del alumno.
     *
     * @param id el id subrogante de la evaluacion
     * @param authorId el id del profesor
     * @return la evaluacion, si existe y le pertenece al autor
     */
    @Query("SELECT e FROM EvaluationEntity e JOIN ContentEntity c ON e.contentId = c.id WHERE e.id = :id AND c.authorId = :authorId "
            + "AND e.deletedAt IS NULL AND c.deletedAt IS NULL")
    Optional<EvaluationEntity> findByIdAndAuthorId(@Param("id") UUID id, @Param("authorId") String authorId);

    /**
     * HU112/HU115 - Evaluation visible to its content organization, regardless of author.
     * @param id evaluation id
     * @param organizationId caller organization
     * @return the live evaluation in the organization
     */
    @Query("SELECT e FROM EvaluationEntity e JOIN ContentEntity c ON e.contentId = c.id "
            + "WHERE e.id = :id AND c.organizationId = :organizationId "
            + "AND e.deletedAt IS NULL AND c.deletedAt IS NULL")
    Optional<EvaluationEntity> findByIdAndOrganizationId(@Param("id") UUID id,
                                                          @Param("organizationId") UUID organizationId);

    /**
     * HU112/HU115 - Evaluation authored by the caller in the caller organization.
     * @param id evaluation id
     * @param organizationId caller organization
     * @param authorId content author
     * @return the live evaluation in the organization, if authored by the caller
     */
    @Query("SELECT e FROM EvaluationEntity e JOIN ContentEntity c ON e.contentId = c.id "
            + "WHERE e.id = :id AND c.organizationId = :organizationId AND c.authorId = :authorId "
            + "AND e.deletedAt IS NULL AND c.deletedAt IS NULL")
    Optional<EvaluationEntity> findByIdAndOrganizationIdAndAuthorId(@Param("id") UUID id,
                                                                     @Param("organizationId") UUID organizationId,
                                                                     @Param("authorId") String authorId);

    /**
     * HU112/HU116 - Lock a live evaluation only in the caller organization.
     * @param id evaluation id
     * @param organizationId caller organization
     * @return locked evaluation in the organization
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from EvaluationEntity e join ContentEntity c on e.contentId = c.id "
            + "where e.id = :id and c.organizationId = :organizationId "
            + "and e.deletedAt is null and c.deletedAt is null")
    Optional<EvaluationEntity> lockByIdAndOrganizationId(@Param("id") UUID id,
                                                          @Param("organizationId") UUID organizationId);

    /**
     * HU112 - The organization of an evaluation, inherited from its content. It does not filter deleted rows: the
     * services keep answering their own 404 for those.
     *
     * @param id the evaluation
     * @return its organization, or empty if the evaluation does not exist
     */
    @Query("SELECT c.organizationId FROM EvaluationEntity e JOIN ContentEntity c ON e.contentId = c.id WHERE e.id = :id")
    Optional<UUID> findOrganizationIdById(@Param("id") UUID id);

    /**
     * HU49: si el contenido ya tiene alguna entrega vigente.
     *
     * @param contentId el contenido
     * @return {@code true} si hay al menos una evaluacion de ese contenido sin dar de baja
     */
    boolean existsByContentIdAndDeletedAtIsNull(UUID contentId);

    /**
     * Si alguno de los contenidos tiene una entrega vigente.
     *
     * @param contentIds los contenidos de un mismo desafio
     * @return {@code true} si hay al menos una evaluacion vigente de alguno
     */
    boolean existsByContentIdInAndDeletedAtIsNull(Collection<UUID> contentIds);

    /**
     * Cuantas entregas vigentes tienen los contenidos: el aviso de la edicion del cuestionario.
     *
     * @param contentIds los contenidos de un mismo desafio
     * @return las evaluaciones vigentes
     */
    long countByContentIdInAndDeletedAtIsNull(Collection<UUID> contentIds);

    /**
     * HU82: las entregas que esperan al profesor y ya vencieron, las mas viejas primero. Devuelve
     * solo los ids: el barrido bloquea y vuelve a mirar cada una en su transaccion.
     *
     * @param organizationId organizacion del contenido
     * @param now  el instante del barrido
     * @param page el tamano del lote
     * @return los ids de las evaluaciones {@code PENDING} con {@code correction_due_at <= now}
     */
    @Query("select e.id from EvaluationEntity e where e.status = '" + EvaluationStatus.PENDING + "' "
            + "and e.correctionDueAt <= :now and e.deletedAt is null "
            + "and exists (select c.id from ContentEntity c where c.id = e.contentId and c.organizationId = :organizationId) "
            + "order by e.correctionDueAt asc, e.id asc")
    List<UUID> findDueCorrections(@Param("organizationId") UUID organizationId, @Param("now") Instant now, Pageable page);

    /**
     * HU96 - Una entrega candidata al cierre, con la clave por la que se recorre la lista.
     *
     * @param id         la evaluacion
     * @param finalizeAt su corte
     */
    record FinalizeCandidate(UUID id, Instant finalizeAt) {
    }

    /**
     * HU51 (CI-66): lo que hace falta de una entrega para estimar si la recalcularia HU53, sin cargar la entidad.
     *
     * <p>Son exactamente los campos de {@code RecalculationSelection.eligible}, la regla que comparten la vista
     * del impacto y el recalculo de HU53: una entrega no {@code PENDING} solo cuenta con nota.</p>
     *
     * @param contentId        el contenido de la entrega
     * @param status           su estado ({@link EvaluationStatus})
     * @param grade            su nota, o {@code null}
     * @param engineExpiredAt  si el motor vencio la correccion
     * @param engineRejectedAt si el motor rechazo la entrega
     * @param answersSnapshot  las respuestas entregadas, por version de pregunta
     */
    record ImpactCandidate(UUID contentId, String status, BigDecimal grade, Instant engineExpiredAt,
                           Instant engineRejectedAt, String answersSnapshot) {
    }

    /**
     * HU51 (CI-66): las entregas vivas de unos contenidos, para estimar el impacto de una edicion.
     *
     * <p>Una sola consulta para todos los contenidos que usan la pregunta, sin cargar entidades: la vista
     * del impacto tiene que responder en menos de 1 s con 2.000 entregas.</p>
     *
     * @param contentIds los contenidos vivos que usan alguna version de la pregunta
     * @return una fila por entrega no dada de baja
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository$ImpactCandidate(e.contentId, e.status, "
            + "e.grade, e.engineExpiredAt, e.engineRejectedAt, e.answersSnapshot) "
            + "from EvaluationEntity e where e.contentId in :contentIds and e.deletedAt is null")
    List<ImpactCandidate> findImpactCandidates(@Param("contentIds") Collection<UUID> contentIds);

    /**
     * HU96-CA2 - Las entregas en las que el sistema ya puede asentar las sugerencias de la IA: desde
     * {@code finalize_at}, mientras el motor todavia toma la nota (sin aviso de vencimiento ni de rechazo y
     * antes de {@code engine_due_at}), con el contenido vigente y <strong>todas</strong> sus preguntas pendientes
     * vigentes y con una sugerencia del motivo y estado promovibles. Lo que la consulta no puede mirar (el camino
     * y {@code needs_review} del detalle JSON) lo decide {@link
     * ar.edu.utn.frc.tup.p4.services.SuggestionPromotionPolicy} bajo el bloqueo.
     *
     * <p>Se recorre por clave ({@code finalize_at}, {@code id}) despues de {@code afterAt}/{@code afterId}: las
     * que el finalizador rechaza no ocupan siempre el primer lote (revision del PR #108, R1).</p>
     *
     * @param organizationId organizacion del contenido
     * @param now       el instante del barrido
     * @param suggested siempre {@link SuggestionStatus#SUGGESTED}
     * @param reasons   los motivos promovibles, tal como se guardan
     * @param afterAt   el corte de la ultima candidata ya vista ({@link Instant#EPOCH} para empezar)
     * @param afterId   el id de la ultima candidata ya vista (el UUID cero para empezar)
     * @param page      el tamano del lote
     * @return las candidatas siguientes, en orden de corte y de id
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository$FinalizeCandidate(e.id, e.finalizeAt) "
            + "from EvaluationEntity e where e.status = '" + EvaluationStatus.PENDING + "' "
            + "and e.finalizeAt <= :now and e.engineDueAt > :now and e.engineExpiredAt is null "
            + "and e.engineRejectedAt is null and e.deletedAt is null "
            + "and exists (select c.id from ContentEntity c where c.id = e.contentId and c.organizationId = :organizationId "
            + "and c.deletedAt is null) "
            + "and (e.finalizeAt > :afterAt or (e.finalizeAt = :afterAt and e.id > :afterId)) "
            + "and not exists (select ei.id from EvaluationItemEntity ei where ei.evaluationId = e.id "
            + "and ei.status = '" + EvaluationStatus.PENDING + "' and (ei.deletedAt is not null "
            + "or exists (select ci.id from ContentItemEntity ci where ci.id = ei.contentItemId and ci.deletedAt is not null) "
            + "or not exists (select mc.id from ManualCorrectionEntity mc where mc.evaluationItemId = ei.id "
            + "and mc.deletedAt is null and mc.suggestionStatus = :suggested and mc.suggestionSuspect = false "
            + "and mc.suggestionReason in :reasons))) "
            + "order by e.finalizeAt asc, e.id asc")
    List<FinalizeCandidate> findFinalizeCandidates(@Param("organizationId") UUID organizationId,
                                                   @Param("now") Instant now, @Param("suggested") SuggestionStatus suggested,
                                                   @Param("reasons") Collection<String> reasons,
                                                   @Param("afterAt") Instant afterAt, @Param("afterId") UUID afterId,
                                                   Pageable page);
}
