package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.RankingZone;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.Locale;

/**
 * Pedido de una ventana del ranking: página, orden, búsqueda y zona. Es
 * opcional en todo: si el pedido no trae ninguno de los parámetros no hay
 * pedido ({@code null}) y la respuesta es la de siempre, con todas las filas.
 * @param page página pedida, desde 0
 * @param size filas por página, de 1 a {@link #MAX_SIZE}
 * @param sort campo y sentido del orden
 * @param query texto a buscar en nombre y legajo; vacío = sin búsqueda
 * @param zone zona a conservar, o null para todas
 */
@SuppressWarnings("PMD.CommentSize")
public record RankingPageRequest(int page, int size, Sort sort, String query, RankingZone zone) {

    /** Filas por página si el pedido no trae {@code size}. */
    public static final int DEFAULT_SIZE = 20;

    /** Tope de filas por página. */
    public static final int MAX_SIZE = 100;

    /** Clave del error 400 de un parámetro inválido. */
    private static final String INVALID = "ranking.query-invalid";

    /**
     * Campo por el que se puede ordenar. Los nombres de la URL salen del orden
     * que ya tiene la tabla del front.
     */
    public enum SortField {

        /** Puesto oficial del ranking. */
        POS("pos", true),

        /** Nombres y apellidos, o el seudónimo si no hay perfil. */
        NAME("name", true),

        /** Legajo, numérico si ambos son solo dígitos. */
        FILE_NUMBER("file_number", true),

        /** Nivel según PAR-09. */
        LEVEL("level", false),

        /** XP del ámbito. */
        XP("xp", false),

        /** Insignias ganadas. */
        BADGES("badges", false),

        /** Porcentaje de desafíos obligatorios superados. */
        MANDATORY("mandatory", false),

        /** Vidas perdidas. */
        LOST_LIVES("lost_lives", true),

        /** Percentil del puesto. */
        PERCENTILE("percentile", true),

        /** Zona: P90, ninguna, P10. */
        ZONE("zone", true),

        /** Promedio de mejores notas. */
        AVG_SCORE("avg_score", false);

        /** Valor publicado en la URL. */
        private final String wireName;

        /** Sentido si el pedido no lo indica. */
        private final boolean ascendingByDefault;

        SortField(String wireValue, boolean ascending) {
            wireName = wireValue;
            ascendingByDefault = ascending;
        }

        /**
         * Valor de la URL.
         * @return nombre en minúsculas con guion bajo
         */
        public String wire() {
            return wireName;
        }
    }

    /**
     * Orden pedido.
     * @param field campo
     * @param ascending true = ascendente
     */
    public record Sort(SortField field, boolean ascending) {

        /** Orden oficial: por puesto, ascendente. */
        public static final Sort OFFICIAL = new Sort(SortField.POS, true);
    }

    /**
     * Arma el pedido, o devuelve null si no se pidió ninguna ventana.
     * @param page página, desde 0; null = 0
     * @param size filas por página; null = {@link #DEFAULT_SIZE}
     * @param sort {@code campo[,asc|desc]}; null = orden oficial
     * @param query texto a buscar; null o vacío = sin búsqueda
     * @param zone {@code p90}, {@code p10} o {@code none}; null = todas
     * @return pedido validado, o null si ningún parámetro vino en la URL
     * @throws ApiException 400 si algún parámetro es inválido
     */
    public static RankingPageRequest of(Integer page, Integer size, String sort, String query, String zone) {
        if (page == null && size == null && isBlank(sort) && isBlank(query) && isBlank(zone)) {
            return null;
        }
        int pageNumber = page == null ? 0 : page;
        int pageSize = size == null ? DEFAULT_SIZE : size;
        if (pageNumber < 0) {
            throw invalid("page", pageNumber);
        }
        if (pageSize < 1 || pageSize > MAX_SIZE) {
            throw invalid("size", pageSize);
        }
        return new RankingPageRequest(pageNumber, pageSize, parseSort(sort), isBlank(query) ? "" : query.strip(),
                parseZone(zone));
    }

    private static Sort parseSort(String sort) {
        if (isBlank(sort)) {
            return Sort.OFFICIAL;
        }
        String[] parts = sort.strip().split(",", -1);
        SortField field = Arrays.stream(SortField.values())
                .filter(candidate -> candidate.wireName.equals(parts[0].strip().toLowerCase(Locale.ROOT)))
                .findFirst()
                .orElseThrow(() -> invalid("sort", sort));
        if (parts.length == 1 || parts[1].isBlank()) {
            return new Sort(field, field.ascendingByDefault);
        }
        String direction = parts[1].strip().toLowerCase(Locale.ROOT);
        if (parts.length > 2 || !("asc".equals(direction) || "desc".equals(direction))) {
            throw invalid("sort", sort);
        }
        return new Sort(field, "asc".equals(direction));
    }

    private static RankingZone parseZone(String zone) {
        if (isBlank(zone)) {
            return null;
        }
        return Arrays.stream(RankingZone.values())
                .filter(candidate -> candidate.value().equals(zone.strip().toLowerCase(Locale.ROOT)))
                .findFirst()
                .orElseThrow(() -> invalid("zone", zone));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static ApiException invalid(String parameter, Object value) {
        return new ApiException(HttpStatus.BAD_REQUEST, INVALID, parameter, value);
    }
}
