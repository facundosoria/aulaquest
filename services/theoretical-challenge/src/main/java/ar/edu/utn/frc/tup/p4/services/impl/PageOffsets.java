package ar.edu.utn.frc.tup.p4.services.impl;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * El tope de la pagina de un listado (HU90, H-06).
 *
 * <p>Spring Data JPA pasa el offset ({@code page * size}) a la consulta como {@code int} y rechaza uno
 * mayor con {@code InvalidDataAccessApiUsageException}, que no tiene handler propio y terminaria en
 * 500. Una pagina asi no puede tener filas, asi que es un pedido invalido y no un error del servicio.</p>
 */
final class PageOffsets {

    /** El error de una pagina que no entra en el offset de la consulta. */
    static final String PAGE_OUT_OF_RANGE = "page: la pagina pedida esta fuera de rango";

    private PageOffsets() {
    }

    /**
     * Rechaza una pagina cuyo offset no entra en un {@code int}.
     *
     * @param page la pagina pedida, desde 0
     * @param size el tamano de pagina, ya validado como positivo
     * @throws ResponseStatusException 400 si el offset desborda
     */
    static void requireFits(final int page, final int size) {
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, PAGE_OUT_OF_RANGE);
        }
    }
}
