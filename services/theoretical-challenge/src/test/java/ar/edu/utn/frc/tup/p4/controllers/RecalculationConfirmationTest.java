package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU51 #4840, #4843 - CA2 (CI-66): guardar una edicion que recalcula sin la confirmacion explicita del
 * profesor se rechaza con 428, sin version, auditoria ni pedido de recalculo. Una errata no pide nada.
 */
@SpringBootTest
@RecordApplicationEvents
class RecalculationConfirmationTest {

    private static final String QUESTION = """
            {"type": "MULTIPLE_CHOICE", "statement": "%s",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": %d}%s}
            """;

    private static final String STATEMENT = "Que lenguaje compila a bytecode?";

    private static final String CONFIRMATION_REQUIRED =
            "recalculation_confirmed: item.edit.recalculation_confirmation_required";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private ApplicationEvents events;

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private ItemEditFixture fixture;

    @BeforeEach
    void setUp() {
        fixture = new ItemEditFixture(MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build(),
                jdbc, mapper);
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
    }

    @Test
    @DisplayName("HU51 CA2 (CI-66): cambiar la clave de una pregunta con entregas sin confirmar da 428 y no crea "
            + "version, auditoria ni recalculo")
    void ca2RecalculationWithoutConfirmationIsRejectedWith428() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1, "")));
        fixture.submit(UUID.randomUUID().toString(), fixture.latestVersionOf(copy),
                "{\"selected_index\": 0}");
        final int versions = fixture.versionsOf(copy);
        final int audit = fixture.auditRowsOf(copy);
        events.clear();

        fixture.edit(copy, QUESTION.formatted(STATEMENT, 0, ""))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("THEORY_ITEM_RECALCULATION_NOT_CONFIRMED"))
                .andExpect(jsonPath("$.message").value(CONFIRMATION_REQUIRED));

        assertThat(fixture.versionsOf(copy)).isEqualTo(versions);
        assertThat(fixture.auditRowsOf(copy)).isEqualTo(audit);
        assertThat(events.stream(RecalculationRequired.class)).isEmpty();
    }

    @Test
    @DisplayName("HU51 CA2: recalculation_confirmed en false tampoco alcanza")
    void ca2AFalseConfirmationIsNotAConfirmation() throws Exception {
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1, ""));

        fixture.edit(item, QUESTION.formatted(STATEMENT, 0, ", \"recalculation_confirmed\": false"))
                .andExpect(status().isPreconditionRequired());
    }

    @Test
    @DisplayName("HU51 CA2 (CI-66): toda edicion que recalcula pide confirmacion, aunque no haya entregas")
    void ca2EvenWithoutSubmissionsARecalculationNeedsTheConfirmation() throws Exception {
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1, ""));

        fixture.edit(item, QUESTION.formatted(STATEMENT, 0, "")).andExpect(status().isPreconditionRequired());
        assertThat(fixture.versionsOf(item)).isEqualTo(1);
    }

    @Test
    @DisplayName("HU51 CA2 (CI-66): con la confirmacion se guarda, se clasifica como recalculo y se pide recalcular "
            + "con el motivo")
    void ca2WithTheConfirmationTheRecalculationIsSaved() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1, "")));
        events.clear();

        fixture.edit(copy, QUESTION.formatted(STATEMENT, 0,
                        ", \"recalculation_confirmed\": true, \"reason\": \"la correcta era Java\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"))
                .andExpect(jsonPath("$.version_number").value(2));

        assertThat(events.stream(RecalculationRequired.class)).singleElement()
                .satisfies(request -> assertThat(request.reason()).isEqualTo("la correcta era Java"));
    }

    @Test
    @DisplayName("HU51 CA2: una errata no pide confirmacion")
    void ca2AnErratumNeedsNoConfirmation() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(STATEMENT, 1, "")));
        fixture.submit(UUID.randomUUID().toString(), fixture.latestVersionOf(copy),
                "{\"selected_index\": 0}");

        fixture.edit(copy, QUESTION.formatted("Que lenguaje compila a bytecode Java?", 1, ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("ERRATUM"));
    }

    @Test
    @DisplayName("HU51 CI-17: la confirmacion no clasifica: una errata confirmada sigue siendo errata")
    void ca2TheConfirmationDoesNotClassify() throws Exception {
        final long item = fixture.create(QUESTION.formatted(STATEMENT, 1, ""));
        events.clear();

        fixture.edit(item, QUESTION.formatted("Que lenguaje compila a bytecode Java?", 1,
                        ", \"recalculation_confirmed\": true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("ERRATUM"));
        assertThat(events.stream(RecalculationRequired.class)).isEmpty();
    }
}
