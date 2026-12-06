package com.utn.socialnotifications.notifications.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.web.ApiException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class NotificationFilterParserTest {

    private final NotificationFilterParser parser = new NotificationFilterParser(
            new NotificationFilterProperties(ZoneId.of("America/Argentina/Buenos_Aires")));

    @Test
    void noParametersIsTheEmptyFilter() {
        NotificationFilter filter = parser.parse(null, null, null, null, null);

        assertTrue(filter.isEmpty());
        assertEquals(NotificationFilter.none(), filter);
    }

    @Test
    void acceptsRepeatedAndCommaSeparatedCategories() {
        NotificationFilter filter = parser.parse(List.of("CHAT, MARKET", "OTHER", "CHAT"), null, null, null, null);

        assertEquals(Set.of("CHAT", "MARKET", "OTHER"), filter.categories());
        assertFalse(filter.isEmpty());
    }

    @Test
    void turnsCalendarDaysIntoBuenosAiresInstants() {
        NotificationFilter filter = parser.parse(null, true, "2026-10-01", "2026-10-15", null);

        assertTrue(filter.unreadOnly());
        assertEquals(Instant.parse("2026-10-01T03:00:00Z"), filter.createdFrom());
        assertEquals(Instant.parse("2026-10-16T03:00:00Z"), filter.createdBefore());
    }

    @Test
    void sameDayForFromAndToCoversThatWholeDay() {
        NotificationFilter filter = parser.parse(null, null, "2026-10-15", "2026-10-15", null);

        assertEquals(Instant.parse("2026-10-15T03:00:00Z"), filter.createdFrom());
        assertEquals(Instant.parse("2026-10-16T03:00:00Z"), filter.createdBefore());
    }

    @Test
    void rejectsFromAfterTo() {
        ApiException error = assertThrows(ApiException.class,
                () -> parser.parse(null, null, "2026-10-15", "2026-10-01", null));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void rejectsAMalformedDate() {
        ApiException error = assertThrows(ApiException.class, () -> parser.parse(null, null, "15/10/2026", null, null));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void rejectsAMalformedCategory() {
        ApiException error = assertThrows(ApiException.class,
                () -> parser.parse(List.of("chat"), null, null, null, null));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void rejectsUnknownCategory() {
        ApiException error = assertThrows(ApiException.class,
                () -> parser.parse(List.of("OTRA"), null, null, null, null));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    }

    @Test
    void keepsTheBellTabsSoTheyAreResolvedLikeTheLabels() {
        NotificationFilter filter = parser.parse(
                List.of("MENSAJES", "DESAFIOS", "NOTAS", "SUBASTAS", "SISTEMA"), null, null, null, null);

        assertEquals(Set.of("MENSAJES", "DESAFIOS", "NOTAS", "SUBASTAS", "SISTEMA"), filter.categories());
    }

    @Test
    void mapsEnglishAliasesToCatalogCodes() {
        NotificationFilter filter = parser.parse(List.of("MESSAGES", "GRADES", "AUCTIONS"), null, null, null, null);

        assertEquals(Set.of("CHAT", "COURSES", "MARKET"), filter.categories());
    }

    @Test
    void mapsAlertsAliasesToCanonicalAlertsCode() {
        NotificationFilter filter = parser.parse(List.of("ALERTS, ALERTAS"), null, null, null, null);
        assertEquals(Set.of("ALERTS"), filter.categories());
    }

    @Test
    void gradesAndNotesFilterOnlyCoursesWithoutAlerts() {
        NotificationFilter filter = parser.parse(List.of("NOTAS", "GRADES"), null, null, null, null);
        assertEquals(Set.of("COURSES", "NOTAS"), filter.categories());
    }

    @Test
    void blankValuesAreIgnored() {
        assertTrue(parser.parse(List.of(" , "), false, " ", "", null).isEmpty());
    }

    @Test
    void communityHasItsOwnTabAndAlias() {
        NotificationFilter filter = parser.parse(List.of("COMUNIDAD", "COMMUNITY"), null, null, null, null);

        assertEquals(Set.of("COMUNIDAD", "COMMUNITY"), filter.categories());
    }
}
