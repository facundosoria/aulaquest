package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.ContentItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.services.RecalculationDefinition.Question;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - Tests unitarios de {@link RecalculationDefinition} (HU53, CI-71).
 *
 * <p>Las lineas del {@code catch} de SHA-256 quedan como excepcion documentada: toda JVM tiene el
 * algoritmo, asi que no hay entrada que lo dispare.</p>
 */
class RecalculationDefinitionTest {

    /** Definicion bajo prueba, con el mapper real. */
    private final RecalculationDefinition definition = new RecalculationDefinition(JsonMapper.builder().build());

    private static ItemVersionEntity version(final long id) {
        final ItemVersionEntity version = new ItemVersionEntity();
        version.setId(id);
        return version;
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-71: capturar congela las preguntas vivas en orden estable, sin las dadas de baja")
    void capture_keepsTheLiveQuestionsInStableOrder() {
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "prof-1", Instant.parse("2026-09-01T00:00:00Z"));
        content.addItem(version(7L), 2, new BigDecimal("30")).setId(11L);
        content.addItem(version(8L), 1, new BigDecimal("70.5")).setId(10L);
        final ContentItemEntity removed = content.addItem(version(9L), 3, new BigDecimal("10"));
        removed.setId(12L);
        removed.markDeleted(Instant.parse("2026-10-01T00:00:00Z"));

        final List<Question> captured = definition.capture(content);

        assertThat(captured).containsExactly(
                new Question(10L, 8L, 8L, new BigDecimal("70.50")),
                new Question(11L, 7L, 7L, new BigDecimal("30.00")));
    }

    @Test
    @DisplayName("HU107-CA1 · HU53 / CI-71: lo escrito se lee de vuelta igual y la huella depende solo del texto")
    void writeReadAndFingerprint_areStable() {
        final List<Question> questions = List.of(new Question(10L, 8L, 80L, new BigDecimal("70.50")));

        final String snapshot = definition.write(questions);

        assertThat(definition.read(snapshot)).isEqualTo(questions);
        assertThat(definition.fingerprint(snapshot)).hasSize(64).isEqualTo(definition.fingerprint(snapshot))
                .isNotEqualTo(definition.fingerprint(snapshot + " "));
    }
}
