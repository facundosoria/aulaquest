package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query string of the staff management listing, bound by Spring from the
 * snake_case parameter names.
 *
 * @param itemType only this item type ({@code item_type})
 * @param status {@code ACTIVE}, {@code INACTIVE}, {@code EXPIRED} or {@code
 *     ALL}
 * @param purpose use the offers are picked for ({@code CHEST_PRIZE} or
 *     {@code GOAL_REWARD}); only the offers that use accepts are listed
 *     (tpi-market#353)
 * @param q free text over name and description
 * @param sort {@code recent}, {@code sold}, {@code price_asc}, {@code
 *     price_desc} or {@code name}
 * @param page zero-based page index
 * @param size page size
 */
public record ManageCatalogParams(
        @BindParam("item_type")
        @Parameter(name = "item_type", description = "Filtro opcional por tipo de ítem", example = "SHIELD")
        ItemType itemType,
        @Parameter(name = "status", description = "Filtro por estado de publicación; sin valor o ALL, todos",
                schema = @Schema(allowableValues = {"ALL", "ACTIVE", "INACTIVE", "EXPIRED"}))
        String status,
        @Parameter(name = "purpose", description = "Uso del selector: deja solo las ofertas que ese uso acepta "
                + "al guardar, en cualquier estado de publicación. CHEST_PRIZE: configuración de entrega completa; "
                + "boosts TTL y créditos de IA solo con su flag activo; agotadas incluidas. "
                + "GOAL_REWARD: escudos y boosts por examen. "
                + "Se combina con los demás filtros; sin valor, todas",
                schema = @Schema(allowableValues = {"CHEST_PRIZE", "GOAL_REWARD"}))
        String purpose,
        @Parameter(name = "q", description = "Texto libre sobre nombre y descripción; "
                + "sin distinguir mayúsculas ni acentos", example = "escudo")
        String q,
        @Parameter(name = "sort", description = "Orden dentro de cada grupo de estado: recent, sold, price_asc, price_desc o name. "
                + "Las ofertas se agrupan siempre en activas, pausadas y vencidas, en ese orden; "
                + "sin valor se conserva el orden del repositorio dentro de cada grupo",
                schema = @Schema(allowableValues = {"recent", "sold", "price_asc", "price_desc", "name"}))
        String sort,
        @Parameter(name = "page", description = "Índice de página, base cero",
                schema = @Schema(defaultValue = "0", minimum = "0"))
        Integer page,
        @Parameter(name = "size", description = "Cantidad de ofertas por página; se acota al máximo",
                schema = @Schema(defaultValue = "20", minimum = "1", maximum = "100"))
        Integer size) {

    /**
     * Builds the query the service validates and runs.
     *
     * @return the query, with the default page and size for missing values
     */
    public CatalogListQuery toQuery() {
        return new CatalogListQuery(itemType, q, sort, status, purpose, null,
                page == null ? 0 : page, size == null ? CatalogListQuery.DEFAULT_SIZE : size, true);
    }
}
