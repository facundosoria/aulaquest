package ar.edu.utn.frc.tup.p4.services.courseimport;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Parses the raw body of {@code POST /course-imports} into the typed canonical
 * document, applying the checks that need the raw JSON (size, depth, forbidden
 * credential fields, unknown or duplicated keys) and computing the canonical hash.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class CourseImportDocument {

    /** Bytes in a kilobyte. */
    private static final int KILOBYTE = 1024;

    /** Maximum body size: 1024 KB. */
    public static final int MAX_BYTES = 1024 * KILOBYTE;

    /** Maximum nesting of JSON objects inside the payload; arrays do not add a level. */
    public static final int MAX_DEPTH = 8;

    /** Root path of the document in violation paths. */
    private static final String ROOT = "payload";

    /** Strict reader: unknown properties and duplicated keys are errors. */
    private final ObjectMapper strict;

    /** Canonical writer: sorted keys, nulls omitted, so key order never changes the hash. */
    private final ObjectMapper canonical;

    /**
     * Creates the parser from the application mapper.
     * @param mapper application ObjectMapper
     */
    public CourseImportDocument(ObjectMapper mapper) {
        this.strict = mapper.copy()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        this.canonical = JsonMapper.builder()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .serializationInclusion(JsonInclude.Include.NON_NULL)
                .build();
    }

    /**
     * Parses a raw request body. Structural failures (malformed JSON, missing
     * {@code import_id}, oversize, depth, forbidden fields, unknown keys) are thrown
     * as a 400 {@link CourseException}; content rules run in {@link CourseImportValidator}.
     * @param body raw JSON body
     * @return the typed request
     */
    public CourseImportRequestDto parse(String body) {
        if (body == null || body.isBlank()) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID, "", "The request body is required");
        }
        if (body.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_LIMIT_EXCEEDED, ROOT,
                    "The document exceeds " + MAX_BYTES / KILOBYTE + " KB; the starter code and tests of the"
                            + " practical challenges count toward it, and their JSON escaping makes them larger");
        }
        JsonNode root;
        try {
            root = strict.readTree(body);
        } catch (JsonProcessingException ex) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID, "", "The body is not valid JSON", ex);
        }
        if (root == null || !root.isObject()) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID, "", "The body must be a JSON object");
        }
        scanForbidden(root, "");
        JsonNode payload = root.get(ROOT);
        if (payload == null || !payload.isObject() || payload.isEmpty()) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID, ROOT, "payload is required");
        }
        if (depth(payload) > MAX_DEPTH) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_LIMIT_EXCEEDED, ROOT,
                    "The document is nested deeper than " + MAX_DEPTH + " levels");
        }
        integerFields(payload);
        CourseImportRequestDto request;
        try {
            request = strict.treeToValue(root, CourseImportRequestDto.class);
        } catch (JsonMappingException ex) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID, path(ex), "Unknown or invalid field", ex);
        } catch (JsonProcessingException ex) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID, ROOT, "Invalid document", ex);
        }
        if (request.importId() == null) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID, "import_id", "import_id is required");
        }
        return request;
    }

    /**
     * Canonical form stored in {@code cohort_import.payload}.
     * @param payload typed document
     * @return the document as a sorted map
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> toMap(CourseImportPayloadDto payload) {
        return canonical.convertValue(payload, Map.class);
    }

    /**
     * Rebuilds the typed document from its stored canonical form.
     * @param stored stored map
     * @return typed document
     */
    public CourseImportPayloadDto fromMap(Map<String, Object> stored) {
        return strict.convertValue(stored, CourseImportPayloadDto.class);
    }

    /**
     * SHA-256 of the canonical JSON: independent of key order and of explicit nulls.
     * @param payload typed document
     * @return hexadecimal hash
     */
    public String hash(CourseImportPayloadDto payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.writeValueAsBytes(payload)));
        } catch (JsonProcessingException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Cannot hash the course import document", ex);
        }
    }

    /**
     * SHA-256 of any canonical value.
     * @param value value to hash
     * @return hexadecimal hash
     */
    public String hashValue(Object value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.writeValueAsBytes(value)));
        } catch (JsonProcessingException | NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Cannot hash the value", ex);
        }
    }

    private static void scanForbidden(JsonNode node, String path) {
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> field = fields.next();
                String childPath = path.isEmpty() ? field.getKey() : path + "." + field.getKey();
                if (isForbidden(field.getKey())) {
                    throw invalid(CourseErrorCodeDto.COURSE_IMPORT_FORBIDDEN_FIELD, childPath,
                            "Credentials never travel in a course import");
                }
                scanForbidden(field.getValue(), childPath);
            }
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                scanForbidden(node.get(i), path + "[" + i + "]");
            }
        }
    }

    /**
     * Whether a key names a credential: repositoryToken, repository_token,
     * token, password, secret...
     * @param key JSON key
     * @return true when the key is forbidden
     */
    static boolean isForbidden(String key) {
        String normalized = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return normalized.contains("token") || normalized.contains("password") || normalized.contains("secret");
    }

    /**
     * Integers must be JSON integers: the typed model would silently accept
     * {@code "30"} or {@code 1.5}, the frontend does not. Checked on the raw
     * tree, before the typed binding.
     * @param payload raw document tree
     */
    private static void integerFields(JsonNode payload) {
        JsonNode cohort = payload.get("cohort");
        if (cohort != null && cohort.isObject()) {
            integer(cohort.get("max_students"), "cohort.max_students");
        }
        JsonNode units = payload.get("units");
        if (units == null || !units.isArray()) {
            return;
        }
        for (int i = 0; i < units.size(); i++) {
            JsonNode challenges = units.get(i).get("challenges");
            if (challenges == null || !challenges.isArray()) {
                continue;
            }
            for (int j = 0; j < challenges.size(); j++) {
                String challenge = "units[" + i + "].challenges[" + j + "]";
                integer(challenges.get(j).get("retries"), challenge + ".retries");
                integer(challenges.get(j).get("approval_threshold"), challenge + ".approval_threshold");
            }
        }
    }

    private static void integer(JsonNode node, String path) {
        if (node == null || node.isNull()) {
            return;
        }
        if (!node.isNumber()) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_INVALID_TYPE, path, "must be an integer");
        }
        double value = node.doubleValue();
        if (value != Math.rint(value)) {
            throw invalid(CourseErrorCodeDto.COURSE_IMPORT_NOT_INTEGER, path, "must be an integer");
        }
    }

    private static int depth(JsonNode node) {
        int deepest = 0;
        for (JsonNode child : node) {
            deepest = Math.max(deepest, depth(child));
        }
        return node.isObject() ? deepest + 1 : deepest;
    }

    private static String path(JsonMappingException ex) {
        StringBuilder out = new StringBuilder();
        List<JsonMappingException.Reference> references = ex.getPath();
        for (JsonMappingException.Reference reference : references) {
            if (reference.getFieldName() != null) {
                if (!out.isEmpty()) {
                    out.append('.');
                }
                out.append(reference.getFieldName());
            } else if (reference.getIndex() >= 0) {
                out.append('[').append(reference.getIndex()).append(']');
            }
        }
        return out.toString();
    }

    /**
     * Builds the 400 rejection of a single violation.
     * @param code violation code
     * @param path document path
     * @param message English message
     * @return rejection with {@code path} and {@code violations} params
     */
    static CourseException invalid(CourseErrorCodeDto code, String path, String message) {
        return CourseImportErrors.rejected(List.of(new CourseImportViolationDto(code.getValue(), path, message)));
    }

    private static CourseException invalid(CourseErrorCodeDto code, String path, String message, Throwable cause) {
        return CourseImportErrors.rejected(List.of(new CourseImportViolationDto(code.getValue(), path, message)), cause);
    }
}
