package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.BindParam;

/**
 * Query string of the student storefront listing, bound by Spring from the
 * snake_case parameter names.
 *
 * @param itemType only this item type ({@code item_type})
 * @param q free text over name and description
 * @param sort {@code featured} (default), {@code recent}, {@code sold},
 *     {@code price_asc}, {@code price_desc} or {@code name}
 * @param affordableUpTo price ceiling in coins ({@code affordable_up_to})
 * @param page zero-based page index
 * @param size page size
 */
public record StorefrontCatalogParams(
        @BindParam("item_type")
        @Parameter(name = "item_type", description = "Filtro opcional por tipo de ítem", example = "SHIELD")
        ItemType itemType,
        @Parameter(name = "q", description = "Texto libre sobre nombre y descripción; "
                + "sin distinguir mayúsculas ni acentos", example = "escudo")
        String q,
        @Parameter(name = "sort", description = "Orden: featured o sold (más comprados primero), recent (más "
                + "recientes primero), price_asc, price_desc o name; sin valor, featured",
                schema = @Schema(allowableValues = {"featured", "recent", "sold", "price_asc", "price_desc", "name"}))
        String sort,
        @BindParam("affordable_up_to")
        @Parameter(name = "affordable_up_to", example = "350",
                description = "Solo ofertas disponibles (con stock) de hasta esta cantidad de monedas")
        Integer affordableUpTo,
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
        return new CatalogListQuery(itemType, q, sort, null, affordableUpTo,
                page == null ? 0 : page, size == null ? CatalogListQuery.DEFAULT_SIZE : size);
    }
}
