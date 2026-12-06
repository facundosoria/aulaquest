package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestPermissions;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU109 - Un lote grande de preguntas de una exportacion de Moodle XML, por HTTP y sobre H2: 56 preguntas validas de
 * cinco tipos (opcion multiple de 2 a 6 opciones, verdadero o falso, respuesta corta, numerica con tolerancia de dos
 * decimales y ensayo sin consigna), 10 preguntas que el banco no puede representar tal cual, y dos categorias que el
 * lector ignora.
 *
 * <p>Como en la planilla, la importacion decide cada pregunta sola: las 56 validas se crean, cada una de las 10 se
 * informa con su numero dentro de la exportacion, su nombre de Moodle y su regla, y el tiempo del pedido tiene que
 * quedar por debajo de 30 segundos. El XML se arma por codigo en el test.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
class ItemFileImportBulkMoodleIntegrationTest {

    /** HU111: el curso del banco de este test; la pertenencia la resuelve el guard, simulado. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000110");

    private static final String URL = "/api/theoretical-challenge/items/imports";
    private static final String TEACHER = "10900000-0000-4000-8000-000000000110";
    private static final String CATEGORY = "<question type=\"category\"><category><text>$course$/top/Banco</text>"
            + "</category></question>\n";
    private static final String ESSAY_NAME = "Ensayo";
    private static final String PLAIN_NAME = "Pregunta de Moodle";

    private static final int VALID_QUESTIONS = 56;
    private static final int INVALID_QUESTIONS = 10;
    private static final int PROCESSED_QUESTIONS = VALID_QUESTIONS + INVALID_QUESTIONS;
    /** Una pregunta invalida cada tantas validas. */
    private static final int INVALID_EVERY = 5;
    private static final long MAX_MILLIS = 30_000L;
    private static final int SENTENCE_REPEATS = 90;
    private static final String SENTENCE = "Justificá cada decisión de diseño con un ejemplo concreto del código. ";
    private static final int GENERATED_MULTIPLE_CHOICE = 7;

    @MockitoBean
    private CourseBankGuard courseBankGuard;

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ObjectMapper mapper;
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
    @DisplayName("HU109 lote: 66 preguntas con 10 no representables crean 56, informan cada una con su numero, su nombre "
            + "de Moodle y su regla, y las categorias no cuentan")
    void aLargeMoodleExportCreatesTheValidQuestionsAndReportsTheRest() throws Exception {
        final Batch batch = batch();

        final JsonNode result = upload(batch.xml());

        assertThat(result.path("processed_count").asInt()).isEqualTo(PROCESSED_QUESTIONS);
        assertThat(result.path("added_count").asInt()).isEqualTo(VALID_QUESTIONS);
        assertThat(result.path("duplicate_count").asInt()).isZero();
        assertThat(result.path("rejected_count").asInt()).isEqualTo(INVALID_QUESTIONS);
        assertThat(result.path("added").size() + result.path("errors").size()).isEqualTo(PROCESSED_QUESTIONS);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items", Integer.class)).isEqualTo(VALID_QUESTIONS);

        final Map<Long, JsonNode> errors = new HashMap<>();
        for (final JsonNode error : result.path("errors")) {
            errors.put(error.path("row_number").asLong(), error);
        }
        assertThat(errors).hasSize(INVALID_QUESTIONS);
        for (final Question invalid : batch.invalid()) {
            final JsonNode error = errors.get(rowOf(batch.questions(), invalid));
            assertThat(error).as("error de la pregunta %s", invalid.name()).isNotNull();
            assertThat(error.path("question_name").asString("")).isEqualTo(invalid.name());
            assertThat(error.path("field").asString("")).isEqualTo(invalid.field());
            assertThat(error.path("params").path("rule").asString("")).isEqualTo(invalid.rule());
        }
    }

    @Test
    @DisplayName("HU109 lote: cada tipo se guarda con su tipo del banco, y cada pregunta valida deja su fila de auditoria")
    void eachValidQuestionIsStoredWithItsType() throws Exception {
        upload(batch().xml());

        assertThat(countOfType("MULTIPLE_CHOICE")).isEqualTo(14);
        assertThat(countOfType("TRUE_FALSE")).isEqualTo(10);
        assertThat(countOfType("SHORT_ANSWER")).isEqualTo(10);
        assertThat(countOfType("NUMERIC")).isEqualTo(12);
        assertThat(countOfType("OPEN_ANSWER")).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_audit", Integer.class))
                .isEqualTo(VALID_QUESTIONS);
    }

    @Test
    @DisplayName("HU109 lote: la exportacion de 66 preguntas termina en menos de 30 segundos")
    void aLargeMoodleExportIsImportedWithinTheTimeLimit() throws Exception {
        final String xml = batch().xml();

        final long begin = System.nanoTime();
        final JsonNode result = upload(xml);
        final long elapsedMillis = (System.nanoTime() - begin) / 1_000_000L;

        assertThat(result.path("added_count").asInt()).isEqualTo(VALID_QUESTIONS);
        assertThat(elapsedMillis).as("tiempo total del pedido en ms").isLessThan(MAX_MILLIS);
    }

    @Test
    @DisplayName("HU109 lote: volver a subir la misma exportacion no crea nada y cuenta las 56 existentes")
    void reimportingTheExportReportsEveryValidQuestionAsExisting() throws Exception {
        final String xml = batch().xml();
        upload(xml);

        final JsonNode again = upload(xml);

        assertThat(again.path("added_count").asInt()).isZero();
        assertThat(again.path("duplicate_count").asInt()).isEqualTo(VALID_QUESTIONS);
        assertThat(again.path("rejected_count").asInt()).isEqualTo(INVALID_QUESTIONS);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items", Integer.class)).isEqualTo(VALID_QUESTIONS);
    }

    private int countOfType(final String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions WHERE type = ?", Integer.class, type);
    }

    private JsonNode upload(final String xml) throws Exception {
        final MockMultipartHttpServletRequestBuilder request = multipart(URL)
                .file(new MockMultipartFile("file", "preguntas.xml", null, xml.getBytes(StandardCharsets.UTF_8)));
        final String body = mvc.perform(asTeacher(request))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(body);
    }

    /**
     * Arma la exportacion: las validas en orden, con una invalida cada {@value #INVALID_EVERY}, y una categoria al
     * principio y otra al final, que no cuentan.
     *
     * @return la exportacion y las preguntas, en el orden del archivo
     */
    private static Batch batch() {
        final List<Question> valid = validQuestions();
        final List<Question> invalid = invalidQuestions();
        final List<Question> questions = new ArrayList<>();
        final Iterator<Question> pending = invalid.iterator();
        for (int index = 0; index < valid.size(); index++) {
            questions.add(valid.get(index));
            if ((index + 1) % INVALID_EVERY == 0 && pending.hasNext()) {
                questions.add(pending.next());
            }
        }
        pending.forEachRemaining(questions::add);
        final StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<quiz>\n").append(CATEGORY);
        questions.forEach(question -> xml.append(question.xml()));
        xml.append(CATEGORY).append("</quiz>\n");
        return new Batch(xml.toString(), questions, invalid);
    }

    private static List<Question> validQuestions() {
        final List<Question> questions = new ArrayList<>();
        questions.addAll(multipleChoiceQuestions());
        questions.addAll(trueFalseQuestions());
        questions.addAll(shortAnswerQuestions());
        questions.addAll(numericQuestions());
        questions.addAll(essayQuestions());
        return questions;
    }

    /** 14 de opcion multiple: minimas y maximas opciones, codigo, emoji, un enunciado largo y tildes. */
    private static List<Question> multipleChoiceQuestions() {
        final List<Question> questions = new ArrayList<>();
        questions.add(multipleChoice("<p>¿Qué estructura de datos sigue la política LIFO?</p>", 1,
                "Cola", "Pila", "Árbol", "Grafo"));
        questions.add(multipleChoice("<p>Año de la Revolución de Mayo en Argentina</p>", 0, "1810", "1816"));
        questions.add(multipleChoice("<p>Serie 2, 4, 8, 16: ¿qué número sigue?</p>", 2,
                "18", "24", "32", "64", "100", "128"));
        questions.add(multipleChoice("<p>¿Qué imprime este código?</p><pre>for (int i = 0; i &lt; 2; i++) {\n"
                + "\tSystem.out.print(i);\n}</pre>", 0, "01", "12", "Nada"));
        questions.add(multipleChoice("<p>¿Qué emoji representa a Python? 🐍</p>", 0, "🐍", "🦀", "☕", "🐘"));
        questions.add(multipleChoice("<p>" + longText("Ensayo de opción múltiple") + "</p>", 2, "A", "B", "C"));
        questions.add(multipleChoice("<p>¿Qué valor da 2 + 2 en Java?</p>", 1, "3", "4", "22"));
        for (int number = 1; number <= GENERATED_MULTIPLE_CHOICE; number++) {
            questions.add(multipleChoice("<p>Pregunta de opción múltiple número " + number + ": ¿cuánto es "
                    + number + " por dos?</p>", 1, String.valueOf(number), String.valueOf(number * 2), "ninguno"));
        }
        return questions;
    }

    /** 10 de verdadero o falso, con tildes, enies y emojis. */
    private static List<Question> trueFalseQuestions() {
        final List<Question> questions = new ArrayList<>();
        questions.add(trueFalse("<p>HTTP usa TCP como protocolo de transporte</p>", true));
        questions.add(trueFalse("<p>UDP garantiza el orden de llegada de los paquetes</p>", false));
        questions.add(trueFalse("<p>¿El índice de un arreglo en Java empieza en 1?</p>", false));
        questions.add(trueFalse("<p>La clase String de Java es mutable</p>", false));
        questions.add(trueFalse("<p>Ñandú es una palabra escrita con eñe 🦤</p>", true));
        questions.add(trueFalse("<p>Un byte tiene ocho bits</p>", true));
        questions.add(trueFalse("<p>Python usa llaves para delimitar los bloques</p>", false));
        questions.add(trueFalse("<p>El HTML es un lenguaje de programación 🤔</p>", false));
        questions.add(trueFalse("<p>Un índice B-tree mejora las búsquedas por rango</p>", true));
        questions.add(trueFalse("<p>La recursión siempre necesita una pila explícita</p>", false));
        return questions;
    }

    /** 10 de respuesta corta: varias respuestas con 100 % y tildes. */
    private static List<Question> shortAnswerQuestions() {
        final List<Question> questions = new ArrayList<>();
        questions.add(shortAnswer("<p>Capital de Francia</p>", "París", "Paris", "paris"));
        questions.add(shortAnswer("<p>Sigla del lenguaje de consultas</p>", "SQL", "sql"));
        questions.add(shortAnswer("<p>Animal de pico ancho y patas palmeadas 🦆</p>", "Pato", "pato"));
        questions.add(shortAnswer("<p>Nombre del ñu en español</p>", "Ñu", "ñu", "Nu", "nu", "ñandú"));
        questions.add(shortAnswer("<p>Lenguaje creado por Guido van Rossum</p>", "Python", "python"));
        questions.add(shortAnswer("<p>Protocolo para páginas web seguras</p>", "HTTPS", "https"));
        questions.add(shortAnswer("<p>Estructura de datos LIFO</p>", "Pila", "pila", "stack"));
        questions.add(shortAnswer("<p>Resultado de 6 por 7</p>", "42"));
        questions.add(shortAnswer("<p>Comando de Git para crear una rama</p>", "git branch", "git checkout -b"));
        questions.add(shortAnswer("<p>Palabra clave para heredar en Java</p>", "extends"));
        return questions;
    }

    /** 12 numericas con tolerancia de dos decimales, negativas, grandes y en cero. */
    private static List<Question> numericQuestions() {
        final List<Question> questions = new ArrayList<>();
        questions.add(numeric("<p>Valor de pi con dos decimales</p>", "3.14", "0.01"));
        questions.add(numeric("<p>Raíz cuadrada de 2 con dos decimales</p>", "1.41", "0.01"));
        questions.add(numeric("<p>Cuánto es 2 + 2</p>", "4", "0"));
        questions.add(numeric("<p>Temperatura de ebullición del agua en °C</p>", "100", "0.05"));
        questions.add(numeric("<p>Temperatura del cero absoluto en °C</p>", "-273.15", "0.01"));
        questions.add(numeric("<p>Gravedad estándar en m/s²</p>", "9.81", "0.05"));
        questions.add(numeric("<p>Población en millones de habitantes</p>", "123456.78", "0.50"));
        questions.add(numeric("<p>Número de Euler con dos decimales</p>", "2.72", "0.01"));
        questions.add(numeric("<p>Cuántos bits tiene un byte</p>", "8", "0"));
        questions.add(numeric("<p>Velocidad de la luz en km/s (aproximada)</p>", "300000", "1000"));
        questions.add(numeric("<p>Un tercio con dos decimales</p>", "0.33", "0.01"));
        questions.add(numeric("<p>Cero como valor esperado</p>", "0", "0.10"));
        return questions;
    }

    /** 10 ensayos sin consigna: en Moodle no hay consigna aparte, y el banco la completa solo. */
    private static List<Question> essayQuestions() {
        final List<Question> questions = new ArrayList<>();
        questions.add(essay("<p>Explicá la herencia con un ejemplo</p>"));
        questions.add(essay("<p>Compará REST y GraphQL</p>"));
        questions.add(essay("<p>¿Qué es una transacción ACID? Explicá cada letra</p>"));
        questions.add(essay("<p>Describí el patrón observador con un ejemplo 🔔</p>"));
        questions.add(essay("<p>Explicá el uso de índices en una base de datos</p>"));
        questions.add(essay("<p>Explicá la diferencia entre herencia y composición</p>"));
        questions.add(essay("<p>Explicá el ciclo de vida de una petición HTTP 🌐</p>"));
        questions.add(essay("<p>Definí polimorfismo con tus palabras</p>"));
        questions.add(essay("<p>¿Qué diferencia hay entre proceso e hilo?</p>"));
        questions.add(essay("<p>" + longText("Ensayo abierto") + "</p>"));
        return questions;
    }

    /**
     * Las 10 preguntas que el banco no puede representar, cada una con la columna y la regla que tiene que informar.
     *
     * @return las preguntas invalidas
     */
    private static List<Question> invalidQuestions() {
        final List<Question> questions = new ArrayList<>();
        questions.add(invalid("multichoice", "Dos correctas", "<p>Dos correctas</p>",
                "<single>true</single>\n" + answer("50", "A") + answer("50", "B") + answer("0", "C"),
                "criterion.correct_index", "item_import.moodle.multiple_correct"));
        questions.add(invalid("multichoice", "Varias respuestas", "<p>Varias respuestas</p>",
                "<single>false</single>\n" + answer("100", "A") + answer("0", "B"),
                "criterion", "item_import.moodle.multiple_answer_mode"));
        questions.add(invalid("shortanswer", "Distingue mayusculas", "<p>Distingue mayusculas</p>",
                "<usecase>1</usecase>\n" + answer("100", "Pila"),
                "criterion.answers", "item_import.moodle.case_sensitive"));
        questions.add(invalid("shortanswer", "Con comodin", "<p>Con comodin</p>",
                "<usecase>0</usecase>\n" + answer("100", "Capit*"),
                "criterion.answers", "item_import.moodle.wildcard"));
        questions.add(invalid("numerical", "Dos numericas", "<p>Dos numericas</p>",
                answerWithTolerance("100", "3", "0") + answerWithTolerance("100", "4", "0"),
                "criterion.expected_value", "item_import.moodle.multiple_numeric"));
        questions.add(invalid("numerical", "Credito parcial", "<p>Credito parcial</p>",
                answerWithTolerance("50", "5", "0"),
                "criterion", "item_import.moodle.partial_credit"));
        questions.add(invalid("multianswer", "Cloze de Moodle", "<p>Completa: 2 + ___ = 5</p>", "",
                "type", "item_import.type.not_supported"));
        questions.add(invalid("multichoice", "Con figura", "<p>Mira la figura</p><img src=\"@@PLUGINFILE@@/figura.png\" "
                + "alt=\"figura\">", answer("100", "A") + answer("0", "B"),
                "statement", "item_import.moodle.embedded_file"));
        questions.add(invalid("truefalse", "Fraccion rota", "<p>Fraccion rota</p>",
                answer("abc", "true") + answer("0", "false"),
                "row", "item_import.moodle.malformed"));
        questions.add(invalid("truefalse", "Credito parcial de V o F", "<p>Credito parcial de V o F</p>",
                answer("50", "true") + answer("0", "false"),
                "criterion", "item_import.moodle.partial_credit"));
        return questions;
    }

    /**
     * Un enunciado largo: varios KB de texto, con un rotulo para que cada uno sea distinto.
     *
     * @param tag el rotulo al principio
     * @return el enunciado, sin espacios en los bordes
     */
    private static String longText(final String tag) {
        return (tag + ": " + SENTENCE.repeat(SENTENCE_REPEATS)).strip();
    }

    private static Question multipleChoice(final String html, final int correct, final String... options) {
        final StringBuilder body = new StringBuilder("<single>true</single>\n");
        for (int index = 0; index < options.length; index++) {
            body.append(answer(index == correct ? "100" : "0", options[index]));
        }
        return valid("multichoice", PLAIN_NAME, html, body.toString());
    }

    private static Question trueFalse(final String html, final boolean value) {
        return valid("truefalse", PLAIN_NAME, html,
                answer(value ? "100" : "0", "true") + answer(value ? "0" : "100", "false"));
    }

    private static Question shortAnswer(final String html, final String... accepted) {
        final StringBuilder body = new StringBuilder("<usecase>0</usecase>\n");
        for (final String answer : accepted) {
            body.append(answer("100", answer));
        }
        return valid("shortanswer", PLAIN_NAME, html, body.toString());
    }

    private static Question numeric(final String html, final String expected, final String tolerance) {
        return valid("numerical", PLAIN_NAME, html, answerWithTolerance("100", expected, tolerance));
    }

    private static Question essay(final String html) {
        return valid("essay", ESSAY_NAME, html, "");
    }

    private static Question valid(final String type, final String name, final String html, final String body) {
        return new Question(question(type, name, html, body), name, null, null);
    }

    private static Question invalid(final String type, final String name, final String html, final String body,
                                    final String field, final String rule) {
        return new Question(question(type, name, html, body), name, field, rule);
    }

    /**
     * Una pregunta de la exportacion: su nombre, su enunciado en HTML dentro de CDATA y sus respuestas.
     *
     * @param type el tipo de Moodle
     * @param name el nombre de la pregunta
     * @param html el enunciado, en HTML
     * @param body las respuestas y los demas elementos de la pregunta
     * @return el XML de la pregunta
     */
    private static String question(final String type, final String name, final String html, final String body) {
        return "<question type=\"" + type + "\">\n  <name><text>" + name + "</text></name>\n"
                + "  <questiontext format=\"html\"><text><![CDATA[" + html + "]]></text></questiontext>\n"
                + body + "</question>\n";
    }

    private static String answer(final String fraction, final String text) {
        return "  <answer fraction=\"" + fraction + "\" format=\"moodle_auto_format\"><text>" + text
                + "</text></answer>\n";
    }

    private static String answerWithTolerance(final String fraction, final String text, final String tolerance) {
        return "  <answer fraction=\"" + fraction + "\" format=\"moodle_auto_format\"><text>" + text
                + "</text><tolerance>" + tolerance + "</tolerance></answer>\n";
    }

    /**
     * El numero de pregunta que ve el profesor en la exportacion: las categorias no cuentan.
     *
     * @param questions las preguntas, en el orden de la exportacion
     * @param question  la pregunta buscada
     * @return el numero, contando desde 1
     */
    private static long rowOf(final List<Question> questions, final Question question) {
        return questions.indexOf(question) + 1L;
    }

    private MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request) {
        return (MockMultipartHttpServletRequestBuilder) request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    /**
     * Una pregunta de la exportacion y, si el banco no la puede tomar, lo que tiene que informar.
     *
     * @param xml   el XML de la pregunta
     * @param name  el nombre de Moodle
     * @param field la columna que nombra el error, o {@code null} si la pregunta es valida
     * @param rule  la regla del error, o {@code null} si la pregunta es valida
     */
    private record Question(String xml, String name, String field, String rule) {
    }

    /**
     * La exportacion y lo que se espera de cada pregunta.
     *
     * @param xml       el archivo
     * @param questions las preguntas, en el orden del archivo
     * @param invalid   las preguntas que el banco no puede tomar
     */
    private record Batch(String xml, List<Question> questions, List<Question> invalid) {
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
