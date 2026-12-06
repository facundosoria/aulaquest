package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU93/HU108: los lectores publican campo, regla y datos sin romper el detalle de compatibilidad. */
class FileRejectionsTest {

    @Test
    @DisplayName("HU93: el limite del archivo viaja como maxBytes sin renombrar max_bytes en el mensaje legado")
    void sizeLimitIsStructuredWithoutChangingLegacyDetail() {
        final var rejection = FileRejections.of(FileRejections.TOO_LARGE, "; max_bytes: 200", Map.of("maxBytes", 200));
        assertThat(rejection).isInstanceOfSatisfying(FieldRuleViolationException.class, field -> {
            assertThat(field.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(field.field()).isEqualTo("file");
            assertThat(field.rule()).isEqualTo("item_import.file.too_large");
            assertThat(field.details()).containsExactlyEntriesOf(Map.of("maxBytes", 200));
            assertThat(field.getReason()).isEqualTo("file: item_import.file.too_large; max_bytes: 200");
        });
    }

    @Test
    @DisplayName("HU108: un encabezado incompleto del lector real conserva columns como dato")
    void csvMissingColumnsAreStructured() {
        assertThatThrownBy(() -> new CsvItemFileReader().read("statement\nUna pregunta\n".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(FieldRuleViolationException.class, field -> {
                    assertThat(field.rule()).isEqualTo("item_import.header.missing");
                    assertThat(field.details()).containsEntry("columns", "type");
                    assertThat(field.getReason()).isEqualTo("file: item_import.header.missing; columns: type");
                });
    }

    @Test
    @DisplayName("HU93: un archivo ilegible mantiene la causa interna sin exponerla en el mensaje publico")
    void malformedFileKeepsItsInternalCause() {
        final var cause = new IllegalArgumentException("detalle privado del lector");
        final var rejection = FileRejections.of(FileRejections.MALFORMED, cause);
        assertThat(rejection).isInstanceOfSatisfying(FieldRuleViolationException.class, field -> {
            assertThat(field.rule()).isEqualTo("item_import.file.malformed");
            assertThat(field.details()).isEmpty();
            assertThat(field.getReason()).isEqualTo("file: item_import.file.malformed");
            assertThat(field.getCause()).isSameAs(cause);
        });
    }
}
