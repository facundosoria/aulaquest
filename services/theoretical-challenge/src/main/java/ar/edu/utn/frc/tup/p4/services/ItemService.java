package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemImpactResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionEdit;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemGradePreviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemUsageResponse;
import ar.edu.utn.frc.tup.p4.models.ItemBankQuery;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Contrato de servicio para la gestion y versionado de items en el banco de preguntas (HU10).
 */
public interface ItemService {

    /**
     * Da de alta un nuevo item en el banco, generando su identificador inmutable y su primera version (version 1).
     *
     * <p>HU111: la pregunta nace en un curso y no cambia de curso. Si viene del generador (HU84) con su
     * cohorte de origen, tiene que ser la misma.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param request datos del enunciado de la pregunta
     * @param authorId identificador del profesor/autor
     * @param cohortId HU111: el curso del banco, ya validado como del profesor
     * @return DTO con itemId e itemVersionId creados
     */
    ItemResponseDto createItem(UUID organizationId, ItemRequestDto request, String authorId, UUID cohortId);

    /**
     * HU84: el item vivo del profesor que ya se importo de esa pregunta del generador de Tema 07.
     *
     * <p>HU91: si el item no tenia cohorte de origen, la completa con la del curso y lo audita como
     * {@code UPDATE}. El resto del item no se modifica.</p>
     *
     * <p>HU111: un pedido de generacion es de un curso. Si el origen trae otra cohorte, o la pregunta ya
     * esta en el banco de otro curso, se rechaza con 400 en lugar de devolver la pregunta de otro curso.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param origin   el pedido de generacion y la posicion de la pregunta en el borrador
     * @param authorId identificador del profesor
     * @param cohortId el curso del banco en el que se importa
     * @return el item con su version vigente, o vacio si esa pregunta todavia no se importo
     */
    Optional<ItemResponseDto> findImported(UUID organizationId, ItemOriginDto origin, String authorId, UUID cohortId);

    /**
     * HU108: de los pedidos de generacion de un lote (un archivo), los que el profesor ya importo, en una sola
     * consulta. Sirve para no buscar uno por uno los que son nuevos.
     *
     * @param organizationId       HU112: the caller's organization
     * @param authorId             identificador del profesor
     * @param position             la posicion del origen, la misma para todo el lote
     * @param generationRequestIds los pedidos de generacion del lote
     * @return los pedidos que ya tienen un item vivo del profesor
     */
    Set<UUID> importedOrigins(UUID organizationId, String authorId, Integer position, Collection<UUID> generationRequestIds);

    /**
     * Edita un item existente creando una nueva version de contenido sin alterar la identidad del item
     * ni las versiones historicas previas.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId identificador inmutable del item a editar
     * @param request nuevos datos del enunciado
     * @param authorId identificador del profesor que edita
     * @return DTO con el mismo itemId y el nuevo itemVersionId
     */
    ItemResponseDto updateItem(UUID organizationId, Long itemId, ItemRequestDto request, String authorId);

    /**
     * HU51 (CA1): el impacto de una edicion propuesta, sin guardar nada.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   la pregunta
     * @param request  la edicion propuesta, la misma que iria en el {@code PUT}
     * @param authorId el profesor duenio
     * @return la clasificacion, las entregas estimadas, las respuestas que vuelven a la cola y los contenidos
     */
    ItemImpactResponse previewImpact(UUID organizationId, Long itemId, ItemRequestDto request, String authorId);

    /**
     * D23 - Simula las notas de varias ediciones aplicadas juntas, como las guarda el compositor: una entrega
     * que responde mas de una pregunta editada se cuenta una vez y con la nota que de verdad le queda.
     * @param organizationId organizacion del profesor que consulta
     * @param edits las preguntas guardadas que cambiaron
     * @param passThreshold umbral de aprobado informado por el Motor, o null
     * @param authorId profesor dueno
     * @return notas simuladas y conteos
     */
    ItemGradePreviewResponse previewGrades(UUID organizationId, List<QuestionEdit> edits,
                                           BigDecimal passThreshold, String authorId);

    /**
     * Obtiene los datos de la version vigente de un item junto con el total de versiones historicas.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId identificador del item
     * @param authorId identificador del autor
     * @return DTO del item con su version vigente
     */
    ItemResponseDto getItem(UUID organizationId, Long itemId, String authorId);

    /**
     * Lista una pagina de los items de un autor con su version vigente, opcionalmente
     * filtrados por tipo, por una busqueda en el enunciado (HU58), por categoria (HU110) y por curso
     * (HU111), ordenada.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param authorId identificador del autor
     * @param query    tipo, busqueda, orden, categoria (HU110), curso (HU111) y pagina pedidos
     * @return la pagina de items del autor, cada uno con sus categorias
     */
    PageResponseDto<ItemSummaryResponse> listItems(UUID organizationId, String authorId, ItemBankQuery query);

    /**
     * HU50: los contenidos en los que se copio una pregunta del banco del autor.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   la pregunta del banco
     * @param authorId el profesor dueno de la pregunta
     * @return una fila por copia, del contenido mas nuevo al mas viejo; vacia si no se uso
     */
    List<ItemUsageResponse> listUsages(UUID organizationId, Long itemId, String authorId);

    /**
     * Logically deletes an owned item: marks it as deleted so it leaves the listing,
     * without removing the row nor its versions (HU11 CA2). Idempotent.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   identity of the item to delete
     * @param authorId author that must own the item
     */
    void deleteItem(UUID organizationId, Long itemId, String authorId);
}
