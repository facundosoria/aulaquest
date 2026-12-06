package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemSortField;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.JpaSort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Traduce los parametros de listado del banco (HU58): el termino de busqueda {@code q} a un
 * patron {@code like} seguro, y el {@code sort} a un orden validado por lista blanca con
 * desempate estable. La entrada invalida se rechaza con 400 en el mismo {@code ErrorApi} del
 * resto del servicio.
 */
final class ItemListingQuery {

    /** Las marcas que deja NFD al separar una letra de su acento. */
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}");

    /** Largo maximo aceptado para el termino de busqueda. */
    private static final int MAX_QUERY_LENGTH = 100;

    private ItemListingQuery() {
    }

    /**
     * Traduce el termino de busqueda a un patron {@code like}: recorta, ignora si queda vacio,
     * rechaza con 400 si supera el maximo, le saca los acentos (la consulta se los saca tambien
     * al enunciado, asi "opcion" encuentra "opción") y escapa {@code % _ \} para buscarlos
     * como literales.
     *
     * @param q el termino recibido, puede ser {@code null}
     * @return el patron {@code %...%} en minusculas y escapado, o {@code null} para no filtrar
     */
    static String likePattern(final String q) {
        if (q == null) {
            return null;
        }
        final String trimmed = q.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "q: no puede superar los " + MAX_QUERY_LENGTH + " caracteres");
        }
        final String escaped = withoutAccents(trimmed.toLowerCase(Locale.ROOT))
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String withoutAccents(final String text) {
        return DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
    }

    /**
     * Arma el orden del listado desde el parametro {@code sort} ({@code campo,dir}), con
     * desempate estable por {@code itemId} descendente para que una pagina no cambie entre pedidos.
     *
     * @param sort el parametro recibido, puede ser {@code null} o vacio
     * @return el orden pedido mas el desempate, o el orden por defecto ({@code itemId} desc)
     */
    static Sort sort(final String sort) {
        final ParsedSort parsed = parseSort(sort);
        final Sort primary = JpaSort.unsafe(parsed.direction(), parsed.field().getExpression());
        if (parsed.field() == ItemSortField.ITEM_ID) {
            return primary;
        }
        return primary.and(JpaSort.unsafe(Sort.Direction.DESC, ItemSortField.ITEM_ID.getExpression()));
    }

    private static ParsedSort parseSort(final String sort) {
        if (sort == null || sort.isBlank()) {
            return new ParsedSort(ItemSortField.ITEM_ID, Sort.Direction.DESC);
        }
        final String[] parts = sort.split(",", -1);
        final ItemSortField field = ItemSortField.fromApiName(parts[0].trim());
        if (field == null || parts.length > 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "sort: campo invalido o formato distinto de 'campo,dir'");
        }
        if (parts.length == 2 && !parts[1].isBlank()) {
            return new ParsedSort(field, directionOf(parts[1].trim()));
        }
        return new ParsedSort(field, Sort.Direction.DESC);
    }

    private static Sort.Direction directionOf(final String raw) {
        return Sort.Direction.fromOptionalString(raw)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "sort: direccion invalida, use asc o desc"));
    }

    /**
     * Campo y direccion ya validados del parametro {@code sort}.
     *
     * @param field     campo ordenable de la lista blanca
     * @param direction direccion del orden
     */
    private record ParsedSort(ItemSortField field, Sort.Direction direction) {
    }
}
