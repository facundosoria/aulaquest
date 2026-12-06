package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CalculatedItemDrawEntity;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/** Los sorteos de las preguntas calculadas de cada intento (HU38). */
@Repository
public interface CalculatedItemDrawRepository extends NoDeleteRepository<CalculatedItemDrawEntity, UUID> {

    /**
     * El sorteo de una pregunta dentro de un intento.
     *
     * @param deliveryId    el intento
     * @param itemVersionId la version de la pregunta
     * @return el sorteo, o vacio si todavia no se sorteo
     */
    Optional<CalculatedItemDrawEntity> findByDeliveryIdAndItemVersionId(UUID deliveryId, Long itemVersionId);
}
