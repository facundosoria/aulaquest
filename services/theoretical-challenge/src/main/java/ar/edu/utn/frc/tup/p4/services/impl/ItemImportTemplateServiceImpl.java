package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportCategory;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import ar.edu.utn.frc.tup.p4.services.ItemImportTemplateService;
import ar.edu.utn.frc.tup.p4.services.impl.ItemRowMapper.NumberNotation;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.DataValidationHelper;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * HU108 - La plantilla de la importacion en CSV, XLSX, JSON, Moodle XML y GIFT (#8206), armadas desde un solo archivo.
 *
 * <p>La plantilla es {@value #RESOURCE}: la que publico el spike HU93, con una pregunta de ejemplo por tipo. El CSV
 * se sirve tal cual con el BOM de UTF-8 adelante, para que Excel lo abra con las tildes bien. El XLSX se arma con
 * las mismas filas y cada valor en su tipo de celda (los numeros como numeros, {@code correct_value} como
 * booleano), con el encabezado fijo y una lista desplegable con los tipos admitidos.</p>
 *
 * <p>JSON, Moodle XML y GIFT leen las mismas filas con el lector de CSV y las escriben con el exportador del banco de
 * su formato, asi que salen en la forma que la importacion lee. Cada uno lleva solo los tipos que su formato admite
 * ({@link ItemFileTypes}): GIFT no lleva el ordenamiento. El JSON suma ademas {@value #JSON_ONLY_RESOURCE}, un ejemplo
 * de cada tipo que solo entra por JSON (cloze, calculadas, palabra faltante, arrastrar y soltar).</p>
 *
 * <p>Cada celda de texto se escribe como texto, nunca como formula: un ejemplo que empiece con {@code =} no se
 * ejecutaria al abrir la planilla (§9.1 P10 del spike).</p>
 */
@Service
public class ItemImportTemplateServiceImpl implements ItemImportTemplateService {

    /** La plantilla, en el classpath: CSV separado por comas y en UTF-8, sin BOM. */
    static final String RESOURCE = "import/item-import-template.csv";

    /** Los ejemplos de los tipos que solo lee JSON, en la forma de los items del respaldo. */
    static final String JSON_ONLY_RESOURCE = "import/item-import-template-json-only.json";

    /** El nombre con el que se descarga, sin la extension. */
    static final String FILE_NAME = "plantilla-importacion-preguntas";

    /** El tipo de contenido del CSV. */
    static final String CSV_TYPE = "text/csv;charset=UTF-8";

    /** El tipo de contenido del XLSX. */
    static final String XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    /** El nombre de la hoja del XLSX. */
    static final String SHEET_NAME = "preguntas";

    /** El BOM de UTF-8, que Excel necesita para leer las tildes de un CSV. */
    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    /** Las columnas que llevan un numero. */
    private static final Set<String> NUMBER_COLUMNS = Set.of(ItemRowMapper.CORRECT_OPTION,
            ItemRowMapper.NUMERIC_ANSWER, ItemRowMapper.TOLERANCE);

    /** Las columnas de texto largo, que se muestran mas anchas. */
    private static final Set<String> WIDE_COLUMNS = Set.of(ItemRowMapper.STATEMENT, ItemRowMapper.INSTRUCTIONS);

    /** El ancho de una columna de texto largo, en caracteres. */
    private static final int WIDE_CHARACTERS = 60;

    /** El ancho de las demas columnas, en caracteres. */
    private static final int NARROW_CHARACTERS = 18;

    /** POI mide el ancho de una columna en 1/256 de caracter. */
    private static final int WIDTH_UNIT = 256;

    /** Los formatos en que se ofrece, ordenados para el mensaje de error. */
    private static final SortedSet<String> OFFERED_FORMATS = Collections.unmodifiableSortedSet(
            new TreeSet<>(List.of(CsvItemFileReader.EXTENSION, XlsxItemFileReader.EXTENSION,
                    JsonItemFileReader.EXTENSION, MoodleXmlItemFileReader.EXTENSION, GiftItemFileReader.EXTENSION)));

    /** La plantilla tal como esta en el classpath. */
    private final byte[] csv;

    /** Cuantas preguntas admite un archivo: hasta ahi llega la lista desplegable de tipos. */
    private final int maxQuestions;

    /** Los exportadores del banco por formato: escriben las plantillas de JSON, Moodle XML y GIFT. */
    private final Map<String, ItemFileExporter> exporters;

    /** Un ejemplo por tipo que solo lee JSON. */
    private final List<ItemExportQuestion> jsonOnly;

    /**
     * Crea el servicio y lee la plantilla una vez. Sin ella la aplicacion no arranca: es parte del contrato.
     *
     * @param maxRows       el tope de preguntas por archivo, {@code app.import.max-questions}
     * @param fileExporters los exportadores del banco
     * @param mapper        el mapper de la aplicacion, para leer {@value #JSON_ONLY_RESOURCE}
     */
    public ItemImportTemplateServiceImpl(@Value("${app.import.max-questions}") final int maxRows,
                                         final List<ItemFileExporter> fileExporters, final ObjectMapper mapper) {
        this.maxQuestions = maxRows;
        this.exporters = fileExporters.stream()
                .collect(Collectors.toUnmodifiableMap(ItemFileExporter::format, Function.identity()));
        try (InputStream template = new ClassPathResource(RESOURCE).getInputStream()) {
            this.csv = template.readAllBytes();
        } catch (IOException missing) {
            throw new UncheckedIOException("falta la plantilla de importacion " + RESOURCE, missing);
        }
        try (InputStream examples = new ClassPathResource(JSON_ONLY_RESOURCE).getInputStream()) {
            this.jsonOnly = List.copyOf(mapper.readValue(examples.readAllBytes(),
                    new TypeReference<>() { }));
        } catch (IOException missing) {
            throw new UncheckedIOException("falta la plantilla de importacion " + JSON_ONLY_RESOURCE, missing);
        }
    }

    /**
     * Los formatos de la plantilla: los mismos que lee la importacion.
     *
     * @return {@code csv}, {@code gift}, {@code json}, {@code xlsx} y {@code xml}, en orden
     */
    @Override
    public Set<String> formats() {
        return OFFERED_FORMATS;
    }

    /**
     * La plantilla en un formato; ver {@link ItemImportTemplateService#template}.
     *
     * @param format {@code csv}, {@code xlsx}, {@code json}, {@code xml} o {@code gift}
     * @return el archivo listo para descargar
     */
    @Override
    public TemplateFile template(final String format) {
        if (CsvItemFileReader.EXTENSION.equals(format)) {
            return new TemplateFile(FILE_NAME + "." + format, CSV_TYPE, withBom());
        }
        if (XlsxItemFileReader.EXTENSION.equals(format)) {
            return new TemplateFile(FILE_NAME + "." + format, XLSX_TYPE, workbook());
        }
        if (format != null && OFFERED_FORMATS.contains(format) && exporters.containsKey(format)) {
            final ItemFileExporter exporter = exporters.get(format);
            return new TemplateFile(FILE_NAME + "." + format, exporter.contentType(), exporter.export(examples(format)));
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, FORMAT_FIELD + ": "
                + FileRejections.FORMAT_UNSUPPORTED + "; allowed: " + String.join(", ", OFFERED_FORMATS));
    }

    /**
     * Las preguntas de la plantilla que el formato admite, como las exporta el banco; en JSON, tambien las de los
     * tipos que solo lee JSON.
     *
     * @param format el formato
     * @return una pregunta por tipo admitido
     */
    private List<ItemExportQuestion> examples(final String format) {
        final Set<ItemType> types = ItemFileTypes.of(format);
        final List<ItemExportQuestion> fromSheet = new CsvItemFileReader().read(csv).stream()
                .filter(entry -> types.contains(entry.request().getType()))
                .map(entry -> exampleOf(entry, format))
                .toList();
        if (!JsonItemFileReader.EXTENSION.equals(format)) {
            return fromSheet;
        }
        final List<ItemExportQuestion> all = new ArrayList<>(fromSheet);
        all.addAll(jsonOnly);
        return all;
    }

    private static ItemExportQuestion exampleOf(final FileEntry entry, final String format) {
        // The bank keeps an open answer without rubric with an empty criterion, and the exporters read it that way.
        final ObjectNode criterion = entry.request().getCriterion() == null ? JsonNodeFactory.instance.objectNode()
                : (ObjectNode) entry.request().getCriterion().deepCopy();
        if (GiftItemFileReader.EXTENSION.equals(format)) {
            // GIFT has nowhere to keep the rubric of an open answer: its template goes without it.
            criterion.remove(OpenAnswerColumns.RUBRIC);
        }
        return new ItemExportQuestion(null, null, null, entry.request().getType(), entry.request().getStatement(),
                entry.request().getPayload(), criterion,
                Boolean.TRUE.equals(entry.request().getAiCorrection()),
                entry.categories().stream().map(path -> new ItemExportCategory(path.category(), path.subcategory()))
                        .toList());
    }

    private byte[] withBom() {
        final byte[] content = new byte[BOM.length + csv.length];
        System.arraycopy(BOM, 0, content, 0, BOM.length);
        System.arraycopy(csv, 0, content, BOM.length, csv.length);
        return content;
    }

    private byte[] workbook() {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             CSVParser rows = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get()
                     .parse(new StringReader(new String(csv, StandardCharsets.UTF_8)))) {
            final Sheet sheet = workbook.createSheet(SHEET_NAME);
            final List<String> header = rows.getHeaderNames();
            writeHeader(sheet, header, headerStyle(workbook));
            int rowIndex = 1;
            for (final CSVRecord record : rows) {
                writeRow(sheet.createRow(rowIndex), header, record);
                rowIndex++;
            }
            sheet.createFreezePane(0, 1);
            offerTypes(sheet, header.indexOf(ItemRowMapper.TYPE));
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static CellStyle headerStyle(final XSSFWorkbook workbook) {
        final Font bold = workbook.createFont();
        bold.setBold(true);
        final CellStyle style = workbook.createCellStyle();
        style.setFont(bold);
        return style;
    }

    private static void writeHeader(final Sheet sheet, final List<String> header, final CellStyle style) {
        final Row row = sheet.createRow(0);
        for (int column = 0; column < header.size(); column++) {
            final Cell cell = row.createCell(column);
            cell.setCellValue(header.get(column));
            cell.setCellStyle(style);
            final int characters = WIDE_COLUMNS.contains(header.get(column)) ? WIDE_CHARACTERS : NARROW_CHARACTERS;
            sheet.setColumnWidth(column, characters * WIDTH_UNIT);
        }
    }

    /**
     * Una fila de ejemplo, con cada valor en su tipo de celda: asi el profesor ve como Excel guarda un numero o un
     * booleano, y la importacion los lee con su tipo.
     *
     * @param row    la fila de la hoja
     * @param header los nombres de las columnas
     * @param record la fila de la plantilla
     */
    private static void writeRow(final Row row, final List<String> header, final CSVRecord record) {
        for (int column = 0; column < header.size(); column++) {
            final String name = header.get(column);
            final String value = record.get(column);
            if (value.isBlank()) {
                continue;
            }
            final Cell cell = row.createCell(column);
            final Optional<BigDecimal> number = NUMBER_COLUMNS.contains(name)
                    ? NumberNotation.DECIMAL_POINT.read(value) : Optional.empty();
            if (number.isPresent()) {
                cell.setCellValue(number.get().doubleValue());
            } else if (ItemRowMapper.CORRECT_VALUE.equals(name) || OpenAnswerColumns.AI_CORRECTION.equals(name)) {
                cell.setCellValue(Boolean.parseBoolean(value));
            } else {
                cell.setCellValue(value);
            }
        }
    }

    /**
     * La columna {@code type} ofrece los tipos admitidos en una lista, en todas las filas que entran en un archivo.
     *
     * @param sheet      la hoja
     * @param typeColumn la posicion de la columna {@code type}
     */
    private void offerTypes(final Sheet sheet, final int typeColumn) {
        final DataValidationHelper helper = sheet.getDataValidationHelper();
        final String[] types = ItemRowMapper.SUPPORTED_TYPES.stream().map(ItemType::name).toArray(String[]::new);
        final DataValidation validation = helper.createValidation(helper.createExplicitListConstraint(types),
                new CellRangeAddressList(1, maxQuestions, typeColumn, typeColumn));
        validation.setShowErrorBox(true);
        validation.createErrorBox("Tipo de pregunta", "Elegí uno de los tipos de la lista, escrito igual.");
        sheet.addValidationData(validation);
    }
}
