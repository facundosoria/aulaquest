package ar.edu.utn.frc.tup.p4.administration.services.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Tests the shared plain-value and masking boundary. */
@Tag("unit")
@DisplayName("Audit snapshot sanitization")
class AuditSnapshotSanitizerTest {

    /** Stateless component under test. */
    private final AuditSnapshotSanitizer sanitizer = new AuditSnapshotSanitizer();

    /** Verifies sanitize nestedSnapshots masksSecretsInACopy. */
    @Test
    @DisplayName("Nested maps and lists are copied without changing the caller")
    void sanitize_nestedSnapshots_masksSecretsInACopy() {
        // GIVEN
        Map<String, Object> nested = new HashMap<>(Map.of("client_secret", "hidden", "region", "us"));
        nested.put("optional", null);
        Map<String, Object> snapshot = Map.of("credentials", nested,
                "history", List.of(Map.of("private-key", "hidden", "version", 2)));
        // WHEN
        Object actual = sanitizer.sanitize(snapshot, "newValue");
        // THEN
        Map<String, Object> expectedNested = new HashMap<>(nested);
        expectedNested.put("client_secret", AuditSnapshotSanitizer.MASK);
        assertEquals(Map.of("credentials", expectedNested, "history",
                List.of(Map.of("private-key", AuditSnapshotSanitizer.MASK, "version", 2))), actual);
        assertEquals("hidden", nested.get("client_secret"));
    }

    /** Verifies sanitize sensitiveKeyVariants masksValue.
     * @param key scenario input
     */
    @ParameterizedTest
    @ValueSource(strings = {"apiKey", "API_KEY", "api-key", "api.key", "accessToken",
            "Password", "client_secret", "authorization", "private-key", "refresh_token"})
    @DisplayName("Sensitive fragments ignore case and separators")
    void sanitize_sensitiveKeyVariants_masksValue(String key) {
        // GIVEN
        Map<String, Object> snapshot = Map.of(key, "hidden");
        // WHEN
        Object actual = sanitizer.sanitize(snapshot, "oldValue");
        // THEN
        assertEquals(Map.of(key, AuditSnapshotSanitizer.MASK), actual);
    }

    /** Verifies sanitize modelTokenLimit preservesValue.
     * @param key scenario input
     */
    @ParameterizedTest
    @ValueSource(strings = {"max_tokens", "MAX_TOKENS", "maxTokens", "max-tokens"})
    @DisplayName("The model token limit is explicitly allowed")
    void sanitize_modelTokenLimit_preservesValue(String key) {
        // GIVEN
        Map<String, Object> snapshot = Map.of(key, 4096, "max_tokens_secret", "hidden");
        // WHEN
        Object actual = sanitizer.sanitize(snapshot, "newValue");
        // THEN
        assertEquals(Map.of(key, 4096, "max_tokens_secret", AuditSnapshotSanitizer.MASK), actual);
    }

    /** Supplies supported scalar families.
     * @return all supported non-null scalar families
     */
    static Stream<Object> plainValues() {
        return Stream.of("text", new StringBuilder("text"), 42, true, TimeUnit.SECONDS,
                UUID.randomUUID(), Instant.parse("2026-01-01T00:00:00Z"));
    }

    /** Verifies sanitize plainScalar keepsValue.
     * @param value scenario input
     */
    @ParameterizedTest
    @MethodSource("plainValues")
    @DisplayName("Plain scalar values retain their identity")
    void sanitize_plainScalar_keepsValue(Object value) {
        // GIVEN / WHEN
        Object actual = sanitizer.sanitize(value, "newValue");
        // THEN
        assertSame(value, actual);
    }

    /** Verifies NUL bytes in CharSequence scalars are stripped while non-NUL scalars retain identity. */
    @Test
    @DisplayName("CharSequence scalars strip embedded NUL characters")
    void sanitize_charSequenceWithNul_stripsNulCharacters() {
        // GIVEN / WHEN / THEN
        assertEquals("badtext", sanitizer.sanitize(new StringBuilder("bad\u0000text"), "newValue"));
    }

    /** Verifies sanitize nullAndContainers preservesShape. */
    @Test
    @DisplayName("Null, empty containers and scalar lists are accepted")
    void sanitize_nullAndContainers_preservesShape() {
        // GIVEN
        List<Object> list = Arrays.asList("text", null, 1, Map.of("token", "hidden"));
        // WHEN
        Object actual = sanitizer.sanitize(list, "oldValue");
        // THEN
        assertEquals(Arrays.asList("text", null, 1, Map.of("token", AuditSnapshotSanitizer.MASK)), actual);
        assertNull(sanitizer.sanitize(null, "oldValue"));
        assertEquals(List.of(), sanitizer.sanitize(List.of(), "oldValue"));
        assertEquals(Map.of(), sanitizer.sanitize(Map.of(), "oldValue"));
        assertEquals(Map.of("7", "value"), sanitizer.sanitize(Map.of(7, "value"), "oldValue"));
    }

    /** Verifies sanitize nonPlainValue rejectsWithPath. */
    @Test
    @DisplayName("Entities and DTOs are rejected even inside lists")
    void sanitize_nonPlainValue_rejectsWithPath() {
        // GIVEN
        Map<String, Object> snapshot = Map.of("items", List.of(new Object()));
        // WHEN
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> sanitizer.sanitize(snapshot, "newValue"));
        // THEN
        assertEquals("The audit event newValue.items must hold plain values, maps or lists", error.getMessage());
    }

    /** Verifies sanitize nonPlainSecret masksWithoutTraversing. */
    @Test
    @DisplayName("A sensitive value is replaced without inspecting its type")
    void sanitize_nonPlainSecret_masksWithoutTraversing() {
        // GIVEN
        Map<String, Object> snapshot = Map.of("token", new Object());
        // WHEN
        Object actual = sanitizer.sanitize(snapshot, "newValue");
        // THEN
        assertEquals(Map.of("token", AuditSnapshotSanitizer.MASK), actual);
    }

    /** Verifies scalar values belonging to sensitive parameter keys are masked cleanly. */
    @Test
    @DisplayName("Scalar secrets and carrier entries with a sensitive key hint are masked; MAX_TOKENS stays visible")
    void sanitize_keyHint_masksScalarSecretsAndCarriersOnly() {
        // GIVEN
        Map<String, Object> definitionWithDefault = new HashMap<>();
        definitionWithDefault.put("param_key", "OPENAI_API_KEY");
        definitionWithDefault.put("name", "OpenAI API Token");
        definitionWithDefault.put("default_value", "sk-live-secret");
        Map<String, Object> definitionWithNullDefault = new HashMap<>();
        definitionWithNullDefault.put("default_value", null);
        // WHEN / THEN
        assertEquals(AuditSnapshotSanitizer.MASK, sanitizer.sanitize("sk-raw", "newValue", "OPENAI_API_KEY"));
        assertNull(sanitizer.sanitize(null, "newValue", "OPENAI_API_KEY"));
        assertEquals(List.of(AuditSnapshotSanitizer.MASK, AuditSnapshotSanitizer.MASK),
                sanitizer.sanitize(List.of("t1", "t2"), "newValue", "SLACK_TOKEN"));
        assertEquals(4096, sanitizer.sanitize(4096, "newValue", "MAX_TOKENS"));
        assertEquals(Map.of(
                        "param_key", "OPENAI_API_KEY",
                        "name", "OpenAI API Token",
                        "default_value", AuditSnapshotSanitizer.MASK),
                sanitizer.sanitize(definitionWithDefault, "newValue", "OPENAI_API_KEY"));
        assertEquals(definitionWithNullDefault,
                sanitizer.sanitize(definitionWithNullDefault, "newValue", "OPENAI_API_KEY"));
    }

    /** Verifies NUL characters are stripped from strings without altering normal values. */
    @Test
    @DisplayName("PostgreSQL-incompatible NUL characters are stripped from snapshot strings")
    void sanitize_nulCharacters_stripsBeforePersistence() {
        // GIVEN
        Map<String, Object> snapshot = Map.of("k\u0000ey", List.of("val\u0000ue", 42));
        // WHEN
        Object sanitized = sanitizer.sanitize(snapshot, "newValue", "SAFE_KEY");
        // THEN
        assertEquals(Map.of("key", List.of("value", 42)), sanitized);
    }

    /** Verifies non-textual parameter values with sensitive key fragments remain visible. */
    @Test
    @DisplayName("Numeric and boolean values stay unmasked when only keyHint contains a sensitive fragment")
    void sanitize_nonTextualValueWithSensitiveKeyHint_keepsValueUnmasked() {
        // GIVEN
        Map<String, Object> definition = new HashMap<>();
        definition.put("param_key", "t07.chat.max_tokens_per_message");
        definition.put("default_value", 800);
        // WHEN / THEN
        assertEquals(800, sanitizer.sanitize(800, "newValue", "t07.chat.max_tokens_per_message"));
        assertEquals(Boolean.TRUE, sanitizer.sanitize(Boolean.TRUE, "newValue", "auth.requires_authorization"));
        assertEquals(Map.of(
                        "param_key", "t07.chat.max_tokens_per_message",
                        "default_value", 800),
                sanitizer.sanitize(definition, "newValue", "t07.chat.max_tokens_per_message"));
        assertEquals(AuditSnapshotSanitizer.MASK,
                sanitizer.sanitize(new StringBuilder("raw-secret"), "newValue", "t07.chat.max_tokens_per_message"));
        assertEquals(AuditSnapshotSanitizer.MASK,
                sanitizer.sanitize("raw-token", "newValue", "auth.requires_authorization"));
    }
}
