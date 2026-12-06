package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.ItemSharingResponse;
import ar.edu.utn.frc.tup.p4.dtos.marketplace.MarketplaceItemResponse;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.models.SharingScope;

import java.util.UUID;

/**
 * HU89: el catalogo de preguntas que los profesores eligen compartir.
 *
 * <p>Publicar es opt-in: una pregunta del banco no aparece en el catalogo hasta que su dueno la
 * publica, y sale cuando la retira, la edita o la da de baja. Copiarla deja una pregunta
 * independiente en el banco de quien la copia.</p>
 */
public interface ItemMarketplace {

    /**
     * Publica una pregunta propia del banco, o devuelve la publicacion que ya tenia.
     *
     * @param scope HU112: who sees the publication
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   la pregunta
     * @param authorId el profesor dueno
     * @return la publicacion activa
     */
    ItemSharingResponse share(UUID organizationId, Long itemId, String authorId, SharingScope scope);

    /**
     * Retira una pregunta propia del catalogo. Si no estaba publicada no cambia nada.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   la pregunta
     * @param authorId el profesor dueno
     */
    void withdraw(UUID organizationId, Long itemId, String authorId);

    /**
     * Una pagina del catalogo, de la publicacion mas nueva a la mas vieja.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param type   tipo de la version vigente, o {@code null} para todos
     * @param q      termino de busqueda sobre el enunciado, o {@code null}
     * @param author el profesor que publico, o {@code null} para todos
     * @param page   numero de pagina, base 0
     * @param size   tamano de pagina
     * @return la pagina, sin claves de correccion
     */
    PageResponseDto<MarketplaceItemResponse> search(UUID organizationId, ItemType type, String q, String author,
                                                    int page, int size);

    /**
     * Copia una pregunta publicada al banco del profesor, o devuelve la copia que ya hizo de esa
     * misma version.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId      la pregunta publicada
     * @param professorId el profesor que copia
     * @param cohortId    HU111: el curso del banco al que se copia, ya validado como del profesor
     * @return la pregunta en su banco, y si se creo en este llamado
     */
    Copy copy(UUID organizationId, Long itemId, String professorId, UUID cohortId);

    /**
     * El resultado de copiar una pregunta.
     *
     * @param item    la pregunta del banco de quien copia
     * @param created {@code false} si ya la habia copiado
     */
    record Copy(ItemResponseDto item, boolean created) {
    }
}
