package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.VersionedField;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** G09-HU06: persistencia de los campos modificados de una versión. */
class VersionedFieldsConverterTest {

    private final VersionedFieldsConverter converter = new VersionedFieldsConverter();

    @Test
    void idaYVueltaConservaLosCampos() {
        Set<VersionedField> campos = EnumSet.of(VersionedField.APPROVAL_THRESHOLD, VersionedField.TITLE);

        String columna = converter.convertToDatabaseColumn(campos);

        assertThat(columna).isEqualTo("TITLE,APPROVAL_THRESHOLD");
        assertThat(converter.convertToEntityAttribute(columna)).isEqualTo(campos);
    }

    @Test
    void sinCamposSeGuardaNullYSeLeeVacio() {
        assertThat(converter.convertToDatabaseColumn(EnumSet.noneOf(VersionedField.class))).isNull();
        assertThat(converter.convertToDatabaseColumn(null)).isNull();
        assertThat(converter.convertToEntityAttribute(null)).isEmpty();
    }

    @Test
    void deserializesHistoricalAndDeprecatedFields() {
        Set<VersionedField> fields = converter.convertToEntityAttribute("OPENS_AT,LATE_POLICY");
        assertThat(fields).contains(VersionedField.OPENS_AT, VersionedField.LATE_POLICY);
    }

    @Test
    void ignoresBlankAndUnknownTokensWhileKeepingKnownFields() {
        assertThat(converter.convertToEntityAttribute(" \t ")).isEmpty();

        Set<VersionedField> fields = converter.convertToEntityAttribute(" TITLE,UNKNOWN_FIELD,,RETRIES ");

        assertThat(fields).containsExactlyInAnyOrder(VersionedField.TITLE, VersionedField.RETRIES);
    }
}
