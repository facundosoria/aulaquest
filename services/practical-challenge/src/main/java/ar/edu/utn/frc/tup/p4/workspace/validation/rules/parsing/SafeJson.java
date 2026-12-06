package ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * Parses a JSON descriptor with bounded nesting and string length, and refuses trailing tokens. The configuration
 * files of TypeScript and Angular accept comments and trailing commas by design, so they have a lenient reader.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class SafeJson {

    /** Deepest nesting. */
    private static final int MAX_NESTING = 64;

    /** Longest string value. */
    private static final int MAX_STRING_LENGTH = 100_000;

    /** Reader without comments or trailing commas. */
    private static final ObjectMapper STRICT = mapper(false);

    /** Reader that accepts comments and trailing commas. */
    private static final ObjectMapper LENIENT = mapper(true);

    private SafeJson() {
    }

    /**
     * Parses strict JSON.
     * @param text the JSON text
     * @return the root node
     * @throws DescriptorRejectedException when the text is not valid JSON or is too deep
     */
    public static JsonNode parse(String text) {
        return read(STRICT, text);
    }

    /**
     * Parses JSON that may carry comments and trailing commas, like {@code tsconfig.json}.
     * @param text the JSON text
     * @return the root node
     * @throws DescriptorRejectedException when the text is not valid JSON-with-comments or is too deep
     */
    public static JsonNode parseLenient(String text) {
        return read(LENIENT, text);
    }

    private static JsonNode read(ObjectMapper mapper, String text) {
        try {
            JsonNode root = mapper.readTree(text);
            if (root == null || root.isMissingNode()) {
                throw new DescriptorRejectedException("The JSON document is empty");
            }
            return root;
        } catch (com.fasterxml.jackson.core.JacksonException failure) {
            throw new DescriptorRejectedException("The JSON is not well formed or exceeds the supported depth");
        }
    }

    private static ObjectMapper mapper(boolean lenient) {
        StreamReadConstraints constraints = StreamReadConstraints.builder().maxNestingDepth(MAX_NESTING)
                .maxStringLength(MAX_STRING_LENGTH).build();
        JsonFactory factory = JsonFactory.builder().streamReadConstraints(constraints)
                .configure(JsonReadFeature.ALLOW_JAVA_COMMENTS, lenient)
                .configure(JsonReadFeature.ALLOW_TRAILING_COMMA, lenient).build();
        return JsonMapper.builder(factory).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    }
}
