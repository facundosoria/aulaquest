package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * HU48 #4833 - CA3 (CI-67, CI-73): los dos rechazos 409 responden con su clave i18n y no crean
 * version, ni fila de auditoria, ni pedido de recalculo. Tambien los 400 por claves que chocan.
 */
@SpringBootTest
@RecordApplicationEvents
class RejectedEditsCreateNoVersionTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String JAVA = """
            {"type": "MULTIPLE_CHOICE", "statement": "Que es cierto de Java?",
             "payload": {"options": ["Java es interpretado", "%s"]%s}, "criterion": {"correct_index": %d}}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private ApplicationEvents events;

    private MockMvc mvc;
    private ItemEditFixture fixture;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        fixture = new ItemEditFixture(mvc, jdbc, mapper);
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
    }

    @Test
    @DisplayName("HU48 CA3 y escenario 3 (CI-67): la opcion b 'Java compila a bytecode' pasa a ser otra afirmacion "
            + "correcta: 409 item.edit.option_id_reused, sin version, auditoria ni recalculo")
    void ca3ReusingOptionBIsRejectedWithoutAVersion() throws Exception {
        final long item = fixture.create(JAVA.formatted("Java compila a bytecode", ", \"option_ids\": [\"a\", \"b\"]", 0));
        assertRejectedWithoutTrace(item, JAVA.formatted("Java no tiene recolector de basura",
                ", \"option_ids\": [\"a\", \"b\"]", 1), 409, "payload.option_ids: item.edit.option_id_reused");
    }

    @Test
    @DisplayName("HU48 CA3 y escenario 3 (CI-67): lo mismo desde el front actual, que no manda ids, tambien es un 409")
    void ca3ReusingAnOptionWithoutIdsIsAlsoRejected() throws Exception {
        final long item = fixture.create(JAVA.formatted("Java compila a bytecode", "", 0));
        assertRejectedWithoutTrace(item, JAVA.formatted("Java no tiene recolector de basura", "", 1), 409,
                "payload.option_ids: item.edit.option_id_reused");
    }

    @Test
    @DisplayName("HU48 CA3 (CI-73): pasar a OPEN_ANSWER la pregunta de un contenido IMMEDIATE da 409, sin version")
    void ca3TeacherReviewInAnImmediateContentIsRejectedWithoutAVersion() throws Exception {
        final long copy = fixture.composeWith(fixture.create(JAVA.formatted("Java compila a bytecode", "", 1)));
        assertRejectedWithoutTrace(copy, """
                {"type": "OPEN_ANSWER", "statement": "Explique que es el bytecode",
                 "payload": {"instructions": "Responda en dos lineas"}}
                """, 409, "type: item.edit.teacher_review_in_immediate_content");
    }

    @Test
    @DisplayName("HU48 (CI-73): la pregunta del banco no esta en ningun contenido (HU50 usa copias) y puede pasar a OPEN_ANSWER")
    void ci73TheBankQuestionIsNotInAnyContentAndCanChange() throws Exception {
        final long bank = fixture.create(JAVA.formatted("Java compila a bytecode", "", 1));
        fixture.composeWith(bank);

        fixture.edit(bank, ConfirmedEdits.confirmed("""
                        {"type": "OPEN_ANSWER", "statement": "Explique que es el bytecode",
                         "payload": {"instructions": "Responda en dos lineas"}}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"));
    }

    @ParameterizedTest(name = "HU48 (R2/R3): un PUT con {0} da 400 sin version")
    @ValueSource(strings = {
        "\"optionIds\": [\"a\", \"b\"], \"option_ids\": [\"x\", \"y\"]",
        "\"option__ids\": [\"a\", \"a\"]",
        "\"_option_ids\": [\"a\", \"a\"]"
    })
    void ambiguousIdsInAnEditAreRejectedWithoutAVersion(final String ids) throws Exception {
        final long item = fixture.create(JAVA.formatted("Java compila a bytecode", "", 1));
        assertRejectedWithoutTrace(item, JAVA.formatted("Java compila a bytecode", ", " + ids, 1), 400, "payload");
    }

    @Test
    @DisplayName("HU48 (R2): correctIndex y correct_index a la vez dan 400 sin version")
    void collidingCriterionKeysAreRejectedWithoutAVersion() throws Exception {
        final long item = fixture.create(JAVA.formatted("Java compila a bytecode", "", 1));
        assertRejectedWithoutTrace(item, """
                {"type": "MULTIPLE_CHOICE", "statement": "Que es cierto de Java?",
                 "payload": {"options": ["Java es interpretado", "Java compila a bytecode"]},
                 "criterion": {"correctIndex": 0, "correct_index": 1}}
                """, 400, "criterion: item.criterion.colliding_keys");
    }

    @ParameterizedTest(name = "HU48 (R3): un alta con {0} da 400")
    @ValueSource(strings = {"\"option__ids\": [\"a\", \"a\"]", "\"_option_ids\": [\"a\", \"a\"]"})
    void ambiguousIdsInACreationAreRejected(final String ids) throws Exception {
        mvc.perform(fixture.asTeacher(post(ItemEditFixture.BASE + "/items")).contentType(MediaType.APPLICATION_JSON)
                        .content(JAVA.formatted("Java compila a bytecode", ", " + ids, 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("item.payload.option_ids.duplicated")));
    }

    private void assertRejectedWithoutTrace(final long itemId, final String body, final int status,
                                            final String message) throws Exception {
        final int versions = fixture.versionsOf(itemId);
        final int audits = fixture.auditRowsOf(itemId);
        events.clear();

        fixture.edit(itemId, body)
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.message").value(containsString(message)));

        assertThat(fixture.versionsOf(itemId)).as("no se crea version").isEqualTo(versions);
        assertThat(fixture.auditRowsOf(itemId)).as("no se audita").isEqualTo(audits);
        assertThat(events.stream(RecalculationRequired.class)).as("no se pide recalculo").isEmpty();
    }
}

