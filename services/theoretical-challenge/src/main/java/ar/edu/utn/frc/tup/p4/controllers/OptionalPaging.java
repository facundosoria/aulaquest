package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Paginacion opcional de los listados que antes devolvian la lista entera (pendientes de correccion y
 * apelaciones): sin {@code page} ni {@code size} responden la lista como siempre, para no romper al front; con
 * alguno de los dos responden una {@link PageResponseDto}.
 */
final class OptionalPaging {

    /** Tamano de pagina si se pide {@code page} sin {@code size}. */
    static final int DEFAULT_SIZE = 20;

    /** Tope de {@code size}, el mismo que la revision de integridad. */
    static final int MAX_SIZE = 100;

    /** Descripcion de {@code page} para OpenAPI. */
    static final String PAGE_DOC = "Pagina pedida, desde 0. Sin page ni size la respuesta es la lista entera; con "
            + "alguno de los dos es una pagina con content, page, size, total_elements y total_pages";

    /** Descripcion de {@code size} para OpenAPI. */
    static final String SIZE_DOC = "Elementos por pagina, de 1 a 100 (20 si se pide solo page)";

    private OptionalPaging() {
    }

    /**
     * La lista entera o la pagina pedida.
     *
     * @param all  la lista entera, en su orden
     * @param page pagina pedida, o null
     * @param size tamano pedido, o null
     * @param <T>  tipo de los elementos
     * @return la lista sin parametros de pagina; si no, la pagina
     */
    static <T> Object listOrPage(final List<T> all, final Integer page, final Integer size) {
        if (page == null && size == null) {
            return all;
        }
        final int pageNumber = page == null ? 0 : page;
        final int pageSize = size == null ? DEFAULT_SIZE : size;
        if (pageNumber < 0 || pageSize < 1 || pageSize > MAX_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "la paginacion no es valida");
        }
        return PageResponseDto.slice(all, pageNumber, pageSize);
    }
}
