package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU71 - CA2 y escenario 2: un contenido con una escala de nota que no es 10 ni 100 se
 * rechaza y no se crea nada.
 *
 * <p>De punta a punta, del cuerpo HTTP a la base, con el composer real: el
 * rechazo puede pasar en dos lugares y los dos tienen que no dejar nada. Un valor
 * que no es un entero JSON es un error de tipo (400, {@code StrictIntegerDeserializer});
 * un entero distinto de 10 y de 100 es un valor que el servicio no acepta (422 con
 * la clave i18n, {@code BankContentComposer}). "Nada" quiere decir ningun contenido, ningun
 * reclamo del desafio y ningun THEORETICAL_CONTENT_PERSISTED en el outbox.</p>
 */
@SpringBootTest
@Transactional
class ContentGradeScaleRejectionTest {

    private static final String PATH = "/api/theoretical-challenge/contents";
    private static final String TEACHER = "a0f152ea-fd6d-5f3a-ad89-137d9ef3c897";
    private static final String ANOTHER_TEACHER = "prof-ajeno-71";
    private static final String INVALID_SCALE = "grade_scale: content.grade_scale.invalid";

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
    private Long ownQuestion;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        challenge = UUID.randomUUID();
        ownQuestion = questionOf(TEACHER).getId();
    }

    /**
     * Enteros que no son 10 ni 100, incluidos los vecinos de los valores validos,
     * el cero, negativos y el int maximo.
     *
     * @param scale la escala enviada
     */
    @ParameterizedTest(name = "gradeScale {0}")
    @ValueSource(ints = {0, 1, 9, 11, 50, 99, 101, 1000, -10, -100, Integer.MAX_VALUE})
    @DisplayName("Escenario 2: una escala entera que no es 10 ni 100 da 422 con la clave i18n y no crea nada")
    void anUnsupportedIntegerScaleAnswers422AndCreatesNothing(final int scale) throws Exception {
        compose("grade_scale", String.valueOf(scale), ownQuestion)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value(INVALID_SCALE));

        assertNothingWasCreated();
    }

    /** La clave snake_case que manda el interceptor del front pasa por el mismo control. */
    @Test
    @DisplayName("Escenario 2: la clave grade_scale del front tambien se valida")
    void theSnakeCaseKeyIsValidatedTheSameWay() throws Exception {
        compose("grade_scale", "50", ownQuestion)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(INVALID_SCALE));

        assertNothingWasCreated();
    }

    /**
     * Valores que no son un entero JSON. Jackson truncaria {@code 10.5} a 10
     * y leeria {@code "10"} como 10: se guardaria sin aviso una escala que nadie
     * eligio. {@code 10.0} y {@code 1e1} tambien se rechazan: el front manda enteros.
     *
     * @param raw el valor JSON enviado
     */
    @ParameterizedTest(name = "gradeScale {0}")
    @ValueSource(strings = {"10.5", "99.9", "10.0", "100.0", "1e1", "\"10\"", "\"100\"", "\"abc\"", "\"\"",
        "true", "[10]", "{}", "99999999999"})
    @DisplayName("Escenario 2: un valor que no es un entero JSON da 400 y no crea nada")
    void aValueThatIsNotAJsonIntegerAnswers400AndCreatesNothing(final String raw) throws Exception {
        compose("grade_scale", raw, ownQuestion)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        assertNothingWasCreated();
    }

    /**
     * Una escala invalida se controla antes que las preguntas: aunque haya una pregunta ajena,
     * la respuesta es el 422 de la escala, y el 403 no revela nada.
     */
    @Test
    @DisplayName("Una escala invalida se rechaza antes de mirar las preguntas")
    void anInvalidScaleIsRejectedBeforeLookingAtTheQuestions() throws Exception {
        Long foreignQuestion = questionOf(ANOTHER_TEACHER).getId();

        compose("grade_scale", "50", foreignQuestion)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value(INVALID_SCALE));

        assertNothingWasCreated();
    }

    private void assertNothingWasCreated() {
        entityManager.flush();
        assertEquals(0, rows("SELECT count(*) FROM teoricos.contents WHERE challenge_id = ?", challenge),
                "se creo un contenido");
        assertEquals(0, rows("SELECT count(*) FROM teoricos.challenge_owner WHERE challenge_id = ?", challenge),
                "se reclamo el desafio");
        assertEquals(0, rows("SELECT count(*) FROM teoricos.outbox_event WHERE kafka_key = ?", challenge.toString()),
                "se escribio un evento");
    }

    private int rows(final String sql, final Object key) {
        return jdbc.queryForObject(sql, Integer.class, key);
    }

    private ResultActions compose(final String key, final String raw, final Long question) throws Exception {
        return mockMvc.perform(post(PATH)
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"challenge_id": "%s", "%s": %s, "items": [
                          {"item_version_id": %s, "order": 1, "points": 100.00}]}
                        """.formatted(challenge, key, raw, question)));
    }

    private ItemVersionEntity questionOf(final String authorId) {
        Instant now = Instant.now();
        ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, authorId, now);
        item.addVersion("Que es un puerto", ItemType.MULTIPLE_CHOICE, "{\"options\":[\"a\",\"b\"]}",
                "{\"correct_index\":0}", now);
        ItemEntity saved = itemRepository.save(item);
        entityManager.flush();
        return saved.getLatestVersion();
    }
}
