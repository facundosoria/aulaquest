package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU90 - CA2 y CA3: los payloads del banco con valores que Jackson acepta como numero pero que no
 * son finitos ({@code 1e400} llega como {@code Infinity}), o con coordenadas que no son numeros, se
 * rechazan con 400, el codigo de error y el campo en snake_case, y no crean nada.
 *
 * <p>Antes de la correccion, H-01 a H-03 terminaban en 500 (una excepcion de Jackson dentro del
 * {@code ConstraintValidator}) y H-04 se guardaba como el texto {@code "Infinity"}, que despues el
 * corrector lee como cero. Ver {@code docs/app_doc/hu90-matriz-de-validaciones.md}.</p>
 */
@SpringBootTest
class Hu90ItemPayloadEdgeCasesTest {

    private static final String ITEMS_URL = "/api/theoretical-challenge/items";
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");

    /** HU111: la pertenencia al curso la prueba CourseBankIntegrationTest; aca se da por buena. */
    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mvc;
    private String teacher;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        teacher = UUID.randomUUID().toString();
    }

    /** La H2 es compartida entre contextos: se borra solo lo que creo este profesor. */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM teoricos.item_audit WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE author_id = ?)", teacher);
        jdbc.update("DELETE FROM teoricos.item_versions WHERE item_id IN "
                + "(SELECT id FROM teoricos.items WHERE author_id = ?)", teacher);
        jdbc.update("DELETE FROM teoricos.items WHERE author_id = ?", teacher);
    }

    static Stream<Arguments> malformedPayloads() {
        return Stream.of(
                Arguments.of("H-01 CLOZE: points no finito",
                        """
                        {"statement":"s","type":"CLOZE",
                         "payload":{"text":"Es ___","blanks":[{"payload":{}}]},
                         "criterion":{"total_points":100,"blanks":[{"type":"TRUE_FALSE","points":1e400,
                                      "criterion":{"correct_value":true}}]}}
                        """,
                        "criterion.blanks: item.criterion.cloze.points_required"),
                Arguments.of("H-01 CLOZE: total_points no finito",
                        """
                        {"statement":"s","type":"CLOZE",
                         "payload":{"text":"Es ___","blanks":[{"payload":{}}]},
                         "criterion":{"total_points":1e400,"blanks":[{"type":"TRUE_FALSE","points":100,
                                      "criterion":{"correct_value":true}}]}}
                        """,
                        "criterion.total_points: item.criterion.cloze.total_points_required"),
                Arguments.of("H-02 CALCULATED: min no finito",
                        """
                        {"statement":"Doble de {x}","type":"CALCULATED",
                         "payload":{"variables":[{"name":"x","min":1e400,"max":2,"type":"INTEGER"}]},
                         "criterion":{"formula":"x * 2","tolerance":0}}
                        """,
                        "payload.variables[0]: item.payload.calculated.variable_range_invalid"),
                Arguments.of("H-02 CALCULATED: tolerance no finita",
                        """
                        {"statement":"Doble de {x}","type":"CALCULATED",
                         "payload":{"variables":[{"name":"x","min":1,"max":10,"type":"INTEGER"}]},
                         "criterion":{"formula":"x * 2","tolerance":1e400}}
                        """,
                        "criterion.tolerance: item.criterion.calculated.tolerance_required"),
                Arguments.of("H-02 CALCULATED_SIMPLE: max no finito",
                        """
                        {"statement":"Doble de {x}","type":"CALCULATED_SIMPLE",
                         "payload":{"variables":[{"name":"x","min":1,"max":1e400,"type":"INTEGER"}]},
                         "criterion":{"formula":"x * 2","tolerance":0}}
                        """,
                        "payload.variables[0]: item.payload.calculated.variable_range_invalid"),
                Arguments.of("H-03 DRAG_AND_DROP_MARKERS: coordenada booleana en la zona",
                        """
                        {"statement":"s","type":"DRAG_AND_DROP_MARKERS",
                         "payload":{"markers":["a"],"zones":[{"id":"z1","shape":"point","x":true,"y":5}]},
                         "criterion":{"matches":[{"marker_index":0,"zone_id":"z1","shape":"point",
                                      "x":1,"y":5,"tolerance":1}]}}
                        """,
                        "payload.zones: item.payload.drag_and_drop.invalid_coordinates"),
                Arguments.of("H-03 DRAG_AND_DROP_MARKERS: coordenada de texto en la zona",
                        """
                        {"statement":"s","type":"DRAG_AND_DROP_MARKERS",
                         "payload":{"markers":["a"],"zones":[{"id":"z1","shape":"point","x":"abc","y":5}]},
                         "criterion":{"matches":[{"marker_index":0,"zone_id":"z1","shape":"point",
                                      "x":1,"y":5,"tolerance":1}]}}
                        """,
                        "payload.zones: item.payload.drag_and_drop.invalid_coordinates"),
                Arguments.of("H-04 NUMERIC: expected_value no finito",
                        """
                        {"statement":"s","type":"NUMERIC","payload":{},
                         "criterion":{"expected_value":1e309,"tolerance":0.5}}
                        """,
                        "criterion.expected_value: item.criterion.numeric.expected_value_required"),
                Arguments.of("H-04 NUMERIC: tolerance no finita",
                        """
                        {"statement":"s","type":"NUMERIC","payload":{},
                         "criterion":{"expected_value":10,"tolerance":1e309}}
                        """,
                        "criterion.tolerance: item.criterion.numeric.tolerance_required"),
                Arguments.of("H-04 DRAG_AND_DROP_MARKERS: tolerance no finita",
                        """
                        {"statement":"s","type":"DRAG_AND_DROP_MARKERS",
                         "payload":{"markers":["a"],"zones":[{"id":"z1","shape":"point","x":1,"y":5}]},
                         "criterion":{"matches":[{"marker_index":0,"zone_id":"z1","shape":"point",
                                      "x":1,"y":5,"tolerance":1e400}]}}
                        """,
                        "criterion.matches: item.criterion.drag_and_drop.tolerance_negative"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedPayloads")
    @DisplayName("HU90-CA3 - Un payload con un numero no finito o una coordenada no numerica da 400 con su campo y no crea nada")
    void hu90Ca3MalformedNumbersAreRejectedWith400AndNothingIsCreated(final String name, final String body,
                                                                      final String problem) throws Exception {
        mvc.perform(post(ITEMS_URL)
                        .param("cohortId", COURSE.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                        .header(IdentityHeaders.USER_ID, teacher)
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString(problem)));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items WHERE author_id = ?", Long.class, teacher))
                .isZero();
    }
}
