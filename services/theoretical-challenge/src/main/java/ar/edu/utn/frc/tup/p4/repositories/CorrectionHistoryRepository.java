package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CorrectionHistoryEntity;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Repositorio inmutable para el historial de correcciones manuales (HU34-CA1, CA3 / Task #4796).
 *
 * <p>Extiende {@link NoDeleteRepository} para prohibir el borrado fisico, y no expone
 * metodos de modificacion. Los registros se insertan y se leen cronologicamente.</p>
 */
@Repository
public interface CorrectionHistoryRepository extends NoDeleteRepository<CorrectionHistoryEntity, Long> {

    /**
     * Consulta el historial completo de una correccion manual ordenado cronologicamente.
     *
     * <p>Desempata por {@code id} para garantizar orden deterministico en Windows (CI-76).</p>
     *
     * @param manualCorrectionId el identificador anonimo de la correccion manual
     * @return listado de registros ordenados de mas antiguo a mas reciente
     */
    List<CorrectionHistoryEntity> findByManualCorrectionIdOrderByCreatedAtAscIdAsc(UUID manualCorrectionId);

    /**
     * HU34: ultima autoridad que asento cada puntaje, sin confundirla con el primer corrector de la entrada.
     * El historial es inmutable y no tiene baja logica; el id desempata las decisiones bajo el lock de evaluacion.
     * @param correctionIds identificadores anonimos ya autorizados por el listado
     * @return ultimo asiento de cada respuesta; vacio para las que no tienen historial
     */
    @Query("select h from CorrectionHistoryEntity h where h.manualCorrectionId in :ids "
            + "and h.id = (select max(latest.id) from CorrectionHistoryEntity latest "
            + "where latest.manualCorrectionId = h.manualCorrectionId)")
    List<CorrectionHistoryEntity> findLatestOf(@Param("ids") Collection<UUID> correctionIds);
}
