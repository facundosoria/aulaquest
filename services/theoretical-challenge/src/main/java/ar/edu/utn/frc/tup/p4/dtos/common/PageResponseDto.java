package ar.edu.utn.frc.tup.p4.dtos.common;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/**
 * Respuesta paginada generica (HU58): la porcion pedida mas los totales que el
 * front necesita para dibujar el paginador.
 *
 * <p>No se expone el {@link Page} de Spring Data directamente porque su forma
 * serializada es inestable entre versiones y Spring desaconseja mandarla por la
 * API; este DTO fija el contrato en {@code content}, {@code totalElements} y
 * {@code totalPages} (mas {@code page} y {@code size} para el paginador).</p>
 *
 * @param <T>           tipo del contenido de la pagina
 * @param content       los elementos de la pagina actual
 * @param page          numero de pagina pedido, base 0
 * @param size          tamano de pagina pedido
 * @param totalElements cantidad total de elementos en todas las paginas
 * @param totalPages    cantidad total de paginas
 */
public record PageResponseDto<T>(
        List<T> content,
        int page,
        int size,
        @JsonProperty("total_elements") long totalElements,
        @JsonProperty("total_pages") int totalPages) {

    /**
     * Arma la respuesta a partir de una {@link Page} de Spring Data ya resuelta.
     *
     * @param page la pagina de Spring Data
     * @param <T>  tipo del contenido
     * @return la respuesta paginada equivalente
     */
    public static <T> PageResponseDto<T> of(final Page<T> page) {
        return new PageResponseDto<>(page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    /**
     * Corta una pagina de una lista ya armada y ordenada; una pagina fuera de rango sale vacia, con los totales.
     *
     * @param all  todos los elementos, en el orden final
     * @param page numero de pagina, base 0
     * @param size tamano de pagina, mayor que cero
     * @param <T>  tipo del contenido
     * @return la pagina pedida
     */
    public static <T> PageResponseDto<T> slice(final List<T> all, final int page, final int size) {
        final int from = (int) Math.min((long) page * size, all.size());
        final int to = Math.min(from + size, all.size());
        return new PageResponseDto<>(List.copyOf(all.subList(from, to)), page, size, all.size(),
                (all.size() + size - 1) / size);
    }

    /**
     * La misma pagina con cada elemento convertido; la paginacion no cambia.
     *
     * @param mapper la conversion de cada elemento
     * @param <R>    tipo del contenido nuevo
     * @return la pagina convertida
     */
    public <R> PageResponseDto<R> map(final Function<? super T, ? extends R> mapper) {
        return new PageResponseDto<>(content.stream().<R>map(mapper).toList(), page, size, totalElements, totalPages);
    }
}
