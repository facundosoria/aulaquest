package ar.edu.utn.frc.tup.p4.models;

import java.util.UUID;

/**
 * What a professor asks of their bank listing ({@code GET /items}): filters, order and page.
 *
 * <p>HU112: grouped in one value when the organization joined the owner of the listing, so the service keeps
 * one parameter per concept instead of nine.</p>
 *
 * @param type     tipo de la version vigente a filtrar, o {@code null} para todos
 * @param q        termino de busqueda sobre el enunciado vigente, o {@code null}/vacio para no filtrar
 * @param sort     orden pedido como {@code campo,dir}, o {@code null} para el orden por defecto
 * @param category HU110: la categoria del profesor, "Sin categoria" o ninguna
 * @param cohortId HU111: el curso, ya validado como del profesor, o {@code null} para todos
 * @param page     numero de pagina, base 0
 * @param size     tamano de pagina
 */
public record ItemBankQuery(ItemType type, String q, String sort, ItemCategoryFilter category, UUID cohortId,
                            int page, int size) {
}
