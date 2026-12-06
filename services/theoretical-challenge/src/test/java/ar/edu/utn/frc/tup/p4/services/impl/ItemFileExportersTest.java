package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportCategory;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.CategoryPath;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

/** HU114 CA2/CA3 - El contenido se recupera con lectores reales, no comparando solo strings armados. */
class ItemFileExportersTest {
    @Test
    @DisplayName("BAN-04 HU123 - CSV y XLSX conservan la rubrica y ai_correction de una abierta; GIFT exporta sin ellas")
    void spreadsheetsKeepTheRubricAndAiCorrection() {
        final var enabled = new ItemExportQuestion(123L, 456L, 1, ItemType.OPEN_ANSWER, "Explicar",
                MAPPER.readTree("{\"instructions\":\"Con ejemplos\"}"), MAPPER.readTree("{\"rubric\":\"Dos ejemplos\"}"),
                true, List.of());
        final FileEntry fromCsv = new CsvItemFileReader().read(csv.export(List.of(enabled))).getFirst();
        final FileEntry fromXlsx = new XlsxItemFileReader(200).read(new XlsxItemFileExporter().export(List.of(enabled)))
                .getFirst();
        for (final FileEntry entry : List.of(fromCsv, fromXlsx)) {
            assertThat(entry.problems()).isEmpty();
            assertThat(entry.request().getCriterion()).isEqualTo(enabled.criterion());
            assertThat(entry.request().getAiCorrection()).isTrue();
        }
        // GIFT no tiene donde guardar la rubrica: esa pregunta queda afuera, con la alternativa JSON.
        assertJsonAlternative(gift, enabled);
        final var withoutRubric = new ItemExportQuestion(123L, 456L, 1, ItemType.OPEN_ANSWER, "Explicar",
                enabled.payload(), MAPPER.readTree("{}"), true, List.of());
        // Sin la marca en el archivo, la importacion aplica el valor por defecto del alta.
        assertThat(new GiftItemFileReader().read(gift.export(List.of(withoutRubric))).getFirst().request()
                .getAiCorrection()).isNull();
    }

    @Test
    @DisplayName("BAN-02 HU114 - CSV antepone un apostrofo al texto que parece formula y la importacion lo quita")
    void csvGuardsFormulaPrefixesAndRoundTrips() {
        for (final String text : List.of("=1+1", "+54 351", "-5 es negativo?", "@usuario", "'=ya protegido", "''-doble")) {
            final List<ItemExportQuestion> originals = List.of(
                    question(ItemType.TRUE_FALSE, text, "{}", "{\"correct_value\":true}"),
                    question(ItemType.MULTIPLE_CHOICE, "Opciones",
                            MAPPER.writeValueAsString(Map.of("options", List.of("Segura", text))), "{\"correct_index\":0}"),
                    question(ItemType.SHORT_ANSWER, "Respuestas", "{}",
                            MAPPER.writeValueAsString(Map.of("answers", List.of(text)))),
                    question(ItemType.OPEN_ANSWER, "Instrucciones",
                            MAPPER.writeValueAsString(Map.of("instructions", text)), "{}"));
            final byte[] file = csv.export(originals);
            // Ninguna celda del archivo empieza con un caracter de formula.
            assertThat(new String(file, StandardCharsets.UTF_8)).doesNotContain("\"" + text + "\"");
            final List<FileEntry> restored = new CsvItemFileReader().read(file);
            for (int index = 0; index < originals.size(); index++) {
                assertThat(restored.get(index).problems()).isEmpty();
                assertThat(restored.get(index).request().getStatement()).isEqualTo(originals.get(index).statement());
                assertThat(restored.get(index).request().getPayload()).isEqualTo(originals.get(index).payload());
                if (originals.get(index).type() != ItemType.OPEN_ANSWER) {
                    assertThat(restored.get(index).request().getCriterion()).isEqualTo(originals.get(index).criterion());
                }
            }
        }
        final byte[] negative = csv.export(List.of(question(ItemType.NUMERIC, "Negativo", "{}",
                "{\"expected_value\":-12.5,\"tolerance\":0}")));
        assertThat(new String(negative, StandardCharsets.UTF_8)).contains("\"-12.5\"").doesNotContain("'-12.5");
        assertThat(new CsvItemFileReader().read(negative).getFirst().problems()).isEmpty();
    }

    @Test
    @DisplayName("BAN-02 HU114 - la proteccion es reversible y no toca texto comun")
    void formulaGuardIsReversible() {
        for (final String text : List.of("=x", "'=x", "''+x", "Hola", "'Hola", "a=b", "")) {
            assertThat(CsvFormulaGuard.unguard(CsvFormulaGuard.guard(text))).isEqualTo(text);
        }
        assertThat(CsvFormulaGuard.guard("Hola")).isEqualTo("Hola");
        assertThat(CsvFormulaGuard.guard("'Hola")).isEqualTo("'Hola");
        assertThat(CsvFormulaGuard.guard("-1")).isEqualTo("'-1");
    }

    @Test
    @DisplayName("BAN-04 HU123 - JSON importa la marca explicita y deja el default de respaldos antiguos")
    void jsonReadsAiCorrection() {
        for (final boolean enabled : List.of(true, false)) {
            final byte[] file = ("{\"schema_version\":1,\"items\":[{\"type\":\"OPEN_ANSWER\",\"statement\":\"Explicar\","
                    + "\"payload\":{},\"criterion\":{},\"ai_correction\":" + enabled + "}]}").getBytes(StandardCharsets.UTF_8);
            assertThat(new JsonItemFileReader(MAPPER).read(file).getFirst().request().getAiCorrection()).isEqualTo(enabled);
        }
        assertThat(new JsonItemFileReader(MAPPER).read(
                ("{\"schema_version\":1,\"items\":[{\"type\":\"OPEN_ANSWER\",\"statement\":\"Antes\",\"payload\":{}}]}")
                        .getBytes(StandardCharsets.UTF_8))
                .getFirst().request().getAiCorrection()).isNull();
    }
    private static final JsonMapper MAPPER = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
    private final CsvItemFileExporter csv = new CsvItemFileExporter();
    private final GiftItemFileExporter gift = new GiftItemFileExporter();
    private final MoodleXmlItemFileExporter xml = new MoodleXmlItemFileExporter();

    @Test
    @DisplayName("HU114 CA2 - exportar y leer CSV conserva los cinco tipos admitidos y sus claves")
    void csvRoundTripUsesTheExistingReader() {
        final List<ItemExportQuestion> originals = List.of(
                question(ItemType.MULTIPLE_CHOICE, "¿Qué imprime \"x,y\"?\nElegí; una",
                        "{\"options\":[\"á,;\\\"\\nuno\",\"dos\",\"tres\",\"cuatro\",\"cinco\",\"seis\"]}",
                        "{\"correct_index\":5}"),
                question(ItemType.TRUE_FALSE, "¿Es verdad?", "{}", "{\"correct_value\":false}"),
                question(ItemType.SHORT_ANSWER, "Nombre", "{}", "{\"answers\":[\"Java\",\"JAVA\"]}"),
                question(ItemType.NUMERIC, "Valor", "{}", "{\"expected_value\":1234.56,\"tolerance\":0.125}"),
                question(ItemType.OPEN_ANSWER, "Explicá", "{\"instructions\":\"Con ejemplos, y \\\"comillas\\\"\"}", "{}"));

        final byte[] file = csv.export(originals);
        final List<FileEntry> restored = new CsvItemFileReader().read(file);
        assertThat(restored).hasSize(originals.size());
        assertThat(new String(file, StandardCharsets.UTF_8).lines().findFirst().orElseThrow().split(",")).hasSize(21);
        for (int index = 0; index < originals.size(); index++) {
            final ItemExportQuestion expected = originals.get(index);
            final FileEntry actual = restored.get(index);
            assertThat(actual.problems()).isEmpty();
            assertThat(actual.request().getType()).isEqualTo(expected.type());
            assertThat(actual.request().getStatement()).isEqualTo(expected.statement());
            assertThat(actual.request().getPayload()).isEqualTo(expected.payload());
            if (expected.type() != ItemType.OPEN_ANSWER) {
                assertThat(actual.request().getCriterion()).isEqualTo(expected.criterion());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(ItemType.class)
    @DisplayName("HU114 JSON - conserva cualquier ItemType y sus estructuras sin convertirlas")
    void jsonKeepsEveryType(final ItemType type) {
        final ItemExportQuestion original = question(type, "Pregunta", "{\"nested\":{\"values\":[1,2]}}",
                "{\"scoring\":{\"mode\":\"WEIGHTED\"},\"weights\":[100,-100]}");
        final JsonNode result = MAPPER.readTree(new JsonItemFileExporter(MAPPER).export(List.of(original)));
        assertThat(result.path("schema_version").asInt()).isEqualTo(1);
        final JsonNode restored = result.path("items").get(0);
        assertThat(restored.path("item_id").asLong()).isEqualTo(original.itemId());
        assertThat(restored.path("item_version_id").asLong()).isEqualTo(original.itemVersionId());
        assertThat(restored.path("version_number").asInt()).isEqualTo(original.versionNumber());
        assertThat(restored.path("type").asText()).isEqualTo(type.name());
        assertThat(restored.path("payload")).isEqualTo(original.payload());
        assertThat(restored.path("criterion")).isEqualTo(original.criterion());
    }

    @Test
    @DisplayName("HU114 CA3 - GIFT escapa codigo, comentarios, porcentajes, Unicode y saltos de linea")
    void giftEscapesProgrammingText() {
        final ItemExportQuestion mc = question(ItemType.MULTIPLE_CHOICE, "if (a == b) {\n// ¿50%?\n}",
                "{\"options\":[\"x=y\",\"~x#\"]}", "{\"correct_index\":0}");
        final String result = new String(gift.export(List.of(mc,
                question(ItemType.TRUE_FALSE, "Falso", "{}", "{\"correct_value\":false}"),
                question(ItemType.SHORT_ANSWER, "Nombre", "{}", "{\"answers\":[\"á:b\",\"x=y\"]}"))), StandardCharsets.UTF_8);
        assertThat(result).contains("[plain]if (a \\=\\= b) \\{\\n// ¿50%?\\n\\}");
        assertThat(result).contains("{=[plain]x\\=y~[plain]\\~x\\#}", "{FALSE}", "{=[plain]á\\:b=[plain]a\\:b=[plain]x\\=y}");
        assertThat(result.split("\\n\\n")).hasSize(3);
    }

    @Test
    @DisplayName("HU114 GIFT - no agrega barras a porcentajes/corchetes ni convierte alternativas literales en puntajes o HTML")
    void giftProtectsLiteralFormattingAndWeights() {
        final String result = new String(gift.export(List.of(
                question(ItemType.MULTIPLE_CHOICE, "int[] a; 50%", "{\"options\":[\"%50% correcto\",\"[html]<b>literal</b>\"]}",
                        "{\"correct_index\":0}"),
                question(ItemType.SHORT_ANSWER, "Respuesta literal", "{}", "{\"answers\":[\"%50% texto\",\"[html]texto\"]}"))),
                StandardCharsets.UTF_8);
        assertThat(result).contains("[plain]int[] a; 50%", "=[plain]%50% correcto", "~[plain][html]<b>literal</b>",
                "=[plain]%50% texto", "=[plain][html]texto");
        assertThat(result).doesNotContain("\\%", "\\[", "\\]");
        assertJsonAlternative(gift, question(ItemType.SHORT_ANSWER, "Flecha", "{}", "{\"answers\":[\"a->b\"]}"));
        assertJsonAlternative(gift, question(ItemType.TRUE_FALSE, "Literal &&058;", "{}", "{\"correct_value\":true}"));
    }

    @Test
    @DisplayName("HU114 CA3 - XML se puede parsear y conserva enunciados, claves y los tres tipos Moodle")
    void xmlIsWellFormedWithAllSupportedTypes() throws Exception {
        final String statement = "¿a < b && x > y?\n<tag> ]]> 🧉";
        final byte[] bytes = xml.export(List.of(
                question(ItemType.MULTIPLE_CHOICE, statement, "{\"options\":[\"<sí>\",\"no & nada\"]}", "{\"correct_index\":1}"),
                question(ItemType.TRUE_FALSE, "VF", "{}", "{\"correct_value\":true}"),
                question(ItemType.SHORT_ANSWER, "Corta", "{}", "{\"answers\":[\"á & b\",\"c\"]}")));
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        final var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        assertThat(document.getDocumentElement().getTagName()).isEqualTo("quiz");
        assertThat(document.getElementsByTagName("question").getLength()).isEqualTo(3);
        assertThat(document.getElementsByTagName("questiontext").item(0).getTextContent()).isEqualTo(statement);
        assertThat(document.getElementsByTagName("answer").item(0).getAttributes().getNamedItem("fraction").getNodeValue())
                .isEqualTo("0");
        assertThat(document.getElementsByTagName("answer").item(1).getAttributes().getNamedItem("fraction").getNodeValue())
                .isEqualTo("100");
        assertThat(document.getElementsByTagName("usecase").item(0).getTextContent()).isEqualTo("0");
    }

    @ParameterizedTest
    @EnumSource(ItemType.class)
    @DisplayName("HU114 - los tipos no representables fallan con 422 e indican JSON, sin omitir filas")
    void unsupportedTypesSuggestJson(final ItemType type) {
        final ItemExportQuestion item = question(type, "Otra", "{}", "{}");
        for (final ItemFileExporter exporter : List.of(csv, gift, xml)) {
            if (!ItemFileTypes.of(exporter.format()).contains(type)) {
                assertJsonAlternative(exporter, item);
            }
        }
    }

    @Test
    @DisplayName("Formatos simples - cada formato exporta e importa exactamente los tipos de su tabla, sin cambiarlos")
    void everyFormatRoundTripsTheTypesOfItsTable() {
        final List<ItemExportQuestion> all = List.of(
                question(ItemType.MULTIPLE_CHOICE, "¿Cuál es una pila?", "{\"options\":[\"Cola\",\"Pila\"]}",
                        "{\"correct_index\":1}"),
                question(ItemType.TRUE_FALSE, "HTTP usa TCP", "{}", "{\"correct_value\":true}"),
                question(ItemType.SHORT_ANSWER, "Lenguaje", "{}", "{\"answers\":[\"Java\",\"JAVA\"]}"),
                question(ItemType.NUMERIC, "Valor", "{}", "{\"expected_value\":-12.5,\"tolerance\":0.25}"),
                question(ItemType.OPEN_ANSWER, "Explicá la herencia",
                        "{\"instructions\":\"" + MoodleQuestionMapper.ESSAY_INSTRUCTIONS + "\"}", "{}"),
                question(ItemType.MATCHING, "Uní cada protocolo con su capa",
                        "{\"left\":[\"HTTP\",\"TCP\",\"UDP\"],\"right\":[\"Aplicación\",\"Transporte\",\"Física\"]}",
                        "{\"pairs\":[{\"left\":\"HTTP\",\"right\":\"Aplicación\"},{\"left\":\"TCP\",\"right\":\"Transporte\"},"
                                + "{\"left\":\"UDP\",\"right\":\"Transporte\"}]}"),
                question(ItemType.ORDERING, "Ordená las fases", "{\"items\":[\"Análisis\",\"Diseño\",\"Prueba\"]}",
                        "{\"order\":[\"Análisis\",\"Diseño\",\"Prueba\"]}"));
        final Map<ItemFileExporter, ItemFileReader> formats = Map.of(csv, new CsvItemFileReader(),
                new XlsxItemFileExporter(), new XlsxItemFileReader(200), gift, new GiftItemFileReader(),
                xml, new MoodleXmlItemFileReader());
        formats.forEach((exporter, reader) -> {
            final List<ItemExportQuestion> originals = all.stream()
                    .filter(question -> ItemFileTypes.of(exporter.format()).contains(question.type())).toList();
            // Cada tipo de la tabla del formato tiene su pregunta en el test: uno nuevo sin caso rompe aca.
            assertThat(originals).extracting(ItemExportQuestion::type).as(exporter.format())
                    .containsExactlyInAnyOrderElementsOf(ItemFileTypes.of(exporter.format()));
            final List<FileEntry> restored = reader.read(exporter.export(originals));
            assertThat(restored).as(exporter.format()).hasSize(originals.size());
            for (int index = 0; index < originals.size(); index++) {
                final ItemExportQuestion expected = originals.get(index);
                final FileEntry actual = restored.get(index);
                assertThat(actual.problems()).as(exporter.format() + " " + expected.type()).isEmpty();
                assertThat(actual.request().getType()).isEqualTo(expected.type());
                assertThat(actual.request().getStatement()).isEqualTo(expected.statement());
                assertThat(actual.request().getPayload()).as(exporter.format()).isEqualTo(expected.payload());
                if (expected.type() != ItemType.OPEN_ANSWER) {
                    assertThat(actual.request().getCriterion()).as(exporter.format()).isEqualTo(expected.criterion());
                }
            }
        });
    }

    @Test
    @DisplayName("Categorias - los cinco formatos exportan la categoria y subcategoria y la importacion las vuelve a leer")
    void everyFormatRoundTripsTheCategory() {
        final List<ItemExportQuestion> originals = List.of(
                placed("Redes/LAN", "TCP"), placed("Redes/LAN", "TCP"), placed("Redes/LAN", null), placed(null, null),
                placed("Otra", null));
        final Map<ItemFileExporter, ItemFileReader> formats = Map.of(csv, new CsvItemFileReader(),
                new XlsxItemFileExporter(), new XlsxItemFileReader(200), gift, new GiftItemFileReader(),
                xml, new MoodleXmlItemFileReader(), new JsonItemFileExporter(MAPPER), new JsonItemFileReader(MAPPER));
        formats.forEach((exporter, reader) -> assertThat(reader.read(exporter.export(originals)))
                .as(exporter.format())
                .extracting(FileEntry::category, FileEntry::subcategory)
                .containsExactly(tuple("Redes/LAN", "TCP"), tuple("Redes/LAN", "TCP"), tuple("Redes/LAN", null),
                        tuple(null, null), tuple("Otra", null)));
        // Moodle escribe la categoria solo cuando cambia, como la lee: cuatro cambios para cinco preguntas.
        assertThat(new String(gift.export(originals), StandardCharsets.UTF_8).lines()
                .filter(line -> line.startsWith(GiftItemFileReader.CATEGORY))).hasSize(4);
    }

    @Test
    @DisplayName("Categorias - JSON exporta e importa todas las categorias de una pregunta; la planilla, la primera")
    void jsonKeepsEveryCategoryAndTheSpreadsheetTheFirst() {
        final ItemExportQuestion inTwo = new ItemExportQuestion(123L, 456L, 2, ItemType.TRUE_FALSE, "Pregunta",
                MAPPER.readTree("{}"), MAPPER.readTree("{\"correct_value\":true}"), false,
                List.of(new ItemExportCategory("Redes", "TCP"), new ItemExportCategory("Examen", null)));

        assertThat(new JsonItemFileReader(MAPPER).read(new JsonItemFileExporter(MAPPER).export(List.of(inTwo))).getFirst()
                .categories()).containsExactly(new CategoryPath("Redes", "TCP"), new CategoryPath("Examen", null));
        assertThat(new CsvItemFileReader().read(csv.export(List.of(inTwo))).getFirst().categories())
                .containsExactly(new CategoryPath("Redes", "TCP"));
        // Las de mas no se escriben como campos sueltos: el JSON tiene un solo nombre por dato.
        assertThat(MAPPER.readTree(new JsonItemFileExporter(MAPPER).export(List.of(inTwo))).path("items").get(0)
                .has("category")).isFalse();
    }

    @Test
    @DisplayName("Categorias - GIFT y Moodle XML rechazan una categoria con / de borde o con el nombre de la categoria por"
            + " defecto: al volver a importar no quedaria en el mismo lugar")
    void aCategoryWithEdgeSlashIsRejectedForMoodle() {
        for (final ItemFileExporter exporter : List.<ItemFileExporter>of(gift, xml)) {
            assertJsonAlternative(exporter, placed("A/", "B"));
            assertJsonAlternative(exporter, placed("Redes", "/TCP"));
            // Al volver a importar se descartaria como la categoria por defecto del curso.
            assertJsonAlternative(exporter, placed("Por defecto en Prog IV", "Pilas"));
            assertJsonAlternative(exporter, placed("default for Prog IV", null));
        }
        // Como subcategoria no se descarta, asi que se exporta.
        assertThat(new GiftItemFileReader().read(gift.export(List.of(placed("Pilas", "Por defecto en X")))).getFirst()
                .categories()).containsExactly(new CategoryPath("Pilas", "Por defecto en X"));
        // Una barra en el medio se escapa como // y se lee igual.
        assertThat(new GiftItemFileReader().read(gift.export(List.of(placed("Entrada/Salida", "B")))).getFirst()
                .categories()).containsExactly(new CategoryPath("Entrada/Salida", "B"));
    }

    private static ItemExportQuestion placed(final String category, final String subcategory) {
        return new ItemExportQuestion(123L, 456L, 2, ItemType.TRUE_FALSE, "Pregunta", MAPPER.readTree("{}"),
                MAPPER.readTree("{\"correct_value\":true}"), false,
                category == null ? List.of() : List.of(new ItemExportCategory(category, subcategory)));
    }

    @Test
    @DisplayName("Formatos simples - Moodle XML conserva la rubrica como graderinfo y la consigna propia va al enunciado")
    void moodleKeepsRubricAndOwnInstructions() {
        final ItemExportQuestion open = question(ItemType.OPEN_ANSWER, "Explicá", "{\"instructions\":\"Con un ejemplo\"}",
                "{\"rubric\":\"Puntuar argumentos\"}");
        final FileEntry fromXml = new MoodleXmlItemFileReader().read(xml.export(List.of(open))).getFirst();
        assertThat(fromXml.problems()).isEmpty();
        assertThat(fromXml.request().getStatement()).isEqualTo("Explicá\n\nCon un ejemplo");
        assertThat(fromXml.request().getCriterion().path("rubric").asText()).isEqualTo("Puntuar argumentos");
        // GIFT no tiene donde guardar la rubrica: se rechaza en lugar de perderla.
        assertJsonAlternative(gift, open);
        final ItemExportQuestion withoutRubric = question(ItemType.OPEN_ANSWER, "Explicá",
                "{\"instructions\":\"Con un ejemplo\"}", "{}");
        assertThat(new GiftItemFileReader().read(gift.export(List.of(withoutRubric))).getFirst().request().getStatement())
                .isEqualTo("Explicá\n\nCon un ejemplo");
    }

    @Test
    @DisplayName("Emparejar y ordenar - un texto con el separador de su formato o vacio se rechaza con alternativa JSON")
    void listsThatAFormatCannotWriteSuggestJson() {
        final ItemExportQuestion arrow = question(ItemType.MATCHING, "Flecha", "{\"left\":[\"a->b\"],\"right\":[\"c\"]}",
                "{\"pairs\":[{\"left\":\"a->b\",\"right\":\"c\"}]}");
        assertJsonAlternative(csv, arrow);
        assertJsonAlternative(gift, arrow);
        // Un espacio junto a la flecha queda en el medio del par y al leer se recortaria (revision del #210).
        assertJsonAlternative(csv, question(ItemType.MATCHING, "Borde", "{\"left\":[\"HTTP \"],\"right\":[\"c\"]}",
                "{\"pairs\":[{\"left\":\"HTTP \",\"right\":\"c\"}]}"));
        assertJsonAlternative(csv, question(ItemType.ORDERING, "Pipe", "{\"items\":[\"a|b\",\"c\"]}",
                "{\"order\":[\"a|b\",\"c\"]}"));
        assertJsonAlternative(xml, question(ItemType.MATCHING, "Vacio", "{\"left\":[\"\"],\"right\":[\"c\"]}",
                "{\"pairs\":[{\"left\":\"\",\"right\":\"c\"}]}"));
        // GIFT no tiene sintaxis para ordenar.
        assertJsonAlternative(gift, question(ItemType.ORDERING, "Orden", "{\"items\":[\"a\",\"b\"]}",
                "{\"order\":[\"a\",\"b\"]}"));
    }

    @Test
    @DisplayName("HU114 - CSV no trunca opciones ni transforma respuestas separadas por |")
    void csvRefusesLossyContent() {
        final List<String> options = new ArrayList<>();
        for (int index = 0; index < 7; index++) {
            options.add("Opcion " + index);
        }
        assertJsonAlternative(csv, question(ItemType.MULTIPLE_CHOICE, "Muchas opciones",
                MAPPER.writeValueAsString(Map.of("options", options)), "{\"correct_index\":6}"));
        assertJsonAlternative(csv, question(ItemType.SHORT_ANSWER, "Pipe", "{}", "{\"answers\":[\"a|b\"]}"));
        assertJsonAlternative(csv, question(ItemType.TRUE_FALSE, " Espacio ", "{}", "{\"correct_value\":true}"));
        assertJsonAlternative(csv, question(ItemType.MULTIPLE_CHOICE, "Opcion vacia", "{\"options\":[\"\",\"A\"]}",
                "{\"correct_index\":1}"));
    }

    @Test
    @DisplayName("HU114 - los formatos simples rechazan puntajes avanzados, Rosco, tolerancia difusa y rubricas")
    void simpleFormatsRefuseAdvancedRules() {
        for (final ItemFileExporter exporter : List.of(csv, gift, xml)) {
            assertJsonAlternative(exporter, question(ItemType.MULTIPLE_CHOICE, "Opcion vacia", "{\"options\":[\"\",\"A\"]}",
                    "{\"correct_index\":1}"));
            assertJsonAlternative(exporter, question(ItemType.MULTIPLE_CHOICE, "Dos correctas", "{\"options\":[\"A\",\"B\"]}",
                    "{\"correct_indexes\":[0,1],\"scoring\":{\"mode\":\"ALL_OR_NOTHING\"}}"));
            assertJsonAlternative(exporter, question(ItemType.TRUE_FALSE, "Penalizada", "{}",
                    "{\"correct_value\":true,\"scoring\":{\"floor\":-100}}"));
            assertJsonAlternative(exporter, question(ItemType.SHORT_ANSWER, "Difusa", "{}",
                    "{\"answers\":[\"Java\"],\"fuzzy_tolerance\":true}"));
            assertJsonAlternative(exporter, question(ItemType.SHORT_ANSWER, "Rosco", "{\"letter\":\"J\",\"mode\":\"STARTS_WITH\"}",
                    "{\"answers\":[\"Java\"]}"));
        }
        assertJsonAlternative(gift, question(ItemType.OPEN_ANSWER, "Rubrica", "{}", "{\"rubric\":\"Puntuar argumentos\"}"));
        assertJsonAlternative(csv, question(ItemType.OPEN_ANSWER, "Rubrica guardada", "{}",
                "{\"rubric_ref\":{\"id\":1,\"version\":1}}"));
        assertJsonAlternative(xml, question(ItemType.TRUE_FALSE, "Nulo\u0000", "{}", "{\"correct_value\":true}"));
        for (final ItemFileExporter moodle : List.of(gift, xml)) {
            assertJsonAlternative(moodle, question(ItemType.SHORT_ANSWER, "Literal", "{}", "{\"answers\":[\"a*b\"]}"));
        }
    }

    @Test
    @DisplayName("HU114 - banco vacio genera archivos validos y la exportacion no altera los datos")
    void emptyAndImmutableInputs() {
        assertThat(new CsvItemFileReader().read(csv.export(List.of()))).isEmpty();
        assertThat(MAPPER.readTree(new JsonItemFileExporter(MAPPER).export(List.of())).path("items").size()).isZero();
        assertThat(gift.export(List.of())).isEmpty();
        assertThat(new String(xml.export(List.of()), StandardCharsets.UTF_8)).contains("<quiz>", "</quiz>");
        final ItemExportQuestion original = question(ItemType.TRUE_FALSE, "Original", "{}", "{\"correct_value\":true}");
        final String before = MAPPER.writeValueAsString(original);
        for (final ItemFileExporter exporter : List.of(csv, gift, xml)) {
            exporter.export(List.of(original));
        }
        assertThat(MAPPER.writeValueAsString(original)).isEqualTo(before);
    }

    @Test
    @DisplayName("HU114 CA3 - GIFT conserva originales y agrega variantes NFD sin tildes ni duplicados")
    void giftAddsUnaccentedShortAnswers() {
        final ItemExportQuestion item = question(ItemType.SHORT_ANSWER, "Nombre", "{}",
                "{\"answers\":[\" Diseño \",\"Diseno\",\"pingüino\",\"cafe\u0301\",\"á:b\"]}");
        final String result = new String(gift.export(List.of(item)), StandardCharsets.UTF_8);
        assertThat(result).contains("{=[plain]Diseño=[plain]Diseno=[plain]pingüino=[plain]pinguino"
                + "=[plain]cafe\u0301=[plain]cafe=[plain]á\\:b=[plain]a\\:b}");
        assertThat(item.criterion().path("answers").get(0).asText()).isEqualTo(" Diseño ");
    }

    @Test
    @DisplayName("HU114 CA3 - XML acepta originales y variantes sin tildes con puntaje completo y texto escapado")
    void xmlAddsUnaccentedShortAnswers() throws Exception {
        final ItemExportQuestion item = question(ItemType.SHORT_ANSWER, "Nombre", "{}",
                "{\"answers\":[\" Diseño \",\"Diseno\",\"pingüino\",\"cafe\u0301\",\"á & b\"]}");
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        final var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.export(List.of(item))));
        final var answers = document.getElementsByTagName("answer");
        final List<String> texts = new ArrayList<>();
        for (int index = 0; index < answers.getLength(); index++) {
            texts.add(answers.item(index).getTextContent());
            assertThat(answers.item(index).getAttributes().getNamedItem("fraction").getNodeValue()).isEqualTo("100");
        }
        assertThat(texts).containsExactly("Diseño", "Diseno", "pingüino", "pinguino", "cafe\u0301", "cafe", "á & b", "a & b");
        assertThat(document.getElementsByTagName("usecase").item(0).getTextContent()).isEqualTo("0");
    }

    private static ItemExportQuestion question(final ItemType type, final String statement, final String payload,
                                                final String criterion) {
        return new ItemExportQuestion(123L, 456L, 2, type, statement, MAPPER.readTree(payload), MAPPER.readTree(criterion),
                false, List.of());
    }

    private static void assertJsonAlternative(final ItemFileExporter exporter, final ItemExportQuestion item) {
        assertThatThrownBy(() -> exporter.export(List.of(
                question(ItemType.TRUE_FALSE, "Valida anterior", "{}", "{\"correct_value\":true}"), item)))
                .isInstanceOfSatisfying(TheoryException.class, error -> {
                    assertThat(error.code()).isEqualTo(TheoryErrorCode.THEORY_ITEM_EXPORT_NOT_REPRESENTABLE);
                    assertThat(error.params()).containsEntry("itemId", item.itemId())
                            .containsEntry("format", exporter.format()).containsEntry("alternative", "json");
                    assertThat(error.getStatusCode().value()).isEqualTo(422);
                    assertThat(error.getReason()).contains("item_export.not_representable", "item_id: 123", "JSON");
                });
    }
}
