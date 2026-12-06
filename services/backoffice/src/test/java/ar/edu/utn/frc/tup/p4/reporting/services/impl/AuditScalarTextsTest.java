package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** Plain values of the audit, as the cells of an export write them. */
@Tag("unit")
class AuditScalarTextsTest {

    /** Spanish texts, UTC dates. */
    private final AuditScalarTexts scalars = new AuditScalarTexts(ReportTexts.of("es"), ZoneOffset.UTC);

    /** A plain ObjectMapper reads JSON numbers as Double: they are written like the BigDecimal ones. */
    @Test
    @DisplayName("A Double is written plainly, without a trailing zero or an exponent")
    void scalar_double_isWrittenPlainly() {
        // GIVEN / WHEN / THEN
        assertThat(scalars.scalar(null, 3.0)).isEqualTo("3");
        assertThat(scalars.scalar(null, 0.0001)).isEqualTo("0.0001");
        assertThat(scalars.scalar(null, 2.5)).isEqualTo("2.5");
        assertThat(scalars.scalar(null, 1.5f)).isEqualTo("1.5");
    }

    /** Exact numbers keep their own path, and whole numbers stay as they are. */
    @Test
    @DisplayName("A BigDecimal and an Integer keep being written as before")
    void scalar_exactNumbers_areUnchanged() {
        // GIVEN / WHEN / THEN
        assertThat(scalars.scalar(null, new BigDecimal("3.50"))).isEqualTo("3.5");
        assertThat(scalars.scalar(null, 7)).isEqualTo("7");
    }

    /** A value JSON cannot hold is still written, never thrown. */
    @Test
    @DisplayName("A Double that is not finite is written as Java writes it")
    void scalar_notFinite_isWrittenAsIs() {
        // GIVEN / WHEN / THEN
        assertThat(scalars.scalar(null, Double.NaN)).isEqualTo("NaN");
    }
}
