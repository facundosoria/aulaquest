package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU109 (#8218, #8219, #8221) - El lector de Moodle XML: la correspondencia de tipos, lo que se rechaza por pregunta,
 * el texto de los enunciados y la lectura segura del XML. El ejemplo publicado en docs se lee en cada build.
 */
class MoodleXmlItemFileReaderTest {

    /** El ejemplo publicado: 15 preguntas de los 5 tipos y una categoria, como las exporta Moodle. */
    private static final Path EXAMPLE = Path.of("docs", "app_doc", "hu109-ejemplo-moodle.xml");

    private final MoodleXmlItemFileReader reader = new MoodleXmlItemFileReader();

    @Test
    @DisplayName("HU109: el lector de Moodle XML atiende la extension xml")
    void readsTheXmlExtension() {
        assertThat(reader.extensions()).containsExactly("xml");
    }

    @Test
    @DisplayName("HU109-CA1 / CA2 / escenario 1: el ejemplo publicado da 15 preguntas, cada una con el tipo que le corresponde")
    void thePublishedExampleMapsEveryType() throws IOException {
        final List<FileEntry> entries = reader.read(Files.readAllBytes(EXAMPLE));

        assertThat(entries).hasSize(15).allSatisfy(entry -> assertThat(entry.problems()).isEmpty());
        assertThat(entries).extracting(entry -> entry.request().getType()).containsExactly(
                ItemType.MULTIPLE_CHOICE, ItemType.MULTIPLE_CHOICE, ItemType.MULTIPLE_CHOICE,
                ItemType.TRUE_FALSE, ItemType.TRUE_FALSE, ItemType.TRUE_FALSE,
                ItemType.SHORT_ANSWER, ItemType.SHORT_ANSWER, ItemType.SHORT_ANSWER,
                ItemType.NUMERIC, ItemType.NUMERIC, ItemType.NUMERIC,
                ItemType.OPEN_ANSWER, ItemType.OPEN_ANSWER, ItemType.OPEN_ANSWER);
        assertThat(entries).extracting(FileEntry::rowNumber).startsWith(1L, 2L).endsWith(15L);
        assertThat(entries.getFirst().name()).isEqualTo("Pila LIFO");
    }

    @Test
    @DisplayName("HU109-CA2: la opcion multiple guarda las opciones en texto y la correcta, desde 0")
    void aMultipleChoiceKeepsItsOptionsAndTheCorrectOne() throws IOException {
        final FileEntry pila = reader.read(Files.readAllBytes(EXAMPLE)).getFirst();

        assertThat(pila.request().getStatement()).isEqualTo("¿Qué estructura de datos sigue la política LIFO?");
        assertThat(pila.request().getPayload().path("options")).extracting(node -> node.asString(""))
                .containsExactly("Cola", "Pila", "Árbol");
        assertThat(pila.request().getCriterion().path("correct_index").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU109-CA5 / escenario 3: el enunciado con codigo queda como texto, con sus simbolos y saltos de linea")
    void aStatementWithCodeKeepsItAsText() throws IOException {
        final String statement = reader.read(Files.readAllBytes(EXAMPLE)).get(1).request().getStatement();

        assertThat(statement).isEqualTo("¿Qué imprime este código?\nfor (int i = 0; i < 3; i++) {\n"
                + "    if (i > 0 && i % 2 == 0) {\n        System.out.println(i);\n    }\n}");
        assertThat(statement).doesNotContain("<pre>", "&lt;");
    }

    @Test
    @DisplayName("HU109-CA2: verdadero/falso, respuesta corta (sin las respuestas que valen 0 %) y numerica con su tolerancia")
    void theOtherTypesKeepTheirKey() throws IOException {
        final List<FileEntry> entries = reader.read(Files.readAllBytes(EXAMPLE));

        assertThat(entries.get(4).request().getCriterion().path("correct_value").asBoolean()).isFalse();
        assertThat(entries.get(6).request().getCriterion().path("answers")).extracting(node -> node.asString(""))
                .containsExactly("Paris", "París");
        assertThat(entries.get(10).request().getCriterion().path("expected_value").decimalValue())
                .isEqualByComparingTo("3.142");
        assertThat(entries.get(10).request().getCriterion().path("tolerance").decimalValue()).isEqualByComparingTo("0.001");
    }

    @Test
    @DisplayName("HU109-CA2: un ensayo es una abierta con la consigna del banco y la informacion para quien corrige como rubrica")
    void anEssayIsAnOpenAnswerWithItsGraderInfoAsRubric() throws IOException {
        final List<FileEntry> entries = reader.read(Files.readAllBytes(EXAMPLE));

        assertThat(entries.get(12).request().getPayload().path("instructions").asString(""))
                .isEqualTo(MoodleQuestionMapper.ESSAY_INSTRUCTIONS);
        assertThat(entries.get(12).request().getCriterion().path("rubric").asString(""))
                .isEqualTo("Herencia: \"es un\". Composición: \"tiene un\". Un ejemplo correcto de cada una.");
        assertThat(entries.get(13).request().getCriterion()).isNull();
    }

    @Test
    @DisplayName("HU109-CA2: una opcion multiple de varias respuestas se rechaza con su numero, su nombre y el motivo")
    void aMultipleAnswerQuestionIsRejected() {
        final FileEntry entry = readOne(question("multichoice", "Varias", "<single>false</single>"
                + answer("50", "A") + answer("50", "B") + answer("0", "C")));

        assertThat(entry.problems()).containsExactly(new RowProblem(1, "criterion.correct_index",
                MoodleQuestionMapper.MULTIPLE_CORRECT, "Varias"));
    }

    @Test
    @DisplayName("HU109-CA2: una opcion multiple en el modo de varias respuestas con una sola correcta se rechaza con su "
            + "propio motivo: el alumno podria marcar todas sin perder nada (revision del #133)")
    void theMultipleAnswerModeWithOneCorrectHasItsOwnReason() {
        final FileEntry entry = readOne(question("multichoice", "Modo varias", "<single>false</single>"
                + answer("100", "A") + answer("0", "B") + answer("0", "C")));

        assertThat(entry.problems()).containsExactly(new RowProblem(1, "criterion",
                MoodleQuestionMapper.MULTIPLE_ANSWER_MODE, "Modo varias"));
    }

    @Test
    @DisplayName("HU109-CA5: un enunciado que empieza con codigo sangrado conserva la sangria (revision del #133)")
    void aStatementThatStartsWithIndentedCodeKeepsIt() {
        final String indented = "<question type=\"truefalse\"><name><text>Sangria</text></name>"
                + "<questiontext format=\"html\"><text><![CDATA[<pre>    int x;</pre><p>¿Compila?</p>]]></text>"
                + "</questiontext>" + answer("100", "true") + answer("0", "false") + "</question>";

        assertThat(readOne(indented).request().getStatement()).isEqualTo("    int x;\n¿Compila?");
    }

    @Test
    @DisplayName("HU109-CA2: una respuesta que resta puntos es una fraccion parcial y se rechaza, no se aproxima")
    void aNegativeFractionIsPartialCredit() {
        final FileEntry entry = readOne(question("multichoice", "Con penalidad", "<single>true</single>"
                + answer("100", "A") + answer("-33.33333", "B")));

        assertThat(entry.problems()).extracting(RowProblem::rule).containsExactly(MoodleQuestionMapper.PARTIAL_CREDIT);
    }

    @Test
    @DisplayName("HU109-CA2: una numerica con dos respuestas que dan puntos se rechaza")
    void aNumericWithTwoScoringAnswersIsRejected() {
        final FileEntry entry = readOne(question("numerical", "Pi", answer("100", "3.14", "0.01")
                + answer("50", "3.1", "0.1")));

        assertThat(entry.problems()).extracting(RowProblem::rule).containsExactly(MoodleQuestionMapper.MULTIPLE_NUMERIC);
    }

    @Test
    @DisplayName("HU109-CA2: una respuesta corta que distingue mayusculas, o con comodin, se rechaza: el banco no hace ninguna")
    void aCaseSensitiveOrWildcardShortAnswerIsRejected() {
        final FileEntry caseSensitive = readOne(question("shortanswer", "Sigla", "<usecase>1</usecase>"
                + answer("100", "SQL")));
        final FileEntry wildcard = readOne(question("shortanswer", "Lenguaje", "<usecase>0</usecase>"
                + answer("100", "Jav*")));
        final FileEntry escaped = readOne(question("shortanswer", "Asterisco", "<usecase>0</usecase>"
                + answer("100", "2\\*3")));

        assertThat(caseSensitive.problems()).extracting(RowProblem::rule)
                .containsExactly(MoodleQuestionMapper.CASE_SENSITIVE);
        assertThat(wildcard.problems()).extracting(RowProblem::rule).containsExactly(MoodleQuestionMapper.WILDCARD);
        assertThat(escaped.request().getCriterion().path("answers").get(0).asString("")).isEqualTo("2*3");
    }

    @Test
    @DisplayName("HU109-CA2: una pregunta con una imagen o un archivo adjunto se rechaza")
    void aQuestionWithAnEmbeddedFileIsRejected() {
        final String image = "<question type=\"truefalse\"><name><text>Diagrama</text></name>"
                + "<questiontext format=\"html\"><text><![CDATA[<p><img src=\"@@PLUGINFILE@@/d.png\"></p>]]></text>"
                + "<file name=\"d.png\" path=\"/\" encoding=\"base64\">AAAA</file></questiontext>"
                + answer("100", "true") + answer("0", "false") + "</question>";

        assertThat(readOne(image).problems()).extracting(RowProblem::rule)
                .containsExactly(MoodleQuestionMapper.EMBEDDED_FILE);
    }

    @Test
    @DisplayName("HU109-CA2: un tipo sin equivalente (calculada, cloze) se rechaza sin frenar a las demas")
    void aTypeWithoutEquivalentIsRejectedAndTheOthersAreRead() {
        final List<FileEntry> entries = read(quiz(question("calculated", "Unir", ""), question("multianswer", "Cloze", ""),
                question("truefalse", "Bien", answer("100", "true") + answer("0", "false"))));

        assertThat(entries.get(0).problems()).containsExactly(new RowProblem(1, "type",
                ItemRowMapper.TYPE_NOT_SUPPORTED, "Unir"));
        assertThat(entries.get(1).problems()).extracting(RowProblem::name).containsExactly("Cloze");
        assertThat(entries.get(2).problems()).isEmpty();
    }

    @Test
    @DisplayName("HU109-CA4 / escenario 5: un XML con una entidad externa se rechaza entero sin leerla")
    void anExternalEntityIsRejectedWithoutReadingIt() {
        final String xxe = "<?xml version=\"1.0\"?><!DOCTYPE quiz [<!ENTITY secreto SYSTEM \"file:///etc/passwd\">]>"
                + "<quiz>" + question("truefalse", "&secreto;", answer("100", "true")) + "</quiz>";

        assertRejected(xxe.getBytes(StandardCharsets.UTF_8), "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU109-CA4: un DOCTYPE que expande entidades sin fin (billion laughs) tambien se rechaza")
    void anEntityExpansionIsRejected() {
        final String laughs = "<?xml version=\"1.0\"?><!DOCTYPE quiz [<!ENTITY a \"jajaja\">"
                + "<!ENTITY b \"&a;&a;&a;&a;&a;&a;&a;&a;\"><!ENTITY c \"&b;&b;&b;&b;&b;&b;&b;&b;\">]><quiz>&c;</quiz>";

        assertRejected(laughs.getBytes(StandardCharsets.UTF_8), "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU109-CA4: un archivo que no es un Moodle XML (otra raiz, o un CSV con extension xml) se rechaza entero")
    void somethingThatIsNotAMoodleExportIsRejected() {
        assertRejected("<preguntas><pregunta/></preguntas>".getBytes(StandardCharsets.UTF_8),
                "file: item_import.file.malformed");
        assertRejected("type,statement\nTRUE_FALSE,a\n".getBytes(StandardCharsets.UTF_8),
                "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU109: el XML se lee con la codificacion que declara su encabezado")
    void theDeclaredEncodingIsUsed() {
        final byte[] latin1 = ("<?xml version=\"1.0\" encoding=\"ISO-8859-1\"?>"
                + quiz(question("truefalse", "Año", answer("100", "true") + answer("0", "false"))))
                .getBytes(Charset.forName("ISO-8859-1"));

        final FileEntry entry = reader.read(latin1).getFirst();
        assertThat(entry.name()).isEqualTo("Año");
        assertThat(entry.request().getStatement()).isEqualTo("Enunciado de Año");
    }

    @Test
    @DisplayName("HU109: una pregunta con una fraccion que no es un numero no se puede leer, y las demas si")
    void aBrokenFractionRejectsOnlyItsQuestion() {
        final List<FileEntry> entries = read(quiz(question("truefalse", "Rota", answer("cien", "true")),
                question("truefalse", "Bien", answer("100", "true") + answer("0", "false"))));

        assertThat(entries.get(0).problems()).extracting(RowProblem::rule)
                .containsExactly(MoodleXmlItemFileReader.MALFORMED_QUESTION);
        assertThat(entries.get(1).problems()).isEmpty();
    }

    @Test
    @DisplayName("HU109: las categorias no son preguntas y no corren la numeracion")
    void categoriesAreNotQuestions() {
        final List<FileEntry> entries = read(quiz("<question type=\"category\"><category><text>$course$/top</text>"
                + "</category></question>", question("truefalse", "Uno", answer("100", "true") + answer("0", "false"))));

        assertThat(entries).extracting(FileEntry::rowNumber).containsExactly(1L);
    }

    private List<FileEntry> read(final String xml) {
        return reader.read(xml.getBytes(StandardCharsets.UTF_8));
    }

    private FileEntry readOne(final String question) {
        return read(quiz(question)).getFirst();
    }

    private static String quiz(final String... questions) {
        return "<quiz>" + String.join("", questions) + "</quiz>";
    }

    private static String question(final String type, final String name, final String body) {
        return "<question type=\"" + type + "\"><name><text>" + name + "</text></name>"
                + "<questiontext format=\"html\"><text><![CDATA[<p>Enunciado de " + name + "</p>]]></text></questiontext>"
                + body + "</question>";
    }

    private static String answer(final String fraction, final String text) {
        return "<answer fraction=\"" + fraction + "\" format=\"moodle_auto_format\"><text>" + text + "</text></answer>";
    }

    private static String answer(final String fraction, final String text, final String tolerance) {
        return "<answer fraction=\"" + fraction + "\"><text>" + text + "</text><tolerance>" + tolerance
                + "</tolerance></answer>";
    }

    private void assertRejected(final byte[] file, final String message) {
        assertThatThrownBy(() -> reader.read(file))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(message);
                });
    }
}
