package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Reads the two composition files of a revision exactly as they are stored. The parser is strict: UTF-8
 * without a byte order mark, one JSON object, no duplicate keys, no unknown members, no coerced scalars,
 * and an explicit version. A failure never echoes the content, because the private file holds hidden paths.
 *
 * <p>The cause of a failure is deliberately not chained: parser messages can quote the offending content.
 *
 * <p>The raw hash is SHA-256 of the stored bytes, which are never re-serialized. The canonical hash is the
 * existing JCS (RFC 8785) semantics used for signed contracts, over the parsed JSON tree.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class CompositionParser {

    /** Largest file accepted, in bytes. */
    public static final int MAX_BYTES = 256 * 1024;

    /** The file cannot be read as a composition document. */
    private static final String CODE_DOCUMENT = "COMPOSITION_DOCUMENT_INVALID";

    /** The file declares a version this service does not read. */
    private static final String CODE_VERSION = "COMPOSITION_VERSION_UNSUPPORTED";

    /** Name of the member that selects the schema. */
    private static final String VERSION_FIELD = "composition_version";

    /** Name of the optional member that names the web stack of a component. */
    private static final String STACK_ID_FIELD = "stack_id";

    /** Byte order mark as a character, once decoded. */
    private static final char BYTE_ORDER_MARK = '﻿';

    /** Strict reader: unknown members, duplicate keys, trailing text and coerced scalars are refused. */
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true)
            .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true)
            .configure(DeserializationFeature.ACCEPT_FLOAT_AS_INT, false)
            .configure(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS, true)
            .configure(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, true)
            .configure(MapperFeature.ALLOW_COERCION_OF_SCALARS, false)
            .configure(JsonParser.Feature.STRICT_DUPLICATE_DETECTION, true);

    /** Tree reader whose nodes the JCS canonicalizer of the signed contracts accepts. */
    private static final tools.jackson.databind.json.JsonMapper CANONICAL_TREE =
            tools.jackson.databind.json.JsonMapper.builder()
                    .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();

    private CompositionParser() {
    }

    /**
     * What was read and the two hashes that identify it.
     * @param document the parsed document
     * @param rawSha256 lowercase SHA-256 of the stored bytes
     * @param canonicalSha256 lowercase SHA-256 of the JCS form, equal for files that differ only in layout
     * @param <T> the document type
     */
    public record Parsed<T>(T document, String rawSha256, String canonicalSha256) {
    }

    /**
     * Reads the public topology.
     * @param raw the bytes stored at {@link CompositionDocument#PATH}
     * @return the document and its hashes
     * @throws InvalidCompositionException when the bytes are not a version 2 topology
     */
    public static Parsed<CompositionDocument> parsePublic(byte[] raw) {
        return parse(raw, CompositionDocument.class);
    }

    /**
     * Reads the private evaluation.
     * @param raw the bytes stored at {@link EvaluationDocument#PATH}
     * @return the document and its hashes
     * @throws InvalidCompositionException when the bytes are not a version 2 evaluation
     */
    public static Parsed<EvaluationDocument> parseEvaluation(byte[] raw) {
        return parse(raw, EvaluationDocument.class);
    }

    private static <T> Parsed<T> parse(byte[] raw, Class<T> type) {
        if (raw == null || raw.length == 0 || raw.length > MAX_BYTES) {
            throw invalid(CODE_DOCUMENT, "the file must hold between 1 and " + MAX_BYTES + " bytes");
        }
        String text = decode(raw);
        if (text.charAt(0) == BYTE_ORDER_MARK) {
            throw invalid(CODE_DOCUMENT, "the file must be UTF-8 without a byte order mark");
        }
        try {
            JsonNode tree = JSON.readTree(text);
            requireVersion(tree);
            requireTextStackIds(tree);
            T document = JSON.treeToValue(tree, type);
            String canonical = AssessmentEventHasher.sha256Canonical(CANONICAL_TREE.readTree(text));
            return new Parsed<>(document, sha256(raw), canonical);
        } catch (JsonProcessingException | tools.jackson.core.JacksonException | IllegalArgumentException malformed) {
            throw invalid(CODE_DOCUMENT, "the file is not a valid composition document");
        }
    }

    private static void requireVersion(JsonNode tree) {
        if (tree == null || !tree.isObject()) {
            throw invalid(CODE_DOCUMENT, "the file must hold one JSON object");
        }
        JsonNode version = tree.get(VERSION_FIELD);
        if (version == null || !version.isInt()) {
            throw invalid(CODE_DOCUMENT, VERSION_FIELD + " must be an integer");
        }
        if (version.intValue() != CompositionDocument.VERSION) {
            throw invalid(CODE_VERSION, VERSION_FIELD + " " + version.intValue() + " is not supported; supported: "
                    + CompositionDocument.VERSION);
        }
    }

    /**
     * A stack_id is a string or null: a number or a boolean is never coerced into an id.
     * @param tree the parsed document
     */
    private static void requireTextStackIds(JsonNode tree) {
        JsonNode components = tree.get("components");
        if (components == null || !components.isArray()) {
            return;
        }
        for (JsonNode component : components) {
            JsonNode stackId = component.get(STACK_ID_FIELD);
            if (stackId != null && !stackId.isTextual() && !stackId.isNull()) {
                throw invalid(CODE_DOCUMENT, STACK_ID_FIELD + " must be a string");
            }
        }
    }

    private static String decode(byte[] raw) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
        } catch (CharacterCodingException notUtf8) {
            throw invalid(CODE_DOCUMENT, "the file must be valid UTF-8");
        }
    }

    private static InvalidCompositionException invalid(String code, String message) {
        return new InvalidCompositionException(List.of(new CompositionDiagnostic(code, null, message)));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }
}
