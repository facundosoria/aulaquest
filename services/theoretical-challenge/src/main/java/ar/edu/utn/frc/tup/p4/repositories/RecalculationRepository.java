package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.RecalculationEntity;
import ar.edu.utn.frc.tup.p4.models.RecalculationStatus;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

/** HU53, CI-71: persistencia de los pedidos, sin borrado fisico. */
public interface RecalculationRepository extends NoDeleteRepository<RecalculationEntity, Long> {

    /**
     * Progreso del pedido segun sus revisiones. Va como expresion correlacionada, sin CTE ni
     * UPDATE ... FROM, porque el H2 del perfil dev no parsea esa sintaxis de PostgreSQL (#197).
     */
    String PROGRESS_STATUS = "(case "
            + "when exists (select 1 from teoricos.evaluation_revision v where v.recalculation_id = r.id "
            + "and v.status in ('" + RevisionStatus.PENDING + "', '" + RevisionStatus.PREPARING + "') "
            + "and v.deleted_at is null) then '" + RecalculationStatus.PENDING + "' "
            + "when exists (select 1 from teoricos.evaluation_revision v where v.recalculation_id = r.id "
            + "and v.status = '" + RevisionStatus.INCOMPATIBLE + "' and v.deleted_at is null) "
            + "then '" + RecalculationStatus.INCOMPATIBLE + "' else '" + RecalculationStatus.COMPLETED + "' end)";

    /**
     * Reconcilia tambien pedidos vacios y los resueltos por HU34, sin reescribir estados iguales.
     * @return cantidad de pedidos cuyo estado cambio
     */
    @Transactional
    @Modifying
    @Query(value = "update teoricos.recalculation r set status = " + PROGRESS_STATUS
            + " where r.deleted_at is null and r.status <> '" + RecalculationStatus.COMPLETED + "' "
            + "and r.status <> " + PROGRESS_STATUS, nativeQuery = true)
    int refreshProgress();
}

