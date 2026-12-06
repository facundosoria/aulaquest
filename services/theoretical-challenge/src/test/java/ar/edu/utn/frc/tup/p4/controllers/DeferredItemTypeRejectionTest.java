package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU13 - CA2 y CA4: una pregunta de un tipo diferido ({@code CONVERSATION},
 * {@code STRUCTURED_DEBATE}) se rechaza con 422 y una clave i18n propia, no con el
 * 400 generico de un tipo desconocido, deja un WARN y no persiste nada.
 */
@SpringBootTest
class DeferredItemTypeRejectionTest {

    private static final String BASE_URL = "/api/theoretical-challenge/items";
    private static final String TEACHER = "75256567-e0a7-5258-a9fa-76da5482f18a";
    private static final String DEFERRED_MESSAGE = "type: item.type.deferred";

    @Autowired
    private WebApplicationContext webApplicationContext;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private ItemVersionRepository itemVersionRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private Logger logger;
    private ListAppender<ILoggingEvent> captured;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
        // HU20: los repositorios ya no borran; se limpia con SQL, como el resto de los tests.
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");

        logger = (Logger) LoggerFactory.getLogger(ApiExceptionHandler.class);
        captured = new ListAppender<>();
        captured.start();
        logger.addAppender(captured);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(captured);
        captured.stop();
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"CONVERSATION", "STRUCTURED_DEBATE"})
    @DisplayName("CA2/CA4 - Cada tipo diferido se rechaza con 422, su clave i18n y un WARN, sin persistir nada")
    void aDeferredTypeIsRejectedWith422AndAWarning(final String type) throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(bodyOfType(type)))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.message").value(DEFERRED_MESSAGE));

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
        assertThat(warnings()).singleElement().satisfies(message -> {
            assertThat(message).contains("tipo diferido").contains(BASE_URL);
            assertThat(message).doesNotContain("Que opinas");
        });
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "conversacion", "debate_estructurado", "conversation", "structured_debate",
            "Conversation", "Structured_Debate"
    })
    @DisplayName("HU7289 - Alias antiguos y variantes en minusculas de tipos diferidos se rechazan con 400")
    void nonExactDeferredTypeVariantsAreRejectedWith400(final String type) throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(bodyOfType(type)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        assertThat(itemRepository.count()).isZero();
        assertThat(itemVersionRepository.count()).isZero();
        assertThat(warnings()).isEmpty();
    }

    @Test
    @DisplayName("CA2 - Editar una pregunta para volverla de un tipo diferido tambien da 422 y no crea version")
    void editingIntoADeferredTypeIsRejectedWithoutANewVersion() throws Exception {
        final Instant now = Instant.now();
        final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, TEACHER, now);
        item.addVersion("Que es un puerto", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", now);
        final Long itemId = itemRepository.save(item).getId();

        mockMvc.perform(asTeacher(put(BASE_URL + "/" + itemId)).contentType(MediaType.APPLICATION_JSON)
                        .content(bodyOfType("STRUCTURED_DEBATE")))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.message").value(DEFERRED_MESSAGE));

        assertThat(itemVersionRepository.count()).isEqualTo(1);
        assertThat(warnings()).hasSize(1);
    }

    @Test
    @DisplayName("Un tipo que no existe sigue siendo un 400 generico, sin WARN de tipo diferido")
    void anUnknownTypeIsStillAPlainBadRequest() throws Exception {
        mockMvc.perform(asTeacher(post(BASE_URL)).contentType(MediaType.APPLICATION_JSON).content(bodyOfType("ESSAY")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        assertThat(warnings()).isEmpty();
    }

    private static String bodyOfType(final String type) {
        return """
                {"type": "%s", "statement": "Que opinas del patron adaptador",
                 "payload": {"instructions": "Debati con tu companero"}, "criterion": {}}
                """.formatted(type);
    }

    private List<String> warnings() {
        return captured.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder builder) {
        return builder
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
