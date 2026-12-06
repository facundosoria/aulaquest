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
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** HU48 CA1 y escenario 1 (CI-67): una errata crea la version nueva y no mueve ninguna nota. */
@SpringBootTest
@RecordApplicationEvents
class ItemEditErratumIntegrationTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    /** Los alumnos que respondieron la pregunta en el escenario 1. */
    private static final int STUDENTS = 30;

    private static final String ORIGINAL = """
            {"type": "MULTIPLE_CHOICE", "statement": "Que lenguaje compila a bytcode?",
             "payload": {"options": ["Java", "Go", "C"]}, "criterion": {"correct_index": 0}}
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
    @DisplayName("HU48 CA1 y escenario 1 (CI-67): treinta alumnos respondieron; corregir la ortografia del "
            + "enunciado crea la version 2, es ERRATUM, no pide recalculo y ninguna nota cambia")
    void ca1FixingATypoInTheStatementMovesNoGrade() throws Exception {
        final long copy = fixture.composeWith(fixture.create(ORIGINAL));
        final long seenVersion = fixture.latestVersionOf(copy);
        final Map<UUID, BigDecimal> grades = new LinkedHashMap<>();
        for (int student = 0; student < STUDENTS; student++) {
            final UUID attempt = fixture.submit(UUID.nameUUIDFromBytes(("student-hu48-" + student).getBytes(StandardCharsets.UTF_8)).toString(),
                    seenVersion,
                    "{\"selected_index\": " + student % 2 + "}");
            grades.put(attempt, fixture.gradeOf(attempt));
        }
        events.clear();

        fixture.edit(copy, ORIGINAL.replace("bytcode", "bytecode"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version_number").value(2))
                .andExpect(jsonPath("$.edit_classification").value("ERRATUM"));

        assertThat(fixture.versionsOf(copy)).isEqualTo(2);
        assertThat(events.stream(RecalculationRequired.class)).as("CA1: ninguna fila recalculo").isEmpty();
        grades.forEach((attempt, grade) -> assertThat(fixture.gradeOf(attempt)).isEqualByComparingTo(grade));
    }

    @Test
    @DisplayName("HU48 (CI-67): corregir el texto de una opcion sin mandar ids tambien es una errata")
    void fixingAnOptionTextWithoutIdsIsAnErratum() throws Exception {
        final long item = fixture.create(ORIGINAL.replace("\"Go\"", "\"Goo\""));
        events.clear();

        fixture.edit(item, ORIGINAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("ERRATUM"))
                .andExpect(jsonPath("$.payload.option_ids[1]").value("b"));

        assertThat(events.stream(RecalculationRequired.class)).isEmpty();
    }

    @Test
    @DisplayName("HU48 FIX-5: el alta devuelve un id por opcion aunque el front no los mande")
    void creationReturnsOneIdPerOption() throws Exception {
        final long item = fixture.create(ORIGINAL);

        fixture.edit(item, ORIGINAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payload.option_ids.length()").value(3))
                .andExpect(jsonPath("$.payload.option_ids[0]").value("a"));
    }
}
