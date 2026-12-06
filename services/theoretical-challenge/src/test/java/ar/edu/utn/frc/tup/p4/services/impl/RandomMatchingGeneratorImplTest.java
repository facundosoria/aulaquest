package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.GeneratedRandomMatching;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.RandomMatchingGenerator;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * HU37 - Cobertura del servicio de generacion de emparejamiento aleatorio
 * (#3061): que arma el payload/criterion contra el banco de verdad, mas los
 * dos escenarios de aceptacion de la HU (#3065 banco insuficiente, #3066
 * aislamiento por profesor).
 */
@SpringBootTest
@Transactional
class RandomMatchingGeneratorImplTest {

    private static final String TEACHER = "42";

    @Autowired
    private RandomMatchingGenerator generator;

    @Autowired
    private ItemRepository itemRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("Genera el emparejamiento con las preguntas de respuesta corta del profesor")
    void generate_buildsTheMatchingFromTheTeacherOwnShortAnswerQuestions() {
        shortAnswerQuestion(TEACHER, "Capital de Francia", "Paris");
        shortAnswerQuestion(TEACHER, "Capital de Espana", "Madrid");
        shortAnswerQuestion(TEACHER, "Capital de Italia", "Roma");

        GeneratedRandomMatching generated = generator.generate(TEACHER, 2);

        JsonNode left = generated.payload().path("left");
        JsonNode right = generated.payload().path("right");
        JsonNode pairs = generated.criterion().path("pairs");
        assertEquals(2, left.size());
        assertEquals(2, right.size());
        assertEquals(2, pairs.size());
    }

    @Test
    @DisplayName("Cada par del criterion referencia una pregunta de origen distinta")
    void generate_eachPairReferencesADistinctSourceQuestion() {
        shortAnswerQuestion(TEACHER, "Capital de Francia", "Paris");
        shortAnswerQuestion(TEACHER, "Capital de Espana", "Madrid");

        GeneratedRandomMatching generated = generator.generate(TEACHER, 2);

        Set<Long> sourceIds = new HashSet<>();
        for (final JsonNode pair : generated.criterion().path("pairs")) {
            sourceIds.add(pair.path("source_item_version_id").asLong());
        }
        assertEquals(2, sourceIds.size());
    }

    @Test
    @DisplayName("Una cantidad menor a uno es rechazada")
    void generate_rejectsAQuantityLessThanOne() {
        assertThrows(ResponseStatusException.class, () -> generator.generate(TEACHER, 0));
    }

    @Test
    @DisplayName("#3065 - Escenario 4: banco insuficiente responde error explicito, sin generar nada")
    void generate_rejectsWhenTheBankHasFewerShortAnswerQuestionsThanRequested() {
        shortAnswerQuestion(TEACHER, "Capital de Francia", "Paris");

        assertThatThrownBy(() -> generator.generate(TEACHER, 4))
                .isInstanceOfSatisfying(ResponseStatusException.class, ex -> {
                    assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(ex.getReason()).contains("no hay suficientes").contains("4").contains("1");
                });
    }

    @Test
    @DisplayName("Una pregunta unica de un cuestionario (in_bank=false) no entra al emparejamiento")
    void generate_ignoresTheUniqueQuestionsThatAreNotInTheBank() {
        shortAnswerQuestion(TEACHER, "Capital de Francia", "Paris");
        final Instant now = Instant.now();
        final ItemEntity unique = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        unique.setInBank(false);
        unique.addVersion("Capital de Espana", ItemType.SHORT_ANSWER, "{}", "{\"answers\":[\"Madrid\"]}", now);
        itemRepository.save(unique);
        entityManager.flush();

        assertThatThrownBy(() -> generator.generate(TEACHER, 2))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    @Test
    @DisplayName("#3066 - el emparejamiento solo toma preguntas de respuesta corta del profesor que lo pide")
    void generate_onlyUsesTheRequestingTeacherOwnShortAnswerQuestions() {
        final String otherTeacher = "43";
        shortAnswerQuestion(otherTeacher, "Capital de Alemania", "Berlin");
        shortAnswerQuestion(otherTeacher, "Capital de Portugal", "Lisboa");
        shortAnswerQuestion(TEACHER, "Capital de Francia", "Paris");
        shortAnswerQuestion(TEACHER, "Capital de Espana", "Madrid");

        GeneratedRandomMatching generated = generator.generate(TEACHER, 2);

        for (final JsonNode statement : generated.payload().path("left")) {
            assertThat(statement.asText()).doesNotContain("Alemania").doesNotContain("Portugal");
        }
        for (final JsonNode answer : generated.payload().path("right")) {
            assertThat(answer.asText()).isNotEqualTo("Berlin").isNotEqualTo("Lisboa");
        }
    }

    @Test
    @DisplayName("#3065/#3066 combinados - la cantidad pedida solo cuenta el banco propio, no el de otro profesor")
    void generate_rejectsWhenOnlyAnotherTeachersBankWouldCoverTheQuantity() {
        final String otherTeacher = "43";
        shortAnswerQuestion(otherTeacher, "Capital de Alemania", "Berlin");
        shortAnswerQuestion(otherTeacher, "Capital de Portugal", "Lisboa");
        shortAnswerQuestion(TEACHER, "Capital de Francia", "Paris");

        assertThatThrownBy(() -> generator.generate(TEACHER, 2))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
    }

    private void shortAnswerQuestion(final String authorId, final String statement, final String answer) {
        Instant now = Instant.now();
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion(statement, ItemType.SHORT_ANSWER, "{}", "{\"answers\":[\"" + answer + "\"]}", now);
        itemRepository.save(item);
        entityManager.flush();
    }
}
