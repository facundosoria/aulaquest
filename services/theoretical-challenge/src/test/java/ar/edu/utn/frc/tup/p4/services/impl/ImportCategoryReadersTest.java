package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.ItemFileReader.CategoryPath;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

/** Cada formato lleva la categoria y subcategoria de la pregunta hasta la importacion, con el mismo resultado. */
class ImportCategoryReadersTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "$course$/top/Estructuras/Pilas|Estructuras|Pilas",
            "$course$/Estructuras|Estructuras|-",
            "$system$/top|-|-",
            "top/A/B/C|A|B",
            "$course$/top/Entrada//Salida/E//S|Entrada/Salida|E/S",
            "  Sueltas  |Sueltas|-",
            "$course$/top/Por defecto en Programacion IV|-|-",
            "$course$/top/Default for Prog IV/Pilas/Push|Pilas|Push",
            "$course$/POR DEFECTO EN Prog IV/Pilas|Pilas|-",
            "$course$/top/Pilas/Default for Prog IV|Pilas|Default for Prog IV"})
    @DisplayName("Categorias - la ruta de Moodle sin contexto, top ni la categoria por defecto del curso da la categoria"
            + " y la subcategoria")
    void aMoodlePathGivesCategoryAndSubcategory(final String path, final String category, final String subcategory) {
        assertThat(MoodleCategory.of(path)).isEqualTo(new MoodleCategory(category, subcategory));
    }

    @Test
    @DisplayName("Categorias - la ruta que se exporta se vuelve a leer igual, con las barras de los nombres escapadas")
    void theExportedPathReadsBack() {
        assertThat(MoodleCategory.of(MoodleCategory.pathOf("Entrada/Salida", "Archivos"))).isEqualTo(
                new MoodleCategory("Entrada/Salida", "Archivos"));
        assertThat(MoodleCategory.of(MoodleCategory.pathOf(null, null))).isEqualTo(MoodleCategory.NONE);
    }

    @Test
    @DisplayName("Categorias - en Moodle XML cada pregunta toma la categoria anterior, y antes de la primera no tiene")
    void moodleXmlQuestionsTakeThePreviousCategory() {
        final String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><quiz>"
                + question("Antes")
                + "<question type=\"category\"><category><text>$course$/top/Redes/TCP</text></category></question>"
                + question("Primera")
                + question("Segunda")
                + "<question type=\"category\"><category><text>$course$/top</text></category></question>"
                + question("Sin categoria")
                + "</quiz>";

        final List<FileEntry> entries = new MoodleXmlItemFileReader().read(xml.getBytes(StandardCharsets.UTF_8));

        assertThat(entries).extracting(FileEntry::rowNumber, FileEntry::category, FileEntry::subcategory).containsExactly(
                tuple(1L, null, null), tuple(2L, "Redes", "TCP"), tuple(3L, "Redes", "TCP"), tuple(4L, null, null));
    }

    @Test
    @DisplayName("Categorias - en GIFT un $CATEGORY: vale para las preguntas que siguen")
    void giftCategoryLinesApplyToTheFollowingQuestions() {
        final String gift = "::Antes::Uno {T}\n\n$CATEGORY: $course$/top/Redes\n\n::A:: Dos {T}\n"
                + "$CATEGORY: $course$/top/Redes/UDP\n::B:: Tres {F}\n";

        final List<FileEntry> entries = new GiftItemFileReader().read(gift.getBytes(StandardCharsets.UTF_8));

        assertThat(entries).extracting(FileEntry::category, FileEntry::subcategory)
                .containsExactly(tuple(null, null), tuple("Redes", null), tuple("Redes", "UDP"));
    }

    @Test
    @DisplayName("Categorias - en JSON van todas en categories; un valor que no es texto rechaza la pregunta")
    void jsonReadsCategoryFields() {
        final String json = "{\"schema_version\":1,\"items\":["
                + "{\"type\":\"TRUE_FALSE\",\"statement\":\"Uno\",\"payload\":{},\"criterion\":{\"correct_value\":true},"
                + "\"categories\":[{\"category\":\" Redes \",\"subcategory\":\"TCP\"},{\"category\":\"Examen\"},"
                + "{\"category\":\" \"}]},"
                + "{\"type\":\"TRUE_FALSE\",\"statement\":\"Dos\",\"payload\":{},\"criterion\":{\"correct_value\":true}},"
                + "{\"type\":\"TRUE_FALSE\",\"statement\":\"Tres\",\"payload\":{},\"categories\":[{\"category\":5}]}]}";

        final List<FileEntry> entries = new JsonItemFileReader(JsonMapper.builder().build())
                .read(json.getBytes(StandardCharsets.UTF_8));

        // JSON es el respaldo completo: todas las categorias, sin la que esta en blanco.
        assertThat(entries.get(0).categories()).containsExactly(new CategoryPath("Redes", "TCP"),
                new CategoryPath("Examen", null));
        assertThat(entries.get(1).categories()).isEmpty();
        assertThat(entries.get(2).problems()).extracting(problem -> problem.field()).containsExactly("categories");
        // Rechazada por categories: no viaja un "5" como nombre (revision del #210).
        assertThat(entries.get(2).categories()).isEmpty();
    }

    @Test
    @DisplayName("Categorias - en una planilla las celdas en blanco son sin categoria")
    void blankSpreadsheetCellsMeanNoCategory() {
        final String csv = "type,statement,correct_value,category,subcategory\nTRUE_FALSE,Uno,true,  ,\n"
                + "TRUE_FALSE,Dos,maybe,Redes,TCP\n";

        final List<FileEntry> entries = new CsvItemFileReader().read(csv.getBytes(StandardCharsets.UTF_8));

        assertThat(entries).extracting(FileEntry::category, FileEntry::subcategory)
                .containsExactly(tuple(null, null), tuple("Redes", "TCP"));
        // Una fila rechazada conserva su categoria, para que la previsualizacion la muestre.
        assertThat(entries.get(1).problems()).isNotEmpty();
    }

    private static String question(final String name) {
        return "<question type=\"truefalse\"><name><text>" + name + "</text></name>"
                + "<questiontext format=\"plain_text\"><text>" + name + "</text></questiontext>"
                + "<answer fraction=\"100\"><text>true</text></answer><answer fraction=\"0\"><text>false</text></answer>"
                + "</question>";
    }
}
