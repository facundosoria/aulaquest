package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Repositorio Spring Data JPA para las versiones de contenido de items (HU10).
 */
@Repository
public interface ItemVersionRepository extends NoDeleteRepository<ItemVersionEntity, Long> {

    /**
     * Obtiene el historico de versiones de un item ordenadas de forma ascendente.
     *
     * @param itemId identificador del item
     * @return lista de versiones del item
     */
    List<ItemVersionEntity> findAllByItemIdOrderByVersionNumberAsc(Long itemId);

    /**
     * Busca una version especifica de un item por su numero de version.
     *
     * @param itemId identificador del item
     * @param versionNumber numero correlativo de la version
     * @return Optional con la version encontrada si existe
     */
    Optional<ItemVersionEntity> findByItemIdAndVersionNumber(Long itemId, Integer versionNumber);

    /**
     * Trae varias versiones con su item ya cargado, en una sola consulta (HU14).
     *
     * <p>Componer necesita el autor de cada pregunta para rechazar las ajenas.
     * Sin el {@code join fetch}, leerlo de cada version dispara una consulta por
     * pregunta, que es justo lo que la historia pide evitar.</p>
     *
     * @param ids las versiones pedidas; las que no existan simplemente no vuelven
     * @return las versiones encontradas, con su item
     */
    @Query("select v from ItemVersionEntity v join fetch v.item where v.id in :ids")
    List<ItemVersionEntity> findAllByIdInFetchingItem(@Param("ids") Collection<Long> ids);
}
