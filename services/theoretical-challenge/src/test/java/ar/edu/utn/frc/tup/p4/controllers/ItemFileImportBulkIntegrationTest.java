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
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU108 - Un lote grande de preguntas por la planilla CSV, por HTTP y sobre H2: 58 filas validas de los cinco tipos
 * que la planilla sabe expresar (con codigo, tildes, enies, emojis, enunciados de varios KB, opciones minimas y
 * maximas, decimales de dos cifras y consignas opcionales), 11 filas invalidas a proposito y una repetida.
 *
 * <p>La importacion no es todo o nada: cada fila se decide sola. Por eso el archivo crea las 58 validas, informa las
 * 11 invalidas con su fila, su columna y su regla, y cuenta la repetida como existente. El set se arma por codigo en el
 * test, sin archivos en el repo, y el tiempo total del pedido tiene que quedar por debajo de 30 segundos.</p>
 */
@SpringBootTest
@TestPropertySource(properties = "authz.mode=on")
class ItemFileImportBulkIntegrationTest {

    /** HU111: el curso del banco de este test; la pertenencia la resuelve el guard, simulado. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000108");

    private static final String URL = "/api/theoretical-challenge/items/imports";
    private static final String TEACHER = "10800000-0000-4000-8000-000000000108";

    private static final String TYPE = "type";
    private static final String STATEMENT = "statement";
    private static final String OPTION_PREFIX = "option_";
    private static final String CORRECT_OPTION = "correct_option";
    private static final String CORRECT_VALUE = "correct_value";
    private static final String ACCEPTED_ANSWERS = "accepted_answers";
    private static final String NUMERIC_ANSWER = "numeric_answer";
    private static final String TOLERANCE = "tolerance";
    private static final String INSTRUCTIONS = "instructions";

    /** Las columnas en el orden del encabezado: opciones de 1 a 6, como admite el lector. */
    private static final List<String> COLUMNS = List.of(TYPE, STATEMENT, OPTION_PREFIX + 1, OPTION_PREFIX + 2,
            OPTION_PREFIX + 3, OPTION_PREFIX + 4, OPTION_PREFIX + 5, OPTION_PREFIX + 6, CORRECT_OPTION, CORRECT_VALUE,
            ACCEPTED_ANSWERS, NUMERIC_ANSWER, TOLERANCE, INSTRUCTIONS);
    private static final String HEADER = String.join(",", COLUMNS);

    /** La fila 1 es el encabezado: la primera pregunta es la fila 2. */
    private static final int FIRST_DATA_ROW = 2;
    /** Una fila invalida cada tantas validas, para que no queden todas al final. */
    private static final int INVALID_EVERY = 5;
    private static final int VALID_ROWS = 58;
    private static final int INVALID_ROWS = 11;
    /** Las validas, las invalidas y la repetida. */
    private static final int PROCESSED_ROWS = VALID_ROWS + INVALID_ROWS + 1;
    private static final long MAX_MILLIS = 30_000L;

    private static final String CODE_STATEMENT = String.join("\n",
            "¿Qué imprime este código?",
            "```java",
            "public class Demo {",
            "\tpublic static void main(String[] args) {",
            "        String saludo = \"hola\"; // comillas dobles",
            "        char c = 'x'; // comillas simples",
            "",
            "        System.out.println(saludo + c);",
            "\t}",
            "}",
            "```");
    private static final String SENTENCE = "Justificá cada decisión de diseño con un ejemplo concreto del código. ";
    private static final int LONG_REPEATS = 90;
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
    @DisplayName("HU108 lote: 70 filas con 11 invalidas crean 58, informan cada invalida con fila, columna y regla, "
            + "y cuentan la repetida como existente")
    void aLargeMixedFileCreatesTheValidRowsAndReportsTheRest() throws Exception {
        final Batch batch = batch();

        final JsonNode result = importRows(batch.rows());

        assertThat(result.path("processed_count").asInt()).isEqualTo(PROCESSED_ROWS);
        assertThat(result.path("added_count").asInt()).isEqualTo(VALID_ROWS);
        assertThat(result.path("duplicate_count").asInt()).isEqualTo(1);
        assertThat(result.path("rejected_count").asInt()).isEqualTo(INVALID_ROWS);
        assertThat(result.path("added").size() + result.path("duplicates").size() + result.path("errors").size())
                .isEqualTo(PROCESSED_ROWS);
        assertThat(result.path("duplicates").get(0).path("row_number").asLong())
                .isEqualTo(lastRowOf(batch.rows(), batch.valid().getFirst().line()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items", Integer.class)).isEqualTo(VALID_ROWS);

        final Map<Long, JsonNode> errors = new HashMap<>();
        for (final JsonNode error : result.path("errors")) {
            errors.put(error.path("row_number").asLong(), error);
        }
        assertThat(errors).hasSize(INVALID_ROWS);
        for (final Rejection rejection : batch.invalid()) {
            final JsonNode error = errors.get(rowOf(batch.rows(), rejection.line()));
            assertThat(error).as("error de la fila de %s", rejection.line()).isNotNull();
            assertThat(error.path("field").asString("")).isEqualTo(rejection.field());
            assertThat(error.path("params").path("rule").asString("")).isEqualTo(rejection.rule());
            assertThat(error.path("code").asString("")).startsWith("VALIDATION_");
        }
    }

    @Test
    @DisplayName("HU108 lote: cada pregunta valida guarda su enunciado tal cual (codigo, tildes, emojis, varios KB), "
            + "por tipo, y deja su fila de auditoria")
    void everyValidRowKeepsItsStatementTypeAndAudit() throws Exception {
        final Batch batch = batch();

        importRows(batch.rows());

        final List<String> persisted = jdbc.queryForList("SELECT statement FROM teoricos.item_versions", String.class);
        assertThat(persisted).hasSize(VALID_ROWS)
                .containsExactlyInAnyOrderElementsOf(batch.valid().stream().map(row -> row.statement().strip()).toList());
        assertThat(persisted).anySatisfy(statement -> assertThat(statement).hasSizeGreaterThan(5_000));
        assertThat(persisted).contains(CODE_STATEMENT);

        assertThat(countOfType("MULTIPLE_CHOICE")).isEqualTo(14);
        assertThat(countOfType("TRUE_FALSE")).isEqualTo(10);
        assertThat(countOfType("SHORT_ANSWER")).isEqualTo(10);
        assertThat(countOfType("NUMERIC")).isEqualTo(14);
        assertThat(countOfType("OPEN_ANSWER")).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_audit", Integer.class)).isEqualTo(VALID_ROWS);
    }

    @Test
    @DisplayName("HU108 lote: el pedido de 70 filas, con sus 58 creaciones, termina en menos de 30 segundos")
    void aLargeFileIsImportedWithinTheTimeLimit() throws Exception {
        final List<String> rows = batch().rows();

        final long begin = System.nanoTime();
        final JsonNode result = importRows(rows);
        final long elapsedMillis = (System.nanoTime() - begin) / 1_000_000L;

        assertThat(result.path("added_count").asInt()).isEqualTo(VALID_ROWS);
        assertThat(elapsedMillis).as("tiempo total del pedido en ms").isLessThan(MAX_MILLIS);
    }

    @Test
    @DisplayName("HU108 lote: volver a subir el mismo archivo no crea nada, cuenta las 59 existentes y repite los 11 errores")
    void reimportingTheFileReportsEveryRowAsExisting() throws Exception {
        final List<String> rows = batch().rows();
        importRows(rows);

        final JsonNode again = importRows(rows);

        assertThat(again.path("added_count").asInt()).isZero();
        assertThat(again.path("duplicate_count").asInt()).isEqualTo(VALID_ROWS + 1);
        assertThat(again.path("rejected_count").asInt()).isEqualTo(INVALID_ROWS);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items", Integer.class)).isEqualTo(VALID_ROWS);
    }

    private int countOfType(final String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions WHERE type = ?", Integer.class, type);
    }

    private JsonNode importRows(final List<String> rows) throws Exception {
        final String file = HEADER + "\n" + String.join("\n", rows) + "\n";
        final MockMultipartHttpServletRequestBuilder request = multipart(URL)
                .file(new MockMultipartFile("file", "lote.csv", "text/csv", file.getBytes(StandardCharsets.UTF_8)));
        final String body = mvc.perform(asTeacher(request))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return mapper.readTree(body);
    }

    /**
     * Arma el archivo: las validas en orden, con una invalida cada {@value #INVALID_EVERY}, y al final una fila
     * repetida de la primera valida.
     *
     * @return el archivo y lo que se espera de cada fila
     */
    private static Batch batch() {
        final List<Row> valid = validRows();
        final List<Rejection> invalid = invalidRows();
        final List<String> rows = new ArrayList<>();
        final Iterator<Rejection> pending = invalid.iterator();
        for (int index = 0; index < valid.size(); index++) {
            rows.add(valid.get(index).line());
            if ((index + 1) % INVALID_EVERY == 0 && pending.hasNext()) {
                rows.add(pending.next().line());
            }
        }
        pending.forEachRemaining(rejection -> rows.add(rejection.line()));
        rows.add(valid.getFirst().line());
        return new Batch(rows, valid, invalid);
    }

    private static List<Row> validRows() {
        final List<Row> rows = new ArrayList<>();
        rows.addAll(multipleChoiceRows());
        rows.addAll(trueFalseRows());
        rows.addAll(shortAnswerRows());
        rows.addAll(numericRows());
        rows.addAll(openAnswerRows());
        return rows;
    }

    /** 14 de opcion multiple: opciones minimas y maximas, codigo, emojis, un enunciado largo y tildes. */
    private static List<Row> multipleChoiceRows() {
        final List<Row> rows = new ArrayList<>();
        rows.add(multipleChoice("¿Qué estructura de datos sigue la política LIFO?", "2", "Cola", "Pila", "Árbol", "Grafo"));
        rows.add(multipleChoice("Año de la Revolución de Mayo en Argentina", "1", "1810", "1816"));
        rows.add(multipleChoice("¿Qué número sigue en la serie 2, 4, 8, 16?", "3", "18", "32", "24", "64", "100", "128"));
        rows.add(multipleChoice(CODE_STATEMENT, "1", "Imprime hola y luego la letra x", "Imprime hola en una linea",
                "No imprime nada"));
        rows.add(multipleChoice("¿Qué emoji representa a Python? 🐍", "1", "🐍", "🦀", "☕", "🐘"));
        rows.add(multipleChoice(longText("Ensayo de opción múltiple"), "3", "A", "B", "C"));
        rows.add(multipleChoice("¿Qué imprime el siguiente bloque?\nfor (int i = 0; i < 2; i++) {\n\tSystem.out.print(i);\n}",
                "2", "01", "\tSystem.out.print(i)", "    12"));
        for (int number = 1; number <= GENERATED_MULTIPLE_CHOICE; number++) {
            rows.add(multipleChoice("Pregunta de opción múltiple número " + number + ": ¿cuánto es " + number + " por dos?",
                    "2", String.valueOf(number), String.valueOf(number * 2), "ninguno"));
        }
        return rows;
    }

    /** 10 de verdadero o falso, con tildes, un emoji y un valor en mayusculas (el lector lo baja). */
    private static List<Row> trueFalseRows() {
        final List<Row> rows = new ArrayList<>();
        rows.add(trueFalse("HTTP usa TCP como protocolo de transporte", "true"));
        rows.add(trueFalse("UDP garantiza el orden de llegada de los paquetes", "false"));
        rows.add(trueFalse("¿El índice de un arreglo en Java empieza en 1?", "false"));
        rows.add(trueFalse("La clase String de Java es mutable", "false"));
        rows.add(trueFalse("Ñandú es una palabra escrita con eñe 🦤", "true"));
        rows.add(trueFalse("Un byte tiene ocho bits", "TRUE"));
        rows.add(trueFalse("Python usa llaves para delimitar los bloques", "false"));
        rows.add(trueFalse("El HTML es un lenguaje de programación 🤔", "false"));
        rows.add(trueFalse("Un índice B-tree mejora las búsquedas por rango", "true"));
        rows.add(trueFalse("La recursión siempre necesita una pila explícita", "false"));
        return rows;
    }

    /** 10 de respuesta corta: varias respuestas aceptadas separadas por barra, tildes, enies y un emoji. */
    private static List<Row> shortAnswerRows() {
        final List<Row> rows = new ArrayList<>();
        rows.add(shortAnswer("Capital de Francia", "París|Paris|paris"));
        rows.add(shortAnswer("Sigla del lenguaje de consultas", "SQL|sql"));
        rows.add(shortAnswer("Animal de pico ancho y patas palmeadas 🦆", "Pato|pato"));
        rows.add(shortAnswer("Nombre del ñu en español", "Ñu|ñu|Nu|nu|ñandú"));
        rows.add(shortAnswer("Lenguaje creado por Guido van Rossum", "Python|python"));
        rows.add(shortAnswer("Protocolo para páginas web seguras", "HTTPS|https"));
        rows.add(shortAnswer("Estructura de datos LIFO", "Pila|pila|stack"));
        rows.add(shortAnswer("Resultado de 6 por 7", "42"));
        rows.add(shortAnswer("Comando de Git para crear una rama", "git branch|git checkout -b"));
        rows.add(shortAnswer("Palabra clave para heredar en Java", "extends"));
        return rows;
    }

    /** 14 numericas: decimales de dos cifras, negativos, grandes y tolerancia cero o de dos decimales. */
    private static List<Row> numericRows() {
        final List<Row> rows = new ArrayList<>();
        rows.add(numeric("Valor de pi con dos decimales", "3.14", "0.01"));
        rows.add(numeric("Raiz cuadrada de 2 con dos decimales", "1.41", "0.01"));
        rows.add(numeric("Cuanto es 2 + 2", "4", "0"));
        rows.add(numeric("Temperatura de ebullición del agua a nivel del mar en °C", "100", "0.05"));
        rows.add(numeric("Temperatura del cero absoluto en °C", "-273.15", "0.01"));
        rows.add(numeric("Gravedad estándar en m/s²", "9.81", "0.05"));
        rows.add(numeric("Población de un país en millones de habitantes", "123456.78", "0.50"));
        rows.add(numeric("Número de Euler con dos decimales", "2.72", "0.01"));
        rows.add(numeric("Cuántos bits tiene un byte", "8", "0"));
        rows.add(numeric("Valor con tolerancia cero exacta", "0.5", "0"));
        rows.add(numeric("Velocidad de la luz en km/s (aproximada)", "300000", "1000"));
        rows.add(numeric("Un tercio con dos decimales", "0.33", "0.01"));
        rows.add(numeric("Area de un circulo unitario con dos decimales", "3.14", "0.00"));
        rows.add(numeric("Cero como valor esperado", "0", "0.10"));
        return rows;
    }

    /** 10 de respuesta abierta: 5 con consigna y 5 sin ella (la consigna es opcional), una de ellas de varios KB. */
    private static List<Row> openAnswerRows() {
        final List<Row> rows = new ArrayList<>();
        rows.add(openAnswer("Explica la herencia con un ejemplo", "Con un ejemplo de clases"));
        rows.add(openAnswer("Compara REST y GraphQL", "Dos ventajas de cada uno"));
        rows.add(openAnswer("¿Qué es una transacción ACID? Explicá cada letra", "Usá un caso bancario"));
        rows.add(openAnswer("Describí el patrón observador con un ejemplo 🔔", "Un caso de notificaciones"));
        rows.add(openAnswer("Explicá el uso de índices en una base de datos", "Dos ventajas y una desventaja"));
        rows.add(openAnswer("Explica la herencia y la composición", ""));
        rows.add(openAnswer("Explica el ciclo de vida de una petición HTTP 🌐", ""));
        rows.add(openAnswer("Define polimorfismo con tus palabras", ""));
        rows.add(openAnswer("¿Qué diferencia hay entre proceso e hilo?", ""));
        rows.add(openAnswer(longText("Ensayo abierto sin consigna"), ""));
        return rows;
    }

    /**
     * Las 11 filas invalidas, una por regla o por tipo: el mensaje esperado de cada una.
     *
     * @return cada fila con la columna y la regla que tiene que informar
     */
    private static List<Rejection> invalidRows() {
        return List.of(
                new Rejection(multipleChoice("Correcta fuera de rango", "9", "A", "B", "C", "D").line(),
                        CORRECT_OPTION, "item.criterion.multiple_choice.correct_index_out_of_range"),
                new Rejection(multipleChoice("Una sola opción", "1", "Única").line(),
                        "options", "item.payload.multiple_choice.options_min_size"),
                new Rejection(multipleChoice("Correcta que no es un número", "dos", "A", "B").line(),
                        CORRECT_OPTION, "item_import.correct_option.invalid"),
                new Rejection(trueFalse("Valor que no es booleano", "quizas").line(),
                        CORRECT_VALUE, "item_import.correct_value.invalid"),
                new Rejection(numeric("Tolerancia negativa", "5", "-0.01").line(),
                        TOLERANCE, "item.criterion.numeric.tolerance_negative"),
                new Rejection(numeric("Valor escrito con palabras", "tres", "0.01").line(),
                        NUMERIC_ANSWER, "item_import.number.invalid"),
                new Rejection(line(Map.of(TYPE, "CLOZE", STATEMENT, "Completa: 2 + ___ = 5")),
                        TYPE, "item_import.type.not_supported"),
                new Rejection(line(Map.of(TYPE, "CONVERSATION", STATEMENT, "¿Qué opinás del patrón adaptador?")),
                        TYPE, "item.type.deferred"),
                new Rejection(line(Map.of(TYPE, "ESSAY", STATEMENT, "Un tipo que no existe")),
                        TYPE, "item_import.type.unknown"),
                new Rejection(trueFalse("", "true").line(), STATEMENT, "item.statement.required"),
                new Rejection(shortAnswer("Respuesta sin respuestas aceptadas", " | ").line(),
                        ACCEPTED_ANSWERS, "item.criterion.short_answer.answers_min_size"));
    }

    /**
     * Un enunciado largo: varios KB de texto, con un rotulo para que cada uno sea distinto.
     *
     * @param tag el rotulo al principio
     * @return el enunciado, sin espacios en los bordes
     */
    private static String longText(final String tag) {
        return (tag + ": " + SENTENCE.repeat(LONG_REPEATS)).strip();
    }

    private static Row multipleChoice(final String statement, final String correct, final String... options) {
        final Map<String, String> values = new HashMap<>();
        values.put(TYPE, "MULTIPLE_CHOICE");
        values.put(STATEMENT, statement);
        values.put(CORRECT_OPTION, correct);
        for (int index = 0; index < options.length; index++) {
            values.put(OPTION_PREFIX + (index + 1), options[index]);
        }
        return new Row(statement, line(values));
    }

    private static Row trueFalse(final String statement, final String value) {
        return new Row(statement, line(Map.of(TYPE, "TRUE_FALSE", STATEMENT, statement, CORRECT_VALUE, value)));
    }

    private static Row shortAnswer(final String statement, final String accepted) {
        return new Row(statement, line(Map.of(TYPE, "SHORT_ANSWER", STATEMENT, statement, ACCEPTED_ANSWERS, accepted)));
    }

    private static Row numeric(final String statement, final String expected, final String tolerance) {
        return new Row(statement, line(Map.of(TYPE, "NUMERIC", STATEMENT, statement, NUMERIC_ANSWER, expected,
                TOLERANCE, tolerance)));
    }

    private static Row openAnswer(final String statement, final String instructions) {
        return new Row(statement, line(Map.of(TYPE, "OPEN_ANSWER", STATEMENT, statement, INSTRUCTIONS, instructions)));
    }

    /**
     * Una fila del archivo con sus columnas por nombre; las que no van quedan vacias.
     *
     * @param values el valor de cada columna
     * @return la fila, con cada celda entre comillas
     */
    private static String line(final Map<String, String> values) {
        return COLUMNS.stream()
                .map(column -> quote(values.getOrDefault(column, "")))
                .collect(Collectors.joining(","));
    }

    /**
     * Pone una celda entre comillas, duplicando las que tenga adentro.
     *
     * @param cell el valor de la celda
     * @return la celda lista para el CSV
     */
    private static String quote(final String cell) {
        return "\"" + cell.replace("\"", "\"\"") + "\"";
    }

    /**
     * El numero de fila de una fila del archivo, contando el encabezado como 1.
     *
     * @param rows la fila, tal como se subio
     * @param line el texto de la fila
     * @return el numero de fila
     */
    private static long rowOf(final List<String> rows, final String line) {
        return rows.indexOf(line) + FIRST_DATA_ROW;
    }

    private static long lastRowOf(final List<String> rows, final String line) {
        return rows.lastIndexOf(line) + FIRST_DATA_ROW;
    }

    private static MockMultipartHttpServletRequestBuilder asTeacher(final MockMultipartHttpServletRequestBuilder request) {
        return (MockMultipartHttpServletRequestBuilder) request
                .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER)
                .header(IdentityHeaders.USER_ID, TEACHER)
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    /**
     * Una fila valida: su enunciado (sin espacios en los bordes) y la linea del archivo.
     *
     * @param statement el enunciado tal como se escribio
     * @param line      la linea del CSV
     */
    private record Row(String statement, String line) {
    }

    /**
     * Una fila invalida y lo que tiene que informar.
     *
     * @param line  la linea del CSV
     * @param field la columna que nombra el error
     * @param rule  la regla que informa el error
     */
    private record Rejection(String line, String field, String rule) {
    }

    /**
     * El archivo y lo que se espera de cada fila.
     *
     * @param rows    las lineas de datos, en el orden del archivo
     * @param valid   las filas validas, una vez cada una
     * @param invalid las filas invalidas
     */
    private record Batch(List<String> rows, List<Row> valid, List<Rejection> invalid) {
    }

    @TestConfiguration
    static class Users {

        @Bean
        TestPermissions testPermissions() {
            return new TestPermissions();
        }
    }
}
