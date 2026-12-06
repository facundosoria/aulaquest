package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The optional display name of a component is validated, normalized, and never changes how a document that
 * lacks it is read, written or hashed.
 */
class ComponentDisplayNameTest {

    private static String fixture() {
        try (InputStream stream = ComponentDisplayNameTest.class
                .getResourceAsStream("/composition/two-java-backends.json")) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static String withName(String jsonValue) {
        String base = fixture();
        int index = base.indexOf("\"id\"");
        int comma = base.indexOf(',', index);
        return base.substring(0, comma + 1) + " \"display_name\": " + jsonValue + "," + base.substring(comma + 1);
    }

    private static CompositionDocument parse(String text) {
        return CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8)).document();
    }

    private static List<String> codes(CompositionDocument document) {
        return CompositionValidator.validate(document, new CompositionLimits(6)).stream()
                .map(CompositionDiagnostic::code).toList();
    }

    @Test
    void aValidNameIsStrippedAndAccepted() {
        CompositionDocument document = parse(withName("\"  Orders API  \""));

        assertThat(document.components().get(0).displayName()).isEqualTo("Orders API");
        assertThat(codes(document)).isEmpty();
    }

    @Test
    void anEmptyOrBlankNameIsAbsent() {
        assertThat(parse(withName("\"\"")).components().get(0).displayName()).isNull();
        assertThat(parse(withName("\"   \"")).components().get(0).displayName()).isNull();
        assertThat(codes(parse(withName("\"   \"")))).isEmpty();
    }

    @Test
    void aNameLongerThanTheLimitIsRefused() {
        assertThat(codes(parse(withName("\"" + "n".repeat(CompositionValidator.MAX_DISPLAY_NAME) + "\"")))).isEmpty();
        assertThat(codes(parse(withName("\"" + "n".repeat(CompositionValidator.MAX_DISPLAY_NAME + 1) + "\""))))
                .containsExactly("DISPLAY_NAME_INVALID");
    }

    @Test
    void aNameWithControlCharactersIsRefused() {
        assertThat(codes(parse(withName("\"two\\nlines\"")))).containsExactly("DISPLAY_NAME_INVALID");
        assertThat(codes(parse(withName("\"tab\\there\"")))).containsExactly("DISPLAY_NAME_INVALID");
        assertThat(codes(parse(withName("\"nul\\u0000\"")))).containsExactly("DISPLAY_NAME_INVALID");
    }

    @Test
    void aDocumentWithoutTheNameKeepsItsJsonAndItsHashes() throws Exception {
        byte[] raw = fixture().getBytes(StandardCharsets.UTF_8);
        CompositionParser.Parsed<CompositionDocument> parsed = CompositionParser.parsePublic(raw);

        assertThat(parsed.rawSha256()).isEqualTo(sha256(raw));
        assertThat(parsed.document().components()).allSatisfy(component ->
                assertThat(component.displayName()).isNull());
        ObjectMapper mapper = new ObjectMapper();
        assertThat(mapper.writeValueAsString(parsed.document())).doesNotContain("display_name");
        assertThat(mapper.readTree(mapper.writeValueAsString(parsed.document())))
                .isEqualTo(mapper.readTree(fixture()));
        assertThat(CompositionParser.parsePublic(raw).canonicalSha256()).isEqualTo(parsed.canonicalSha256());
    }

    @Test
    void theNameIsWrittenWhenPresent() throws Exception {
        CompositionDocument document = parse(withName("\"Orders\""));

        assertThat(new ObjectMapper().writeValueAsString(document)).contains("\"display_name\":\"Orders\"");
    }

    private static String sha256(byte[] raw) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
    }
}
