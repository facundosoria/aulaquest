package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AnonymizationRunEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Repositorio del registro de ejecuciones de la anonimizacion (HU19).
 *
 * <p>Solo inserta y lee: como todo repositorio del servicio, extiende {@link NoDeleteRepository}
 * y no expone borrado (HU20). Ninguna consulta filtra ni devuelve identificadores de alumnos,
 * porque la tabla no los tiene (D12).</p>
 */
public interface AnonymizationRunRepository extends NoDeleteRepository<AnonymizationRunEntity, UUID> {

    /**
     * Las ejecuciones activas, en el orden que pida el {@link Pageable}.
     *
     * @param organizationId HU112: the ADMIN's organization; runs of other organizations are never listed
     * @param pageable la pagina y el orden pedidos
     * @return una pagina del historial de ejecuciones
     */
    Page<AnonymizationRunEntity> findByOrganizationIdAndDeletedAtIsNull(UUID organizationId, Pageable pageable);
}
