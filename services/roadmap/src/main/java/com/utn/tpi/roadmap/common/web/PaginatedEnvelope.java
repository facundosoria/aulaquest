package com.utn.tpi.roadmap.common.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.data.domain.Page;

import java.time.Instant;
import java.util.List;

/**
 * @param <T> tipo de cada fila
 * @param data la página de resultados
 * @param pagination metadatos de paginación
 * @param message opcional, vacío normalmente
 * @param success siempre {@code true} acá
 * @param timestamp cuándo se armó
 */
public record PaginatedEnvelope<T>(List<T> data, PaginationMeta pagination, String message, boolean success,
                                   String timestamp) {

    /**
     * Metadatos de paginación, tal como los pide la plataforma.
     * @param page página actual (0-based, convención de Spring Data)
     * @param pageSize tamaño de página pedido
     * @param totalItems total de filas en todas las páginas
     * @param totalPages total de páginas
     */
    public record PaginationMeta(int page, @JsonProperty("page_size") int pageSize,
                                 @JsonProperty("total_items") long totalItems,
                                 @JsonProperty("total_pages") int totalPages) {
    }

    /**
     * Envuelve una página de Spring Data.
     * @param page página a envolver
     * @param <T> tipo de cada fila
     * @return el envelope
     */
    public static <T> PaginatedEnvelope<T> of(Page<T> page) {
        PaginationMeta meta = new PaginationMeta(page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages());
        return new PaginatedEnvelope<>(page.getContent(), meta, null, true, Instant.now().toString());
    }
}
