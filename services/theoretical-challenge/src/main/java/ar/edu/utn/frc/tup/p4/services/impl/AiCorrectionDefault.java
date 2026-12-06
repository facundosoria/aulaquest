package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemType;

/**
 * HU123 - La marca {@code ai_correction} que se guarda en una version nueva de una pregunta.
 *
 * <p>Solo la respuesta abierta la usa, asi que en los demas tipos queda en {@code false} aunque el pedido la
 * mande. Un valor explicito siempre se respeta. Si el pedido no la trae, en el alta es {@code true} para una
 * pregunta del generador (antes de HU123 todas sus abiertas tenian sugerencia, y un cliente que aun no manda el
 * campo no tiene que perderla) y {@code false} para una de archivo o escrita a mano; en la edicion se conserva la
 * de la version anterior, para que un cliente que no conoce el campo no la apague sin querer.</p>
 */
final class AiCorrectionDefault {

    private AiCorrectionDefault() {
    }

    /**
     * La marca de la primera version de una pregunta.
     *
     * @param request el alta
     * @return la marca a persistir
     */
    static boolean onCreate(final ItemRequestDto request) {
        return resolve(request, comesFromTheGenerator(request.getOrigin()));
    }

    /**
     * La marca de una version nueva que sale de editar la pregunta.
     *
     * @param request  la edicion
     * @param previous la version vigente antes de la edicion, o {@code null}
     * @return la marca a persistir
     */
    static boolean onEdit(final ItemRequestDto request, final ItemVersionEntity previous) {
        return resolve(request, previous != null && previous.isAiCorrection());
    }

    private static boolean resolve(final ItemRequestDto request, final boolean whenAbsent) {
        if (request.getType() != ItemType.OPEN_ANSWER) {
            return false;
        }
        return request.getAiCorrection() == null ? whenAbsent : request.getAiCorrection();
    }

    /**
     * Si el alta viene del generador: con origen y sin {@code source}, que es como llega por el wire (HU84), o con
     * {@code source} del generador. Una importada de archivo o escrita a mano no.
     *
     * @param origin el origen del pedido, o {@code null}
     * @return {@code true} si la pregunta es del generador
     */
    private static boolean comesFromTheGenerator(final ItemOriginDto origin) {
        return origin != null && (origin.source() == null || origin.source() == ItemOriginSource.GENERATOR);
    }
}
