package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentCopyResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ContentDescriptorResponse;

import java.util.Optional;
import java.util.UUID;

/**
 * HU89: lo que el marketplace del motor (G09-HU46) le pide a Teoricos sobre el contenido de un
 * desafio publicado.
 *
 * <p>El motor nombra el origen con la referencia de material que guarda en su desafio, que para
 * un desafio teorico es el id del desafio: Teoricos lo resuelve a su contenido vigente, igual que
 * al abrir un intento (HU65).</p>
 */
public interface ContentMarketplace {

    /**
     * Copia el contenido vigente de un desafio publicado al desafio nuevo de otro profesor, o
     * devuelve la copia que ya se hizo para ese destino.
     *
     * @param sourceChallengeId el desafio publicado
     * @param request           revision esperada, destino y profesor
     * @return la copia, y si se creo en este llamado
     */
    Copy copy(UUID sourceChallengeId, ContentCopyRequest request);

    /**
     * La copia confirmada para un destino, para que el motor reconcilie una respuesta perdida.
     *
     * @param newChallengeId el desafio destino
     * @return la copia, o vacio si todavia no hay ninguna confirmada
     */
    Optional<ContentCopyResponse> findCopy(UUID newChallengeId);

    /**
     * El contenido vigente de un desafio con su revision, sin la clave de correccion.
     *
     * @param challengeId el desafio del motor
     * @return la vista previa y la revision
     */
    ContentDescriptorResponse describe(UUID challengeId);

    /**
     * El resultado de pedir una copia.
     *
     * @param copy    la copia confirmada
     * @param created {@code false} si era un reintento del mismo pedido
     */
    record Copy(ContentCopyResponse copy, boolean created) {
    }
}
