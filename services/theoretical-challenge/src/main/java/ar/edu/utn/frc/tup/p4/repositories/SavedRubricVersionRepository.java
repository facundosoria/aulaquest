package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.SavedRubricVersionEntity;
import ar.edu.utn.frc.tup.p4.models.LibraryKind;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * D24 T-R4 - Las versiones de las rubricas guardadas.
 */
@Repository
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public interface SavedRubricVersionRepository extends NoDeleteRepository<SavedRubricVersionEntity, Long> {

    /** El nombre de la rubrica en minuscula y sin acentos. */
    String FOLDED_NAME = "cast(function('translate', lower(v.name), '" + ItemRepository.ACCENTED + "', '"
            + ItemRepository.PLAIN + "') as String)";

    /** La descripcion de la rubrica en minuscula y sin acentos. */
    String FOLDED_DESCRIPTION = "cast(function('translate', lower(v.description), '" + ItemRepository.ACCENTED
            + "', '" + ItemRepository.PLAIN + "') as String)";

    /** El texto de la rubrica ({@code general_instructions}) en minuscula y sin acentos. */
    String FOLDED_TEXT = "cast(function('translate', lower(v.generalInstructions), '" + ItemRepository.ACCENTED
            + "', '" + ItemRepository.PLAIN + "') as String)";

    /** El nombre de uno de sus criterios en minuscula y sin acentos. */
    String FOLDED_CRITERION_NAME = "cast(function('translate', lower(cv.name), '" + ItemRepository.ACCENTED
            + "', '" + ItemRepository.PLAIN + "') as String)";

    /**
     * La version vigente de cada rubrica viva del curso, con el filtro del buscador: el nombre, la descripcion, el
     * texto o el nombre de alguno de sus criterios. Sin el texto, una rubrica de solo texto no se encontraria por
     * lo que dice.
     */
    String LATEST_IN_COURSE = "from SavedRubricVersionEntity v, SavedRubricEntity r "
            + "where r.id = v.savedRubricId and r.organizationId = :organizationId "
            + "and r.courseCohortId = :courseCohortId and r.kind = :kind and r.deletedAt is null and v.deletedAt is null "
            + "and v.version = (select max(w.version) from SavedRubricVersionEntity w "
            + "where w.savedRubricId = r.id and w.deletedAt is null) "
            + "and (:pattern is null or " + FOLDED_NAME + " like :pattern escape '\\' or "
            + FOLDED_DESCRIPTION + " like :pattern escape '\\' or " + FOLDED_TEXT + " like :pattern escape '\\' "
            + "or exists (select rc.id "
            + "from SavedRubricCriterionEntity rc, SavedCriterionVersionEntity cv "
            + "where rc.savedRubricVersionId = v.id and rc.deletedAt is null "
            + "and cv.id = rc.savedCriterionVersionId and " + FOLDED_CRITERION_NAME + " like :pattern escape '\\'))";

    /**
     * El buscador de rubricas, ordenado por nombre sin acentos (como busca) con desempate estable. Sin plegar los
     * acentos, la colacion de {@code postgres:16-alpine} deja "Árbol" despues de "zeta".
     *
     * @param organizationId la organizacion del contexto validado
     * @param courseCohortId el curso
     * @param kind           rubrica o conjunto de penalizaciones
     * @param pattern        el patron {@code like} ya escapado, o {@code null} para no filtrar
     * @param pageable       la pagina
     * @return la pagina de versiones vigentes
     */
    @Query(value = "select v " + LATEST_IN_COURSE + " order by " + FOLDED_NAME + ", lower(v.name), v.id",
            countQuery = "select count(v) " + LATEST_IN_COURSE)
    Page<SavedRubricVersionEntity> searchLatest(@Param("organizationId") UUID organizationId,
                                                @Param("courseCohortId") UUID courseCohortId,
                                                @Param("kind") LibraryKind kind,
                                                @Param("pattern") String pattern, Pageable pageable);

    /**
     * La version vigente de una rubrica.
     *
     * @param savedRubricId la rubrica
     * @return la version mas alta viva, o vacio
     */
    Optional<SavedRubricVersionEntity> findFirstBySavedRubricIdAndDeletedAtIsNullOrderByVersionDesc(
            UUID savedRubricId);
}
