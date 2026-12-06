package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser.Parsed;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositionParserTest {

    static String fixture(String name) {
        try (InputStream stream = CompositionParserTest.class.getResourceAsStream("/composition/" + name)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String codeOf(String text) {
        return codeOf(bytes(text));
    }

    private static String codeOf(byte[] raw) {
        return ((InvalidCompositionException) org.assertj.core.api.Assertions
                .catchThrowable(() -> CompositionParser.parsePublic(raw))).getDiagnostics().get(0).code();
    }

    @Test
    void twoInstancesOfTheSameTechnologyAndFunctionKeepTheirOwnIdentity() {
        Parsed<CompositionDocument> parsed = CompositionParser.parsePublic(bytes(fixture("two-java-backends.json")));

        assertThat(parsed.document().components()).extracting(CompositionDocument.Component::id)
                .containsExactly("api-a", "api-b");
        assertThat(parsed.document().components()).extracting(CompositionDocument.Component::technologyId)
                .containsOnly("java");
    }

    @Test
    void theRawHashIsOfTheStoredBytesWhateverTheLineEndingsOrTrailingSpaces() {
        String lf = fixture("two-java-backends.json");
        String crlf = lf.replace("\n", "\r\n") + "   \r\n";

        Parsed<CompositionDocument> first = CompositionParser.parsePublic(bytes(lf));
        Parsed<CompositionDocument> second = CompositionParser.parsePublic(bytes(crlf));

        assertThat(first.rawSha256()).isEqualTo(sha256(bytes(lf)));
        assertThat(second.rawSha256()).isEqualTo(sha256(bytes(crlf))).isNotEqualTo(first.rawSha256());
        assertThat(second.canonicalSha256()).isEqualTo(first.canonicalSha256());
    }

    @Test
    void theCanonicalHashIgnoresMemberOrderButNotContent() {
        String text = fixture("two-java-backends.json");
        String reordered = text.replace("\"composition_version\": 2,\n  \"catalog_version\": 1,",
                "\"catalog_version\": 1,\n  \"composition_version\": 2,");

        assertThat(reordered).isNotEqualTo(text);
        assertThat(CompositionParser.parsePublic(bytes(reordered)).canonicalSha256())
                .isEqualTo(CompositionParser.parsePublic(bytes(text)).canonicalSha256());
        assertThat(CompositionParser.parsePublic(bytes(text.replace("api-b", "api-c"))).canonicalSha256())
                .isNotEqualTo(CompositionParser.parsePublic(bytes(text)).canonicalSha256());
    }

    @Test
    void anUnknownVersionIsRefusedAndVersionOneIsNotReinterpreted() {
        String text = fixture("two-java-backends.json");

        assertThat(codeOf(text.replace("\"composition_version\": 2", "\"composition_version\": 1")))
                .isEqualTo("COMPOSITION_VERSION_UNSUPPORTED");
        assertThat(codeOf(text.replace("\"composition_version\": 2", "\"composition_version\": 3")))
                .isEqualTo("COMPOSITION_VERSION_UNSUPPORTED");
        assertThat(codeOf(text.replace("\"composition_version\": 2,", ""))).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(text.replace("\"composition_version\": 2", "\"composition_version\": 2.0")))
                .isEqualTo("COMPOSITION_DOCUMENT_INVALID");
    }

    @Test
    void unknownMembersCamelCaseKeysAndDuplicateKeysAreRefused() {
        String text = fixture("two-java-backends.json");

        assertThat(codeOf(text.replace("\"catalog_version\": 1,", "\"catalog_version\": 1, \"extra\": true,")))
                .isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(text.replace("\"technology_id\"", "\"technologyId\""))).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(text.replace("\"catalog_version\": 1,", "\"catalog_version\": 1, \"catalog_version\": 1,")))
                .isEqualTo("COMPOSITION_DOCUMENT_INVALID");
    }

    @Test
    void aPublicFileThatCarriesHiddenTestsIsRefusedSoNothingPrivateCanBeSmuggledIntoTheTopology() {
        String text = fixture("two-java-backends.json").replace("\"depends_on\": [],\n      \"tests\": []",
                "\"depends_on\": [],\n      \"tests\": [],\n      \"hidden_tests\": []");

        assertThat(text).contains("hidden_tests");
        assertThat(codeOf(text)).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
    }

    @Test
    void aByteOrderMarkInvalidUtf8EmptyTrailingTextAndTypeMismatchesAreRefused() {
        byte[] bom = bytes("﻿" + fixture("two-java-backends.json"));
        byte[] latin = {'{', '"', 'a', '"', ':', '"', (byte) 0xE9, '"', '}'};
        String text = fixture("two-java-backends.json");

        assertThat(codeOf(bom)).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(latin)).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(new byte[0])).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(text + "{}")).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf("[]")).isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(text.replace("\"function\": \"BACKEND\"", "\"function\": 1")))
                .isEqualTo("COMPOSITION_DOCUMENT_INVALID");
        assertThat(codeOf(text.replace("\"mode\": \"HTTP_SERVICE\"", "\"mode\": \"http_service\"")))
                .isEqualTo("COMPOSITION_DOCUMENT_INVALID");
    }

    @Test
    void aFailureNeverEchoesTheContentOfTheFile() {
        String secret = "tests/components/api-b/SECRET-PATH";

        assertThatThrownBy(() -> CompositionParser.parseEvaluation(bytes("{\"composition_version\": 2, \"x\": \""
                + secret + "\"}"))).isInstanceOf(InvalidCompositionException.class)
                .hasMessageNotContaining("SECRET");
    }

    @Test
    void theEvaluationFileIsParsedWithTheSameDiscipline() {
        Parsed<EvaluationDocument> parsed = CompositionParser
                .parseEvaluation(bytes(fixture("two-java-backends.evaluation.json")));

        assertThat(parsed.document().components().get(0).hiddenTests().get(0).path())
                .isEqualTo("tests/components/api-b/src/test/java/SecretOrdersTest.java");
        assertThat(parsed.rawSha256()).hasSize(64);
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
