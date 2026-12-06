package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU71 - CA1 y escenario 1: un contenido en escala 10 guarda puntajes que suman 100,00
 * y devuelve su escala.
 *
 * <p>El profesor carga puntajes que suman 10,00 y el front los multiplica por 10
 * antes de enviarlos (D15). Lo que llega al servicio va siempre sobre 100: la escala
 * no cambia la validacion, y un pedido que se olvido de multiplicar (suma
 * 10,00) se rechaza como cualquier otro total que no sea 100,00.</p>
 */
@SpringBootTest
@Transactional
class ContentGradeScaleCompositionTest {

    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final String TEACHER = "4a87105b-dbab-5eb7-af9e-61fb350fb243";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private UUID challenge;
    private final List<Long> questions = new ArrayList<>();

    @BeforeEach
    void aTeacherWithTenQuestions() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        challenge = UUID.randomUUID();
        questions.clear();
        final Instant now = Instant.now();
        for (int i = 0; i < 10; i++) {
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
            item.addVersion("Pregunta " + i, ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
            questions.add(itemRepository.save(item).getLatestVersion().getId());
        }
        entityManager.flush();
    }

    /**
     * Escenario 1: lo que el profesor carga en escala 10, ya multiplicado por 10 por el
     * front, se guarda tal como llega, suma 100,00 y el contenido devuelve la escala 10.
     *
     * @param typedInScaleTen los puntajes que cargo el profesor, separados por {@code ;}
     */
    @ParameterizedTest(name = "el profesor carga {0}")
    @ValueSource(strings = {
        "10.00",                                          // una sola pregunta con el puntaje completo
        "6.00;4.00",                                      // un reparto simple
        "3.33;3.33;3.34",                                 // el reparto en tres, 2 decimales despues de x10
        "2.50;2.50;2.50;2.50",                            // un decimal en escala 10
        "0.01;9.99",                                      // el puntaje minimo (0,10 sobre 100)
        "1.00;1.00;1.00;1.00;1.00;1.00;1.00;1.00;1.00;1.00", // diez preguntas
        "0.05;0.05;9.90"                                  // puntajes muy chicos: 0,50 sobre 100
    })
    @DisplayName("Escenario 1: con escala 10 se guardan los puntajes por 10, suman 100,00 y vuelve la escala")
    void aContentInScaleTenStoresPointsOverAHundredAndReturnsTheScale(final String typedInScaleTen)
            throws Exception {
        final List<BigDecimal> typed = Arrays.stream(typedInScaleTen.split(";")).map(BigDecimal::new).toList();
        assertEquals(0, new BigDecimal("10.00").compareTo(typed.stream().reduce(BigDecimal.ZERO, BigDecimal::add)),
                "el dato del test tiene que sumar 10,00 en la escala 10");
        final List<BigDecimal> sent = typed.stream().map(points -> points.multiply(BigDecimal.TEN)).toList();

        compose(10, sent)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.grade_scale").value(10))
                .andExpect(jsonPath("$.total_points").value(100.00));

        entityManager.flush();
        assertEquals(10, jdbc.queryForObject(
                "SELECT grade_scale FROM teoricos.contents WHERE challenge_id = ?", Integer.class, challenge));
        assertEquals(0, new BigDecimal("100.00").compareTo(jdbc.queryForObject(
                "SELECT total_points FROM teoricos.contents WHERE challenge_id = ?", BigDecimal.class, challenge)));
        assertEquals(sent.stream().map(points -> points.setScale(2)).toList(), storedPoints());
    }

    /**
     * La respuesta devuelve la escala que guardo: la enviada, o 100 si no se envia ninguna,
     * tambien con la clave snake_case del front.
     *
     * @param field    el campo JSON con la escala, o {@code none}
     * @param expected la escala que tiene que devolver la respuesta
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"\"grade_scale\": 10, 10", "\"grade_scale\": 10, 10", "\"grade_scale\": 100, 100",
        "\"grade_scale\": null, 100", "none, 100"})
    @DisplayName("CA1: la composicion devuelve la escala guardada, 100 si no se envia")
    void theCompositionReturnsTheStoredScale(final String field, final int expected) throws Exception {
        final String scale = "none".equals(field) ? "" : field + ", ";

        perform("""
                {"challenge_id": "%s", %s"items": [{"item_version_id": %s, "order": 1, "points": 100.00}]}
                """.formatted(challenge, scale, questions.get(0)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.grade_scale").value(expected));

        entityManager.flush();
        assertEquals(expected, jdbc.queryForObject(
                "SELECT grade_scale FROM teoricos.contents WHERE challenge_id = ?", Integer.class, challenge));
    }

    /**
     * La validacion es siempre sobre 100,00, sea cual sea la escala. Puntajes que suman
     * 10,00 (el front no multiplico) o que no llegan a 100,00 por un centavo se rechazan
     * con la suma actual, y no se crea nada.
     *
     * @param scale  la escala enviada
     * @param points los puntajes enviados, separados por {@code ;}
     * @param sum    la suma que tiene que informar el mensaje
     */
    @ParameterizedTest(name = "escala {0}, puntajes {1}")
    @CsvSource({"10, 6.00;4.00, 10.00", "10, 10.00, 10.00", "10, 50.00;49.98, 99.98", "10, 50.00;50.02, 100.02",
        "10, 100.00;10.00, 110.00", "100, 6.00;4.00, 10.00"})
    @DisplayName("CA1: la suma se valida sobre 100,00 en cualquier escala; 10,00 se rechaza y no crea nada")
    void theSumIsValidatedOverAHundredWhateverTheScale(final int scale, final String points, final String sum)
            throws Exception {
        compose(scale, Arrays.stream(points.split(";")).map(BigDecimal::new).toList())
                // HU49 CA2: 422 con la clave i18n y la suma actual.
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message", containsString("sum: " + sum)));

        entityManager.flush();
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?", Integer.class, challenge));
    }

    /**
     * Un puntaje con tres decimales se rechaza tambien con escala 10: el front envia lo
     * cargado por 10, asi que un 3,333 cargado llega como 33,33 y es valido, pero un
     * 33,333 enviado tal cual no es un puntaje valido en ninguna escala.
     */
    @Test
    @DisplayName("CA1: un puntaje con 3 decimales se rechaza tambien con escala 10")
    void aPointWithThreeDecimalsIsRejectedInScaleTenToo() throws Exception {
        compose(10, List.of(new BigDecimal("33.333"), new BigDecimal("33.333"), new BigDecimal("33.334")))
                .andExpect(status().isBadRequest());

        entityManager.flush();
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?", Integer.class, challenge));
    }

    private List<BigDecimal> storedPoints() {
        return jdbc.queryForList("SELECT ci.points FROM teoricos.content_items ci "
                        + "JOIN teoricos.contents c ON c.id = ci.content_id "
                        + "WHERE c.challenge_id = ? ORDER BY ci.item_order", BigDecimal.class, challenge)
                .stream().map(points -> points.setScale(2)).toList();
    }

    private ResultActions compose(final int scale, final List<BigDecimal> points) throws Exception {
        final String items = IntStream.range(0, points.size())
                .mapToObj(i -> "{\"item_version_id\": %s, \"order\": %s, \"points\": %s}".formatted(
                        questions.get(i), i + 1, points.get(i).toPlainString()))
                .collect(Collectors.joining(", "));
        return perform("""
                {"challenge_id": "%s", "grade_scale": %s, "items": [%s]}
                """.formatted(challenge, scale, items));
    }

    private ResultActions perform(final String body) throws Exception {
        return mockMvc.perform(post(PATH)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
