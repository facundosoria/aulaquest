package ar.edu.utn.frc.tup.p4.community.moderation.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests of the tray search term: a date or a time matches as soon as the term is part of
 * how the tray shows it, and anything else stays plain text.
 */
class ReportSearchTermTest {

    /** 2026-10-20 14:05 in Buenos Aires, the way the tray shows it: {@code 20/10 14:05}. */
    private static final Instant FILED = Instant.parse("2026-10-20T17:05:00Z");

    /** 2026-03-05 09:07 in Buenos Aires: {@code 05/03 09:07}. */
    private static final Instant EARLY_MORNING = Instant.parse("2026-03-05T12:07:00Z");

    @Test
    @DisplayName("Un termino vacio o nulo lista todo")
    void shouldBeEmpty() {
        assertThat(ReportSearchTerm.parse(null).isEmpty()).isTrue();
        assertThat(ReportSearchTerm.parse("   ").isEmpty()).isTrue();
        assertThat(ReportSearchTerm.parse("  spam  ").isEmpty()).isFalse();
        assertThat(ReportSearchTerm.parse("  spam  ").text()).isEqualTo("spam");
    }

    @Test
    @DisplayName("El texto se compara en minusculas, sin recortar el contenido")
    void shouldFoldTextToLowerCase() {
        assertThat(ReportSearchTerm.parse("Duplicado").needle()).isEqualTo("duplicado");
    }

    @ParameterizedTest(name = "\"{0}\" es parte de 20/10 14:05")
    @ValueSource(strings = {
        "20", "20/", "20/1", "20/10", "/10", "10/2026", "2026", "20/10/2026", "20/10/2026 14:05",
        "20/10 14", "20/10 14:", "20/10 14:0", "20/10 14:05", "14", "14:", "14:0", ":05", "4:05", "05",
        "20 de octubre", "20 de oct", "octubre", "de octubre de 2026", "  20/10   14  "
    })
    @DisplayName("Cualquier parte de la fecha o de la hora que muestra la bandeja coincide")
    void shouldMatchAnyPartOfTheDateAndTheTime(final String typed) {
        assertThat(ReportSearchTerm.parse(typed).matchesInstant(FILED)).isTrue();
    }

    @ParameterizedTest(name = "\"{0}\" no es parte de 20/10 14:05")
    @ValueSource(strings = {"21/10", "20/11", "2025", "15:", ":06", "20/10 15", "noviembre", "spam"})
    @DisplayName("Lo que no esta en la fecha ni en la hora no coincide")
    void shouldNotMatchWhatIsNotInTheDate(final String typed) {
        assertThat(ReportSearchTerm.parse(typed).matchesInstant(FILED)).isFalse();
    }

    @Test
    @DisplayName("Se lee en la zona de la bandeja, no en UTC")
    void shouldReadTheInstantInTheDisplayZone() {
        // 17:05Z is 14:05 in Buenos Aires, so the UTC reading must not match.
        assertThat(ReportSearchTerm.parse("17:05").matchesInstant(FILED)).isFalse();
        assertThat(ReportSearchTerm.parse("14:05").matchesInstant(FILED)).isTrue();
    }

    @Test
    @DisplayName("Acepta el dia y la hora sin cero a la izquierda")
    void shouldAcceptUnpaddedDayMonthAndHour() {
        assertThat(ReportSearchTerm.parse("5/3 9:07").matchesInstant(EARLY_MORNING)).isTrue();
        assertThat(ReportSearchTerm.parse("05/03 09:07").matchesInstant(EARLY_MORNING)).isTrue();
        assertThat(ReportSearchTerm.parse("5 de marzo").matchesInstant(EARLY_MORNING)).isTrue();
    }

    @Test
    @DisplayName("Setiembre y septiembre encuentran el mismo mes")
    void shouldAcceptBothSpellingsOfSeptember() {
        Instant september = Instant.parse("2026-09-10T15:00:00Z");

        assertThat(ReportSearchTerm.parse("setiembre").matchesInstant(september)).isTrue();
        assertThat(ReportSearchTerm.parse("septiembre").matchesInstant(september)).isTrue();
    }

    @Test
    @DisplayName("Sin instante o sin termino no hay coincidencia de fecha")
    void shouldNotMatchWithoutAnInstantOrATerm() {
        assertThat(ReportSearchTerm.parse("20/10").matchesInstant(null)).isFalse();
        assertThat(ReportSearchTerm.parse("  ").matchesInstant(FILED)).isFalse();
    }
}
