package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportDocument;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.models.DeferredItemType;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HU114 - Lee el respaldo JSON sin convertir el payload ni los criterios de correccion.
 *
 * <p>Los ids y numeros de version son trazabilidad del origen: solo se toma el contenido para crear una
 * pregunta en el curso destino, con el mismo origen FILE y la misma validacion del resto de los lectores.</p>
 */
@Component
public class JsonItemFileReader implements ItemFileReader {
    /** Extension del respaldo portable. */
    static final String EXTENSION = "json";
    /** Campo que identifica la version del contrato portable. */
    private static final String SCHEMA_VERSION = "schema_version";
    /** Arreglo de preguntas del respaldo. */
    private static final String ITEMS = "items";
    /** Criterio privado del docente, opcional para respuesta abierta. */
    private static final String CRITERION = "criterion";
    /** Contenido visible de la pregunta. */
    private static final String PAYLOAD = "payload";
    /** Marca opcional de HU123; ausente conserva el default de archivos antiguos. */
    private static final String AI_CORRECTION = "ai_correction";
    /** Rechazo de una entrada que no tiene la estructura de una pregunta. */
    private static final String ROW_REJECTED = "item_import.row.rejected";
    /** Lector estricto local: no modifica el mapper compartido de la aplicacion. */
    private final ObjectReader reader;

    /**
     * Conserva decimales y rechaza claves repetidas o documentos concatenados.
     * @param mapper mapper de la aplicacion
     */
    public JsonItemFileReader(final ObjectMapper mapper) {
        reader = mapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    }

    /** @return extension JSON */
    @Override
    public Set<String> extensions() {
        return Set.of(EXTENSION);
    }

    /**
     * Lee el documento completo antes de importar para no guardar un respaldo truncado.
     * @param content JSON UTF-8 con schema_version e items
     * @return una entrada por pregunta, numerada desde uno
     */
    @Override
    public List<FileEntry> read(final byte[] content) {
        final String text = Utf8Text.decode(content);
        if (text.isBlank()) {
            throw FileRejections.of(FileRejections.EMPTY, "");
        }
        final JsonNode document;
        try {
            document = reader.readTree(text);
        } catch (JacksonException malformed) {
            throw FileRejections.of(FileRejections.MALFORMED, malformed);
        }
        if (document == null || !document.isObject() || !document.path(SCHEMA_VERSION).isIntegralNumber()
                || !document.path(SCHEMA_VERSION).canConvertToInt()
                || document.path(SCHEMA_VERSION).intValue() != ItemExportDocument.SCHEMA_VERSION
                || !document.path(ITEMS).isArray()) {
            throw FileRejections.of(FileRejections.MALFORMED, "; schema_version: " + ItemExportDocument.SCHEMA_VERSION,
                    Map.of("schemaVersion", ItemExportDocument.SCHEMA_VERSION));
        }
        final List<FileEntry> entries = new ArrayList<>();
        for (final JsonNode item : document.path(ITEMS)) {
            entries.add(entryOf(entries.size() + 1L, item));
        }
        return List.copyOf(entries);
    }

    private static FileEntry entryOf(final long position, final JsonNode item) {
        final FileEntry entry = questionOf(position, item);
        if (!item.isObject()) {
            return entry;
        }
        return entry.inCategories(JsonCategories.of(item));
    }

    private static FileEntry questionOf(final long position, final JsonNode item) {
        if (!item.isObject()) {
            return rejected(position, "row", ROW_REJECTED);
        }
        final JsonNode rawType = item.path(ItemRowMapper.TYPE);
        if (absent(rawType) || rawType.isString() && rawType.asText().isBlank()) {
            return rejected(position, ItemRowMapper.TYPE, ItemRowMapper.TYPE_REQUIRED);
        }
        if (DeferredItemType.named(rawType.asText()).isPresent()) {
            return rejected(position, ItemRowMapper.TYPE, ItemRowMapper.TYPE_DEFERRED);
        }
        final ItemType type;
        try {
            type = ItemType.valueOf(rawType.asText());
        } catch (IllegalArgumentException unknown) {
            return rejected(position, ItemRowMapper.TYPE, ItemRowMapper.TYPE_UNKNOWN);
        }
        final JsonNode payload = item.path(PAYLOAD);
        if (!payload.isObject()) {
            return rejected(position, PAYLOAD, absent(payload) ? "item.payload.required" : ROW_REJECTED);
        }
        final String malformed = malformedOptionalField(item);
        if (malformed != null) {
            return rejected(position, malformed, ROW_REJECTED);
        }
        final JsonNode criterion = item.path(CRITERION);
        final ItemRequestDto request = ItemRowMapper.requestOf(type, item.path(ItemRowMapper.STATEMENT).asText(""),
                (ObjectNode) payload, criterion.isObject() ? criterion : null);
        final JsonNode aiCorrection = item.path(AI_CORRECTION);
        if (!absent(aiCorrection)) {
            request.setAiCorrection(aiCorrection.booleanValue());
        }
        return FileEntry.of(position, request);
    }

    /**
     * El primer campo opcional presente con un tipo equivocado: enunciado texto, criterio objeto, categorias como
     * arreglo de {@code {category, subcategory}} y, BAN-04,
     * {@code ai_correction} booleano, sin coercion silenciosa.
     *
     * @param item la pregunta del archivo
     * @return el nombre del campo, o {@code null} si todos estan bien o ausentes
     */
    private static String malformedOptionalField(final JsonNode item) {
        final JsonNode statement = item.path(ItemRowMapper.STATEMENT);
        if (!statement.isString() && !absent(statement)) {
            return ItemRowMapper.STATEMENT;
        }
        final JsonNode criterion = item.path(CRITERION);
        if (!criterion.isObject() && !absent(criterion)) {
            return CRITERION;
        }
        if (!JsonCategories.wellFormed(item)) {
            return JsonCategories.FIELD;
        }
        final JsonNode aiCorrection = item.path(AI_CORRECTION);
        return !absent(aiCorrection) && !aiCorrection.isBoolean() ? AI_CORRECTION : null;
    }

    private static FileEntry rejected(final long position, final String field, final String rule) {
        return FileEntry.rejected(position, List.of(new RowProblem(position, field, rule)));
    }

    private static boolean absent(final JsonNode node) {
        return node.isNull() || node.isMissingNode();
    }
}
