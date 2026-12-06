package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * HU109 (#8220, #8221) - El lector de GIFT: cada tipo, pesos, devoluciones, escapes, titulos, palabra faltante,
 * rangos y lo que se rechaza por pregunta o por archivo. El ejemplo publicado en docs se lee en cada build.
 */
class GiftItemFileReaderTest {

    /** El ejemplo publicado: 10 preguntas de los 5 tipos, con comentarios y una categoria. */
    private static final Path EXAMPLE = Path.of("docs", "app_doc", "hu109-ejemplo.gift");

    private final GiftItemFileReader reader = new GiftItemFileReader();

    @Test
    @DisplayName("HU109: el lector de GIFT atiende .gift y .txt, como exporta Moodle")
    void readsTheGiftAndTxtExtensions() {
        assertThat(reader.extensions()).containsExactlyInAnyOrder("gift", "txt");
    }

    @Test
    @DisplayName("HU109-CA1 / CA2: el ejemplo publicado da 10 preguntas sin problemas, sin comentarios ni categorias")
    void thePublishedExampleIsReadCleanly() throws IOException {
        final List<FileEntry> entries = reader.read(Files.readAllBytes(EXAMPLE));

        assertThat(entries).hasSize(10).allSatisfy(entry -> assertThat(entry.problems()).isEmpty());
        assertThat(entries).extracting(entry -> entry.request().getType()).containsExactly(
                ItemType.MULTIPLE_CHOICE, ItemType.TRUE_FALSE, ItemType.SHORT_ANSWER, ItemType.NUMERIC,
                ItemType.NUMERIC, ItemType.NUMERIC, ItemType.OPEN_ANSWER, ItemType.MULTIPLE_CHOICE,
                ItemType.TRUE_FALSE, ItemType.MULTIPLE_CHOICE);
        assertThat(entries.getFirst().name()).isEqualTo("Pila LIFO");
    }

    @Test
    @DisplayName("HU109-CA2: la opcion multiple ignora la devolucion de cada respuesta y guarda la correcta")
    void aMultipleChoiceDropsTheFeedback() throws IOException {
        final FileEntry pila = reader.read(Files.readAllBytes(EXAMPLE)).getFirst();

        assertThat(pila.request().getPayload().path("options")).extracting(node -> node.asString(""))
                .containsExactly("Cola", "Pila", "Árbol");
        assertThat(pila.request().getCriterion().path("correct_index").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU109-CA2: una numerica con punto decimal, con tolerancia, y un rango como valor del medio y tolerancia")
    void numericAnswersAndRanges() throws IOException {
        final List<FileEntry> entries = reader.read(Files.readAllBytes(EXAMPLE));

        assertThat(entries.get(4).request().getCriterion().path("expected_value").decimalValue())
                .isEqualByComparingTo("3.142");
        assertThat(entries.get(4).request().getCriterion().path("tolerance").decimalValue()).isEqualByComparingTo("0.001");
        assertThat(entries.get(5).request().getCriterion().path("expected_value").decimalValue())
                .isEqualByComparingTo("3.5");
        assertThat(entries.get(5).request().getCriterion().path("tolerance").decimalValue()).isEqualByComparingTo("2.5");
    }

    @Test
    @DisplayName("HU109: el texto despues de las respuestas es una palabra faltante y queda como un hueco en el enunciado")
    void theMissingWordFormatLeavesABlank() throws IOException {
        assertThat(reader.read(Files.readAllBytes(EXAMPLE)).get(7).request().getStatement())
                .isEqualTo("Java compila el código fuente a _____ antes de ejecutarlo.");
    }

    @Test
    @DisplayName("HU109: los caracteres escapados con \\ quedan en el enunciado")
    void escapedCharactersStayInTheStatement() throws IOException {
        assertThat(reader.read(Files.readAllBytes(EXAMPLE)).get(8).request().getStatement())
                .isEqualTo("¿Cuánto vale 3 = 1 + 2 en una ecuación: verdadero o falso?");
    }

    @Test
    @DisplayName("HU109-CA5: con [html] el enunciado se guarda como texto, con las entidades decodificadas")
    void anHtmlStatementIsStoredAsText() throws IOException {
        assertThat(reader.read(Files.readAllBytes(EXAMPLE)).get(9).request().getStatement())
                .isEqualTo("¿Qué imprime System.out.println(1 < 2)?");
    }

    @Test
    @DisplayName("HU109-CA2: un ensayo es una abierta con la consigna del banco y sin rubrica")
    void anEssayIsAnOpenAnswer() throws IOException {
        final FileEntry essay = reader.read(Files.readAllBytes(EXAMPLE)).get(6);

        assertThat(essay.request().getPayload().path("instructions").asString(""))
                .isEqualTo(MoodleQuestionMapper.ESSAY_INSTRUCTIONS);
        assertThat(essay.request().getCriterion()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{=Pila =Cola ~Arbol}", "{~%50%Pila ~%50%Cola ~Arbol}"})
    @DisplayName("HU109-CA2 / escenario 2: una opcion multiple con dos correctas se rechaza con su numero, su nombre y el motivo")
    void twoCorrectAnswersAreRejected(final String answers) {
        final List<FileEntry> entries = read("::Primera::Uno {T}\n\n::Dos correctas::¿Cuáles son estructuras? " + answers);

        assertThat(entries.get(1).problems()).containsExactly(new RowProblem(2, "criterion.correct_index",
                MoodleQuestionMapper.MULTIPLE_CORRECT, "Dos correctas"));
        assertThat(entries.getFirst().problems()).isEmpty();
    }

    @Test
    @DisplayName("HU109-CA2: una respuesta que resta puntos, o una numerica con dos respuestas que dan puntos, se rechazan")
    void partialCreditAndSeveralNumericAnswersAreRejected() {
        final List<FileEntry> entries = read("Penaliza {=Pila ~%-50%Cola}\n\nPi {#=3.14:0.01 =%50%3.1:0.1}");

        assertThat(entries).extracting(entry -> entry.problems().getFirst().rule())
                .containsExactly(MoodleQuestionMapper.PARTIAL_CREDIT, MoodleQuestionMapper.MULTIPLE_NUMERIC);
    }

    @Test
    @DisplayName("HU109-CA2: una descripcion no tiene equivalente; emparejar se lee con sus pares y su distractor")
    void matchingIsReadAndDescriptionIsNotSupported() {
        final List<FileEntry> entries = read("Uní cada país con su capital {=Francia -> París =[plain]Italia -> Roma"
                + " = -> Lima}\n\n::Intro::Este bloque solo explica algo, sin pregunta.\n\nBien {T}");

        assertThat(entries.get(0).problems()).isEmpty();
        assertThat(entries.get(0).request().getType()).isEqualTo(ItemType.MATCHING);
        assertThat(entries.get(0).request().getPayload().toString())
                .isEqualTo("{\"left\":[\"Francia\",\"Italia\"],\"right\":[\"París\",\"Roma\",\"Lima\"]}");
        assertThat(entries.get(0).request().getCriterion().toString()).isEqualTo(
                "{\"pairs\":[{\"left\":\"Francia\",\"right\":\"París\"},{\"left\":\"Italia\",\"right\":\"Roma\"}]}");
        assertThat(entries.get(1).problems()).extracting(RowProblem::rule).containsExactly(ItemRowMapper.TYPE_NOT_SUPPORTED);
        assertThat(entries.get(2).problems()).isEmpty();
    }

    @Test
    @DisplayName("HU109: en un emparejar, una respuesta sin -> rechaza la pregunta en lugar de dejar la derecha vacia")
    void aMatchingAnswerWithoutArrowIsRejected() {
        final List<FileEntry> entries = read("Uní {=Francia -> París =Italia}");

        assertThat(entries.getFirst().problems()).isNotEmpty();
    }

    @Test
    @DisplayName("HU109: con alguna ~ es opcion multiple aunque una opcion tenga ->, como en Moodle (revision del #133)")
    void anArrowInsideAMultipleChoiceOptionIsNotAMatching() {
        final FileEntry entry = read("::Punteros::¿Qué avanza en una lista? {=p->siguiente ~q->anterior}").getFirst();

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getType()).isEqualTo(ItemType.MULTIPLE_CHOICE);
        assertThat(entry.request().getPayload().path("options")).extracting(node -> node.asString(""))
                .containsExactly("p->siguiente", "q->anterior");
    }

    @Test
    @DisplayName("HU109: una barra escapada antes de una llave no escapa la llave (revision del #133)")
    void anEscapedBackslashDoesNotEscapeTheBrace() {
        final FileEntry entry = read("::Barra::Escribí la barra invertida \\\\{=\\\\ ~/}").getFirst();

        assertThat(entry.problems()).isEmpty();
        assertThat(entry.request().getStatement()).isEqualTo("Escribí la barra invertida \\");
        assertThat(entry.request().getPayload().path("options")).extracting(node -> node.asString(""))
                .containsExactly("\\", "/");
    }

    @Test
    @DisplayName("HU109: una pregunta con la llave sin cerrar no se puede leer, y las demas si")
    void anUnclosedBraceRejectsOnlyItsQuestion() {
        final List<FileEntry> entries = read("::Rota::Sin cerrar {=a ~b\n\n::Bien::Uno {F}");

        assertThat(entries.get(0).problems()).containsExactly(new RowProblem(1, "row",
                GiftQuestionParser.MALFORMED_QUESTION, "Rota"));
        assertThat(entries.get(1).request().getCriterion().path("correct_value").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("HU109-CA4: un archivo sin ninguna pregunta con llaves no es GIFT y se rechaza entero")
    void aFileWithoutBracesIsNotGift() {
        assertRejected("type,statement\nTRUE_FALSE,a\n".getBytes(StandardCharsets.UTF_8),
                "file: item_import.file.malformed");
    }

    @Test
    @DisplayName("HU109: un archivo con solo comentarios y categorias esta vacio")
    void onlyCommentsIsEmpty() {
        assertRejected("// nada\n$CATEGORY: $course$/top\n".getBytes(StandardCharsets.UTF_8),
                "file: item_import.file.empty");
    }

    @Test
    @DisplayName("HU109: GIFT solo en UTF-8, como el CSV: uno en Windows-1252 se rechaza en lugar de romper las tildes")
    void aWindows1252GiftIsRejected() {
        assertRejected("¿Cuál es la capital de Perú? {=Lima}".getBytes(Charset.forName("windows-1252")),
                "file: item_import.file.encoding");
    }

    @Test
    @DisplayName("HU109-CA3: la misma pregunta en GIFT y en CSV da el mismo origin, asi que no se importa dos veces")
    void theSameQuestionHasTheSameOriginInGiftAndCsv() {
        final FileEntry gift = read("::Bits::¿Cuántos bits tiene un byte? {#8}").getFirst();
        final FileEntry csv = new CsvItemFileReader().read(("type,statement,numeric_answer,tolerance\n"
                + "NUMERIC,¿Cuántos bits tiene un byte?,8,0\n").getBytes(StandardCharsets.UTF_8)).getFirst();

        assertThat(gift.request().getOrigin()).isEqualTo(csv.request().getOrigin());
    }

    private List<FileEntry> read(final String gift) {
        return reader.read(gift.getBytes(StandardCharsets.UTF_8));
    }

    private void assertRejected(final byte[] file, final String message) {
        assertThatThrownBy(() -> reader.read(file))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(message);
                });
    }
}
