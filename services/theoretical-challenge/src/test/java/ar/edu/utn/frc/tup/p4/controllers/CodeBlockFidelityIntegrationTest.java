package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Plan, punto 6.2 - Bloques de codigo en el enunciado y en las opciones.
 *
 * <p>Un enunciado con un bloque de Java (sangria con espacios y tabs, comillas dobles y simples, lineas en blanco y
 * saltos de linea) tiene que volver igual, byte a byte, despues de crear o importar la pregunta y leerla de vuelta
 * con el detalle del banco. Cada via se prueba de punta a punta: la API, el CSV y el Moodle XML. La comparacion es
 * exacta, sin recortar espacios.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
class CodeBlockFidelityIntegrationTest {

    /** El curso del banco; la pertenencia del profesor la resuelve el guard, simulado. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000062");

    private static final String ITEMS = "/api/theoretical-challenge/items";
    private static final String IMPORTS = ITEMS + "/imports";
    private static final String TEACHER = "62000000-0000-4000-8000-000000000062";
    private static final String HEADER = "type,statement,option_1,option_2,option_3,option_4,correct_option,"
            + "correct_value,accepted_answers,numeric_answer,tolerance,instructions";
    private static final String PROSE = "¿Qué imprime este código?";
    private static final String OTHER_OPTION = "Ninguna de las anteriores";

    /** El bloque de codigo, con sangria de espacios y de tabs, comillas dobles y simples, y una linea en blanco. */
    private static final String CODE = String.join("\n",
            "```java",
            "public class Demo {",
            "\tpublic static void main(String[] args) {",
            "        String saludo = \"hola\"; // comillas dobles",
            "        char c = 'x'; // comillas simples",
            "",
            "        for (int i = 0; i < 3 && saludo != null; i++) {",
            "\t\t\tSystem.out.println(saludo + i);",
            "        }",
            "\t}",
            "}",
            "```");

    /** Una opcion con codigo: una linea con sangria de tab y otra de espacios. */
    private static final String OPTION_CODE = String.join("\n",
            "for (int i = 0; i < 3 && i >= 0; i++) {",
            "\tSystem.out.print(\"a\");",
            "    System.out.print('b');",
            "}");

    /** El enunciado tal como se guarda: el texto, un salto de linea y el bloque. */
    private static final String STATEMENT = PROSE + "\n" + CODE;

    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private ItemRepository items;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private TestPermissions users;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        users.account(UUID.fromString(TEACHER), TestOrganizations.PRIMARY, "PROFESSOR");
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .defaultRequest(get("/").param("cohortId", COURSE.toString())).apply(springSecurity()).build();
        jdbc.update("DELETE FROM teoricos.item_audit");
        jdbc.update("DELETE FROM teoricos.item_versions");
        jdbc.update("DELETE FROM teoricos.items");
    }

    @Test
    @DisplayName("Plan 6.2: un enunciado y una opcion con bloque de codigo se crean por la API y vuelven byte a byte")
    void anApiItemKeepsItsCodeBlockByteForByte() throws Exception {
        final ArrayNode options = JsonNodeFactory.instance.arrayNode().add(OPTION_CODE).add(OTHER_OPTION);
        final ItemRequestDto request = ItemRequestDto.builder()
                .statement(STATEMENT)
                .type(ItemType.MULTIPLE_CHOICE)
                .payload(JsonNodeFactory.instance.objectNode().set("options", options))
                .criterion(JsonNodeFactory.instance.objectNode().put("correct_index", 0))
                .build();

        final String body = mvc.perform(asTeacher(post(ITEMS))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        final long itemId = mapper.readTree(body).path("item_id").asLong();

        assertReadBackIsIdentical(itemId);
    }

    @Test
    @DisplayName("Plan 6.2: el mismo bloque, importado desde un CSV con comillas escapadas, vuelve byte a byte")
    void aCsvItemKeepsItsCodeBlockByteForByte() throws Exception {
        final String row = "MULTIPLE_CHOICE," + csvQuote(STATEMENT) + "," + csvQuote(OPTION_CODE) + ","
                + csvQuote(OTHER_OPTION) + ",,,1,,,,,";

        final JsonNode result = upload(HEADER + "\n" + row + "\n", "preguntas.csv");

        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        assertReadBackIsIdentical(result.path("added").get(0).path("item_id").asLong());
    }

    @Test
    @DisplayName("Plan 6.2: el mismo bloque, importado desde un Moodle XML con el HTML escapado, vuelve byte a byte")
    void aMoodleXmlItemKeepsItsCodeBlockByteForByte() throws Exception {
        final String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<quiz>\n"
                + "<question type=\"multichoice\">\n"
                + "  <name><text>Codigo con bloque</text></name>\n"
                + "  <questiontext format=\"html\"><text><![CDATA[<p>" + PROSE + "</p><pre>" + escapeHtml(CODE)
                + "</pre>]]></text></questiontext>\n"
                + "  <answer fraction=\"100\" format=\"html\"><text><![CDATA[<pre>" + escapeHtml(OPTION_CODE)
                + "</pre>]]></text></answer>\n"
                + "  <answer fraction=\"0\" format=\"html\"><text>" + OTHER_OPTION + "</text></answer>\n"
                + "  <single>true</single>\n"
                + "</question>\n"
                + "</quiz>\n";

        final JsonNode result = upload(xml.getBytes(StandardCharsets.UTF_8), "preguntas.xml");

        assertThat(result.path("added_count").asInt()).isEqualTo(1);
        assertReadBackIsIdentical(result.path("added").get(0).path("item_id").asLong());
    }

    /**
     * Lee la pregunta con el detalle del banco, como la ve el profesor que la creo, y compara el enunciado y las
     * opciones con el texto original.
     *
     * @param itemId la pregunta creada o importada
     * @throws Exception si la lectura falla
     */
    private void assertReadBackIsIdentical(final long itemId) throws Exception {
        final String body = mvc.perform(asTeacher(get(ITEMS + "/" + itemId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        final JsonNode item = mapper.readTree(body);

        assertThat(item.path("statement").asString("")).isEqualTo(STATEMENT);
        assertThat(item.path("payload").path("options").get(0).asString("")).isEqualTo(OPTION_CODE);
        assertThat(item.path("payload").path("options").get(1).asString("")).isEqualTo(OTHER_OPTION);
        assertThat(items.count()).isEqualTo(1);
    }

    /**
     * Sube un archivo al importador generico y devuelve la respuesta.
     *
     * @param content el contenido del archivo
     * @param name    el nombre, que decide el lector
     * @return la respuesta, ya leida
     * @throws Exception si la subida falla
     */
    private JsonNode upload(final String content, final String name) throws Exception {
        return upload(content.getBytes(StandardCharsets.UTF_8), name);
    }

    /**
     * Sube un archivo al importador generico y devuelve la respuesta.
     *
     * @param content el contenido del archivo, en bytes
     * @param name    el nombre, que decide el lector
     * @return la respuesta, ya leida
     * @throws Exception si la subida falla
     */
    private JsonNode upload(final byte[] content, final String name) throws Exception {
        final MockMultipartHttpServletRequestBuilder request = multipart(IMPORTS)
                .file(new MockMultipartFile("file", name, null, content));
        final String body = mvc.perform(asTeacher(request))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(body);
    }

    /**
     * Escapa lo que HTML no admite tal cual dentro de un bloque: el signo menor y el ampersand.
     *
     * @param text el texto plano
     * @return el texto con esas entidades, como lo exporta Moodle
     */
    private static String escapeHtml(final String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;");
    }

    /**
     * Pone un campo entre comillas CSV, duplicando las comillas dobles que tenga.
     *
     * @param field el valor del campo
     * @return el campo listo para la fila
     */
    private static String csvQuote(final String field) {
        return "\"" + field.replace("\"", "\"\"") + "\"";
    }

    private static MockHttpServletRequestBuilder asTeacher(final MockHttpServletRequestBuilder request) {
        return request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request) {
        return (MockMultipartHttpServletRequestBuilder) request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
