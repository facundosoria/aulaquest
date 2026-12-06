package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.models.RankingZone;
import com.utn.tpi.roadmap.services.RankingPageRequest.Sort;
import com.utn.tpi.roadmap.services.RankingPageRequest.SortField;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Validación y valores por defecto del pedido de ventana del ranking: sin
 * parámetros no hay pedido (respuesta de siempre) y con alguno el resto toma
 * su valor por defecto.
 */
class RankingPageRequestTest {

    @Test
    @DisplayName("Sin ningún parámetro no hay pedido: la respuesta es la de siempre")
    void noParamsMeansNoRequest() {
        assertNull(RankingPageRequest.of(null, null, null, null, null));
        assertNull(RankingPageRequest.of(null, null, " ", "", "  "));
    }

    @Test
    @DisplayName("Con un solo parámetro el resto toma su valor por defecto")
    void aloneParamTakesDefaults() {
        assertEquals(new RankingPageRequest(0, 20, Sort.OFFICIAL, "sosa", null),
                RankingPageRequest.of(null, null, null, "  sosa ", null));
        assertEquals(new RankingPageRequest(3, 20, Sort.OFFICIAL, "", null),
                RankingPageRequest.of(3, null, null, null, null));
        assertEquals(new RankingPageRequest(0, 100, Sort.OFFICIAL, "", RankingZone.P10),
                RankingPageRequest.of(null, 100, null, null, "P10"));
        assertEquals(new RankingPageRequest(0, 20, Sort.OFFICIAL, "", RankingZone.NONE),
                RankingPageRequest.of(null, null, null, null, "none"));
    }

    @ParameterizedTest(name = "sort={0} -> {1}, ascendente={2}")
    @CsvSource(delimiter = '|', value = {
        "pos|POS|true", "pos,desc|POS|false", "name|NAME|true", "file_number|FILE_NUMBER|true",
        "level|LEVEL|false", "xp|XP|false", "badges|BADGES|false", "mandatory|MANDATORY|false",
        "lost_lives|LOST_LIVES|true", "percentile|PERCENTILE|true", "zone|ZONE|true",
        "avg_score|AVG_SCORE|false", "XP,asc|XP|true", "name,DESC|NAME|false", "level , desc|LEVEL|false"
    })
    @DisplayName("Cada campo de la tabla del front se puede pedir, con el sentido por defecto del front")
    void sortFieldsAndDefaultDirections(String sort, SortField field, boolean ascending) {
        assertEquals(new Sort(field, ascending), RankingPageRequest.of(null, null, sort, null, null).sort());
    }

    @ParameterizedTest(name = "page={0} size={1} sort={2} zone={3}")
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "-1|10|-|-", "0|0|-|-", "0|101|-|-", "0|10|nombre|-", "0|10|xp,sideways|-", "0|10|xp,asc,x|-", "0|10|-|top"
    })
    @DisplayName("Un parámetro inválido es un 400 ranking.query-invalid")
    void invalidParamsAre400(int page, int size, String sort, String zone) {
        ApiException error = assertThrows(ApiException.class,
                () -> RankingPageRequest.of(page, size, sort, null, zone));

        assertEquals(400, error.getStatusCode().value());
        assertEquals("ranking.query-invalid", error.getMessageKey());
    }
}
