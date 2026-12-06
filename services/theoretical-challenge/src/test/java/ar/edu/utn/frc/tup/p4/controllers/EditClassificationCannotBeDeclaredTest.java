package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Locale;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * HU48 #4828 (CI-67, CI-17): el body no puede declarar la clasificacion. Si llega un campo asi,
 * se ignora: por construccion, no por disciplina.
 */
@SpringBootTest
@RecordApplicationEvents
class EditClassificationCannotBeDeclaredTest {

    /** HU111: todo pedido de este test va al banco de este curso. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    private static final String KEY_FIX = """
            {"type": "TRUE_FALSE", "statement": "Java compila a bytecode", "payload": {},
             "criterion": {"correct_value": false}, %s}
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
    @DisplayName("HU48 #4828: ItemRequestDto no tiene ningun campo que declare la clasificacion")
    void theRequestHasNoFieldToDeclareTheClassification() {
        final Field[] fields = ItemRequestDto.class.getDeclaredFields();

        assertThat(fields).noneMatch(field -> field.getType() == EditClassification.class);
        // HU51: recalculationConfirmed autoriza guardar un recalculo, no declara la clasificacion (CI-17); lo
        // prueba RecalculationConfirmationTest.ca2TheConfirmationDoesNotClassify.
        assertThat(Arrays.stream(fields).filter(field -> !"recalculationConfirmed".equals(field.getName()))
                .map(field -> field.getName().toLowerCase(Locale.ROOT)))
                .noneMatch(name -> name.contains("classif") || name.contains("errata") || name.contains("recalc"));
    }

    @ParameterizedTest(name = "HU48 #4828: {0} se ignora y el cambio de clave recalcula igual")
    @ValueSource(strings = {
        "\"edit_classification\": \"ERRATUM\"",
        "\"editClassification\": \"ERRATUM\"",
        "\"classification\": \"ERRATUM\"",
        "\"clasificacion\": \"ERRATUM\"",
        "\"errata\": true",
        "\"recalculate\": false"
    })
    void aDeclaredClassificationIsIgnored(final String declared) throws Exception {
        final long item = fixture.create(KEY_FIX.formatted("\"reason\": \"alta\"").replace("false", "true"));
        events.clear();

        fixture.edit(item, ConfirmedEdits.confirmed(KEY_FIX.formatted(declared)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edit_classification").value("RECALCULATION"));

        assertThat(events.stream(RecalculationRequired.class)).hasSize(1);
    }
}
