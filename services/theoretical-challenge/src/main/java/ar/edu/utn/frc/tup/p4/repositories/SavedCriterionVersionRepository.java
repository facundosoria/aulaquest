package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SavedCriterionVersionEntity;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * D24 T-R4 - Las versiones de los criterios guardados.
 */
@Repository
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface SavedCriterionVersionRepository extends NoDeleteRepository<SavedCriterionVersionEntity, Long> {

    /** El nombre de la version en minuscula y sin acentos, como el enunciado del banco. */
    String FOLDED_NAME = "cast(function('translate', lower(v.name), '" + ItemRepository.ACCENTED + "', '"
            + ItemRepository.PLAIN + "') as String)";

    /** La descripcion de la version en minuscula y sin acentos. */
    String FOLDED_DESCRIPTION = "cast(function('translate', lower(v.description), '" + ItemRepository.ACCENTED
            + "', '" + ItemRepository.PLAIN + "') as String)";

    /**
     * La version vigente de cada criterio vivo del curso, con el filtro del buscador. Vigente es la mas alta
     * que no esta dada de baja.
     */
    String LIVE_LATEST_IN_COURSE = "from SavedCriterionVersionEntity v, SavedCriterionEntity c "
            + "where c.id = v.savedCriterionId and c.organizationId = :organizationId "
            + "and c.courseCohortId = :courseCohortId and c.kind = :kind and c.deletedAt is null and v.deletedAt is null "
            + "and v.version = (select max(w.version) from SavedCriterionVersionEntity w "
            + "where w.savedCriterionId = c.id and w.deletedAt is null)";

    /** El filtro del buscador sobre {@link #LIVE_LATEST_IN_COURSE}. */
    String LATEST_IN_COURSE = LIVE_LATEST_IN_COURSE + " and (:pattern is null or " + FOLDED_NAME
            + " like :pattern escape '\\' or " + FOLDED_DESCRIPTION + " like :pattern escape '\\')";

    /**
     * El buscador de criterios: busca en el nombre y la descripcion sin distinguir mayusculas ni acentos, y
     * ordena por nombre sin acentos, igual que busca, con desempate estable (el porque esta en
     * {@link SavedRubricVersionRepository#searchLatest}).
     *
     * @param organizationId la organizacion del contexto validado
     * @param courseCohortId el curso
     * @param kind           criterio o penalizacion
     * @param pattern        el patron {@code like} ya escapado, o {@code null} para no filtrar
     * @param pageable       la pagina
     * @return la pagina de versiones vigentes
     */
    @Query(value = "select v " + LATEST_IN_COURSE + " order by " + FOLDED_NAME + ", lower(v.name), v.id",
            countQuery = "select count(v) " + LATEST_IN_COURSE)
    Page<SavedCriterionVersionEntity> searchLatest(@Param("organizationId") UUID organizationId,
                                                   @Param("courseCohortId") UUID courseCohortId,
                                                   @Param("kind") LibraryKind kind,
                                                   @Param("pattern") String pattern, Pageable pageable);

    /**
     * La version vigente de un criterio.
     *
     * @param savedCriterionId el criterio
     * @return la version mas alta viva, o vacio
     */
    Optional<SavedCriterionVersionEntity> findFirstBySavedCriterionIdAndDeletedAtIsNullOrderByVersionDesc(
            UUID savedCriterionId);

    /**
     * Una version puntual de un criterio: la que dice usar una rubrica que se guarda con una copia de antes.
     *
     * @param savedCriterionId el criterio guardado
     * @param version          el numero de version
     * @return la version, o vacio si no existe o esta dada de baja
     */
    Optional<SavedCriterionVersionEntity> findBySavedCriterionIdAndVersionAndDeletedAtIsNull(UUID savedCriterionId,
                                                                                            int version);

    /**
     * Cuantos criterios vivos del curso tienen esa clave en su version vigente (H-39: no puede haber dos).
     *
     * @param organizationId la organizacion del contexto validado
     * @param courseCohortId el curso
     * @param kind           criterio o penalizacion: las claves de un tipo no chocan con las del otro
     * @param key            la clave, en minusculas
     * @return la cantidad, 0 o mas
     */
    @Query(value = "select count(v) " + LIVE_LATEST_IN_COURSE + " and v.criterionKey = :key")
    long countLiveWithKey(@Param("organizationId") UUID organizationId,
                          @Param("courseCohortId") UUID courseCohortId, @Param("kind") LibraryKind kind,
                          @Param("key") String key);

    /**
     * Lo mismo que {@link #countLiveWithKey}, sin contar el propio criterio: al editar, su clave actual no cuenta.
     *
     * @param organizationId la organizacion del contexto validado
     * @param courseCohortId el curso
     * @param kind           criterio o penalizacion: las claves de un tipo no chocan con las del otro
     * @param key            la clave, en minusculas
     * @param criterionId    el criterio que se edita, que no se cuenta
     * @return la cantidad, 0 o mas
     */
    @Query(value = "select count(v) " + LIVE_LATEST_IN_COURSE
            + " and v.criterionKey = :key and c.id <> :criterionId")
    long countLiveWithKeyExcept(@Param("organizationId") UUID organizationId,
                                @Param("courseCohortId") UUID courseCohortId, @Param("kind") LibraryKind kind,
                                @Param("key") String key, @Param("criterionId") UUID criterionId);

}
