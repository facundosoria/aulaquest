package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * HU84 - Alta de un item que viene del generador de preguntas de Tema 07, sin duplicarlo.
 *
 * <p>El front importa una pregunta aprobada por pedido. Si se repite (doble clic, reintento,
 * importar de nuevo el mismo borrador), el profesor recibe el item que ya tenia y no uno nuevo.</p>
 */
public interface ItemImportService {

    /**
     * Crea el item, o devuelve el que el profesor ya importo de la misma pregunta.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param request  el item a crear, con su {@code origin} obligatorio
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco, ya validado como del profesor
     * @return el item y si se creo en este pedido
     */
    ItemImport importItem(UUID organizationId, ItemRequestDto request, String authorId, UUID cohortId);

    /**
     * HU108: de los origenes de un lote, los que el profesor ya importo, en una sola consulta.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param origins  los origenes del lote, todos con la misma posicion
     * @param authorId identificador del profesor
     * @return los pedidos de generacion que ya tienen un item vivo del profesor
     */
    Set<UUID> importedOrigins(UUID organizationId, Collection<ItemOriginDto> origins, String authorId);

    /**
     * HU108: crea el item de una pregunta que ya se sabe que no estaba importada, sin buscarla antes. Si otra
     * importacion de la misma pregunta gana la carrera, devuelve el item de esa, como {@link #importItem}.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param request  el item a crear, con su {@code origin} obligatorio
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco, ya validado como del profesor
     * @return el item y si se creo en este pedido
     */
    ItemImport importNew(UUID organizationId, ItemRequestDto request, String authorId, UUID cohortId);

    /**
     * HU108: crea juntos, en una sola transaccion, los items de preguntas que ya se sabe que no estaban importadas.
     * Si una falla no queda ninguna: quien llama las vuelve a importar una por una para saber cual fallo y por que.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param requests los items a crear, cada uno con su {@code origin} obligatorio
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco, ya validado como del profesor
     * @return un resultado por pedido, en el mismo orden, todos creados en este pedido
     */
    List<ItemImport> importAllNew(UUID organizationId, List<ItemRequestDto> requests, String authorId, UUID cohortId);

    /**
     * Resultado de una importacion.
     *
     * @param item    el item creado, o el que ya existia
     * @param created {@code true} si se creo en este pedido; {@code false} si ya estaba importado
     */
    record ItemImport(ItemResponseDto item, boolean created) {
    }
}
