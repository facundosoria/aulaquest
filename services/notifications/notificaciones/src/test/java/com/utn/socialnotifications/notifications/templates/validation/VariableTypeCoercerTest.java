package com.utn.socialnotifications.notifications.templates.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class VariableTypeCoercerTest {

    private final VariableTypeCoercer coercer = new VariableTypeCoercer();

    private String expect(final Object raw, final VariableType type) {
        Optional<String> result = coercer.coerce(raw, type);
        assertTrue(result.isPresent(), () -> "expected a value for " + raw + " as " + type);
        return result.get();
    }

    private void expectEmpty(final Object raw, final VariableType type) {
        assertTrue(coercer.coerce(raw, type).isEmpty(), () -> "expected empty for " + raw + " as " + type);
    }

    // ---- acceptance criteria from Taiga ----

    @Test
    void unparseableDateFallsBackWithoutThrowing() {
        expectEmpty("2026-13-40", VariableType.DATE);
        expectEmpty("ayer", VariableType.DATE);
        expectEmpty("", VariableType.DATE);
    }

    @Test
    void validNumberIsFormattedConsistently() {
        assertEquals("12,35", expect(12.345, VariableType.NUMBER));
        assertEquals("12,35", expect("12.345", VariableType.NUMBER));
        assertEquals("12,35", expect("12,345", VariableType.NUMBER));
        assertEquals("12,35", expect(new BigDecimal("12.345"), VariableType.NUMBER));
    }

    @Test
    void templateWithoutDeclaredTypesRendersValuesExactlyAsBefore() {
        NotificationTemplate legacy = NotificationTemplate.builder()
                .templateId("TPL_LEGACY")
                .eventType("EVT")
                .titleTemplate("Hola {{nombre_usuario}}")
                .bodyTemplate("Tenés {{intentos}} intentos hasta {{fecha_limite}}")
                .requiredVariables(List.of("nombre_usuario", "intentos", "fecha_limite"))
                .fallbackValues(Map.of())
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(Instant.parse("2026-09-21T10:00:00Z"))
                .build();
        Map<String, Object> payload = Map.of(
                "nombre_usuario", "Ana",
                "intentos", 3,
                "fecha_limite", "2026-10-01T12:00:00Z");
        for (Map.Entry<String, Object> entry : payload.entrySet()) {
            VariableType type = legacy.typeOf(entry.getKey());
            assertEquals(VariableType.STRING, type);
            assertEquals(String.valueOf(entry.getValue()), expect(entry.getValue(), type));
        }
    }

    // ---- STRING ----

    @Test
    void stringAcceptsAnyNonNullValue() {
        assertEquals("abc", expect("abc", VariableType.STRING));
        assertEquals("42", expect(42, VariableType.STRING));
        assertEquals("true", expect(true, VariableType.STRING));
        assertEquals("", expect("", VariableType.STRING));
    }

    // ---- NUMBER ----

    @Test
    void integersHaveNoDecimals() {
        assertEquals("1000", expect(1000, VariableType.NUMBER));
        assertEquals("1000", expect(1000L, VariableType.NUMBER));
        assertEquals("1000", expect("1000", VariableType.NUMBER));
        assertEquals("-3", expect("-3", VariableType.NUMBER));
        assertEquals("7", expect(" +7 ", VariableType.NUMBER));
    }

    @Test
    void numbersRoundHalfUpToTwoDecimals() {
        assertEquals("3", expect(2.999, VariableType.NUMBER));
        assertEquals("2,5", expect(new BigDecimal("2.50"), VariableType.NUMBER));
        assertEquals("0,13", expect(0.125, VariableType.NUMBER));
        assertEquals("1,5", expect("1.5", VariableType.NUMBER));
        assertEquals("1,5", expect("1,5", VariableType.NUMBER));
    }

    @Test
    void nonNumericValuesAreRejected() {
        expectEmpty("abc", VariableType.NUMBER);
        expectEmpty("", VariableType.NUMBER);
        expectEmpty("1.234,56", VariableType.NUMBER);
        expectEmpty("1e3", VariableType.NUMBER);
        expectEmpty(Double.NaN, VariableType.NUMBER);
        expectEmpty(Double.POSITIVE_INFINITY, VariableType.NUMBER);
        expectEmpty(true, VariableType.NUMBER);
        expectEmpty(LocalDate.of(2026, 1, 1), VariableType.NUMBER);
    }

    // ---- DATE ----

    @Test
    void instantsAreShownAsLocalDateInCordoba() {
        // 02:30Z is 23:30 of the previous day in America/Argentina/Cordoba (UTC-3)
        assertEquals("21/09/2026", expect(Instant.parse("2026-09-22T02:30:00Z"), VariableType.DATE));
        assertEquals("21/09/2026", expect("2026-09-22T02:30:00Z", VariableType.DATE));
        assertEquals("21/09/2026", expect(Date.from(Instant.parse("2026-09-22T02:30:00Z")), VariableType.DATE));
    }

    @Test
    void offsetAndZonedDateTimesAreConvertedToCordoba() {
        OffsetDateTime tokyoMorning = OffsetDateTime.of(2026, 9, 22, 8, 0, 0, 0, ZoneOffset.ofHours(9));
        assertEquals("21/09/2026", expect(tokyoMorning, VariableType.DATE));
        assertEquals("21/09/2026", expect("2026-09-22T08:00:00+09:00", VariableType.DATE));
        ZonedDateTime local = ZonedDateTime.of(2026, 9, 22, 8, 0, 0, 0, VariableTypeCoercer.DISPLAY_ZONE);
        assertEquals("22/09/2026", expect(local, VariableType.DATE));
        assertEquals("21/09/2026", expect("2026-09-22T08:00:00+09:00[Asia/Tokyo]", VariableType.DATE));
    }

    @Test
    void legacySqlDatesDoNotThrow() {
        long millis = Instant.parse("2026-09-22T02:30:00Z").toEpochMilli();
        assertEquals("21/09/2026", expect(new java.sql.Date(millis), VariableType.DATE));
        assertEquals("21/09/2026", expect(new java.sql.Timestamp(millis), VariableType.DATE));
    }

    @Test
    void localDatesAreTakenAsIs() {
        assertEquals("15/03/2026", expect(LocalDate.of(2026, 3, 15), VariableType.DATE));
        assertEquals("15/03/2026", expect(LocalDateTime.of(2026, 3, 15, 23, 59), VariableType.DATE));
        assertEquals("15/03/2026", expect("2026-03-15", VariableType.DATE));
        assertEquals("15/03/2026", expect("2026-03-15T23:59:00", VariableType.DATE));
        assertEquals("15/03/2026", expect(" 2026-03-15 ", VariableType.DATE));
    }

    @Test
    void nonDateValuesAreRejected() {
        expectEmpty(12_345, VariableType.DATE);
        expectEmpty("15/03/2026", VariableType.DATE);
        expectEmpty("2026-03-15 10:00", VariableType.DATE);
        expectEmpty(true, VariableType.DATE);
    }

    // ---- null handling (BR-03: never throws) ----

    @Test
    void nullValueOrTypeIsEmpty() {
        expectEmpty(null, VariableType.STRING);
        expectEmpty(null, VariableType.NUMBER);
        expectEmpty(null, VariableType.DATE);
        expectEmpty("x", null);
        expectEmpty(null, null);
    }
}
