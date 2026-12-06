package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * HU48 #4832 - CA2 y escenario 2 (CI-67): la opcion correcta estaba mal marcada; marcar la
 * correcta es un recalculo aunque el body diga que es una errata, y se pide recalcular.
 */
@SpringBootTest
@RecordApplicationEvents
class CorrectOptionChangeRecalculatesTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String QUESTION = """
            {"type": "MULTIPLE_CHOICE", "statement": "Que lenguaje compila a bytecode?",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": %d}%s}
            """;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JsonMapper mapper;

    @Autowired
    private ApplicationEvents events;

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
    @DisplayName("HU48 CA2 y escenario 2 (CI-67): marcar la opcion correcta es RECALCULATION aunque el body declare ERRATUM, "
            + "y se programa el recalculo de la version anterior a la nueva con el motivo")
    void ca2MarkingTheRightOptionRecalculatesEvenIfTheBodySaysErratum() throws Exception {
        final long copy = fixture.composeWith(fixture.create(QUESTION.formatted(1, "")));
        final long wrongKeyVersion = fixture.latestVersionOf(copy);
        final UUID answeredJava = fixture.submit("2b5a8f61-0c7e-4f5d-9a13-6d0e48c1b7a2", wrongKeyVersion, "{\"selected_index\": 0}");
        assertThat(fixture.gradeOf(answeredJava)).as("con la clave mal cargada, Java da 0")
                .isEqualByComparingTo(BigDecimal.ZERO);
        events.clear();

        fixture.edit(copy, QUESTION.formatted(0,
                        ", \"edit_classification\": \"ERRATUM\", \"reason\": \"la correcta era Java\", "
                                + "\"recalculation_confirmed\": true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_number").value(2))
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"));

        final List<RecalculationRequired> requested = events.stream(RecalculationRequired.class).toList();
        assertThat(requested).singleElement().satisfies(request -> {
            assertThat(request.itemId()).isEqualTo(copy);
            assertThat(request.previousVersionId()).isEqualTo(wrongKeyVersion);
            assertThat(request.newVersionId()).isEqualTo(fixture.latestVersionOf(copy));
            assertThat(request.reason()).isEqualTo("la correcta era Java");
            // HU112: the gateway sends person ids as UUIDs; the fixture teacher is one.
            assertThat(UUID.fromString(request.authorId())).isNotNull();
        });
        assertThat(fixture.gradeOf(answeredJava)).as("HU48 solo clasifica: recalcular es de HU53")
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    @DisplayName("HU48 CA2 (CI-67): cambiar la correcta sin entregas tambien es RECALCULATION")
    void ca2ChangingTheKeyIsARecalculationEvenWithoutSubmissions() throws Exception {
        final long item = fixture.create(QUESTION.formatted(1, ""));
        events.clear();

        fixture.edit(item, QUESTION.formatted(2, ", \"recalculation_confirmed\": true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"));

        assertThat(events.stream(RecalculationRequired.class)).hasSize(1);
    }
}
