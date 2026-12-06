package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for {@link DraftAttemptEntity}.
 *
 * <p>El guardado del borrador (HU47), la presentacion de las preguntas y el cierre (HU16, HU65,
 * HU66) se coordinan bloqueando la fila del intento. Antes se bloqueaba la fila del contenido, que
 * es la misma para todos los alumnos del cuestionario: todos los autoguardados de un curso
 * quedaban en fila detras de uno solo.</p>
 */
public interface DraftAttemptRepository extends NoDeleteRepository<DraftAttemptEntity, UUID> {

    /** The parameter name for the student list in anonymization queries. */
    String STUDENT_IDS = "studentIds";

    /** The parameter name for the caller organization in scoped queries. */
    String ORGANIZATION_ID = "organizationId";

    /** JPQL predicate that checks the caller organization through the attempt's content. */
    String IN_ORGANIZATION = "exists (select oc.id from ContentEntity oc where oc.id = d.contentId "
            + "and oc.organizationId = :organizationId)";

    /**
     * HU112/HU117 - A live draft whose content belongs to the caller organization.
     * @param deliveryId delivery id
     * @param organizationId caller organization
     * @return the draft if it belongs to the organization
     */
    @Query("select d from DraftAttemptEntity d join ContentEntity c on d.contentId = c.id "
            + "where d.deliveryId = :deliveryId and c.organizationId = :organizationId "
            + "and d.deletedAt is null and c.deletedAt is null")
    Optional<DraftAttemptEntity> findByDeliveryIdAndOrganizationIdAndDeletedAtIsNull(
            @Param("deliveryId") UUID deliveryId, @Param("organizationId") UUID organizationId);

    /**
     * HU112 - The organization of an attempt, inherited from its content. Used by the event consumer to
     * compare an event with the local row before claiming idempotency.
     *
     * @param deliveryId the attempt
     * @return its organization, or empty if the attempt is unknown
     */
    @Query("select c.organizationId from DraftAttemptEntity d, ContentEntity c "
            + "where d.deliveryId = :deliveryId and c.id = d.contentId")
    Optional<UUID> findOrganizationIdByDeliveryId(@Param("deliveryId") UUID deliveryId);


    /**
     * Finds a draft by the attempt (delivery) identifier.
     *
     * @param deliveryId the attempt UUID
     * @return the draft, if one exists for this attempt
     */
    Optional<DraftAttemptEntity> findByDeliveryId(UUID deliveryId);

    /**
     * HU117: el borrador vivo de un intento, para saber a que alumno contactar.
     *
     * <p>Filtra {@code deleted_at} (AGENTS.md §6.4): contactar manda una notificacion, no es una lectura
     * historica, y un intento dado de baja no tiene a quien avisarle.</p>
     *
     * @param deliveryId the attempt UUID
     * @return the draft, if one exists for this attempt and is not logically deleted
     */
    Optional<DraftAttemptEntity> findByDeliveryIdAndDeletedAtIsNull(UUID deliveryId);

    /**
     * El mismo borrador, bloqueado hasta el fin de la transaccion ({@code SELECT ... FOR UPDATE}).
     *
     * <p>Solo espera a otra operacion sobre el mismo intento. El tiempo maximo de espera lo fija
     * {@code lock_timeout} en la conexion (application-prod.properties).</p>
     *
     * @param deliveryId the attempt UUID
     * @return the locked draft, if one exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from DraftAttemptEntity d where d.deliveryId = :deliveryId")
    Optional<DraftAttemptEntity> lockByDeliveryId(@Param("deliveryId") UUID deliveryId);

    /**
     * HU49: si el contenido tiene algun intento abierto: la apertura crea el borrador (HU65).
     *
     * @param contentId el contenido
     * @return {@code true} si hay al menos un borrador de ese contenido sin dar de baja
     */
    boolean existsByContentIdAndDeletedAtIsNull(UUID contentId);

    /**
     * Si alguno de los contenidos tiene un borrador: la edicion del cuestionario mira todas sus composiciones.
     *
     * @param contentIds los contenidos de un mismo desafio
     * @return {@code true} si hay al menos un borrador vigente de alguno
     */
    boolean existsByContentIdInAndDeletedAtIsNull(Collection<UUID> contentIds);

    /**
     * Cuantos intentos abiertos tienen los contenidos: el aviso de la edicion del cuestionario.
     *
     * @param contentIds los contenidos de un mismo desafio
     * @return los borradores sin cerrar
     */
    long countByContentIdInAndClosedFalseAndDeletedAtIsNull(Collection<UUID> contentIds);

    /**
     * HU53: solo un intento abierto impide cambiar los puntajes que ya vio el alumno.
     * @param contentId contenido
     * @return si quedan borradores abiertos vivos
     */
    boolean existsByContentIdAndClosedFalseAndDeletedAtIsNull(UUID contentId);

    /**
     * La actividad mas reciente de un alumno segun una de sus fuentes (HU19, D13).
     *
     * @param studentId    el identificador del alumno tal como esta guardado
     * @param lastActivity el instante mas reciente que encontro la consulta
     */
    record StudentActivity(String studentId, Instant lastActivity) {
    }

    /**
     * El ultimo guardado del borrador de cada alumno pedido (HU19, D13).
     *
     * <p>No filtra {@code deleted_at}: es una consulta historica (AGENTS.md §6.4). Un intento dado
     * de baja tambien fue actividad del alumno, y tambien guarda su identificador.</p>
     *
     * @param organizationId HU112: the ADMIN's organization; students and runs of another organization are never touched
     * @param studentIds los alumnos del lote
     * @return una fila por alumno que tiene al menos un intento; los que no tienen ninguno no aparecen
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository$StudentActivity("
            + "d.studentId, max(d.updatedAt)) "
            + "from DraftAttemptEntity d where d.studentId in :studentIds and " + IN_ORGANIZATION
            + " group by d.studentId")
    List<StudentActivity> lastDraftActivityOf(@Param(ORGANIZATION_ID) UUID organizationId,
                                              @Param(STUDENT_IDS) Collection<String> studentIds);

    /**
     * El ultimo cierre de una entrega de cada alumno pedido (HU19, D13).
     *
     * <p>La evaluacion no guarda al alumno (CI-75): se llega a el por el {@code delivery_id} de su
     * borrador. Tampoco filtra {@code deleted_at}, por la misma razon que
     * {@code lastDraftActivityOf}.</p>
     *
     * @param organizationId HU112: the ADMIN's organization; students and runs of another organization are never touched
     * @param studentIds los alumnos del lote
     * @return una fila por alumno con al menos una entrega cerrada
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository$StudentActivity("
            + "d.studentId, max(e.closedAt)) "
            + "from EvaluationEntity e, DraftAttemptEntity d "
            + "where e.deliveryId = d.deliveryId and d.studentId in :studentIds and e.closedAt is not null "
            + "and " + IN_ORGANIZATION + " group by d.studentId")
    List<StudentActivity> lastClosureActivityOf(@Param(ORGANIZATION_ID) UUID organizationId,
                                                @Param(STUDENT_IDS) Collection<String> studentIds);

    /**
     * Los alumnos pedidos que tienen un intento que todavia puede estar vigente (HU19, D13).
     *
     * <p>Un intento abierto ({@code closed = false}) bloquea si su plazo esta en el futuro o, si no
     * tiene plazo, si se abrio dentro del periodo de retencion. Lo segundo existe porque hoy el
     * motor abre todos los intentos teoricos sin {@code closesAt} y nunca publica
     * {@code ATTEMPT_EXPIRED} (sesion de integracion, S08a y S08b): sin ese corte, un intento que el
     * alumno abandono quedaria abierto para siempre y lo dejaria sin poder anonimizarse nunca. Como
     * cualquier plazo de un cuestionario es mucho menor que el de retencion, un intento abierto hace
     * mas que eso ya no puede estar en curso.</p>
     *
     * <p>Aca si se filtra la baja logica: un intento dado de baja no esta en curso.</p>
     *
     * @param organizationId HU112: the ADMIN's organization; students and runs of another organization are never touched
     * @param studentIds los alumnos del lote
     * @param now        el instante actual
     * @param cutoff     el instante a partir del cual una actividad cae dentro del periodo de retencion
     * @return los alumnos con un intento que bloquea, sin repetir
     */
    @Query("select distinct d.studentId from DraftAttemptEntity d "
            + "where d.studentId in :studentIds and d.closed = false and d.deletedAt is null "
            + "and ((d.closesAt is not null and d.closesAt > :now) "
            + "or (d.closesAt is null and d.createdAt > :cutoff)) and " + IN_ORGANIZATION)
    List<String> withOpenAttempt(@Param(ORGANIZATION_ID) UUID organizationId,
                                 @Param(STUDENT_IDS) Collection<String> studentIds,
                                 @Param("now") Instant now,
                                 @Param("cutoff") Instant cutoff);

    /**
     * Reemplaza el identificador de un alumno en todos sus intentos (HU19, D11).
     *
     * <p>Es un {@code UPDATE} masivo a proposito, y no un cambio sobre cada entidad: no pasa por el
     * ciclo de vida de JPA, asi que no toca {@code updated_at}. Si lo tocara, todas las filas de una
     * ejecucion compartirian el mismo instante, y cruzandolo con {@code anonymization_run.executed_at}
     * se sabria cuales se anonimizaron juntas. Tampoco filtra {@code deleted_at}: un intento dado de
     * baja tambien guarda el identificador, y el CA3 pide que no quede en ninguna fila.</p>
     *
     * <p>Vuelve a aplicar la regla de D13 en el propio {@code WHERE}, con los dos {@code NOT EXISTS}:
     * la validacion de {@link #lastDraftActivityOf}, {@link #lastClosureActivityOf} y
     * {@link #withOpenAttempt} corre en sentencias anteriores, y el motor puede abrir un intento
     * entre aquellas y esta ({@code AttemptService.start} inserta sin bloquear nada). Sin esta
     * condicion, el {@code UPDATE} veria ese intento recien confirmado y tambien lo reescribiria: el
     * alumno recibiria 403 en su propio intento y el motor fallaria en {@code provisioning-status},
     * sin forma de deshacerlo. Con ella, si el alumno dejo de cumplir, no cambia ninguna fila y el
     * servicio lo detecta despues con {@link #stillPresent}.</p>
     *
     * <p>Limpia el contexto de persistencia al terminar, para que ninguna entidad cargada antes en
     * la misma transaccion siga mostrando el identificador viejo.</p>
     *
     * @param organizationId HU112: the ADMIN's organization; students and runs of another organization are never touched
     * @param studentId     el identificador original del alumno
     * @param anonymousCode el codigo aleatorio que lo reemplaza
     * @param now           el instante actual, el mismo con el que se valido el lote
     * @param cutoff        el corte del periodo de retencion, el mismo con el que se valido el lote
     * @return cuantos intentos cambiaron; 0 si no tiene intentos, ya no estan o dejo de cumplir D13
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update DraftAttemptEntity d set d.studentId = :anonymousCode "
            + "where d.studentId = :studentId and " + IN_ORGANIZATION + " "
            + "and not exists (select o.id from DraftAttemptEntity o, ContentEntity oc where o.studentId = :studentId "
            + "and oc.id = o.contentId and oc.organizationId = :organizationId "
            + "and (o.updatedAt > :cutoff "
            + "or (o.closed = false and o.deletedAt is null "
            + "and ((o.closesAt is not null and o.closesAt > :now) "
            + "or (o.closesAt is null and o.createdAt > :cutoff))))) "
            + "and not exists (select e.id from EvaluationEntity e, DraftAttemptEntity c, ContentEntity ec "
            + "where e.deliveryId = c.deliveryId and c.studentId = :studentId and e.closedAt > :cutoff "
            + "and ec.id = c.contentId and ec.organizationId = :organizationId)")
    int replaceStudentId(@Param(ORGANIZATION_ID) UUID organizationId,
                         @Param("studentId") String studentId,
                         @Param("anonymousCode") String anonymousCode,
                         @Param("now") Instant now,
                         @Param("cutoff") Instant cutoff);

    /**
     * Los alumnos del lote que todavia tienen algun intento con su identificador original (HU19).
     *
     * <p>Es la verificacion final de la anonimizacion, en la misma transaccion y despues de todos los
     * reemplazos. Si un alumno sigue apareciendo es porque dejo de cumplir D13 o porque el motor le abrio
     * un intento durante la ejecucion: en cualquiera de los dos casos el lote se rechaza entero y la
     * transaccion se revierte. En {@code READ COMMITTED} esta consulta ve los intentos confirmados por
     * otra transaccion despues de que corrio el {@code UPDATE}.</p>
     *
     * @param organizationId HU112: the ADMIN's organization; students and runs of another organization are never touched
     * @param studentIds los alumnos del lote, con su identificador original
     * @return los que todavia aparecen en algun intento, sin repetir
     */
    @Query("select distinct d.studentId from DraftAttemptEntity d where d.studentId in :studentIds and "
            + IN_ORGANIZATION)
    List<String> stillPresent(@Param(ORGANIZATION_ID) UUID organizationId,
                              @Param(STUDENT_IDS) Collection<String> studentIds);

    /**
     * HU52 (CI-68, opcion C) - Lo guardado por un intento abierto de un cuestionario, junto con la
     * version de la pregunta que ese cuestionario muestra.
     *
     * @param answers       el borrador, {@code [{item_version_id, response}]}, o {@code null}
     * @param itemVersionId la version de la pregunta en ese contenido
     */
    record OpenAnswers(String answers, Long itemVersionId) {
    }

    /**
     * HU52 (CI-68, opcion C) - Los borradores abiertos de los contenidos activos de un modo que usan
     * alguna version de la pregunta. No bloquea: lo ordena el bloqueo de la pregunta
     * ({@code ItemRepository.lockForEdit}). Filtra la baja logica del borrador, del contenido y de
     * su fila (AGENTS 6.4).
     *
     * @param itemId   la pregunta
     * @param quizMode el modo del cuestionario
     * @return una fila por borrador abierto y contenido
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository$OpenAnswers(d.answers, v.id) "
            + "from DraftAttemptEntity d, ContentItemEntity ci join ci.content c join ci.itemVersion v "
            + "where d.contentId = c.id and v.item.id = :itemId and c.quizMode = :quizMode "
            + "and d.closed = false and d.deletedAt is null and c.deletedAt is null and ci.deletedAt is null")
    List<OpenAnswers> openAnswersUsingItem(@Param("itemId") Long itemId, @Param("quizMode") QuizMode quizMode);

    /**
     * HU102 - Los intentos que el motor entrega solo al vencer ({@code on_time_limit = SUBMIT}),
     * vencidos antes de {@code cutoff} y todavia sin entrega ni cierre del motor: los que se
     * quedaron sin {@code ATTEMPT_EXPIRED}. No bloquea: cada uno se cierra despues con su bloqueo.
     *
     * <p>INF-02: se recorre por id, desde {@code after}, para que el barrido avance con un cursor
     * y no por desplazamiento.</p>
     *
     * @param organizationId organizacion del contenido
     * @param cutoff el plazo mas nuevo que entra en el lote
     * @param after  el ultimo id ya visto; el lote trae solo los mayores
     * @param page   el tamano del lote
     * @return los ids de los intentos, en orden de id
     */
    @Query("select d.deliveryId from DraftAttemptEntity d "
            + "where d.onTimeLimit = ar.edu.utn.frc.tup.p4.models.OnTimeLimit.SUBMIT "
            + "and d.closesAt <= :cutoff and d.closed = false and d.engineClosedAt is null and d.deletedAt is null "
            + "and d.deliveryId > :after "
            + "and exists (select c.id from ContentEntity c where c.id = d.contentId and c.organizationId = :organizationId) "
            + "and not exists (select e.id from EvaluationEntity e where e.deliveryId = d.deliveryId) "
            + "order by d.deliveryId asc")
    List<UUID> findSubmitOverdue(@Param("organizationId") UUID organizationId, @Param("cutoff") Instant cutoff,
                                 @Param("after") UUID after, Pageable page);
}
