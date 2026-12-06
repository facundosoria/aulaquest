package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.services.ItemImportService;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * HU84 - Importa un item del generador de Tema 07 sin dejarlo repetido en el banco.
 *
 * <p>La busqueda y el alta corren en una transaccion. Cuando dos importaciones de la misma pregunta
 * llegan juntas, las dos pasan la busqueda y la segunda choca con el indice
 * {@code ux_items_author_origin} al insertar. Esa transaccion ya quedo abortada en PostgreSQL, asi
 * que el item de la primera se lee en una transaccion nueva: por eso la relectura no puede
 * compartir la transaccion del alta.</p>
 *
 * <p>HU108: una sola transaccion para la busqueda y el alta le ahorra a cada pregunta un BEGIN, un
 * COMMIT y una conexion, que en un archivo de 200 preguntas suman: el p95 de la importacion tiene
 * que quedar debajo de 3 segundos.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ItemImportServiceImpl implements ItemImportService {

    /** El alta y la busqueda del item, que se unen a la transaccion de cada importacion. */
    private final ItemService itemService;

    /** La transaccion de cada importacion, y la nueva de la relectura despues de un choque. */
    private final TransactionTemplate transactions;

    /**
     * Devuelve el item ya importado de esa pregunta o lo crea.
     *
     * <p>El item existente no se modifica aunque el pedido traiga otro enunciado: una vez
     * importada, la pregunta es del banco y se edita ahi.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param request  el item a crear, con su {@code origin}
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco
     * @return el item y si se creo en este pedido
     */
    @Override
    public ItemImport importItem(final UUID organizationId, final ItemRequestDto request, final String authorId,
                                 final UUID cohortId) {
        final ItemOriginDto origin = request.getOrigin();
        try {
            return transactions.execute(status -> itemService.findImported(organizationId, origin, authorId, cohortId)
                    .map(existing -> new ItemImport(existing, false))
                    .orElseGet(() -> new ItemImport(itemService.createItem(organizationId, request, authorId, cohortId), true)));
        } catch (DataIntegrityViolationException collision) {
            return winnerOf(organizationId, origin, authorId, cohortId, collision);
        }
    }

    /**
     * HU108: los origenes del lote que el profesor ya importo; ver {@link ItemImportService#importedOrigins}.
     *
     * <p>La consulta es por una sola posicion: la de todo origin de un archivo ({@code ItemRowMapper.ORIGIN_POSITION}).
     * Un lote con posiciones distintas se rechaza en lugar de consultar por la primera: con otra posicion las
     * preguntas ya importadas no aparecerian, irian a un lote, chocarian con el indice y el camino fila por fila
     * taparia el error.</p>
     *
     * @param organizationId HU112: the caller's organization
     * @param origins  los origenes del lote, todos con la misma posicion
     * @param authorId identificador del profesor
     * @return los pedidos de generacion que ya tienen un item vivo del profesor
     * @throws IllegalArgumentException si los origenes no tienen todos la misma posicion
     */
    @Override
    public Set<UUID> importedOrigins(final UUID organizationId, final Collection<ItemOriginDto> origins, final String authorId) {
        if (origins.isEmpty()) {
            return Set.of();
        }
        final Integer position = origins.iterator().next().position();
        if (origins.stream().anyMatch(origin -> !Objects.equals(position, origin.position()))) {
            throw new IllegalArgumentException("HU108: los origenes de un lote tienen que tener la misma posicion");
        }
        return itemService.importedOrigins(organizationId, authorId, position,
                origins.stream().map(ItemOriginDto::generationRequestId).toList());
    }

    /**
     * HU108: crea sin buscar antes; ver {@link ItemImportService#importNew}. El alta corre en su propia
     * transaccion, asi que si choca con {@code ux_items_author_origin} la relectura va en otra.
     *
     * @param organizationId HU112: the caller's organization
     * @param request  el item a crear, con su {@code origin}
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco
     * @return el item y si se creo en este pedido
     */
    @Override
    public ItemImport importNew(final UUID organizationId, final ItemRequestDto request, final String authorId, final UUID cohortId) {
        try {
            return new ItemImport(itemService.createItem(organizationId, request, authorId, cohortId), true);
        } catch (DataIntegrityViolationException collision) {
            return winnerOf(organizationId, request.getOrigin(), authorId, cohortId, collision);
        }
    }

    /**
     * HU108: crea el lote en una transaccion; ver {@link ItemImportService#importAllNew}. Los INSERT se mandan
     * agrupados ({@code hibernate.jdbc.batch_size}) y hay un solo COMMIT por lote, que es donde se iba el tiempo
     * de un archivo de 200 preguntas.
     *
     * <p>El flush va dentro de la transaccion para que un choque con {@code ux_items_author_origin} llegue como
     * {@link DataIntegrityViolationException} y no envuelto en el error del COMMIT.</p>
     *
     * @param organizationId HU112: the caller's organization
     * @param requests los items a crear, cada uno con su {@code origin}
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco
     * @return un resultado por pedido, en el mismo orden
     */
    @Override
    public List<ItemImport> importAllNew(final UUID organizationId, final List<ItemRequestDto> requests,
                                         final String authorId, final UUID cohortId) {
        return transactions.execute(status -> {
            final List<ItemImport> created = requests.stream()
                    .map(request -> new ItemImport(itemService.createItem(organizationId, request, authorId, cohortId), true))
                    .toList();
            status.flush();
            return created;
        });
    }

    /**
     * Otra importacion de la misma pregunta gano la carrera: se devuelve su item, leido en una transaccion
     * nueva. Si no aparece, el choque fue con otra regla de la base y se propaga.
     *
     * @param organizationId HU112: the caller's organization
     * @param origin    la pregunta del generador que se queria importar
     * @param authorId  identificador del profesor
     * @param cohortId  HU111: el curso del banco
     * @param collision el choque del alta, que se propaga si no hay item ganador
     * @return el item de la otra importacion, como ya existente
     */
    private ItemImport winnerOf(final UUID organizationId, final ItemOriginDto origin, final String authorId, final UUID cohortId,
                                final DataIntegrityViolationException collision) {
        final ItemResponseDto winner = itemService.findImported(organizationId, origin, authorId, cohortId)
                .orElseThrow(() -> collision);
        log.info("[HU84] Importacion simultanea del pedido {} posicion {}: se devuelve el item {}",
                origin.generationRequestId(), origin.position(), winner.getItemId());
        return new ItemImport(winner, false);
    }
}
