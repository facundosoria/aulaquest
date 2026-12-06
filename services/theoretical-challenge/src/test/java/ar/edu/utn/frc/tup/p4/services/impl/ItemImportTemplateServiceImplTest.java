package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import ar.edu.utn.frc.tup.p4.services.ItemImportTemplateService.TemplateFile;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HU108 (#8206) - La plantilla en CSV, XLSX, JSON, Moodle XML y GIFT sale de un solo archivo: todas dan las mismas
 * preguntas (GIFT sin el ordenamiento), y el XLSX guarda cada valor en su tipo de celda. Sin Spring: la plantilla se
 * lee del classpath y los exportadores se crean a mano.
 */
class ItemImportTemplateServiceImplTest {

    private static final int MAX_QUESTIONS = 200;

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    private final ItemImportTemplateServiceImpl templates = new ItemImportTemplateServiceImpl(MAX_QUESTIONS,
            List.of(new JsonItemFileExporter(MAPPER), new MoodleXmlItemFileExporter(), new GiftItemFileExporter()), MAPPER);

    @ParameterizedTest(name = "[{0}]")
    @CsvSource({"json,14", "xml,7", "gift,6"})
    @DisplayName("HU108: la plantilla en JSON, Moodle XML y GIFT se lee sin errores, con los tipos de la planilla que admite")
    void theOtherFormatsReadBackCleanly(final String format, final int questions) {
        final Map<String, ItemFileReader> readers = Map.of("json", new JsonItemFileReader(MAPPER),
                "xml", new MoodleXmlItemFileReader(), "gift", new GiftItemFileReader());

        final List<FileEntry> entries = readers.get(format).read(templates.template(format).content());

        assertThat(entries).hasSize(questions).allSatisfy(entry -> assertThat(entry.problems()).isEmpty());
        assertThat(entries).extracting(entry -> entry.request().getType())
                .allMatch(ItemFileTypes.of(format)::contains)
                .doesNotHaveDuplicates();
        assertThat(entries.getFirst().category()).isEqualTo("Estructuras de datos");
        if ("gift".equals(format)) {
            assertThat(entries).extracting(entry -> entry.request().getType()).doesNotContain(ItemType.ORDERING);
        }
        if ("json".equals(format)) {
            // Every type that can be created by hand: the 7 of the sheet and the 7 only JSON reads.
            assertThat(entries).extracting(entry -> entry.request().getType())
                    .containsExactlyInAnyOrderElementsOf(ItemFileTypes.of("json"));
        }
    }

    @Test
    @DisplayName("HU108-CA1: el CSV y el XLSX dan las mismas 7 preguntas, con el mismo origin: no pueden quedar distintos")
    void bothFormatsHoldTheSameQuestions() {
        final List<FileEntry> fromCsv = new CsvItemFileReader().read(templates.template("csv").content());
        final List<FileEntry> fromXlsx = new XlsxItemFileReader(MAX_QUESTIONS).read(templates.template("xlsx").content());

        assertThat(fromCsv).hasSize(7).allSatisfy(entry -> assertThat(entry.problems()).isEmpty());
        assertThat(fromXlsx).extracting(entry -> entry.request().getOrigin())
                .containsExactlyElementsOf(fromCsv.stream().map(entry -> entry.request().getOrigin()).toList());
    }

    @Test
    @DisplayName("HU108-CA1: el XLSX guarda los numeros como numeros y correct_value como booleano, como Excel")
    void theXlsxKeepsEachValueInItsCellType() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(templates.template("xlsx").content()))) {
            final XSSFSheet sheet = workbook.getSheet(ItemImportTemplateServiceImpl.SHEET_NAME);
            final List<String> header = headerOf(sheet.getRow(0));

            assertThat(sheet.getRow(1).getCell(header.indexOf("correct_option")).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(sheet.getRow(2).getCell(header.indexOf("correct_value")).getCellType()).isEqualTo(CellType.BOOLEAN);
            assertThat(sheet.getRow(4).getCell(header.indexOf("numeric_answer")).getNumericCellValue()).isEqualTo(8);
            assertThat(sheet.getRow(1).getCell(header.indexOf("statement")).getCellType()).isEqualTo(CellType.STRING);
        }
    }

    @Test
    @DisplayName("HU108-CA1: el XLSX fija el encabezado y ofrece los 7 tipos en una lista en todas las filas que entran")
    void theXlsxFreezesTheHeaderAndOffersTheTypes() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(templates.template("xlsx").content()))) {
            final XSSFSheet sheet = workbook.getSheet(ItemImportTemplateServiceImpl.SHEET_NAME);
            final DataValidation types = sheet.getDataValidations().getFirst();

            assertThat(sheet.getPaneInformation().getHorizontalSplitPosition()).isEqualTo((short) 1);
            assertThat(types.getValidationConstraint().getExplicitListValues())
                    .containsExactlyInAnyOrder("MULTIPLE_CHOICE", "TRUE_FALSE", "SHORT_ANSWER", "NUMERIC", "OPEN_ANSWER",
                            "MATCHING", "ORDERING");
            assertThat(types.getRegions().getCellRangeAddress(0).getLastRow()).isEqualTo(MAX_QUESTIONS);
        }
    }

    @Test
    @DisplayName("HU108: cada formato se descarga con su nombre y su tipo de contenido")
    void eachFormatHasItsNameAndType() {
        final TemplateFile csv = templates.template("csv");
        final TemplateFile xlsx = templates.template("xlsx");

        assertThat(csv.fileName()).isEqualTo("plantilla-importacion-preguntas.csv");
        assertThat(csv.contentType()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(xlsx.fileName()).isEqualTo("plantilla-importacion-preguntas.xlsx");
        assertThat(xlsx.contentType()).isEqualTo(ItemImportTemplateServiceImpl.XLSX_TYPE);
        assertThat(templates.formats()).containsExactly("csv", "gift", "json", "xlsx", "xml");
        assertThat(templates.template("json").fileName()).isEqualTo("plantilla-importacion-preguntas.json");
        assertThat(templates.template("gift").contentType()).startsWith("text/plain");
    }

    @Test
    @DisplayName("HU108: un formato que no se ofrece, o en mayusculas, se rechaza con 400 y los formatos admitidos")
    void anUnsupportedFormatIsRejected() {
        for (final String format : new String[] {"pdf", "XLSX", "", null}) {
            assertThatThrownBy(() -> templates.template(format))
                    .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                        assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(rejected.getReason())
                                .isEqualTo("format: item_import.format.unsupported; allowed: csv, gift, json, xlsx, xml");
                    });
        }
    }

    private static List<String> headerOf(final Row row) {
        return IntStream.range(0, row.getLastCellNum())
                .mapToObj(column -> row.getCell(column).getStringCellValue())
                .toList();
    }
}
