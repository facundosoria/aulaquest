package com.utn.socialnotifications.notifications.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SearchTermParserTest {

    private static final ZoneId BUENOS_AIRES = ZoneId.of("America/Argentina/Buenos_Aires");

    private final SearchTermParser parser = new SearchTermParser(BUENOS_AIRES,
            Clock.fixed(Instant.parse("2026-10-15T12:00:00Z"), ZoneOffset.UTC));

    @Test
    void blankQueryHasNoTerms() {
        assertEquals(List.of(), parser.parse(null));
        assertEquals(List.of(), parser.parse("   "));
    }

    @Test
    void wordsAreNormalizedAndDeduplicated() {
        List<SearchTerm> terms = parser.parse("  Conservación   CONSERVACION parcial 3 ");

        assertEquals(List.of(SearchTerm.text("conservacion"), SearchTerm.text("parcial"), SearchTerm.text("3")),
                terms);
    }

    @Test
    void fullDateMatchesTheDayAndTheBodyFormat() {
        SearchTerm term = parser.parse("5/10/2026").get(0);

        assertTrue(term.isDate());
        assertEquals(List.of("5/10/2026", "05/10/2026"), term.fragments());
        assertEquals(Instant.parse("2026-10-05T03:00:00Z"), term.dayStart());
        assertEquals(Instant.parse("2026-10-06T03:00:00Z"), term.dayEnd());
    }

    @Test
    void isoDateIsUnderstood() {
        SearchTerm term = parser.parse("2026-10-05").get(0);

        assertEquals(List.of("2026-10-05", "05/10/2026"), term.fragments());
        assertEquals(Instant.parse("2026-10-05T03:00:00Z"), term.dayStart());
    }

    @Test
    void dayAndMonthUseTheCurrentYear() {
        SearchTerm term = parser.parse("15/10").get(0);

        assertEquals(List.of("15/10"), term.fragments());
        assertEquals(Instant.parse("2026-10-15T03:00:00Z"), term.dayStart());
    }

    @Test
    void dayAndMonthInTheFutureMeanLastYear() {
        SearchTerm term = parser.parse("20/12").get(0);

        assertEquals(Instant.parse("2025-12-20T03:00:00Z"), term.dayStart());
    }

    @Test
    void anImpossibleDateIsPlainText() {
        SearchTerm term = parser.parse("31/02/2026").get(0);

        assertFalse(term.isDate());
        assertEquals(List.of("31/02/2026"), term.fragments());
    }

    @Test
    void rejectsAnOverlongQuery() {
        ApiException error = assertThrows(ApiException.class, () -> parser.parse("a".repeat(101)));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void rejectsTooManyWords() {
        ApiException error = assertThrows(ApiException.class, () -> parser.parse("a b c d e f g h i"));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void escapesLikeWildcards() {
        assertEquals("50\\%\\_off\\\\", UserNotificationSpecifications.escape("50%_off\\"));
    }
}
