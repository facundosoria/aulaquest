package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AttemptDrawnItemEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/** Bolsa de preguntas: lo que recibio cada intento de un contenido con reglas de sorteo. */
@Repository
public interface AttemptDrawnItemRepository extends NoDeleteRepository<AttemptDrawnItemEntity, Long> {

    /**
     * Las preguntas de un intento, en el orden en que se le muestran.
     *
     * @param deliveryId el intento
     * @return las preguntas recibidas; vacia si el contenido no tiene reglas
     */
    List<AttemptDrawnItemEntity> findByDeliveryIdAndDeletedAtIsNullOrderByOrderAsc(UUID deliveryId);

    /**
     * Reparto equitativo: cuantas entradas recibieron una pregunta del banco.
     *
     * @param originItemId la pregunta del banco de la que salen las copias ({@code ItemEntity#originItemId})
     * @param received     cuantas entradas del desafio la recibieron
     */
    record OriginCount(Long originItemId, Long received) {
    }

    /**
     * Reparto equitativo: cuantas entradas del desafio recibieron cada pregunta, en una sola consulta.
     *
     * <p>Agrupa por la pregunta del banco de origen y suma todos los contenidos del desafio: cada edicion con
     * intentos compone un contenido nuevo y copia de nuevo sus preguntas (HU50), asi que ni la fila del contenido
     * ni el item sirven para contar. Es un conteo historico (AGENTS 6.4): no filtra la baja del contenido, de su
     * fila ni del item; solo la de lo recibido.</p>
     *
     * @param challengeId el desafio del motor
     * @return una fila por pregunta recibida al menos una vez
     */
    @Query("select new ar.edu.utn.frc.tup.p4.repositories.AttemptDrawnItemRepository$OriginCount("
            + "coalesce(i.sourceItemId, i.id), count(d)) "
            + "from AttemptDrawnItemEntity d, ContentItemEntity ci join ci.content c join ci.itemVersion v join v.item i "
            + "where d.contentItemId = ci.id and c.challengeId = :challengeId and d.deletedAt is null "
            + "group by coalesce(i.sourceItemId, i.id)")
    List<OriginCount> countReceivedByOrigin(@Param("challengeId") UUID challengeId);
}
